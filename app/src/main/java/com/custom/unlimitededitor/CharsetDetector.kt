package com.custom.unlimitededitor

import android.content.Context
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.math.min

data class DetectedEncoding(
    val charset: Charset,
    val hasBom: Boolean,
    val bomLength: Int
)

object CharsetDetector {

    const val PROBE_LIMIT = 65536

    private data class EncodingCandidate(
        val canonicalName: String,
        val labelResId: Int? = null,
        val staticLabel: String = canonicalName
    )

    private val candidateEncodings = listOf(
        EncodingCandidate("UTF-8"),
        EncodingCandidate("UTF-16LE"),
        EncodingCandidate("UTF-16BE"),
        EncodingCandidate("UTF-32LE"),
        EncodingCandidate("UTF-32BE"),
        EncodingCandidate("EUC-KR"),
        EncodingCandidate("x-windows-949", labelResId = R.string.encoding_ms949),
        EncodingCandidate("Shift_JIS", labelResId = R.string.encoding_shift_jis),
        EncodingCandidate("GBK", labelResId = R.string.encoding_gbk),
        EncodingCandidate("Big5", labelResId = R.string.encoding_big5),
        EncodingCandidate("windows-1252", staticLabel = "Windows-1252"),
        EncodingCandidate("ISO-8859-1")
    )

    private val supportedCandidates: List<EncodingCandidate> by lazy {
        candidateEncodings.filter { candidate ->
            try {
                Charset.isSupported(candidate.canonicalName)
            } catch (_: Exception) {
                false
            }
        }
    }

    fun getSupportedEncodings(context: Context): List<Pair<String, String>> {
        return supportedCandidates.map { candidate ->
            val label = candidate.labelResId?.let { context.getString(it) } ?: candidate.staticLabel
            label to candidate.canonicalName
        }
    }

