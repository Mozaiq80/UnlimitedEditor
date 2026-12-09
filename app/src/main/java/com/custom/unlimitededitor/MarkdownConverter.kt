package com.custom.unlimitededitor

import org.json.JSONArray
import org.json.JSONObject

object MarkdownConverter {

    data class ImageRef(
        val fullMatch: String,
        val alt: String,
        val path: String
    )

    private val IMAGE_REGEX = Regex("""!\[([^\]]*)\]\(([^)\s]+)(?:\s+"[^"]*")?\)""")

    fun extractImages(markdown: String): List<ImageRef> {
        return IMAGE_REGEX.findAll(markdown).map { m ->
            ImageRef(
                fullMatch = m.value,
                alt = m.groupValues[1],
                path = m.groupValues[2].trim()
            )
        }.toList()
    }

    fun extractTitle(lines: List<String>, fallbackTitle: String): String {
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("# ")) {
                return trimmed.removePrefix("# ").trim()
            }
        }
        return fallbackTitle.substringBeforeLast('.').ifEmpty { "제목 없음" }
    }

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    private fun formatInline(raw: String): String {
        var s = escapeHtml(raw)
        val codePlaceholders = mutableListOf<String>()
        // 인라인 코드 `code`를 먼저 추출·보호하여 내부의 *, ** 등이 강조 태그로 중첩되지 않게 방지
        s = Regex("""`([^`]+)`""").replace(s) { m ->
            val idx = codePlaceholders.size
            codePlaceholders.add("<code>${m.groupValues[1]}</code>")
            "\u0000CODE_${idx}\u0000"
        }
        // 이미지 ![alt](url)
        s = Regex("""!\[([^\]]*)\]\(([^)]+)\)""").replace(s) { m ->
            val alt = m.groupValues[1]
            val url = m.groupValues[2]
            """<img src="$url" alt="$alt" style="max-width:100%;height:auto;" />"""
        }
        // 링크 [text](url)
        s = Regex("""\[([^\]]+)\]\(([^)]+)\)""").replace(s) { m ->
            val label = m.groupValues[1]
            val url = m.groupValues[2]
            """<a href="$url" target="_blank" rel="noopener">$label</a>"""
        }
        // 굵게 **text**
        s = Regex("""\*\*([^*]+)\*\*""").replace(s) { m ->
            "<strong>${m.groupValues[1]}</strong>"
        }
        // 기울임 *text*
        s = Regex("""\*([^*]+)\*""").replace(s) { m ->
            "<em>${m.groupValues[1]}</em>"
        }
        for (i in codePlaceholders.indices) {
            s = s.replace("\u0000CODE_${i}\u0000", codePlaceholders[i])
        }
        return s
    }

    fun toHtml(markdown: String): String {
        val lines = markdown.lines()
        val sb = StringBuilder()
        var inCodeBlock = false
        var codeLang = ""
        var inUl = false
        var inOl = false

        fun closeLists() {
            if (inUl) { sb.append("</ul>\n"); inUl = false }
            if (inOl) { sb.append("</ol>\n"); inOl = false }
        }

        for (line in lines) {
            val trimmed = line.trim()

            if (trimmed.startsWith("```")) {
                closeLists()
                if (!inCodeBlock) {
                    inCodeBlock = true
                    codeLang = trimmed.removePrefix("```").trim()
                    val langAttr = if (codeLang.isNotEmpty()) """ class="language-${escapeHtml(codeLang)}"""" else ""
                    sb.append("<pre><code$langAttr>")
                } else {
                    inCodeBlock = false
                    sb.append("</code></pre>\n")
                }
                continue
            }

            if (inCodeBlock) {
                sb.append(escapeHtml(line)).append("\n")
                continue
            }

            if (trimmed.isEmpty()) {
                closeLists()
                continue
            }

            if (trimmed == "---" || trimmed == "***") {
                closeLists()
                sb.append("<hr />\n")
                continue
            }

            when {
                trimmed.startsWith("### ") -> {
                    closeLists()
                    sb.append("<h3>").append(formatInline(trimmed.removePrefix("### "))).append("</h3>\n")
                }
                trimmed.startsWith("## ") -> {
                    closeLists()
                    sb.append("<h2>").append(formatInline(trimmed.removePrefix("## "))).append("</h2>\n")
                }
                trimmed.startsWith("# ") -> {
                    closeLists()
                    sb.append("<h1>").append(formatInline(trimmed.removePrefix("# "))).append("</h1>\n")
                }
                trimmed.startsWith("> ") -> {
                    closeLists()
                    sb.append("<blockquote><p>").append(formatInline(trimmed.removePrefix("> "))).append("</p></blockquote>\n")
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    if (inOl) { sb.append("</ol>\n"); inOl = false }
                    if (!inUl) { sb.append("<ul>\n"); inUl = true }
                    val content = trimmed.substring(2)
                    when {
                        content.startsWith("[ ] ") -> {
                            sb.append("<li style=\"list-style:none;\"><input type=\"checkbox\" disabled /> ")
                                .append(formatInline(content.substring(4)))
                                .append("</li>\n")
                        }
                        content.startsWith("[x] ") || content.startsWith("[X] ") -> {
                            sb.append("<li style=\"list-style:none;\"><input type=\"checkbox\" disabled checked /> ")
                                .append(formatInline(content.substring(4)))
                                .append("</li>\n")
                        }
                        else -> {
                            sb.append("<li>").append(formatInline(content)).append("</li>\n")
                        }
                    }
                }
                trimmed.matches(Regex("""^\d+\.\s+.*""")) -> {
                    if (inUl) { sb.append("</ul>\n"); inUl = false }
                    if (!inOl) { sb.append("<ol>\n"); inOl = true }
                    val itemText = trimmed.replaceFirst(Regex("""^\d+\.\s+"""), "")
                    sb.append("<li>").append(formatInline(itemText)).append("</li>\n")
                }
                else -> {
                    closeLists()
                    sb.append("<p>").append(formatInline(line)).append("</p>\n")
                }
            }
        }
        closeLists()
        if (inCodeBlock) sb.append("</code></pre>\n")
        return sb.toString()
    }

    fun toPreviewHtml(markdown: String, isDarkTheme: Boolean): String {
        return wrapPreviewHtml(toHtml(markdown), isDarkTheme)
    }

    fun toPlainPreviewHtml(text: String, isDarkTheme: Boolean): String {
        val escaped = escapeHtml(text)
        return wrapPreviewHtml(
            "<pre style=\"white-space:pre-wrap;word-wrap:break-word;background:transparent;border:none;padding:0;margin:0;font-family:monospace;\">$escaped</pre>",
            isDarkTheme
        )
    }

    fun toCodePreviewHtml(text: String, isDarkTheme: Boolean): String {
        val escaped = escapeHtml(text)
        return wrapPreviewHtml("<pre><code>$escaped</code></pre>", isDarkTheme)
    }

    private fun wrapPreviewHtml(body: String, isDarkTheme: Boolean): String {
        val bg = if (isDarkTheme) "#0F172A" else "#FFFFFF"
        val fg = if (isDarkTheme) "#E2E8F0" else "#1E293B"
        val muted = if (isDarkTheme) "#94A3B8" else "#64748B"
        val codeBg = if (isDarkTheme) "#1E293B" else "#F1F5F9"
        val border = if (isDarkTheme) "#334155" else "#CBD5E1"
        val link = if (isDarkTheme) "#38BDF8" else "#0284C7"
        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta charset="utf-8" />
            <meta name="viewport" content="width=device-width, initial-scale=1.0" />
            <style>
            body { background: $bg; color: $fg; font-family: -apple-system, sans-serif; line-height: 1.6; padding: 16px; margin: 0; word-wrap: break-word; }
            h1, h2, h3 { margin-top: 1.2em; margin-bottom: 0.4em; line-height: 1.3; }
            h1 { border-bottom: 1px solid $border; padding-bottom: 0.25em; }
            a { color: $link; }
            code { background: $codeBg; padding: 2px 5px; border-radius: 4px; font-family: monospace; font-size: 0.92em; }
            pre { background: $codeBg; padding: 12px; border-radius: 6px; overflow-x: auto; border: 1px solid $border; }
            pre code { background: transparent; padding: 0; }
            blockquote { border-left: 3px solid $border; margin: 0.8em 0; padding: 0.2em 12px; color: $muted; }
            hr { border: none; border-top: 1px solid $border; margin: 1.2em 0; }
            ul, ol { padding-left: 22px; }
            input[type="checkbox"] { margin-right: 6px; transform: scale(1.1); vertical-align: middle; }
            </style>
            </head>
            <body>
            $body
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
        var inCode = false
        var codeLang = "plain text"
        val codeBuf = StringBuilder()

        fun richTextArray(text: String): JSONArray {
            val safe = text.take(1900)
            return JSONArray().put(
                JSONObject().put("type", "text").put("text", JSONObject().put("content", safe))
            )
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

        for (line in lines) {
            val trimmed = line.trim()

            if (trimmed.startsWith("```")) {
                if (!inCode) {
                    inCode = true
                    codeLang = trimmed.removePrefix("```").trim().lowercase().ifEmpty { "plain text" }
                    codeBuf.clear()
                } else {
                    inCode = false
                    flushCodeBlock()
                }
                continue
            }

            if (inCode) {
                codeBuf.append(line).append("\n")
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
                trimmed.matches(Regex("""^\d+\.\s+.*""")) -> JSONObject()
                    .put("object", "block").put("type", "numbered_list_item")
                    .put("numbered_list_item", JSONObject().put("rich_text", richTextArray(trimmed.replaceFirst(Regex("""^\d+\.\s+"""), ""))))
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

    private fun mapNotionCodeLang(lang: String): String {
        return when (lang) {
            "kt", "kotlin" -> "kotlin"
            "java" -> "java"
            "py", "python" -> "python"
            "js", "javascript" -> "javascript"
            "ts", "typescript" -> "typescript"
            "json" -> "json"
            "sql" -> "sql"
            "html", "xml" -> "html"
            "sh", "bash" -> "bash"
            "ps1", "powershell" -> "powershell"
            "lua" -> "lua"
            "c" -> "c"
            "cpp", "c++" -> "c++"
            else -> "plain text"
        }
    }
}