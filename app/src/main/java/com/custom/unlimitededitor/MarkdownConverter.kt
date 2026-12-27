package com.custom.unlimitededitor

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object MarkdownConverter {

    data class ImageRef(
        val fullMatch: String,
        val alt: String,
        val path: String
    )

    private val IMAGE_REGEX = Regex("""!\[([^\]]*)\]\(([^)\s]+)(?:\s+"[^"]*")?\)""")
    private val INLINE_CODE_REGEX = Regex("""(?<!`)(`+)(?!`)(.+?)(?<!`)\1(?!`)""")
    private val INLINE_MATH_REGEX = Regex("""(?<!\$)\$(?!\$)(?!\s)([^$\n]+?)(?<!\s)\$(?!\$)""")
    private val INLINE_IMAGE_REGEX = Regex("""!\[([^\]]*)\]\(([^)]+)\)""")
    private val INLINE_LINK_REGEX = Regex("""\[([^\]]+)\]\(([^)]+)\)""")
    private val AUTOLINK_ANGLE_REGEX = Regex("""&lt;(https?://[^\s<>"]+)&gt;""")
    private val AUTO_URL_REGEX = Regex("""https?://[^\s<>"')]+""")
    private val STRIKETHROUGH_REGEX = Regex("""~~(.+?)~~""")
    private val BOLD_ITALIC_REGEX = Regex("""\*\*\*(.+?)\*\*\*""")
    private val BOLD_REGEX = Regex("""\*\*(.+?)\*\*""")
    private val BOLD_UNDERSCORE_REGEX = Regex("""(?<!\w)__(.+?)__(?!\w)""")
    private val ITALIC_REGEX = Regex("""(?<!\*)\*(?!\s)([^*]+?)(?<!\s)\*(?!\*)""")
    private val ITALIC_UNDERSCORE_REGEX = Regex("""(?<!\w)_(?!\s)([^_\n]+?)(?<!\s)_(?!\w)""")
    private val HEADING_REGEX = Regex("""^(#{1,6})[ \t]+(.+?)(?:\s+#+\s*)?$""")
    private val EXTRACT_HEADING_PREFIX_REGEX = Regex("""^#{1,6}\s*""")
    private val EXTRACT_H1_PREFIX_REGEX = Regex("""^#(?!#)\s*""")
    private val EXTRACT_TRAILING_HASH_REGEX = Regex("""\s+#+$""")
    private const val MAX_PLAIN_FIRST_LINE_TITLE_LENGTH = 60
    private const val INTERACTIVE_WEEKLY_CELL_MARKER = "data-weekly-cell=\""
    private val READING_STAR_CELL_REGEX = Regex("""^([0-5])\s*/\s*5$""")
    private val HR_REGEX = Regex("""^([-*_])(?:[ \t]*\1){2,}[ \t]*$""")
    private val FENCE_START_REGEX = Regex("""^(`{3,}|~{3,})(.*)$""")
    private val ORDERED_LIST_REGEX = Regex("""^\d+\.\s+.*""")
    private val ORDERED_PREFIX_REGEX = Regex("""^\d+\.\s+""")
    private val UNORDERED_ITEM_REGEX = Regex("""^[-*+][ \t]+(.*)$""")
    private val TASK_CONTENT_REGEX = Regex("""^\[([ xX])\](?:[ \t]+(.*)|$)""")
    private val CALLOUT_HEADER_REGEX = Regex("""^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\](?:\s+(.*))?$""", RegexOption.IGNORE_CASE)
    private val FRONTMATTER_KV_REGEX = Regex("""^([^\s:#][^:]*?)\s*:\s*(.*)$""")
    private val TABLE_SEP_CELL_REGEX = Regex("""^:?-{1,}:?$""")
    private val STRIP_CODE_BLOCKS_REGEX = Regex("""<pre\b[^>]*>[\s\S]*?</pre>|<code\b[^>]*>[\s\S]*?</code>""")
    private val LINK_TARGET_TITLE_REGEX = Regex("""^([^\s]+)\s+&quot;(.*)&quot;$""")
    private val MD_DETECT_HEADING_REGEX = Regex("""^#{1,6}\s+\S""")
    private val MD_DETECT_UNORDERED_REGEX = Regex("""^[-*+]\s+\S""")
    private val MD_DETECT_ORDERED_REGEX = Regex("""^\d+\.\s+\S""")
    private val MD_DETECT_QUOTE_REGEX = Regex("""^>\s+\S""")
    private val PREVIEW_JS_MARKER = """data-preview-js="true""""
    private const val INTERACTIVE_CHECKBOX_MARKER = """data-task-index="""
    private val TASK_LINE_REGEX = Regex("""^([ \t]*(?:>[ \t]*)*[ \t]*[-*+][ \t]+)\[([ xX])\]((?:[ \t]+.*)|$)""")

    fun toggleCheckboxInLine(line: String): String? {
        val m = TASK_LINE_REGEX.matchEntire(line) ?: return null
        val currentMark = m.groupValues[2]
        val nextMark = if (currentMark == " ") "x" else " "
        return m.groupValues[1] + "[$nextMark]" + m.groupValues[3]
    }

    fun setCheckboxStateInLine(line: String, checked: Boolean): String? {
        val m = TASK_LINE_REGEX.matchEntire(line) ?: return null
        val nextMark = if (checked) "x" else " "
        return m.groupValues[1] + "[$nextMark]" + m.groupValues[3]
    }

    fun toggleCheckboxAtLine(
        lines: List<String>,
        lineIndex: Int,
        desiredChecked: Boolean? = null
    ): Pair<Int, String>? {
        if (lineIndex !in lines.indices) return null
        val original = lines[lineIndex]
        val updated = if (desiredChecked == null) {
            toggleCheckboxInLine(original)
        } else {
            setCheckboxStateInLine(original, desiredChecked)
        } ?: return null
        return if (updated != original) lineIndex to updated else null
    }

    fun containsInteractiveCheckbox(htmlBody: String): Boolean =
        htmlBody.contains(INTERACTIVE_CHECKBOX_MARKER)

    fun containsInteractiveWeeklyCell(htmlBody: String): Boolean =
        htmlBody.contains(INTERACTIVE_WEEKLY_CELL_MARKER)

    fun containsInteractivePreviewElement(htmlBody: String): Boolean =
        containsInteractiveCheckbox(htmlBody) || containsInteractiveWeeklyCell(htmlBody)

    fun extractImages(markdown: String): List<ImageRef> {
        return IMAGE_REGEX.findAll(markdown).map { m ->
            ImageRef(
                fullMatch = m.value,
                alt = m.groupValues[1],
                path = m.groupValues[2].trim()
            )
        }.toList()
    }

    fun isUntitledBaseTitle(
        baseTitle: String,
        untitledFallback: String = "Untitled"
    ): Boolean {
        val base = baseTitle.trim().lowercase(Locale.ROOT)
        if (base.isEmpty()) return true
        val fallbackNorm = untitledFallback.trim().lowercase(Locale.ROOT)
        if (fallbackNorm.isNotEmpty() && base == fallbackNorm) return true
        val untitledPrefixes = listOf(
            "\uC81C\uBAA9\uC5C6\uC74C",
            "\uC81C\uBAA9 \uC5C6\uC74C",
            "untitled",
            "sin_t\u00EDtulo",
            "sin t\u00EDtulo",
            "sem_t\u00EDtulo",
            "sem t\u00EDtulo",
            "\u672A\u547D\u540D",
            "\u65E0\u6807\u9898",
            "\u7121\u6A19\u984C",
            "\u7121\u984C"
        )
        return untitledPrefixes.any { prefix ->
            base == prefix ||
                base.startsWith("${prefix}_") ||
                base.startsWith("${prefix}-") ||
                base.startsWith("$prefix ") ||
                (base.startsWith(prefix) && base.substring(prefix.length).all { it.isDigit() })
        }
    }

    fun extractTitle(
        lines: List<String>,
        fallbackTitle: String,
        untitledFallback: String = "Untitled"
    ): String {
        fun cleanHeading(line: String, prefixRegex: Regex): String =
            line.replaceFirst(prefixRegex, "").replace(EXTRACT_TRAILING_HASH_REGEX, "").trim()

        val fmEnd = parseYamlFrontmatterEnd(lines)
        val effectiveLines = if (fmEnd > 0) lines.subList(fmEnd + 1, lines.size) else lines

        val firstNonBlank = effectiveLines.firstOrNull { it.isNotBlank() }?.trim()
        if (firstNonBlank != null && EXTRACT_HEADING_PREFIX_REGEX.containsMatchIn(firstNonBlank)) {
            val cleaned = cleanHeading(firstNonBlank, EXTRACT_HEADING_PREFIX_REGEX)
            if (cleaned.isNotEmpty()) return cleaned
        }

        for (line in effectiveLines) {
            val trimmed = line.trim()
            if (EXTRACT_H1_PREFIX_REGEX.containsMatchIn(trimmed)) {
                val cleaned = cleanHeading(trimmed, EXTRACT_H1_PREFIX_REGEX)
                if (cleaned.isNotEmpty()) return cleaned
            }
        }

        val fallbackBase = fallbackTitle.substringBeforeLast('.').trim()
        val fallbackIsUntitled = isUntitledBaseTitle(fallbackBase, untitledFallback)
        if (fallbackIsUntitled &&
            firstNonBlank != null &&
            !firstNonBlank.startsWith("#") &&
            firstNonBlank.length in 1..MAX_PLAIN_FIRST_LINE_TITLE_LENGTH &&
            !HR_REGEX.matches(firstNonBlank) &&
            !FENCE_START_REGEX.matches(firstNonBlank)
        ) {
            return firstNonBlank
        }

        if (fallbackIsUntitled) {
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.startsWith("#") && EXTRACT_HEADING_PREFIX_REGEX.containsMatchIn(trimmed)) {
                    val cleaned = cleanHeading(trimmed, EXTRACT_HEADING_PREFIX_REGEX)
                    if (cleaned.isNotEmpty()) return cleaned
                }
            }
        }

        return fallbackBase.ifEmpty { untitledFallback }
    }

    fun escapeHtmlText(text: String): String = escapeHtml(text)

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    private fun applyTextEmphasis(escaped: String): String {
        var s = STRIKETHROUGH_REGEX.replace(escaped) { "<del>${it.groupValues[1]}</del>" }
        s = BOLD_ITALIC_REGEX.replace(s) { "<strong><em>${it.groupValues[1]}</em></strong>" }
        s = BOLD_REGEX.replace(s) { "<strong>${it.groupValues[1]}</strong>" }
        s = BOLD_UNDERSCORE_REGEX.replace(s) { "<strong>${it.groupValues[1]}</strong>" }
        s = ITALIC_REGEX.replace(s) { "<em>${it.groupValues[1]}</em>" }
        s = ITALIC_UNDERSCORE_REGEX.replace(s) { "<em>${it.groupValues[1]}</em>" }
        return s
    }

    private fun parseLinkTarget(escapedTarget: String): Pair<String, String?> {
        val trimmed = escapedTarget.trim()
        val match = LINK_TARGET_TITLE_REGEX.matchEntire(trimmed)
        return if (match != null) {
            match.groupValues[1] to match.groupValues[2]
        } else {
            trimmed to null
        }
    }

    private val UNSAFE_SCHEME_CHARS_REGEX = Regex("""[\u0000-\u001F\s]+""")

    internal fun isSafeLinkUrl(url: String): Boolean {
        val normalized = url.replace(UNSAFE_SCHEME_CHARS_REGEX, "").lowercase(Locale.ROOT)
        return normalized.startsWith("http://") ||
            normalized.startsWith("https://") ||
            normalized.startsWith("mailto:") ||
            normalized.startsWith("#")
    }

    internal fun isSafeImageUrl(url: String): Boolean {
        val normalized = url.replace(UNSAFE_SCHEME_CHARS_REGEX, "").lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return false
        if (normalized.startsWith("http://") ||
            normalized.startsWith("https://") ||
            normalized.startsWith("file://") ||
            normalized.startsWith("data:image/")
        ) {
            return true
        }
        val colonIdx = normalized.indexOf(':')
        if (colonIdx >= 0) {
            val slashIdx = normalized.indexOf('/').let { if (it < 0) Int.MAX_VALUE else it }
            val queryIdx = normalized.indexOf('?').let { if (it < 0) Int.MAX_VALUE else it }
            val hashIdx = normalized.indexOf('#').let { if (it < 0) Int.MAX_VALUE else it }
            if (colonIdx < minOf(slashIdx, queryIdx, hashIdx)) return false
        }
        return true
    }

    internal fun parseFenceOpening(trimmedLine: String): Pair<Char, Int>? {
        val match = FENCE_START_REGEX.matchEntire(trimmedLine) ?: return null
        val marker = match.groupValues[1]
        val rest = match.groupValues[2]
        if (marker[0] == '`' && rest.contains('`')) return null
        return marker[0] to marker.length
    }

    internal fun isFenceClosing(trimmedLine: String, fenceChar: Char, fenceLen: Int): Boolean =
        trimmedLine.length >= fenceLen && trimmedLine.all { it == fenceChar }

    private fun formatInline(raw: String): String {
        var s = escapeHtml(raw)
        val protectedTokens = mutableListOf<String>()

        fun stash(rendered: String): String {
            val idx = protectedTokens.size
            protectedTokens.add(rendered)
            return "\u0000TOK_${idx}\u0000"
        }

        // 1. 인라인 코드 `code` 보호 (내부 *, ~~, URL 등 변환 방지)
        s = INLINE_CODE_REGEX.replace(s) { m ->
            var code = m.groupValues[2]
            if (code.length >= 2 && code.startsWith(' ') && code.endsWith(' ') && code.any { it != ' ' }) {
                code = code.substring(1, code.length - 1)
            }
            stash("<code>$code</code>")
        }

        // 2. 인라인 LaTeX 수식 $...$ 보호 (내부 *, _ 강조 변환 방지)
        s = INLINE_MATH_REGEX.replace(s) { m ->
            stash("""<span class="math-inline">$${m.groupValues[1]}$</span>""")
        }

        // 3. 이미지 ![alt](url) 보호
        s = INLINE_IMAGE_REGEX.replace(s) { m ->
            val alt = m.groupValues[1]
            val (url, title) = parseLinkTarget(m.groupValues[2])
            if (!isSafeImageUrl(url)) {
                stash(alt)
            } else {
                val titleAttr = if (!title.isNullOrEmpty()) """ title="$title"""" else ""
                stash("""<img src="$url" alt="$alt"$titleAttr style="max-width:100%;height:auto;" />""")
            }
        }

        // 4. 마크다운 링크 [label](url) 보호 (라벨 내부 굵게/기울임/취소선 허용)
        s = INLINE_LINK_REGEX.replace(s) { m ->
            val label = applyTextEmphasis(m.groupValues[1])
            val (url, title) = parseLinkTarget(m.groupValues[2])
            if (!isSafeLinkUrl(url)) {
                stash(label)
            } else {
                val titleAttr = if (!title.isNullOrEmpty()) """ title="$title"""" else ""
                if (url.startsWith("#")) {
                    stash("""<a href="$url"$titleAttr>$label</a>""")
                } else {
                    stash("""<a href="$url"$titleAttr target="_blank" rel="noopener">$label</a>""")
                }
            }
        }

        // 5. 꺾쇠 자동 링크 <https://...> 보호
        s = AUTOLINK_ANGLE_REGEX.replace(s) { m ->
            val url = m.groupValues[1].trim()
            stash("""<a href="$url" target="_blank" rel="noopener">$url</a>""")
        }

        // 6. 일반 URL 자동 링크 (끝 구두점 및 이스케이프된 HTML 엔티티 제외)
        s = AUTO_URL_REGEX.replace(s) { m ->
            val rawUrl = m.value
            var trimmedUrl = rawUrl
            while (trimmedUrl.endsWith("&gt;") || trimmedUrl.endsWith("&lt;") || trimmedUrl.endsWith("&quot;")) {
                trimmedUrl = when {
                    trimmedUrl.endsWith("&gt;") -> trimmedUrl.dropLast(4)
                    trimmedUrl.endsWith("&lt;") -> trimmedUrl.dropLast(4)
                    else -> trimmedUrl.dropLast(6)
                }
            }
            trimmedUrl = trimmedUrl.trimEnd('.', ',', ';', ':')
            val trailing = rawUrl.substring(trimmedUrl.length)
            stash("""<a href="$trimmedUrl" target="_blank" rel="noopener">$trimmedUrl</a>""") + trailing
        }

        // 7. 취소선 / 굵게 / 기울임
        s = applyTextEmphasis(s)

        // 역순 복원 (링크 라벨 등 내부 토큰 포함 대응)
        for (i in protectedTokens.indices.reversed()) {
            s = s.replace("\u0000TOK_${i}\u0000", protectedTokens[i])
        }
        return s
    }

    internal fun parseYamlFrontmatterEnd(lines: List<String>): Int {
        if (lines.isEmpty() || lines[0].trim() != "---") return -1
        val limit = minOf(lines.size, 100)
        var hasKv = false
        for (i in 1 until limit) {
            val raw = lines[i]
            val t = raw.trim()
            if (t == "---" || t == "...") {
                return if (hasKv) i else -1
            }
            if (t.isNotEmpty() && !t.startsWith("#")) {
                val isIndented = raw.startsWith(" ") || raw.startsWith("\t")
                if (FRONTMATTER_KV_REGEX.matches(t) || t.startsWith("- ") || (hasKv && isIndented)) {
                    if (FRONTMATTER_KV_REGEX.matches(t)) hasKv = true
                } else {
                    return -1
                }
            }
        }
        return -1
    }

    private fun renderFrontmatterBox(metaLines: List<String>): String {
        val entries = ArrayList<Pair<String, String>>()
        for (raw in metaLines) {
            val t = raw.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val m = FRONTMATTER_KV_REGEX.matchEntire(t)
            if (m != null) {
                entries.add(m.groupValues[1] to m.groupValues[2].trim())
            } else if (t.startsWith("- ") && entries.isNotEmpty()) {
                val last = entries.removeAt(entries.lastIndex)
                val appended = if (last.second.isEmpty()) t.removePrefix("- ").trim() else "${last.second}, ${t.removePrefix("- ").trim()}"
                entries.add(last.first to appended)
            }
        }
        if (entries.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("<div class=\"frontmatter\">\n")
        sb.append("<div class=\"frontmatter-title\">Metadata</div>\n")
        sb.append("<table class=\"frontmatter-table\"><tbody>\n")
        for ((k, v) in entries) {
            sb.append("<tr><th>").append(escapeHtml(k)).append("</th><td>")
                .append(formatInline(v)).append("</td></tr>\n")
        }
        sb.append("</tbody></table>\n</div>\n")
        return sb.toString()
    }

    internal fun splitTableRow(line: String): List<String> {
        var trimmed = line.trim()
        if (trimmed.startsWith("|")) trimmed = trimmed.substring(1)
        if (trimmed.endsWith("|") && !trimmed.endsWith("\\|")) trimmed = trimmed.dropLast(1)
        val cells = ArrayList<String>()
        val buf = StringBuilder()
        var i = 0
        while (i < trimmed.length) {
            val ch = trimmed[i]
            if (ch == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|') {
                buf.append('|')
                i += 2
                continue
            }
            if (ch == '|') {
                cells.add(buf.toString().trim())
                buf.clear()
            } else {
                buf.append(ch)
            }
            i++
        }
        cells.add(buf.toString().trim())
        return cells
    }

    private fun parseTableAlignments(separatorLine: String): List<String>? {
        if (!separatorLine.contains('|')) return null
        val cells = splitTableRow(separatorLine)
        if (cells.isEmpty()) return null
        val alignments = ArrayList<String>(cells.size)
        for (cell in cells) {
            if (!TABLE_SEP_CELL_REGEX.matches(cell)) return null
            val left = cell.startsWith(":")
            val right = cell.endsWith(":")
            alignments.add(
                when {
                    left && right -> "center"
                    right -> "right"
                    else -> "left"
                }
            )
        }
        return alignments
    }

    private fun renderBlockquoteOrCallout(
        quoteLines: List<String>,
        quoteLineNumbers: List<Int>,
        interactiveCheckboxes: Boolean,
        taskCounter: IntArray
    ): String {
        if (quoteLines.isEmpty()) return ""
        val firstMatch = CALLOUT_HEADER_REGEX.matchEntire(quoteLines[0].trim())
        if (firstMatch != null) {
            val rawType = firstMatch.groupValues[1].uppercase()
            val customTitle = firstMatch.groupValues[2].trim()
            val title = customTitle.ifEmpty { rawType }
            val bodyLines = quoteLines.drop(1)
            val bodyLineNumbers = quoteLineNumbers.drop(1)
            val bodyHtml = if (bodyLines.isEmpty()) "" else toHtmlFragment(
                lines = bodyLines,
                sourceLineNumbers = bodyLineNumbers,
                interactiveCheckboxes = interactiveCheckboxes,
                taskCounter = taskCounter
            )
            return buildString {
                append("<div class=\"callout callout-").append(rawType.lowercase()).append("\">\n")
                append("<div class=\"callout-title\">").append(escapeHtml(title)).append("</div>\n")
                if (bodyHtml.isNotEmpty()) {
                    append("<div class=\"callout-body\">").append(bodyHtml).append("</div>\n")
                }
                append("</div>\n")
            }
        }
        val bodyHtml = toHtmlFragment(
            lines = quoteLines,
            sourceLineNumbers = quoteLineNumbers,
            interactiveCheckboxes = interactiveCheckboxes,
            taskCounter = taskCounter
        )
        return "<blockquote>\n$bodyHtml</blockquote>\n"
    }

    fun toHtml(
        markdown: String,
        interactiveCheckboxes: Boolean = false,
        renderReadingStars: Boolean = interactiveCheckboxes
    ): String {
        val lines = markdown.lines()
        val sb = StringBuilder()
        var startIdx = 0
        val fmEnd = parseYamlFrontmatterEnd(lines)
        if (fmEnd > 0) {
            if (!MarkdownTemplateSyncEngine.hasSyncOptIn(lines)) {
                sb.append(renderFrontmatterBox(lines.subList(1, fmEnd)))
            }
            startIdx = fmEnd + 1
        }
        val bodyLines = if (startIdx > 0) lines.subList(startIdx, lines.size) else lines
        val sourceLineNumbers = (startIdx until lines.size).toList()
        val weeklyContentRows = if (interactiveCheckboxes) {
            MarkdownTemplateSyncEngine.findWeeklyContentRowIndices(lines)
        } else {
            emptySet()
        }
        val isReadingMode = renderReadingStars && MarkdownTemplateSyncEngine.isReadingModeDocument(lines)
        sb.append(
            toHtmlFragment(
                lines = bodyLines,
                sourceLineNumbers = sourceLineNumbers,
                interactiveCheckboxes = interactiveCheckboxes,
                taskCounter = intArrayOf(0),
                weeklyContentRows = weeklyContentRows,
                isReadingMode = isReadingMode
            )
        )
        return sb.toString()
    }

    private fun toHtmlFragment(
        lines: List<String>,
        sourceLineNumbers: List<Int>,
        interactiveCheckboxes: Boolean,
        taskCounter: IntArray,
        weeklyContentRows: Set<Int> = emptySet(),
        isReadingMode: Boolean = false
    ): String {
        val sb = StringBuilder()
        var inCodeBlock = false
        var fenceChar = '`'
        var fenceLength = 3
        var isMermaidBlock = false
        var inMathBlock = false
        var inUl = false
        var inOl = false

        fun closeLists() {
            if (inUl) { sb.append("</ul>\n"); inUl = false }
            if (inOl) { sb.append("</ol>\n"); inOl = false }
        }

        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx]
            val trimmed = line.trim()

            if (inMathBlock) {
                if (trimmed == "$$") {
                    inMathBlock = false
                    sb.append("$$</div>\n")
                } else {
                    sb.append(escapeHtml(line)).append("\n")
                }
                idx++
                continue
            }

            if (inCodeBlock) {
                if (isFenceClosing(trimmed, fenceChar, fenceLength)) {
                    inCodeBlock = false
                    if (isMermaidBlock) {
                        sb.append("</div>\n")
                        isMermaidBlock = false
                    } else {
                        sb.append("</code></pre>\n")
                    }
                } else {
                    sb.append(escapeHtml(line)).append("\n")
                }
                idx++
                continue
            }

            val fenceOpening = parseFenceOpening(trimmed)
            if (fenceOpening != null) {
                val (ch, len) = fenceOpening
                val info = trimmed.substring(len).trim()
                closeLists()
                inCodeBlock = true
                fenceChar = ch
                fenceLength = len
                isMermaidBlock = info.equals("mermaid", ignoreCase = true)
                if (isMermaidBlock) {
                    sb.append("<div class=\"mermaid\">")
                } else {
                    val langAttr = if (info.isNotEmpty()) """ class="language-${escapeHtml(info)}"""" else ""
                    sb.append("<pre><code$langAttr>")
                }
                idx++
                continue
            }

            if (trimmed == "$$") {
                closeLists()
                inMathBlock = true
                sb.append("<div class=\"math-block\">$$\n")
                idx++
                continue
            }

            if (trimmed.startsWith("$$") && trimmed.endsWith("$$") && trimmed.length > 4) {
                closeLists()
                val inner = trimmed.substring(2, trimmed.length - 2).trim()
                sb.append("<div class=\"math-block\">$$").append(escapeHtml(inner)).append("$$</div>\n")
                idx++
                continue
            }

            if (trimmed.isEmpty()) {
                closeLists()
                idx++
                continue
            }

            if (HR_REGEX.matches(trimmed)) {
                closeLists()
                sb.append("<hr />\n")
                idx++
                continue
            }

            // GFM Table
            if (trimmed.contains('|') && idx + 1 < lines.size) {
                val alignments = parseTableAlignments(lines[idx + 1].trim())
                if (alignments != null) {
                    closeLists()
                    val headerCells = splitTableRow(trimmed)
                    val colCount = maxOf(alignments.size, headerCells.size)
                    sb.append("<table>\n<thead><tr>")
                    for (c in 0 until colCount) {
                        val align = alignments.getOrElse(c) { "left" }
                        val cellText = headerCells.getOrElse(c) { "" }
                        sb.append("<th style=\"text-align:$align;\">").append(formatInline(cellText)).append("</th>")
                    }
                    sb.append("</tr></thead>\n<tbody>\n")
                    idx += 2
                    while (idx < lines.size) {
                        val rowTrimmed = lines[idx].trim()
                        if (rowTrimmed.isEmpty() || !rowTrimmed.contains('|')) break
                        val rowCells = splitTableRow(rowTrimmed)
                        val srcLine = sourceLineNumbers.getOrElse(idx) { idx }
                        val isWeeklyRow = interactiveCheckboxes && srcLine in weeklyContentRows
                        sb.append("<tr>")
                        for (c in 0 until colCount) {
                            val align = alignments.getOrElse(c) { "left" }
                            val cellText = rowCells.getOrElse(c) { "" }
                            if (isWeeklyRow && cellText.trim().isNotEmpty()) {
                                val doneClass = if (MarkdownTemplateSyncEngine.isWeeklyCellStruckThrough(cellText)) {
                                    " weekly-cell-done"
                                } else {
                                    ""
                                }
                                sb.append("<td style=\"text-align:$align;\"><span class=\"weekly-cell$doneClass\" data-weekly-cell=\"1\" data-line=\"$srcLine\" data-col=\"$c\" role=\"button\" tabindex=\"0\">")
                                    .append(formatInline(cellText))
                                    .append("</span></td>")
                            } else if (isReadingMode && colCount == 2 && c == 1 && READING_STAR_CELL_REGEX.matches(cellText.trim())) {
                                val score = READING_STAR_CELL_REGEX.matchEntire(cellText.trim())!!.groupValues[1].toInt()
                                val stars = "★".repeat(score) + "☆".repeat(5 - score)
                                sb.append("<td style=\"text-align:$align;\"><span class=\"reading-stars\">")
                                    .append(stars)
                                    .append("</span> ($score/5)</td>")
                            } else {
                                sb.append("<td style=\"text-align:$align;\">").append(formatInline(cellText)).append("</td>")
                            }
                        }
                        sb.append("</tr>\n")
                        idx++
                    }
                    sb.append("</tbody>\n</table>\n")
                    continue
                }
            }

            // Blockquote & GitHub/Obsidian Callout
            if (trimmed.startsWith(">")) {
                closeLists()
                val quoteLines = ArrayList<String>()
                val quoteLineNumbers = ArrayList<Int>()
                while (idx < lines.size) {
                    val qt = lines[idx].trim()
                    if (!qt.startsWith(">")) break
                    val stripped = qt.removePrefix(">").let { if (it.startsWith(" ")) it.substring(1) else it }
                    quoteLines.add(stripped)
                    quoteLineNumbers.add(sourceLineNumbers.getOrElse(idx) { idx })
                    idx++
                }
                sb.append(
                    renderBlockquoteOrCallout(
                        quoteLines = quoteLines,
                        quoteLineNumbers = quoteLineNumbers,
                        interactiveCheckboxes = interactiveCheckboxes,
                        taskCounter = taskCounter
                    )
                )
                continue
            }

            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
            val ulMatch = UNORDERED_ITEM_REGEX.matchEntire(trimmed)
            var indentSpaces = 0
            for (c in line) {
                when (c) {
                    ' ' -> indentSpaces++
                    '\t' -> indentSpaces += 4
                    else -> break
                }
            }
            val indentAttr = if (indentSpaces >= 2) "margin-left:${(indentSpaces / 2) * 18}px;" else ""
            when {
                headingMatch != null -> {
                    closeLists()
                    val level = headingMatch.groupValues[1].length
                    val headingText = headingMatch.groupValues[2]
                    if (interactiveCheckboxes) {
                        val anchorId = escapeHtml(MarkdownTemplateSyncEngine.headingToAnchor(headingText))
                        if (anchorId.isNotEmpty()) {
                            sb.append("<a id=\"").append(anchorId).append("\"></a>")
                        }
                    }
                    sb.append("<h$level>").append(formatInline(headingText)).append("</h$level>\n")
                }
                ulMatch != null -> {
                    if (inOl) { sb.append("</ol>\n"); inOl = false }
                    if (!inUl) { sb.append("<ul>\n"); inUl = true }
                    val content = ulMatch.groupValues[1]
                    val checkboxStyle = if (indentAttr.isNotEmpty()) "list-style:none;$indentAttr" else "list-style:none;"
                    val taskMatch = TASK_CONTENT_REGEX.matchEntire(content)
                    if (taskMatch != null) {
                        val isChecked = taskMatch.groupValues[1] != " "
                        val labelText = taskMatch.groupValues[2]
                        if (interactiveCheckboxes) {
                            val srcLine = sourceLineNumbers.getOrElse(idx) { idx }
                            val taskIdx = taskCounter[0]++
                            val checkedAttr = if (isChecked) " checked" else ""
                            sb.append("<li style=\"$checkboxStyle\"><label class=\"task-item\"><input type=\"checkbox\" data-line=\"$srcLine\" data-task-index=\"$taskIdx\"$checkedAttr /> <span>")
                                .append(formatInline(labelText))
                                .append("</span></label></li>\n")
                        } else {
                            val checkedAttr = if (isChecked) " checked" else ""
                            sb.append("<li style=\"$checkboxStyle\"><input type=\"checkbox\" disabled$checkedAttr /> ")
                                .append(formatInline(labelText))
                                .append("</li>\n")
                        }
                    } else {
                        val liTag = if (indentAttr.isNotEmpty()) "<li style=\"$indentAttr\">" else "<li>"
                        sb.append(liTag).append(formatInline(content)).append("</li>\n")
                    }
                }
                ORDERED_LIST_REGEX.matches(trimmed) -> {
                    if (inUl) { sb.append("</ul>\n"); inUl = false }
                    if (!inOl) { sb.append("<ol>\n"); inOl = true }
                    val itemText = trimmed.replaceFirst(ORDERED_PREFIX_REGEX, "")
                    val liTag = if (indentAttr.isNotEmpty()) "<li style=\"$indentAttr\">" else "<li>"
                    sb.append(liTag).append(formatInline(itemText)).append("</li>\n")
                }
                else -> {
                    closeLists()
                    sb.append("<p>").append(formatInline(line)).append("</p>\n")
                }
            }
            idx++
        }
        closeLists()
        if (inCodeBlock) {
            sb.append(if (isMermaidBlock) "</div>\n" else "</code></pre>\n")
        }
        if (inMathBlock) {
            sb.append("$$</div>\n")
        }
        return sb.toString()
    }

    fun containsMarkdownSyntax(text: String): Boolean {
        if (text.isBlank()) return false
        val lines = text.lines()
        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) return true
            if (MD_DETECT_HEADING_REGEX.containsMatchIn(trimmed)) return true
            if (MD_DETECT_UNORDERED_REGEX.containsMatchIn(trimmed)) return true
            if (MD_DETECT_ORDERED_REGEX.containsMatchIn(trimmed)) return true
            if (MD_DETECT_QUOTE_REGEX.containsMatchIn(trimmed)) return true
            if (HR_REGEX.matches(trimmed)) return true
            if (trimmed.contains('|') && i + 1 < lines.size && parseTableAlignments(lines[i + 1].trim()) != null) {
                return true
            }
            if (INLINE_CODE_REGEX.containsMatchIn(trimmed) ||
                BOLD_REGEX.containsMatchIn(trimmed) ||
                BOLD_UNDERSCORE_REGEX.containsMatchIn(trimmed) ||
                STRIKETHROUGH_REGEX.containsMatchIn(trimmed) ||
                INLINE_IMAGE_REGEX.containsMatchIn(trimmed) ||
                INLINE_LINK_REGEX.containsMatchIn(trimmed) ||
                trimmed.contains("$$")
            ) {
                return true
            }
        }
        return false
    }

    fun containsMermaidBlock(htmlBody: String): Boolean =
        htmlBody.contains("""<div class="mermaid">""")

    fun containsLatexMath(htmlBody: String): Boolean {
        if (htmlBody.contains("""<div class="math-block">""") ||
            htmlBody.contains("""<span class="math-inline">""")
        ) {
            return true
        }
        val withoutCode = STRIP_CODE_BLOCKS_REGEX.replace(htmlBody, "")
        return withoutCode.contains("$$")
    }

    fun previewHtmlNeedsJavaScript(html: String): Boolean =
        html.contains(PREVIEW_JS_MARKER)

    fun toPreviewHtml(markdown: String, isDarkTheme: Boolean): String {
        val rawLines = markdown.lines()
        val effectiveMarkdown = if (MarkdownTemplateSyncEngine.readSyncMode(rawLines) == "daily") {
            MarkdownTemplateSyncEngine.syncDocument(rawLines, SyntaxHighlighter.Lang.MARKDOWN)
                ?.joinToString("\n")
                ?: markdown
        } else {
            markdown
        }
        val effectiveLines = effectiveMarkdown.lines()
        val body = toHtml(effectiveMarkdown, interactiveCheckboxes = true)
        val pomodoroSummary = MarkdownTemplateSyncEngine.extractPomodoroSummary(effectiveLines)
        val retroSummary = MarkdownTemplateSyncEngine.extractRetroSummary(effectiveLines)
        val bannerHtml = when {
            pomodoroSummary != null -> buildPomodoroPreviewBannerHtml(pomodoroSummary, isDarkTheme)
            retroSummary != null -> buildRetroPreviewChartHtml(retroSummary, isDarkTheme)
            else -> ""
        }
        val hasMermaid = containsMermaidBlock(body)
        val hasMath = containsLatexMath(body)
        val hasCheckboxes = containsInteractiveCheckbox(body)
        val hasWeeklyCells = containsInteractiveWeeklyCell(body)
        return wrapPreviewHtml(
            body = bannerHtml + body,
            isDarkTheme = isDarkTheme,
            enableMermaid = hasMermaid,
            enableMath = hasMath,
            enableCheckboxBridge = hasCheckboxes,
            enablePomodoroAnim = pomodoroSummary != null,
            enableWeeklyCellBridge = hasWeeklyCells,
            enableRetroChart = retroSummary != null,
            enableReadingStars = MarkdownTemplateSyncEngine.isReadingModeDocument(effectiveLines)
        )
    }

    private fun buildRetroPreviewChartHtml(
        summary: MarkdownTemplateSyncEngine.RetroSummary,
        isDarkTheme: Boolean
    ): String {
        val barTrack = if (isDarkTheme) "#334155" else "#E2E8F0"
        val barFill = if (isDarkTheme) "#38BDF8" else "#0284C7"
        val labelColor = if (isDarkTheme) "#E2E8F0" else "#1E293B"
        val mutedColor = if (isDarkTheme) "#94A3B8" else "#64748B"
        val rowHeight = 24
        val svgHeight = (summary.items.size * rowHeight) + 12
        val avgFmt = String.format(Locale.US, "%.1f / %.1f", summary.average, summary.maxScore)
        val sb = StringBuilder()
        sb.append("<div class=\"retro-chart-box\">\n")
        sb.append("<div class=\"retro-chart-avg\">").append(avgFmt).append("</div>\n")
        sb.append("<svg class=\"retro-chart\" viewBox=\"0 0 320 $svgHeight\" width=\"100%\" height=\"$svgHeight\" aria-hidden=\"true\">\n")
        summary.items.forEachIndexed { idx, item ->
            val y = idx * rowHeight + 6
            val ratio = if (item.maxScore > 0.0) (item.score / item.maxScore).coerceIn(0.0, 1.0) else 0.0
            val fillW = String.format(Locale.US, "%.1f", ratio * 180.0)
            val scoreFmt = if (item.score % 1.0 == 0.0) item.score.toInt().toString() else String.format(Locale.US, "%.1f", item.score)
            val maxFmt = if (item.maxScore % 1.0 == 0.0) item.maxScore.toInt().toString() else String.format(Locale.US, "%.1f", item.maxScore)
            sb.append("<text x=\"4\" y=\"").append(y + 13).append("\" fill=\"").append(labelColor).append("\" font-size=\"12\">")
                .append(escapeHtml(item.label.take(12))).append("</text>\n")
            sb.append("<rect x=\"84\" y=\"").append(y + 3).append("\" width=\"180\" height=\"12\" rx=\"6\" fill=\"").append(barTrack).append("\" />\n")
            sb.append("<rect x=\"84\" y=\"").append(y + 3).append("\" width=\"").append(fillW).append("\" height=\"12\" rx=\"6\" fill=\"").append(barFill).append("\" />\n")
            sb.append("<text x=\"272\" y=\"").append(y + 13).append("\" fill=\"").append(mutedColor).append("\" font-size=\"11\" font-family=\"monospace\">")
                .append("$scoreFmt/$maxFmt</text>\n")
        }
        sb.append("</svg>\n</div>\n")
        return sb.toString()
    }

    private fun buildPomodoroPreviewBannerHtml(
        summary: MarkdownTemplateSyncEngine.PomodoroSummary,
        isDarkTheme: Boolean
    ): String {
        val pct = if (summary.totalSessions > 0) {
            ((summary.completedSessions * 100) / summary.totalSessions).coerceIn(0, 100)
        } else {
            0
        }
        val ringStroke = if (isDarkTheme) "#38BDF8" else "#0284C7"
        val accent = if (isDarkTheme) "#34D399" else "#059669"
        val track = if (isDarkTheme) "#334155" else "#CBD5E1"
        val catFill = if (isDarkTheme) "#F8FAFC" else "#334155"
        val ringCirc = 100.53
        val ringOffset = ringCirc * (1.0 - (pct / 100.0))
        val ringOffsetFmt = String.format(java.util.Locale.US, "%.2f", ringOffset)
        return """
            <div class="pomo-banner">
            <svg class="pomo-clock" viewBox="0 0 40 40" width="40" height="40" aria-hidden="true">
            <circle cx="20" cy="20" r="16" fill="none" stroke="$track" stroke-width="3.5" />
            <circle class="pomo-ring" cx="20" cy="20" r="16" fill="none" stroke="$ringStroke" stroke-width="3.5" stroke-linecap="round" stroke-dasharray="100.53" stroke-dashoffset="$ringOffsetFmt" transform="rotate(-90 20 20)" />
            <line class="pomo-hand" x1="20" y1="20" x2="20" y2="10" stroke="$ringStroke" stroke-width="2" stroke-linecap="round" />
            <circle class="pomo-dot" cx="20" cy="20" r="2.2" fill="$accent" />
            </svg>
            <div class="pomo-meta">
            <div class="pomo-nums"><span>${summary.focusMinutes}:00 / ${summary.breakMinutes}:00</span><span>${summary.completedSessions}/${summary.totalSessions}</span></div>
            <div class="pomo-track">
            <div class="pomo-fill" style="width:${pct}%"></div>
            <svg class="pomo-cat" viewBox="0 0 32 20" width="28" height="18" aria-hidden="true">
            <path d="M4,11 Q2,7 5,5" fill="none" stroke="$catFill" stroke-width="2" stroke-linecap="round" />
            <ellipse cx="13" cy="12" rx="8" ry="4.5" fill="$catFill" />
            <circle cx="23" cy="9" r="4" fill="$catFill" />
            <polygon points="20,6 21,2 23,5.5" fill="$catFill" />
            <polygon points="24,5.5 26,2 27,6" fill="$catFill" />
            <line x1="9" y1="15" x2="8" y2="19" stroke="$catFill" stroke-width="2" stroke-linecap="round" />
            <line x1="17" y1="15" x2="18" y2="19" stroke="$catFill" stroke-width="2" stroke-linecap="round" />
            </svg>
            </div>
            </div>
            </div>
        """.trimIndent() + "\n"
    }

    fun toPlainPreviewHtml(text: String, isDarkTheme: Boolean): String {
        val escaped = escapeHtml(text)
        return wrapPreviewHtml(
            body = "<pre style=\"white-space:pre-wrap;word-wrap:break-word;background:transparent;border:none;padding:0;margin:0;font-family:monospace;\" class=\"plain-pre\">$escaped</pre>",
            isDarkTheme = isDarkTheme
        )
    }

    fun toCodePreviewHtml(text: String, isDarkTheme: Boolean): String {
        val escaped = escapeHtml(text)
        return wrapPreviewHtml("<pre><code>$escaped</code></pre>", isDarkTheme)
    }

    fun toPrintMarkdownHtml(markdown: String): String {
        val rawLines = markdown.lines()
        val effectiveMarkdown = if (MarkdownTemplateSyncEngine.readSyncMode(rawLines) == "daily") {
            MarkdownTemplateSyncEngine.syncDocument(rawLines, SyntaxHighlighter.Lang.MARKDOWN)
                ?.joinToString("\n")
                ?: markdown
        } else {
            markdown
        }
        val effectiveLines = effectiveMarkdown.lines()
        val body = toHtml(effectiveMarkdown, interactiveCheckboxes = false, renderReadingStars = true)
        val pomodoroSummary = MarkdownTemplateSyncEngine.extractPomodoroSummary(effectiveLines)
        val retroSummary = MarkdownTemplateSyncEngine.extractRetroSummary(effectiveLines)
        val bannerHtml = when {
            pomodoroSummary != null -> buildPomodoroPreviewBannerHtml(pomodoroSummary, isDarkTheme = false)
            retroSummary != null -> buildRetroPreviewChartHtml(retroSummary, isDarkTheme = false)
            else -> ""
        }
        val hasMermaid = containsMermaidBlock(body)
        val hasMath = containsLatexMath(body)
        return wrapPreviewHtml(
            body = bannerHtml + body,
            isDarkTheme = false,
            enableMermaid = hasMermaid,
            enableMath = hasMath,
            enableCheckboxBridge = false,
            enablePomodoroAnim = pomodoroSummary != null,
            enableWeeklyCellBridge = false,
            enableRetroChart = retroSummary != null,
            enableReadingStars = MarkdownTemplateSyncEngine.isReadingModeDocument(effectiveLines)
        )
    }

    fun buildPrintHtmlForLanguage(text: String, lang: SyntaxHighlighter.Lang): String =
        when (lang) {
            SyntaxHighlighter.Lang.MARKDOWN -> toPrintMarkdownHtml(text)
            SyntaxHighlighter.Lang.PLAIN -> toPlainPreviewHtml(text, isDarkTheme = false)
            else -> toCodePreviewHtml(text, isDarkTheme = false)
        }

    fun buildPreviewHtmlForLanguage(text: String, lang: SyntaxHighlighter.Lang, isDarkTheme: Boolean): String =
        when (lang) {
            SyntaxHighlighter.Lang.MARKDOWN -> toPreviewHtml(text, isDarkTheme)
            SyntaxHighlighter.Lang.PLAIN -> toPlainPreviewHtml(text, isDarkTheme)
            else -> toCodePreviewHtml(text, isDarkTheme)
        }

    private fun wrapPreviewHtml(
        body: String,
        isDarkTheme: Boolean,
        enableMermaid: Boolean = false,
        enableMath: Boolean = false,
        enableCheckboxBridge: Boolean = false,
        enablePomodoroAnim: Boolean = false,
        enableWeeklyCellBridge: Boolean = false,
        enableRetroChart: Boolean = false,
        enableReadingStars: Boolean = false
    ): String {
        val bg = if (isDarkTheme) "#0F172A" else "#FFFFFF"
        val fg = if (isDarkTheme) "#E2E8F0" else "#1E293B"
        val muted = if (isDarkTheme) "#94A3B8" else "#64748B"
        val codeBg = if (isDarkTheme) "#1E293B" else "#F1F5F9"
        val border = if (isDarkTheme) "#334155" else "#CBD5E1"
        val link = if (isDarkTheme) "#38BDF8" else "#0284C7"
        val tableHeaderBg = if (isDarkTheme) "#1E293B" else "#F8FAFC"
        val calloutBg = if (isDarkTheme) "#172033" else "#F8FAFC"

        val needsJs = enableMermaid || enableMath || enableCheckboxBridge || enableWeeklyCellBridge
        val htmlAttr = if (needsJs) " $PREVIEW_JS_MARKER" else ""

        val katexHead = if (enableMath) {
            """
            <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.css" />
            <script defer src="https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.js"></script>
            <script defer src="https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/contrib/auto-render.min.js" onload="if(window.renderMathInElement){renderMathInElement(document.body,{delimiters:[{left:'$$',right:'$$',display:true},{left:'$',right:'$',display:false}],throwOnError:false});}"></script>
            """.trimIndent()
        } else ""

        val mermaidScripts = if (enableMermaid) {
            val mermaidTheme = if (isDarkTheme) "dark" else "default"
            """
            <script src="https://cdn.jsdelivr.net/npm/mermaid@10/dist/mermaid.min.js"></script>
            <script>if(window.mermaid){mermaid.initialize({startOnLoad:true,theme:'$mermaidTheme'});}</script>
            """.trimIndent()
        } else ""

        val checkboxBridgeScript = if (enableCheckboxBridge) {
            """
            <script>(function(){document.addEventListener('change',function(e){var el=e.target;if(!el||el.tagName!=='INPUT'||el.type!=='checkbox')return;var lineAttr=el.getAttribute('data-line');if(lineAttr===null)return;var line=parseInt(lineAttr,10);var idx=parseInt(el.getAttribute('data-task-index')||'-1',10);if(isNaN(line)||line<0)return;var ok=false;if(window.TextEditPreview&&typeof window.TextEditPreview.toggleCheckbox==='function'){ok=!!window.TextEditPreview.toggleCheckbox(line,idx,!!el.checked);}if(!ok){el.checked=!el.checked;}});})();</script>
            """.trimIndent()
        } else ""

        val weeklyCellBridgeScript = if (enableWeeklyCellBridge) {
            """
            <script>(function(){document.addEventListener('click',function(e){var t=e.target;while(t&&t!==document){if(t.tagName==='A')return;if(t.getAttribute&&t.getAttribute('data-weekly-cell')==='1')break;t=t.parentNode;}if(!t||t===document)return;var line=parseInt(t.getAttribute('data-line'),10);var col=parseInt(t.getAttribute('data-col'),10);if(isNaN(line)||isNaN(col)||line<0||col<0)return;if(window.TextEditPreview&&typeof window.TextEditPreview.toggleWeeklyCell==='function'){window.TextEditPreview.toggleWeeklyCell(line,col);}});})();</script>
            """.trimIndent()
        } else ""

        val weeklyCellCss = if (enableWeeklyCellBridge) {
            val activeBg = if (isDarkTheme) "rgba(56,189,248,0.16)" else "rgba(2,132,199,0.12)"
            """
            .weekly-cell { display: inline-block; cursor: pointer; border-radius: 4px; padding: 1px 4px; transition: background-color 0.15s ease; }
            .weekly-cell:active { background: $activeBg; }
            .weekly-cell-done { color: $muted; text-decoration: line-through; opacity: 0.72; }
            .weekly-cell-done del { color: inherit; }
            """.trimIndent()
        } else ""

        val retroChartCss = if (enableRetroChart) {
            """
            .retro-chart-box { background: $calloutBg; border: 1px solid $border; border-radius: 10px; padding: 10px 14px; margin-bottom: 14px; }
            .retro-chart-avg { font-family: monospace; font-size: 0.9em; font-weight: 700; color: $muted; text-align: right; margin-bottom: 4px; }
            .retro-chart { display: block; width: 100%; }
            """.trimIndent()
        } else ""

        val readingStarsCss = if (enableReadingStars) {
            val starColor = if (isDarkTheme) "#FBBF24" else "#D97706"
            ".reading-stars { color: $starColor; letter-spacing: 1px; font-size: 1.05em; }"
        } else ""

        val pomodoroCss = if (enablePomodoroAnim) {
            val pomoTrack = if (isDarkTheme) "#334155" else "#CBD5E1"
            val pomoFill = if (isDarkTheme) "#34D399" else "#059669"
            """
            .pomo-banner { display: flex; align-items: center; gap: 12px; background: $calloutBg; border: 1px solid $border; border-radius: 10px; padding: 10px 14px; margin-bottom: 14px; }
            .pomo-clock { flex: 0 0 40px; }
            .pomo-hand { transform-origin: 20px 20px; animation: pomo-spin 12s linear infinite; }
            .pomo-dot { animation: pomo-pulse 2s ease-in-out infinite; }
            .pomo-meta { flex: 1; min-width: 0; }
            .pomo-nums { display: flex; justify-content: space-between; font-family: monospace; font-size: 0.85em; font-weight: 700; color: $muted; margin-bottom: 6px; }
            .pomo-track { position: relative; height: 8px; background: $pomoTrack; border-radius: 999px; margin-top: 12px; }
            .pomo-fill { height: 100%; background: $pomoFill; border-radius: 999px; transition: width 0.3s ease; }
            .pomo-cat { position: absolute; bottom: 6px; left: 0; animation: pomo-walk 8s linear infinite, pomo-bob 0.6s ease-in-out infinite; }
            @keyframes pomo-spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
            @keyframes pomo-pulse { 0%, 100% { opacity: 1; } 50% { opacity: 0.35; } }
            @keyframes pomo-walk { 0% { left: 0%; } 100% { left: calc(100% - 28px); } }
            @keyframes pomo-bob { 0%, 100% { transform: translateY(0px); } 50% { transform: translateY(-2px); } }
            """.trimIndent()
        } else ""

        val printOptionalOverrides = listOfNotNull(
            if (enableRetroChart) ".retro-chart-box { background: #ffffff !important; color: #111111 !important; border-color: #cccccc !important; }" else null,
            if (enablePomodoroAnim) ".pomo-banner { background: #ffffff !important; color: #111111 !important; border-color: #cccccc !important; }" else null
        ).joinToString("\n")

        return """
            <!DOCTYPE html>
            <html$htmlAttr>
            <head>
            <meta charset="utf-8" />
            <meta name="viewport" content="width=device-width, initial-scale=1.0" />
            $katexHead
            <style>
            body { background: $bg; color: $fg; font-family: -apple-system, sans-serif; line-height: 1.65; padding: 16px; margin: 0; word-wrap: break-word; }
            h1, h2, h3, h4, h5, h6 { margin-top: 1.2em; margin-bottom: 0.45em; line-height: 1.3; font-weight: 700; }
            h1 { font-size: 1.65em; }
            h2 { font-size: 1.38em; }
            h3 { font-size: 1.18em; }
            h4 { font-size: 1.05em; }
            h5 { font-size: 0.95em; }
            h6 { font-size: 0.88em; color: $muted; }
            h1, h2 { border-bottom: 1px solid $border; padding-bottom: 0.25em; }
            a { color: $link; }
            del { color: $muted; }
            code { background: $codeBg; padding: 2px 5px; border-radius: 4px; font-family: monospace; font-size: 0.92em; }
            pre { background: $codeBg; padding: 12px; border-radius: 6px; overflow-x: auto; border: 1px solid $border; }
            pre code { background: transparent; padding: 0; }
            blockquote { border-left: 4px solid $link; background: $calloutBg; margin: 0.9em 0; padding: 8px 14px; border-radius: 0 6px 6px 0; color: $fg; }
            hr { border: none; border-top: 2px solid $border; margin: 1.4em 0; }
            ul, ol { padding-left: 22px; }
            img { max-width: 100%; height: auto; border-radius: 4px; }
            .task-item { cursor: pointer; display: inline-flex; align-items: baseline; gap: 6px; }
            input[type="checkbox"] { margin-right: 6px; transform: scale(1.1); vertical-align: middle; cursor: pointer; }
            table { border-collapse: collapse; width: 100%; margin: 1em 0; overflow-x: auto; display: block; }
            th, td { border: 1px solid $border; padding: 6px 10px; }
            th { background: $tableHeaderBg; font-weight: 600; }
            .frontmatter { background: $calloutBg; border: 1px solid $border; border-radius: 8px; padding: 10px 12px; margin-bottom: 1em; }
            .frontmatter-title { font-size: 0.85em; font-weight: 700; color: $muted; text-transform: uppercase; margin-bottom: 6px; }
            .frontmatter-table { display: table; margin: 0; }
            .frontmatter-table th { width: 30%; text-align: left; }
            .callout { background: $calloutBg; border: 1px solid $border; border-left: 4px solid #3B82F6; border-radius: 6px; padding: 10px 12px; margin: 0.9em 0; }
            .callout-title { font-weight: 700; margin-bottom: 4px; }
            .callout-body ul { margin: 4px 0; padding-left: 18px; }
            .callout-body p { margin: 4px 0; }
            .callout-note { border-left-color: #3B82F6; }
            .callout-note .callout-title { color: #3B82F6; }
            .callout-tip { border-left-color: #10B981; }
            .callout-tip .callout-title { color: #10B981; }
            .callout-important { border-left-color: #8B5CF6; }
            .callout-important .callout-title { color: #8B5CF6; }
            .callout-warning { border-left-color: #F59E0B; }
            .callout-warning .callout-title { color: #F59E0B; }
            .callout-caution { border-left-color: #EF4444; }
            .callout-caution .callout-title { color: #EF4444; }
            .mermaid { background: $codeBg; border: 1px solid $border; border-radius: 6px; padding: 12px; margin: 1em 0; white-space: pre-wrap; font-family: monospace; overflow-x: auto; }
            .math-block { margin: 1em 0; overflow-x: auto; text-align: center; font-family: monospace; }
            .math-inline { font-family: monospace; }
            $pomodoroCss
            $weeklyCellCss
            $retroChartCss
            $readingStarsCss
            @page { margin: 15mm; }
            @media print {
              *, *::before, *::after { box-sizing: border-box; }
              html, body { background: #ffffff !important; color: #111111 !important; padding: 0 !important; margin: 0 !important; max-width: 100% !important; }
              body, pre, code { white-space: pre-wrap; overflow-wrap: anywhere; word-break: break-word; max-width: 100%; }
              ul, ol, li, table, thead, tbody, tr, th, td { white-space: normal; }
              pre, code { background: #f5f5f5 !important; color: #111111 !important; border-color: #cccccc !important; overflow-x: visible !important; }
              pre code { background: transparent !important; }
              pre.plain-pre { background: transparent !important; border: none !important; padding: 0 !important; }
              blockquote, .callout, .frontmatter, .mermaid { background: #ffffff !important; color: #111111 !important; border-color: #cccccc !important; }
              $printOptionalOverrides
              a { color: #111111 !important; overflow-wrap: anywhere; word-break: break-word; }
              table { display: table !important; width: 100% !important; table-layout: fixed !important; border-collapse: collapse !important; overflow-x: visible !important; }
              th, td { color: #111111 !important; border-color: #cccccc !important; word-wrap: break-word; overflow-wrap: anywhere; }
              th { background: #f5f5f5 !important; }
              img { max-width: 100% !important; height: auto !important; }
            }
            </style>
            </head>
            <body>
            $body
            $mermaidScripts
            $checkboxBridgeScript
            $weeklyCellBridgeScript
            </body>
            </html>
        """.trimIndent()
    }

    /**
     * Notion API 블록 객체 리스트 생성 (청크 분할 전송용)
     */
    fun toNotionBlockList(markdown: String): List<JSONObject> {
        val result = ArrayList<JSONObject>()
        val lines = markdown.lines()
        val fmEnd = parseYamlFrontmatterEnd(lines)
        val startIdx = if (fmEnd > 0) fmEnd + 1 else 0
        var inCode = false
        var fenceChar = '`'
        var fenceLength = 3
        var codeLang = "plain text"
        val codeBuf = StringBuilder()

        fun richTextArray(text: String): JSONArray {
            val arr = JSONArray()
            if (text.isEmpty()) {
                arr.put(JSONObject().put("type", "text").put("text", JSONObject().put("content", "")))
                return arr
            }
            val chunkSize = 1900
            var i = 0
            while (i < text.length) {
                val end = minOf(i + chunkSize, text.length)
                val chunk = text.substring(i, end)
                arr.put(JSONObject().put("type", "text").put("text", JSONObject().put("content", chunk)))
                i = end
            }
            return arr
        }

        fun flushCodeBlock() {
            val block = JSONObject()
                .put("object", "block")
                .put("type", "code")
                .put("code", JSONObject()
                    .put("rich_text", richTextArray(codeBuf.toString().trimEnd()))
                    .put("language", mapNotionCodeLang(codeLang))
                )
            result.add(block)
            codeBuf.clear()
        }

        for (idx in startIdx until lines.size) {
            val line = lines[idx]
            val trimmed = line.trim()

            if (inCode) {
                if (isFenceClosing(trimmed, fenceChar, fenceLength)) {
                    inCode = false
                    flushCodeBlock()
                } else {
                    codeBuf.append(line).append("\n")
                }
                continue
            }

            val fenceOpening = parseFenceOpening(trimmed)
            if (fenceOpening != null) {
                val (ch, len) = fenceOpening
                val info = trimmed.substring(len).trim()
                inCode = true
                fenceChar = ch
                fenceLength = len
                codeLang = info.ifEmpty { "plain text" }.lowercase(Locale.US)
                codeBuf.clear()
                continue
            }

            if (trimmed.isEmpty()) continue

            val imgMatch = IMAGE_REGEX.matchEntire(trimmed)
            if (imgMatch != null) {
                val url = imgMatch.groupValues[2].trim()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    val imgBlock = JSONObject()
                        .put("object", "block")
                        .put("type", "image")
                        .put("image", JSONObject()
                            .put("type", "external")
                            .put("external", JSONObject().put("url", url))
                        )
                    result.add(imgBlock)
                }
                continue
            }

            val block = when {
                trimmed == "---" || trimmed == "***" -> JSONObject()
                    .put("object", "block").put("type", "divider")
                    .put("divider", JSONObject())
                trimmed.startsWith("### ") -> JSONObject()
                    .put("object", "block").put("type", "heading_3")
                    .put("heading_3", JSONObject().put("rich_text", richTextArray(trimmed.removePrefix("### "))))
                trimmed.startsWith("## ") -> JSONObject()
                    .put("object", "block").put("type", "heading_2")
                    .put("heading_2", JSONObject().put("rich_text", richTextArray(trimmed.removePrefix("## "))))
                trimmed.startsWith("# ") -> JSONObject()
                    .put("object", "block").put("type", "heading_1")
                    .put("heading_1", JSONObject().put("rich_text", richTextArray(trimmed.removePrefix("# "))))
                trimmed.startsWith("- [ ] ") -> JSONObject()
                    .put("object", "block").put("type", "to_do")
                    .put("to_do", JSONObject()
                        .put("rich_text", richTextArray(trimmed.substring(6)))
                        .put("checked", false)
                    )
                trimmed.startsWith("- [x] ") || trimmed.startsWith("- [X] ") -> JSONObject()
                    .put("object", "block").put("type", "to_do")
                    .put("to_do", JSONObject()
                        .put("rich_text", richTextArray(trimmed.substring(6)))
                        .put("checked", true)
                    )
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> JSONObject()
                    .put("object", "block").put("type", "bulleted_list_item")
                    .put("bulleted_list_item", JSONObject().put("rich_text", richTextArray(trimmed.substring(2))))
                trimmed.matches(ORDERED_LIST_REGEX) -> JSONObject()
                    .put("object", "block").put("type", "numbered_list_item")
                    .put("numbered_list_item", JSONObject().put("rich_text", richTextArray(trimmed.replaceFirst(ORDERED_PREFIX_REGEX, ""))))
                trimmed.startsWith("> ") -> JSONObject()
                    .put("object", "block").put("type", "quote")
                    .put("quote", JSONObject().put("rich_text", richTextArray(trimmed.removePrefix("> "))))
                else -> JSONObject()
                    .put("object", "block").put("type", "paragraph")
                    .put("paragraph", JSONObject().put("rich_text", richTextArray(line)))
            }
            result.add(block)
        }
        if (inCode) {
            flushCodeBlock()
        }
        return result
    }

    /**
     * Notion API /v1/pages children 블록 배열 생성 (최대 100개)
     */
    fun toNotionBlocks(markdown: String): JSONArray {
        val arr = JSONArray()
        for (block in toNotionBlockList(markdown).take(100)) {
            arr.put(block)
        }
        return arr
    }

    internal fun mapNotionCodeLang(lang: String): String {
        val raw = lang.trim().lowercase(Locale.US)
        if (raw.isEmpty() || raw == "plain text") return "plain text"
        val token = raw.substringBefore(' ').trim()
        return when (token) {
            "mermaid" -> "mermaid"
            "kt", "kotlin" -> "kotlin"
            "java" -> "java"
            "py", "python" -> "python"
            "js", "javascript" -> "javascript"
            "ts", "typescript" -> "typescript"
            "json" -> "json"
            "sql" -> "sql"
            "html" -> "html"
            "xml" -> "xml"
            "css" -> "css"
            "scss" -> "scss"
            "less" -> "less"
            "md", "markdown" -> "markdown"
            "yml", "yaml" -> "yaml"
            "toml" -> "toml"
            "sh", "bash" -> "bash"
            "shell", "zsh" -> "shell"
            "ps1", "powershell" -> "powershell"
            "lua" -> "lua"
            "c" -> "c"
            "cpp", "c++" -> "c++"
            "cs", "csharp", "c#" -> "c#"
            "go", "golang" -> "go"
            "rs", "rust" -> "rust"
            "rb", "ruby" -> "ruby"
            "php" -> "php"
            "swift" -> "swift"
            "dart" -> "dart"
            "r" -> "r"
            "scala" -> "scala"
            "groovy" -> "groovy"
            "latex", "tex" -> "latex"
            "diff" -> "diff"
            "docker", "dockerfile" -> "docker"
            "graphql" -> "graphql"
            "makefile" -> "makefile"
            "proto", "protobuf" -> "protobuf"
            "plaintext", "text", "txt" -> "plain text"
            in NOTION_EXTRA_CODE_LANGS -> token
            else -> "plain text"
        }
    }

    private val NOTION_EXTRA_CODE_LANGS = setOf(
        "abap", "assembly", "clojure", "elixir", "elm", "erlang", "fortran",
        "haskell", "julia", "lisp", "matlab", "nix", "objective-c", "ocaml",
        "pascal", "perl", "prolog", "solidity", "verilog", "vhdl", "webassembly"
    )
}
