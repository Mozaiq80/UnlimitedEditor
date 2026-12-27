package com.custom.unlimitededitor

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.util.Locale

object SyntaxHighlighter {

    enum class Lang {
        PLAIN, KOTLIN_JAVA, PYTHON, JS_TS, C_CPP, HTML_XML, JSON, SQL, SHELL_PS, LUA, MARKDOWN
    }

    data class HighlightToken(
        val start: Int,
        val end: Int,
        val color: Int,
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val isStrikethrough: Boolean = false
    )

    private val MD_HR_REGEX = Regex("""^([-*_])(?:[ \t]*\1){2,}[ \t]*$""")
    private val MD_ORDERED_LIST_REGEX = Regex("""^\d+\.\s+""")

    private val COMMON_KEYWORDS = hashSetOf(
        "if", "else", "for", "while", "do", "when", "switch", "case", "default", "break", "continue",
        "return", "try", "catch", "finally", "throw", "throws", "new", "in", "is", "as",
        "fun", "function", "def", "class", "interface", "object", "struct", "enum", "import", "package",
        "from", "export", "val", "var", "let", "const", "private", "public", "protected", "internal",
        "static", "final", "override", "open", "abstract", "suspend", "async", "await", "yield",
        "true", "false", "null", "nil", "None", "True", "False", "this", "super", "self", "void",
        "int", "long", "float", "double", "boolean", "bool", "char", "byte", "short", "String", "Unit", "Any",
        "local", "then", "end", "elseif", "repeat", "until", "and", "or", "not",
        "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE",
        "CREATE", "TABLE", "ALTER", "DROP", "JOIN", "LEFT", "RIGHT", "INNER", "ON", "GROUP", "BY", "ORDER", "LIMIT",
        "select", "from", "where", "insert", "into", "values", "update", "set", "delete",
        "create", "table", "alter", "drop", "join", "left", "right", "inner", "on", "group", "by", "order", "limit"
    )

