package com.custom.unlimitededitor

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val htmlUrl: String,
    val body: String
)

sealed class ReleaseNoteSpan(open val start: Int, open val end: Int) {
    data class Heading(override val start: Int, override val end: Int, val level: Int) : ReleaseNoteSpan(start, end)
    data class Bold(override val start: Int, override val end: Int) : ReleaseNoteSpan(start, end)
    data class Italic(override val start: Int, override val end: Int) : ReleaseNoteSpan(start, end)
    data class BoldItalic(override val start: Int, override val end: Int) : ReleaseNoteSpan(start, end)
    data class InlineCode(override val start: Int, override val end: Int) : ReleaseNoteSpan(start, end)
    data class CodeBlock(override val start: Int, override val end: Int) : ReleaseNoteSpan(start, end)
    data class Strikethrough(override val start: Int, override val end: Int) : ReleaseNoteSpan(start, end)
}

data class FormattedReleaseNotes(
    val plainText: String,
    val spans: List<ReleaseNoteSpan>
)

object UpdateChecker {
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/Mozaiq80/UnlimitedEditor/releases/latest"
    const val CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000

    private val ATX_HEADING_REGEX = Regex("""^(#{1,6})\s+(.+?)\s*#*$""")
    private val BOLD_HEADING_REGEX = Regex("""^\*\*([^*]+)\*\*\s*$""")
    private val HORIZONTAL_RULE_REGEX = Regex("""^\s*(?:[-*_]\s*){3,}$""")
    private val FENCE_REGEX = Regex("""^\s*```.*$""")
    private val TASK_LIST_REGEX = Regex("""^([ \t]*)[-*+]\s+\[([ xX])]\s+(.*)$""")
    private val UNORDERED_LIST_REGEX = Regex("""^([ \t]*)[-*+]\s+(.*)$""")
    private val ORDERED_LIST_REGEX = Regex("""^([ \t]*)(\d+\.)\s+(.*)$""")
    private val BLOCKQUOTE_REGEX = Regex("""^>\s?(.*)$""")
    private val HTML_BR_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)

    private val BRACKETED_LANG_CODE_REGEX = Regex(
        """[(\[]\s*(zh[-_]?(?:cn|hans)|zh[-_]?(?:tw|hk|mo|hant)|zh|kr|ko|en|es|pt(?:[-_]?(?:br|pt))?|ja|jp|cn|tw)\s*[)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val LEADING_LANG_CODE_REGEX = Regex(
        """^(zh[-_]?(?:cn|hans)|zh[-_]?(?:tw|hk|mo|hant)|zh|kr|ko|en|es|pt(?:[-_]?br)?|ja|jp)(?:\s*[:\-\u2013\u2014].*)?$""",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_LANG_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""\bkorean\b|\uD55C\uAD6D\uC5B4|\uD83C\uDDF0\uD83C\uDDF7""", RegexOption.IGNORE_CASE) to "ko",
        Regex("""\benglish\b|\uD83C\uDDFA\uD83C\uDDF8|\uD83C\uDDEC\uD83C\uDDE7""", RegexOption.IGNORE_CASE) to "en",
        Regex("""\bspanish\b|espa\u00F1ol|\bespanol\b|\uD83C\uDDEA\uD83C\uDDF8""", RegexOption.IGNORE_CASE) to "es",
        Regex("""\bportuguese\b|portugu\u00EAs|\bportugues\b|\uD83C\uDDE7\uD83C\uDDF7|\uD83C\uDDF5\uD83C\uDDF9""", RegexOption.IGNORE_CASE) to "pt",
        Regex("""\bjapanese\b|\u65E5\u672C\u8A9E|\uD83C\uDDEF\uD83C\uDDF5""", RegexOption.IGNORE_CASE) to "ja",
        Regex("""\u7B80\u4F53\u4E2D\u6587|simplified\s+chinese|\uD83C\uDDE8\uD83C\uDDF3""", RegexOption.IGNORE_CASE) to "zh-cn",
        Regex("""\u7E41\u9AD4\u4E2D\u6587|traditional\s+chinese|\uD83C\uDDF9\uD83C\uDDFC""", RegexOption.IGNORE_CASE) to "zh-tw",
        Regex("""\bchinese\b|\u4E2D\u6587""", RegexOption.IGNORE_CASE) to "zh"
    )

    private val SOFT_LANG_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""^what['\u2019]?s\s+new\b""", RegexOption.IGNORE_CASE) to "en",
        Regex("""^(?:\uC8FC\uC694\s*\uBCC0\uACBD\s*\uC0AC\uD56D|\uBCC0\uACBD\s*\uC0AC\uD56D|\uBCC0\uACBD\s*\uB0B4\uC5ED|\uC5C5\uB370\uC774\uD2B8\s*\uB0B4\uC5ED)""") to "ko",
        Regex("""^novedades\b""", RegexOption.IGNORE_CASE) to "es",
        Regex("""^novidades\b""", RegexOption.IGNORE_CASE) to "pt",
        Regex("""^(?:\u4E3B\u306A\u5909\u66F4\u70B9|\u65B0\u6A5F\u80FD)""") to "ja"
    )

    private data class SectionMarker(
        val lineIndex: Int,
        val level: Int,
        val langKey: String,
        val isExplicit: Boolean
    )

    fun normalizeVersionTag(tag: String): String =
        tag.trim().removePrefix("v").removePrefix("V")

    fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
        val latestParts = parseNumericVersion(latestTag) ?: return false
        val currentParts = parseNumericVersion(currentVersion) ?: return false
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }

    private fun parseNumericVersion(raw: String): List<Int>? {
        val core = normalizeVersionTag(raw).substringBefore('-').trim()
        if (core.isEmpty()) return null
        val segments = core.split('.')
        if (segments.isEmpty()) return null
        val numbers = ArrayList<Int>(segments.size)
        for (seg in segments) {
            if (seg.isEmpty()) return null
            val num = seg.toIntOrNull() ?: return null
            if (num < 0) return null
            numbers.add(num)
        }
        return numbers
    }

    fun shouldRunAutoCheck(autoCheckEnabled: Boolean, lastCheckTimeMs: Long, nowMs: Long): Boolean =
        autoCheckEnabled && (lastCheckTimeMs <= 0L || (nowMs - lastCheckTimeMs) >= CHECK_INTERVAL_MS)

    fun shouldNotifyUpdate(
        latestTag: String,
        currentVersion: String,
        skippedVersion: String,
        isManual: Boolean
    ): Boolean {
        if (!isNewerVersion(latestTag, currentVersion)) return false
        if (isManual) return true
        return !(skippedVersion.isNotBlank() &&
            normalizeVersionTag(skippedVersion).equals(normalizeVersionTag(latestTag), ignoreCase = true))
    }

    fun parseLatestReleaseJson(jsonText: String): ReleaseInfo? {
        return try {
            val obj = JSONObject(jsonText)
            val tagName = obj.optString("tag_name", "").trim()
            val htmlUrl = obj.optString("html_url", "").trim()
            val body = obj.optString("body", "").trim()
            if (tagName.isEmpty() || htmlUrl.isEmpty() || !htmlUrl.startsWith("https://")) {
                return null
            }
            ReleaseInfo(
                tagName = tagName,
                versionName = normalizeVersionTag(tagName),
                htmlUrl = htmlUrl,
                body = body
            )
        } catch (_: Exception) {
            null
        }
    }

    fun summarizeReleaseBody(body: String, maxChars: Int = 600, maxLines: Int = 12): String {
        val normalized = body.replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) return ""
        val lines = normalized.split('\n')
        val limitedLines = if (lines.size > maxLines) lines.take(maxLines) else lines
        val joined = limitedLines.joinToString("\n").trimEnd()
        val wasLineTruncated = lines.size > maxLines
        return when {
            joined.length > maxChars -> joined.take(maxChars).trimEnd() + "\u2026"
            wasLineTruncated -> joined + "\u2026"
            else -> joined
        }
    }

    fun extractLocalizedReleaseBody(body: String, locale: Locale): String {
        val normalized = body.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isEmpty()) return ""
        val lines = normalized.split('\n')
        val markers = ArrayList<SectionMarker>()
        var inFence = false

        for (i in lines.indices) {
            val line = lines[i]
            if (FENCE_REGEX.matches(line)) {
                inFence = !inFence
                continue
            }
            if (inFence) continue

            val trimmed = line.trim()
            val atxMatch = ATX_HEADING_REGEX.matchEntire(trimmed)
            val headingInfo = if (atxMatch != null) {
                atxMatch.groupValues[1].length to atxMatch.groupValues[2].trim()
            } else {
                val boldMatch = BOLD_HEADING_REGEX.matchEntire(trimmed)
                if (boldMatch != null) 3 to boldMatch.groupValues[1].trim() else null
            }
            if (headingInfo != null) {
                val detected = detectLanguageMarker(headingInfo.second)
                if (detected != null) {
                    markers.add(
                        SectionMarker(
                            lineIndex = i,
                            level = headingInfo.first,
                            langKey = detected.first,
                            isExplicit = detected.second
                        )
                    )
                }
            }
        }

        val shouldSplit = markers.any { it.isExplicit } || markers.map { it.langKey }.toSet().size >= 2
        if (!shouldSplit) return normalized

        val sectionsByLang = LinkedHashMap<String, String>()
        for (marker in markers) {
            var endExclusive = lines.size
            var fenceOpen = false
            for (j in (marker.lineIndex + 1) until lines.size) {
                val candidate = lines[j]
                if (FENCE_REGEX.matches(candidate)) {
                    fenceOpen = !fenceOpen
                    continue
                }
                if (fenceOpen) continue

                if (markers.any { it.lineIndex == j }) {
                    endExclusive = j
                    break
                }
                val atxMatch = ATX_HEADING_REGEX.matchEntire(candidate.trim())
                if (atxMatch != null && atxMatch.groupValues[1].length <= marker.level) {
                    endExclusive = j
                    break
                }
            }

            val rawSection = lines.subList(marker.lineIndex, endExclusive).toMutableList()
            while (rawSection.size > 1 && (rawSection.last().isBlank() || HORIZONTAL_RULE_REGEX.matches(rawSection.last()))) {
                rawSection.removeAt(rawSection.lastIndex)
            }
            val hasContent = rawSection.drop(1).any { it.isNotBlank() && !HORIZONTAL_RULE_REGEX.matches(it) }
            if (hasContent && !sectionsByLang.containsKey(marker.langKey)) {
                sectionsByLang[marker.langKey] = rawSection.joinToString("\n").trim()
            }
        }

        val preferredKeys = buildPreferredLangKeys(locale)
        for (key in preferredKeys) {
            val section = sectionsByLang[key]
            if (!section.isNullOrBlank()) return section
        }
        return normalized
    }

    private fun buildPreferredLangKeys(locale: Locale): List<String> {
        val lang = locale.language.lowercase(Locale.ROOT)
        val country = locale.country.uppercase(Locale.ROOT)
        val script = locale.script
        return when {
            lang == "zh" && (country in setOf("TW", "HK", "MO") || script.equals("Hant", ignoreCase = true)) ->
                listOf("zh-tw", "zh", "en")
            lang == "zh" -> listOf("zh-cn", "zh", "en")
            lang == "ko" -> listOf("ko", "en")
            lang == "en" -> listOf("en")
            lang.isNotEmpty() -> listOf(lang, "en")
            else -> listOf("en")
        }
    }

    private fun detectLanguageMarker(title: String): Pair<String, Boolean>? {
        val bracketMatch = BRACKETED_LANG_CODE_REGEX.find(title)
        if (bracketMatch != null) {
            val normalized = normalizeLangCode(bracketMatch.groupValues[1])
            if (normalized != null) return normalized to true
        }
        val leadingMatch = LEADING_LANG_CODE_REGEX.matchEntire(title.trim())
        if (leadingMatch != null) {
            val normalized = normalizeLangCode(leadingMatch.groupValues[1])
            if (normalized != null) return normalized to true
        }
        for ((regex, key) in EXPLICIT_LANG_PATTERNS) {
            if (regex.containsMatchIn(title)) return key to true
        }
        for ((regex, key) in SOFT_LANG_PATTERNS) {
            if (regex.containsMatchIn(title)) return key to false
        }
        return null
    }

    private fun normalizeLangCode(raw: String): String? {
        val clean = raw.trim().lowercase(Locale.ROOT).replace('_', '-')
        return when {
            clean == "kr" || clean == "ko" -> "ko"
            clean == "en" -> "en"
            clean == "es" -> "es"
            clean == "pt" || clean.startsWith("pt-") -> "pt"
            clean == "ja" || clean == "jp" -> "ja"
            clean == "zh-cn" || clean == "zh-hans" || clean == "cn" -> "zh-cn"
            clean == "zh-tw" || clean == "zh-hk" || clean == "zh-mo" || clean == "zh-hant" || clean == "tw" -> "zh-tw"
            clean == "zh" -> "zh"
            else -> null
        }
    }

    fun parseReleaseNotesMarkdown(markdown: String): FormattedReleaseNotes {
        val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isEmpty()) return FormattedReleaseNotes("", emptyList())

        val sb = StringBuilder()
        val spans = ArrayList<ReleaseNoteSpan>()
        val lines = normalized.split('\n')

        var inCodeBlock = false
        var codeBlockStart = -1
        var pendingBlankLine = false

        fun flushSeparator() {
            if (sb.isNotEmpty()) {
                sb.append('\n')
                if (pendingBlankLine) {
                    sb.append('\n')
                }
            }
            pendingBlankLine = false
        }

        for (rawLine in lines) {
            if (FENCE_REGEX.matches(rawLine)) {
                if (!inCodeBlock) {
                    flushSeparator()
                    inCodeBlock = true
                    codeBlockStart = sb.length
                } else {
                    val codeBlockEnd = sb.length
                    if (codeBlockStart in 0 until codeBlockEnd) {
                        spans.add(ReleaseNoteSpan.CodeBlock(codeBlockStart, codeBlockEnd))
                    }
                    inCodeBlock = false
                    codeBlockStart = -1
                }
                continue
            }

            if (inCodeBlock) {
                if (sb.length > codeBlockStart) sb.append('\n')
                sb.append(rawLine)
                continue
            }

            if (rawLine.isBlank() || HORIZONTAL_RULE_REGEX.matches(rawLine)) {
                if (sb.isNotEmpty()) pendingBlankLine = true
                continue
            }

            flushSeparator()

            val trimmed = rawLine.trim()
            val atxMatch = ATX_HEADING_REGEX.matchEntire(trimmed)
            if (atxMatch != null) {
                val level = atxMatch.groupValues[1].length
                val content = atxMatch.groupValues[2].trim()
                val start = sb.length
                appendInlineMarkdown(content, sb, spans)
                val end = sb.length
                if (end > start) {
                    spans.add(ReleaseNoteSpan.Heading(start, end, level))
                }
                continue
            }

            val taskMatch = TASK_LIST_REGEX.matchEntire(rawLine)
            if (taskMatch != null) {
                val indent = taskMatch.groupValues[1].replace("\t", "  ")
                val checked = taskMatch.groupValues[2].equals("x", ignoreCase = true)
                val content = taskMatch.groupValues[3]
                sb.append(indent).append(if (checked) "\u2611 " else "\u2610 ")
                appendInlineMarkdown(content, sb, spans)
                continue
            }

            val ulMatch = UNORDERED_LIST_REGEX.matchEntire(rawLine)
            if (ulMatch != null) {
                val indent = ulMatch.groupValues[1].replace("\t", "  ")
                val content = ulMatch.groupValues[2]
                sb.append(indent).append("\u2022 ")
                appendInlineMarkdown(content, sb, spans)
                continue
            }

            val olMatch = ORDERED_LIST_REGEX.matchEntire(rawLine)
            if (olMatch != null) {
                val indent = olMatch.groupValues[1].replace("\t", "  ")
                val num = olMatch.groupValues[2]
                val content = olMatch.groupValues[3]
                sb.append(indent).append(num).append(' ')
                appendInlineMarkdown(content, sb, spans)
                continue
            }

            val bqMatch = BLOCKQUOTE_REGEX.matchEntire(rawLine)
            if (bqMatch != null) {
                sb.append("\u2502 ")
                appendInlineMarkdown(bqMatch.groupValues[1], sb, spans)
                continue
            }

            val withBreaks = rawLine.replace(HTML_BR_REGEX, "\n")
            val subLines = withBreaks.split('\n')
            subLines.forEachIndexed { idx, sub ->
                if (idx > 0) sb.append('\n')
                appendInlineMarkdown(sub, sb, spans)
            }
        }

        if (inCodeBlock && codeBlockStart in 0 until sb.length) {
            spans.add(ReleaseNoteSpan.CodeBlock(codeBlockStart, sb.length))
        }

        return FormattedReleaseNotes(sb.toString(), spans)
    }

    private fun appendInlineMarkdown(
        text: String,
        sb: StringBuilder,
        spans: MutableList<ReleaseNoteSpan>
    ) {
        var i = 0
        val len = text.length
        while (i < len) {
            val ch = text[i]

            // Escaped markdown punctuation
            if (ch == '\\' && i + 1 < len) {
                val next = text[i + 1]
                if (next == '*' || next == '`' || next == '#' || next == '[' || next == ']' || next == '_' || next == '~' || next == '\\') {
                    sb.append(next)
                    i += 2
                    continue
                }
            }

            // Inline code span: `...` (no nested parsing inside)
            if (ch == '`') {
                val close = text.indexOf('`', i + 1)
                if (close > i + 1) {
                    val start = sb.length
                    sb.append(text, i + 1, close)
                    val end = sb.length
                    if (end > start) {
                        spans.add(ReleaseNoteSpan.InlineCode(start, end))
                    }
                    i = close + 1
                    continue
                }
            }

            // Markdown link: [label](url)
            if (ch == '[') {
                val closeBracket = text.indexOf(']', i + 1)
                if (closeBracket > i + 1 && closeBracket + 1 < len && text[closeBracket + 1] == '(') {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        appendInlineMarkdown(text.substring(i + 1, closeBracket), sb, spans)
                        i = closeParen + 1
                        continue
                    }
                }
            }

            // Bold + Italic: ***...***
            if (ch == '*' && i + 2 < len && text[i + 1] == '*' && text[i + 2] == '*') {
                val close = text.indexOf("***", i + 3)
                if (close > i + 3) {
                    val start = sb.length
                    appendInlineMarkdown(text.substring(i + 3, close), sb, spans)
                    val end = sb.length
                    if (end > start) {
                        spans.add(ReleaseNoteSpan.BoldItalic(start, end))
                    }
                    i = close + 3
                    continue
                }
            }

            // Bold: **...**
            if (ch == '*' && i + 1 < len && text[i + 1] == '*') {
                val close = text.indexOf("**", i + 2)
                if (close > i + 2) {
                    val start = sb.length
                    appendInlineMarkdown(text.substring(i + 2, close), sb, spans)
                    val end = sb.length
                    if (end > start) {
                        spans.add(ReleaseNoteSpan.Bold(start, end))
                    }
                    i = close + 2
                    continue
                }
            }

            // Strikethrough: ~~...~~
            if (ch == '~' && i + 1 < len && text[i + 1] == '~') {
                val close = text.indexOf("~~", i + 2)
                if (close > i + 2) {
                    val start = sb.length
                    appendInlineMarkdown(text.substring(i + 2, close), sb, spans)
                    val end = sb.length
                    if (end > start) {
                        spans.add(ReleaseNoteSpan.Strikethrough(start, end))
                    }
                    i = close + 2
                    continue
                }
            }

            // Italic: *...* (avoid matching whitespace-flanked multiplication or **)
            if (ch == '*' && i + 1 < len && !text[i + 1].isWhitespace() && text[i + 1] != '*') {
                var close = -1
                var search = i + 1
                while (search < len) {
                    val idx = text.indexOf('*', search)
                    if (idx < 0) break
                    val isDouble = (idx + 1 < len && text[idx + 1] == '*') || (idx > 0 && text[idx - 1] == '*')
                    if (!isDouble && idx > i + 1 && !text[idx - 1].isWhitespace()) {
                        close = idx
                        break
                    }
                    search = idx + 1
                }
                if (close > i + 1) {
                    val start = sb.length
                    appendInlineMarkdown(text.substring(i + 1, close), sb, spans)
                    val end = sb.length
                    if (end > start) {
                        spans.add(ReleaseNoteSpan.Italic(start, end))
                    }
                    i = close + 1
                    continue
                }
            }

            sb.append(ch)
            i++
        }
    }

    fun formatLocalizedReleaseNotes(body: String, locale: Locale): FormattedReleaseNotes =
        parseReleaseNotesMarkdown(extractLocalizedReleaseBody(body, locale))

    fun buildReleaseNotesSpannable(
        formatted: FormattedReleaseNotes,
        isDarkTheme: Boolean
    ): SpannableStringBuilder {
        val ssb = SpannableStringBuilder(formatted.plainText)
        val codeBg = if (isDarkTheme) 0xFF2D333B.toInt() else 0xFFEAEFF5.toInt()
        val codeFg = if (isDarkTheme) 0xFFE6EDF3.toInt() else 0xFF1F2328.toInt()
        val totalLen = ssb.length

        for (span in formatted.spans) {
            if (span.start !in 0 until span.end || span.end > totalLen) continue
            when (span) {
                is ReleaseNoteSpan.Heading -> {
                    val scale = when (span.level) {
                        1 -> 1.25f
                        2 -> 1.15f
                        else -> 1.08f
                    }
                    ssb.setSpan(StyleSpan(Typeface.BOLD), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(RelativeSizeSpan(scale), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is ReleaseNoteSpan.Bold -> {
                    ssb.setSpan(StyleSpan(Typeface.BOLD), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is ReleaseNoteSpan.Italic -> {
                    ssb.setSpan(StyleSpan(Typeface.ITALIC), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is ReleaseNoteSpan.BoldItalic -> {
                    ssb.setSpan(StyleSpan(Typeface.BOLD_ITALIC), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is ReleaseNoteSpan.InlineCode -> {
                    ssb.setSpan(TypefaceSpan("monospace"), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(RelativeSizeSpan(0.92f), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(BackgroundColorSpan(codeBg), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(ForegroundColorSpan(codeFg), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is ReleaseNoteSpan.CodeBlock -> {
                    ssb.setSpan(TypefaceSpan("monospace"), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(RelativeSizeSpan(0.90f), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(BackgroundColorSpan(codeBg), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(ForegroundColorSpan(codeFg), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is ReleaseNoteSpan.Strikethrough -> {
                    ssb.setSpan(StrikethroughSpan(), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        return ssb
    }

    fun buildReleaseNotesSpannable(
        body: String,
        locale: Locale,
        isDarkTheme: Boolean
    ): SpannableStringBuilder = buildReleaseNotesSpannable(
        formatLocalizedReleaseNotes(body, locale),
        isDarkTheme
    )

    fun fetchLatestRelease(apiUrl: String = LATEST_RELEASE_API_URL): ReleaseInfo? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "TextEdit/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code !in 200..299) return null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseLatestReleaseJson(text)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