    fun resolveCharset(name: String): Charset {
        return try {
            Charset.forName(name)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
    }

    fun bomBytes(charset: Charset): ByteArray {
        return when (charset.name().uppercase()) {
            "UTF-8" -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            "UTF-16BE" -> byteArrayOf(0xFE.toByte(), 0xFF.toByte())
            "UTF-16LE" -> byteArrayOf(0xFF.toByte(), 0xFE.toByte())
            "UTF-32BE" -> byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0xFF.toByte())
            "UTF-32LE" -> byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00)
            else -> ByteArray(0)
        }
    }

    fun matchingBomLength(bytes: ByteArray, charset: Charset): Int {
        val bom = bomBytes(charset)
        if (bom.isEmpty() || bytes.size < bom.size) return 0
        for (i in bom.indices) {
            if (bytes[i] != bom[i]) return 0
        }
        return bom.size
    }

    fun detect(
        bytes: ByteArray,
        defaultEncodingName: String = "UTF-8",
        isTruncatedSample: Boolean = bytes.size > PROBE_LIMIT
    ): DetectedEncoding {
        if (bytes.isEmpty()) {
            return DetectedEncoding(resolveCharset(defaultEncodingName), false, 0)
        }

        // 1. Check BOMs in exact order (UTF-32LE must precede UTF-16LE!)
        if (bytes.size >= 4) {
            if (bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
                bytes[2] == 0xFE.toByte() && bytes[3] == 0xFF.toByte()
            ) {
                return DetectedEncoding(resolveCharset("UTF-32BE"), true, 4)
            }
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() &&
                bytes[2] == 0x00.toByte() && bytes[3] == 0x00.toByte()
            ) {
                return DetectedEncoding(resolveCharset("UTF-32LE"), true, 4)
            }
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return DetectedEncoding(Charsets.UTF_8, true, 3)
        }
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return DetectedEncoding(Charsets.UTF_16BE, true, 2)
            }
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return DetectedEncoding(Charsets.UTF_16LE, true, 2)
            }
        }

        val sampleLen = min(bytes.size, PROBE_LIMIT)
        val truncated = isTruncatedSample || bytes.size > sampleLen

        // 2. BOM-less UTF-32 heuristic
        if (bytes.size % 4 == 0 && sampleLen >= 8) {
            val quads = sampleLen / 4
            var b0Nul = 0
            var b1Nul = 0
            var b2Nul = 0
            var b3Nul = 0
            for (q in 0 until quads) {
                val idx = q * 4
                if (bytes[idx] == 0.toByte()) b0Nul++
                if (bytes[idx + 1] == 0.toByte()) b1Nul++
                if (bytes[idx + 2] == 0.toByte()) b2Nul++
                if (bytes[idx + 3] == 0.toByte()) b3Nul++
            }
            if (b0Nul == quads && b1Nul >= (quads * 0.5).toInt() && b3Nul < quads) {
                val cs = resolveCharset("UTF-32BE")
                if (canDecodeStrictly(bytes, quads * 4, cs)) {
                    return DetectedEncoding(cs, false, 0)
                }
            }
            if (b3Nul == quads && b2Nul >= (quads * 0.5).toInt() && b0Nul < quads) {
                val cs = resolveCharset("UTF-32LE")
                if (canDecodeStrictly(bytes, quads * 4, cs)) {
                    return DetectedEncoding(cs, false, 0)
                }
            }
        }

        // 3. BOM-less UTF-16 heuristic
        if (bytes.size % 2 == 0 && sampleLen >= 2) {
            val pairs = sampleLen / 2
            var evenNuls = 0
            var oddNuls = 0
            for (p in 0 until pairs) {
                val idx = p * 2
                if (bytes[idx] == 0.toByte()) evenNuls++
                if (bytes[idx + 1] == 0.toByte()) oddNuls++
            }
            if ((evenNuls > 0 && oddNuls == 0) || (evenNuls >= pairs * 0.25 && oddNuls <= pairs * 0.02)) {
                if (canDecodeStrictly(bytes, pairs * 2, Charsets.UTF_16BE, allowTrailingIncomplete = truncated)) {
                    return DetectedEncoding(Charsets.UTF_16BE, false, 0)
                }
            }
            if ((oddNuls > 0 && evenNuls == 0) || (oddNuls >= pairs * 0.25 && evenNuls <= pairs * 0.02)) {
                if (canDecodeStrictly(bytes, pairs * 2, Charsets.UTF_16LE, allowTrailingIncomplete = truncated)) {
                    return DetectedEncoding(Charsets.UTF_16LE, false, 0)
                }
            }
        }

        // 4. Strict UTF-8 validation (trimming trailing partial multi-byte sequence if truncated at 64KB)
        val utf8Len = if (truncated) trimIncompleteTrailingUtf8(bytes, sampleLen) else sampleLen
        if (canDecodeStrictly(bytes, utf8Len, Charsets.UTF_8, allowTrailingIncomplete = false)) {
            return DetectedEncoding(Charsets.UTF_8, false, 0)
        }

        // 5. Legacy fallback in order
        val legacyCandidates = listOf("x-windows-949", "MS949", "EUC-KR", "Shift_JIS", "GBK", "Big5")
        for (name in legacyCandidates) {
            if (Charset.isSupported(name)) {
                val cs = Charset.forName(name)
                if (canDecodeStrictly(bytes, sampleLen, cs, allowTrailingIncomplete = truncated)) {
                    return DetectedEncoding(cs, false, 0)
                }
            }
        }

        val fallback = if (Charset.isSupported("EUC-KR")) Charset.forName("EUC-KR") else Charsets.ISO_8859_1
        return DetectedEncoding(fallback, false, 0)
    }

    private fun trimIncompleteTrailingUtf8(bytes: ByteArray, length: Int): Int {
        if (length <= 0) return 0
        var cont = 0
        while (cont < 3 && length - cont > 0 && (bytes[length - 1 - cont].toInt() and 0xC0) == 0x80) {
            cont++
        }
        val leadIdx = length - 1 - cont
        if (leadIdx < 0) return length
        val lead = bytes[leadIdx].toInt() and 0xFF
        val expectedLen = when (lead) {
            in 0xC2..0xDF -> 2
            in 0xE0..0xEF -> 3
            in 0xF0..0xF4 -> 4
            else -> return length
        }
        val actualLen = length - leadIdx
        return if (actualLen < expectedLen) leadIdx else length
    }

    private fun canDecodeStrictly(
        bytes: ByteArray,
        length: Int,
        charset: Charset,
        allowTrailingIncomplete: Boolean = false
    ): Boolean {
        try {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val inBuf = ByteBuffer.wrap(bytes, 0, length)
            if (!allowTrailingIncomplete) {
                decoder.decode(inBuf)
                return true
            }
            val outBuf = CharBuffer.allocate(4096)
            while (true) {
                val result = decoder.decode(inBuf, outBuf, false)
                if (result.isError) return false
                if (result.isOverflow) {
                    outBuf.clear()
                } else {
                    return inBuf.remaining() <= 3
                }
            }
        } catch (_: Exception) {
            return false
        }
    }
}