    fun detectLanguage(title: String, firstNonEmptyLine: String): Lang {
        val trimmedTitle = title.trim()
        val dotIdx = trimmedTitle.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx == trimmedTitle.lastIndex) {
            return Lang.PLAIN
        }
        val ext = trimmedTitle.substring(dotIdx + 1).lowercase(Locale.ROOT)
        return when (ext) {
            "kt", "kts", "java" -> Lang.KOTLIN_JAVA
            "py", "pyw" -> Lang.PYTHON
            "js", "jsx", "ts", "tsx", "mjs" -> Lang.JS_TS
            "c", "h", "cpp", "hpp", "cc", "cs" -> Lang.C_CPP
            "html", "htm", "xml", "svg", "xhtml" -> Lang.HTML_XML
            "json", "jsonc" -> Lang.JSON
            "sql" -> Lang.SQL
            "sh", "bash", "zsh", "ps1", "psm1", "bat", "cmd" -> Lang.SHELL_PS
            "lua" -> Lang.LUA
            "md", "markdown" -> Lang.MARKDOWN
            "txt", "", "yml", "yaml", "conf", "cfg", "ini", "toml", "properties", "env", "log", "csv", "tsv" -> Lang.PLAIN
            else -> {
                val trimmed = firstNonEmptyLine.trim()
                when {
                    trimmed.startsWith("#!") -> Lang.SHELL_PS
                    trimmed.startsWith("<?xml") || trimmed.startsWith("<!DOCTYPE") || trimmed.startsWith("<html") -> Lang.HTML_XML
                    trimmed.startsWith("{") || trimmed.startsWith("[") -> Lang.JSON
                    trimmed.startsWith("# ") || trimmed.startsWith("## ") -> Lang.MARKDOWN
                    else -> Lang.PLAIN
                }
            }
        }
    }

    private fun getColors(theme: EditorTheme): IntArray {
        // [0]=keyword, [1]=string, [2]=comment, [3]=number, [4]=type/tag, [5]=mdHeader
        return when (theme) {
            EditorTheme.DARK -> intArrayOf(
                Color.parseColor("#FF7B72"), // keyword
                Color.parseColor("#A5D6FF"), // string
                Color.parseColor("#94A3B8"), // comment
                Color.parseColor("#79C0FF"), // number
                Color.parseColor("#D2A8FF"), // type/tag
                Color.parseColor("#58A6FF")  // markdown header
            )
            EditorTheme.EINK -> intArrayOf(
                Color.parseColor("#000000"),
                Color.parseColor("#222222"),
                Color.parseColor("#555555"),
                Color.parseColor("#1F1F1F"),
                Color.parseColor("#111111"),
                Color.parseColor("#000000")
            )
            EditorTheme.CONSOLE_CHROME -> intArrayOf(
                Color.parseColor("#003399"), // keyword (deep cobalt blue)
                Color.parseColor("#0F5A2A"), // string (deep forest green)
                Color.parseColor("#475569"), // comment (dark slate)
                Color.parseColor("#9A3412"), // number (deep rust orange)
                Color.parseColor("#6B21A8"), // type/tag (deep purple)
                Color.parseColor("#B91C1C")  // markdown header (console deep red)
            )
            else -> intArrayOf(
                Color.parseColor("#0369A1"), // keyword (deep blue)
                Color.parseColor("#15803D"), // string (forest green)
                Color.parseColor("#526071"), // comment (slate gray)
                Color.parseColor("#B45309"), // number (amber)
                Color.parseColor("#7E22CE"), // type/tag (purple)
                Color.parseColor("#0284C7")  // markdown header
            )
        }
    }

    fun tokenizeMarkdownLine(
        fullLine: String,
        segStart: Int,
        segEnd: Int,
        defaultColor: Int,
        palette: IntArray
    ): List<HighlightToken> {
        val len = (segEnd - segStart).coerceAtLeast(0)
        if (len == 0) return emptyList()
        val segment = fullLine.substring(segStart, segEnd)
        val tokens = ArrayList<HighlightToken>()

        val trimmed = fullLine.trimStart()
        val trimmedBoth = trimmed.trimEnd()
        val isOrderedList = MD_ORDERED_LIST_REGEX.find(trimmed) != null
        val isUnorderedList = trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ")
        when {
            trimmed.startsWith("#") -> {
                tokens.add(HighlightToken(0, len, palette[5], isBold = false))
                return tokens
            }
            trimmed.startsWith(">") -> {
                tokens.add(HighlightToken(0, len, palette[2], isItalic = false))
                return tokens
            }
            trimmedBoth.isNotEmpty() && MD_HR_REGEX.matches(trimmedBoth) -> {
                tokens.add(HighlightToken(0, len, palette[2]))
                return tokens
            }
            trimmed.startsWith("```") || trimmed.startsWith("~~~") ||
                ((fullLine.startsWith("    ") || fullLine.startsWith("\t")) && !isUnorderedList && !isOrderedList) -> {
                tokens.add(HighlightToken(0, len, palette[1]))
                return tokens
            }
        }

        var i = 0
        if (segStart == 0) {
            val wsLen = segment.takeWhile { it == ' ' || it == '\t' }.length
            if (wsLen < len) {
                val rest = segment.substring(wsLen)
                if (rest.startsWith("- ") || rest.startsWith("* ") || rest.startsWith("+ ")) {
                    if (wsLen > 0) tokens.add(HighlightToken(0, wsLen, defaultColor))
                    tokens.add(HighlightToken(wsLen, wsLen + 2, palette[0]))
                    i = wsLen + 2
                    if (i + 4 <= len &&
                        (segment.startsWith("[ ] ", i) || segment.startsWith("[x] ", i) || segment.startsWith("[X] ", i))
                    ) {
                        tokens.add(HighlightToken(i, i + 4, palette[3]))
                        i += 4
                    }
                } else {
                    val ordMatch = MD_ORDERED_LIST_REGEX.find(rest)
                    if (ordMatch != null) {
                        if (wsLen > 0) tokens.add(HighlightToken(0, wsLen, defaultColor))
                        val markerEnd = wsLen + ordMatch.value.length
                        tokens.add(HighlightToken(wsLen, markerEnd, palette[0]))
                        i = markerEnd
                    }
                }
            }
        }

        val isTableLine = trimmed.startsWith("|") || trimmed.contains(" | ")
        while (i < len) {
            val ch = segment[i]
            if (ch == '`') {
                val closeIdx = segment.indexOf('`', i + 1)
                if (closeIdx != -1) {
                    tokens.add(HighlightToken(i, closeIdx + 1, palette[1]))
                    i = closeIdx + 1
                } else {
                    tokens.add(HighlightToken(i, i + 1, defaultColor))
                    i++
                }
                continue
            }
            if (ch == '~' && i + 1 < len && segment[i + 1] == '~') {
                val closeIdx = segment.indexOf("~~", i + 2)
                if (closeIdx != -1) {
                    tokens.add(HighlightToken(i, i + 2, palette[2], isStrikethrough = true))
                    if (closeIdx > i + 2) {
                        tokens.add(HighlightToken(i + 2, closeIdx, defaultColor, isStrikethrough = true))
                    }
                    tokens.add(HighlightToken(closeIdx, closeIdx + 2, palette[2], isStrikethrough = true))
                    i = closeIdx + 2
                } else {
                    tokens.add(HighlightToken(i, i + 2, defaultColor))
                    i += 2
                }
                continue
            }
            if ((ch == '!' && i + 1 < len && segment[i + 1] == '[') || ch == '[') {
                val openEnd = if (ch == '!') i + 2 else i + 1
                val closeBracket = segment.indexOf(']', openEnd)
                if (closeBracket != -1 && closeBracket + 1 < len && segment[closeBracket + 1] == '(') {
                    val closeParen = segment.indexOf(')', closeBracket + 2)
                    if (closeParen != -1) {
                        tokens.add(HighlightToken(i, openEnd, palette[2]))
                        if (closeBracket > openEnd) {
                            tokens.add(HighlightToken(openEnd, closeBracket, palette[5]))
                        }
                        tokens.add(HighlightToken(closeBracket, closeBracket + 2, palette[2]))
                        if (closeParen > closeBracket + 2) {
                            tokens.add(HighlightToken(closeBracket + 2, closeParen, palette[3]))
                        }
                        tokens.add(HighlightToken(closeParen, closeParen + 1, palette[2]))
                        i = closeParen + 1
                        continue
                    }
                }
                tokens.add(HighlightToken(i, i + 1, defaultColor))
                i++
                continue
            }
            if (ch == '!') {
                tokens.add(HighlightToken(i, i + 1, defaultColor))
                i++
                continue
            }
            if (ch == '*' && i + 2 < len && segment[i + 1] == '*' && segment[i + 2] == '*') {
                val closeIdx = segment.indexOf("***", i + 3)
                if (closeIdx != -1) {
                    tokens.add(HighlightToken(i, i + 3, palette[4], isBold = false, isItalic = false))
                    if (closeIdx > i + 3) {
                        tokens.add(HighlightToken(i + 3, closeIdx, defaultColor, isBold = false, isItalic = false))
                    }
                    tokens.add(HighlightToken(closeIdx, closeIdx + 3, palette[4], isBold = false, isItalic = false))
                    i = closeIdx + 3
                } else {
                    tokens.add(HighlightToken(i, i + 3, defaultColor))
                    i += 3
                }
                continue
            }
            if (ch == '*' && i + 1 < len && segment[i + 1] == '*') {
                val closeIdx = segment.indexOf("**", i + 2)
                if (closeIdx != -1) {
                    tokens.add(HighlightToken(i, i + 2, palette[4], isBold = false))
                    if (closeIdx > i + 2) {
                        tokens.add(HighlightToken(i + 2, closeIdx, defaultColor, isBold = false))
                    }
                    tokens.add(HighlightToken(closeIdx, closeIdx + 2, palette[4], isBold = false))
                    i = closeIdx + 2
                } else {
                    tokens.add(HighlightToken(i, i + 2, defaultColor))
                    i += 2
                }
                continue
            }
            if (ch == '*') {
                val closeIdx = segment.indexOf('*', i + 1)
                if (closeIdx != -1) {
                    tokens.add(HighlightToken(i, i + 1, palette[4], isItalic = false))
                    if (closeIdx > i + 1) {
                        tokens.add(HighlightToken(i + 1, closeIdx, defaultColor, isItalic = false))
                    }
                    tokens.add(HighlightToken(closeIdx, closeIdx + 1, palette[4], isItalic = false))
                    i = closeIdx + 1
                } else {
                    tokens.add(HighlightToken(i, i + 1, defaultColor))
                    i++
                }
                continue
            }
            if (ch == '_' && i + 1 < len && segment[i + 1] == '_' &&
                (i == 0 || !segment[i - 1].isLetterOrDigit())
            ) {
                val closeIdx = segment.indexOf("__", i + 2)
                if (closeIdx != -1 && (closeIdx + 2 >= len || !segment[closeIdx + 2].isLetterOrDigit())) {
                    tokens.add(HighlightToken(i, i + 2, palette[4], isBold = false))
                    if (closeIdx > i + 2) {
                        tokens.add(HighlightToken(i + 2, closeIdx, defaultColor, isBold = false))
                    }
                    tokens.add(HighlightToken(closeIdx, closeIdx + 2, palette[4], isBold = false))
                    i = closeIdx + 2
                } else {
                    tokens.add(HighlightToken(i, i + 2, defaultColor))
                    i += 2
                }
                continue
            }
            if (ch == '_') {
                tokens.add(HighlightToken(i, i + 1, defaultColor))
                i++
                continue
            }
            if (isTableLine && ch == '|') {
                tokens.add(HighlightToken(i, i + 1, palette[2]))
                i++
                continue
            }
            var j = i + 1
            while (j < len) {
                val c = segment[j]
                if (c == '*' || c == '`' || c == '~' || c == '[' || c == '!' || c == '_' ||
                    (isTableLine && c == '|')
                ) {
                    break
                }
                j++
            }
            tokens.add(HighlightToken(i, j, defaultColor))
            i = j
        }
        return tokens
    }

    /**
     * 보이는 한 줄(segment)만 즉석 스캔하여 Canvas에 바로 그림 (추가 객체 할당 최소화)
     */
    fun drawHighlightedSegment(
        canvas: Canvas,
        fullLine: String,
        segStart: Int,
        segEnd: Int,
        baseX: Float,
        baselineY: Float,
        paint: Paint,
        theme: EditorTheme,
        lang: Lang
    ) {
        val segment = fullLine.substring(segStart, segEnd)
        if (lang == Lang.PLAIN || segment.isEmpty()) {
            canvas.drawText(segment, baseX, baselineY, paint)
            return
        }

        val defaultColor = paint.color
        val defaultBold = paint.isFakeBoldText
        val defaultItalic = paint.textSkewX
        val palette = getColors(theme)
        var curX = baseX
        var i = 0
        val len = segment.length

        val defaultStrike = paint.isStrikeThruText

        fun emit(start: Int, end: Int, color: Int, strike: Boolean = false) {
            if (end <= start) return
            val safeStart = start.coerceIn(0, len)
            val safeEnd = end.coerceIn(safeStart, len)
            if (safeEnd <= safeStart) return
            val part = segment.substring(safeStart, safeEnd)
            paint.color = if (Color.alpha(color) == 0) defaultColor else color
            paint.isFakeBoldText = defaultBold
            paint.textSkewX = defaultItalic
            paint.isStrikeThruText = strike || defaultStrike
            canvas.drawText(part, curX, baselineY, paint)
            curX += paint.measureText(part)
            paint.color = defaultColor
            paint.isFakeBoldText = defaultBold
            paint.textSkewX = defaultItalic
            paint.isStrikeThruText = defaultStrike
        }

        if (lang == Lang.MARKDOWN) {
            val tokens = tokenizeMarkdownLine(fullLine, segStart, segEnd, defaultColor, palette)
            for (t in tokens) {
                emit(t.start, t.end, t.color, strike = t.isStrikethrough)
            }
            return
        }

        while (i < len) {
            val ch = segment[i]

            // 한 줄 주석 감지 (//, #, --)
            val isSlashComment = (ch == '/' && i + 1 < len && segment[i + 1] == '/') &&
                (lang == Lang.KOTLIN_JAVA || lang == Lang.JS_TS || lang == Lang.C_CPP || lang == Lang.JSON)
            val isHashComment = (ch == '#') && (lang == Lang.PYTHON || lang == Lang.SHELL_PS)
            val isDashComment = (ch == '-' && i + 1 < len && segment[i + 1] == '-') && (lang == Lang.SQL || lang == Lang.LUA)

            if (isSlashComment || isHashComment || isDashComment) {
                emit(i, len, palette[2])
                break
            }

            // 문자열 리터럴 ("...", '...', `...`)
            if (ch == '"' || ch == '\'' || ch == '`') {
                val quote = ch
                var j = i + 1
                while (j < len) {
                    if (segment[j] == '\\' && j + 1 < len) {
                        j += 2
                        continue
                    }
                    if (segment[j] == quote) {
                        j++
                        break
                    }
                    j++
                }
                emit(i, j, palette[1])
                i = j
                continue
            }

            // HTML/XML 태그 (<tag ...>)
            if (lang == Lang.HTML_XML && ch == '<') {
                var j = i + 1
                while (j < len && segment[j] != '>') j++
                if (j < len) j++
                emit(i, j, palette[4])
                i = j
                continue
            }

            // 숫자
            if (ch.isDigit() && (i == 0 || !segment[i - 1].isLetterOrDigit() && segment[i - 1] != '_')) {
                var j = i + 1
                while (j < len && (segment[j].isLetterOrDigit() || segment[j] == '.' || segment[j] == '_')) j++
                emit(i, j, palette[3])
                i = j
                continue
            }

            // 식별자 및 예약어
            if (ch.isLetter() || ch == '_' || (lang == Lang.SHELL_PS && ch == '$')) {
                var j = i + 1
                while (j < len && (segment[j].isLetterOrDigit() || segment[j] == '_')) j++
                val word = segment.substring(i, j)
                when {
                    lang == Lang.SHELL_PS && word.startsWith("$") -> emit(i, j, palette[4])
                    COMMON_KEYWORDS.contains(word) -> emit(i, j, palette[0])
                    word[0].isUpperCase() && word.length > 1 && lang != Lang.SQL -> emit(i, j, palette[4])
                    else -> emit(i, j, defaultColor)
                }
                i = j
                continue
            }

            // 일반 기호/공백 묶음 처리
            var j = i + 1
            while (j < len) {
                val c = segment[j]
                if (c.isLetterOrDigit() || c == '_' || c == '"' || c == '\'' || c == '`' ||
                    c == '/' || c == '#' || c == '-' || c == '<' || c == '$'
                ) break
                j++
            }
            emit(i, j, defaultColor)
            i = j
        }
    }
}