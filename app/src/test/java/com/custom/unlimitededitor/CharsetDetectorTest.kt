package com.custom.unlimitededitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class CharsetDetectorTest {

    private val sampleText = "Hello, 안녕하세요! 12345\nSecond line."

    @Test
    fun detectUtf8WithBom() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val bytes = bom + sampleText.toByteArray(Charsets.UTF_8)
        val result = CharsetDetector.detect(bytes)
        assertEquals(Charsets.UTF_8, result.charset)
        assertTrue(result.hasBom)
        assertEquals(3, result.bomLength)
        val decoded = String(bytes, result.bomLength, bytes.size - result.bomLength, result.charset)
        assertEquals(sampleText, decoded)
    }

    @Test
    fun detectUtf8WithoutBom() {
        val bytes = sampleText.toByteArray(Charsets.UTF_8)
        val result = CharsetDetector.detect(bytes)
        assertEquals(Charsets.UTF_8, result.charset)
        assertFalse(result.hasBom)
        assertEquals(0, result.bomLength)
    }

    @Test
    fun detectUtf16LeWithBom() {
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val bytes = bom + sampleText.toByteArray(Charsets.UTF_16LE)
        val result = CharsetDetector.detect(bytes)
        assertEquals(Charsets.UTF_16LE, result.charset)
        assertTrue(result.hasBom)
        assertEquals(2, result.bomLength)
        val decoded = String(bytes, result.bomLength, bytes.size - result.bomLength, result.charset)
        assertEquals(sampleText, decoded)
    }

    @Test
    fun detectUtf16BeWithBom() {
        val bom = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
        val bytes = bom + sampleText.toByteArray(Charsets.UTF_16BE)
        val result = CharsetDetector.detect(bytes)
        assertEquals(Charsets.UTF_16BE, result.charset)
        assertTrue(result.hasBom)
        assertEquals(2, result.bomLength)
        val decoded = String(bytes, result.bomLength, bytes.size - result.bomLength, result.charset)
        assertEquals(sampleText, decoded)
    }

    @Test
    fun detectUtf16LeWithoutBom() {
        val asciiHeavy = "Hello World! This is UTF-16LE without BOM.\nLine 2."
        val bytes = asciiHeavy.toByteArray(Charsets.UTF_16LE)
        val result = CharsetDetector.detect(bytes)
        assertEquals(Charsets.UTF_16LE, result.charset)
        assertFalse(result.hasBom)
        assertEquals(0, result.bomLength)
    }

    @Test
    fun detectUtf16BeWithoutBom() {
        val asciiHeavy = "Hello World! This is UTF-16BE without BOM.\nLine 2."
        val bytes = asciiHeavy.toByteArray(Charsets.UTF_16BE)
        val result = CharsetDetector.detect(bytes)
        assertEquals(Charsets.UTF_16BE, result.charset)
        assertFalse(result.hasBom)
        assertEquals(0, result.bomLength)
    }

    @Test
    fun detectUtf32LeWithBom() {
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00)
        val utf32le = Charset.forName("UTF-32LE")
        val bytes = bom + sampleText.toByteArray(utf32le)
        val result = CharsetDetector.detect(bytes)
        assertEquals(utf32le, result.charset)
        assertTrue(result.hasBom)
        assertEquals(4, result.bomLength)
        val decoded = String(bytes, result.bomLength, bytes.size - result.bomLength, result.charset)
        assertEquals(sampleText, decoded)
    }

    @Test
    fun detectUtf32BeWithBom() {
        val bom = byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0xFF.toByte())
        val utf32be = Charset.forName("UTF-32BE")
        val bytes = bom + sampleText.toByteArray(utf32be)
        val result = CharsetDetector.detect(bytes)
        assertEquals(utf32be, result.charset)
        assertTrue(result.hasBom)
        assertEquals(4, result.bomLength)
        val decoded = String(bytes, result.bomLength, bytes.size - result.bomLength, result.charset)
        assertEquals(sampleText, decoded)
    }

    @Test
    fun detectEucKr() {
        val eucKr = Charset.forName("EUC-KR")
        val bytes = "안녕하세요 한글 인코딩 테스트입니다.".toByteArray(eucKr)
        val result = CharsetDetector.detect(bytes)
        val decoded = String(bytes, result.charset)
        assertEquals("안녕하세요 한글 인코딩 테스트입니다.", decoded)
        assertFalse(result.hasBom)
    }

    @Test
    fun detectEmptyBytesUsesDefault() {
        val result = CharsetDetector.detect(ByteArray(0), "UTF-16LE")
        assertEquals(Charsets.UTF_16LE, result.charset)
        assertFalse(result.hasBom)
        assertEquals(0, result.bomLength)
    }
}
