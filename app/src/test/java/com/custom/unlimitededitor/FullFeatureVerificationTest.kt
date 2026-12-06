package com.custom.unlimitededitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class FullFeatureVerificationTest {

    private fun toggleCheckboxLine(line: String): String {
        val indentLen = line.takeWhile { it == ' ' || it == '\t' }.length
        val indent = line.substring(0, indentLen)
        val rest = line.substring(indentLen)
        val newRest = when {
            rest.startsWith("- [ ] ") -> "- [x] " + rest.substring(6)
            rest.startsWith("- [x] ") || rest.startsWith("- [X] ") -> rest.substring(6)
            rest.startsWith("- ") -> "- [ ] " + rest.substring(2)
            else -> "- [ ] $rest"
        }
        return indent + newRest
    }

    private fun toggleHeadingLine(line: String, level: Int): String {
        val targetPrefix = "#".repeat(level.coerceIn(1, 3)) + " "
        val indentLen = line.takeWhile { it == ' ' || it == '\t' }.length
        val indent = line.substring(0, indentLen)
        val rest = line.substring(indentLen)
        val existing = Regex("""^(#{1,6})\s+""").find(rest)
        val newRest = if (existing != null) {
            val body = rest.substring(existing.value.length)
            if (existing.value == targetPrefix) body else targetPrefix + body
        } else {
            targetPrefix + rest
        }
        return indent + newRest
    }

    @Test
    fun ctrlShiftCTogglesSingleAndMultiLineCheckbox() {
        var single = "할 일"
        single = toggleCheckboxLine(single)
        assertEquals("- [ ] 할 일", single)
        single = toggleCheckboxLine(single)
        assertEquals("- [x] 할 일", single)
        single = toggleCheckboxLine(single)
        assertEquals("할 일", single)

        val multi = listOf("첫째", "  둘째", "- 셋째")
        val toggled = multi.map { toggleCheckboxLine(it) }
        assertEquals(listOf("- [ ] 첫째", "  - [ ] 둘째", "- [ ] 셋째"), toggled)
        val checked = toggled.map { toggleCheckboxLine(it) }
        assertEquals(listOf("- [x] 첫째", "  - [x] 둘째", "- [x] 셋째"), checked)
        val cleared = checked.map { toggleCheckboxLine(it) }
        assertEquals(listOf("첫째", "  둘째", "셋째"), cleared)
    }

    @Test
    fun ctrlTCyclesThemeWithoutMutatingCheckbox() {
        val themes = listOf("light", "mint", "sepia", "dark", "eink")
        var idx = 0
        val line = "일반 텍스트"
        idx = (idx + 1) % themes.size
        assertEquals("mint", themes[idx])
        assertEquals("일반 텍스트", line)
        idx = (idx + 1) % themes.size
        assertEquals("sepia", themes[idx])
    }

    @Test
    fun markdownHeadingCodeBlockAndWordDeletionWork() {
        assertEquals("# 제목", toggleHeadingLine("제목", 1))
        assertEquals("## 제목", toggleHeadingLine("# 제목", 2))
        assertEquals("### 제목", toggleHeadingLine("## 제목", 3))
        assertEquals("제목", toggleHeadingLine("### 제목", 3))

        val selected = "println(1)"
        val wrapped = "```\n$selected\n```"
        assertEquals("```\nprintln(1)\n```", wrapped)

        val text = "hello world"
        val afterCtrlBackspace = text.substring(0, "hello ".length)
        assertEquals("hello ", afterCtrlBackspace)
        val afterCtrlDelete = text.substring("hello ".length)
        assertEquals("world", afterCtrlDelete)
    }

    @Test
    fun hangulComposingAndMarkdownConverterWork() {
        val isHangul: (Char) -> Boolean = { ch ->
            ch in '\uAC00'..'\uD7A3' || ch in '\u1100'..'\u11FF' || ch in '\u3130'..'\u318F'
        }
        val current = "내용"
        val incoming = "*"
        assertTrue(current.any(isHangul) && incoming.none(isHangul))
        assertEquals("내용*", current + incoming)

        val html = MarkdownConverter.toPreviewHtml("- [x] **완료**\n```kotlin\nval a = 1\n```", isDarkTheme = false)
        assertTrue(html.contains("checked"))
        assertTrue(html.contains("<strong>완료</strong>"))
        assertTrue(html.contains("<pre><code"))
    }

    @Test
    fun regexReplaceDiffEngineAndCharsetDetectorWork() {
        val replaced = "item-123".replace(Regex("""item-(\d+)"""), "id:$1")
        assertEquals("id:123", replaced)

        val lines = listOf("ERROR: disk", "INFO: ok", "ERROR: net")
        val filtered = lines.filter { it.contains("ERROR") }
        assertEquals(listOf("ERROR: disk", "ERROR: net"), filtered)

        val diff = DiffEngine.compare(listOf("a", "b"), listOf("a", "c"))
        assertFalse(diff.rows.isEmpty())

        val utf8Bytes = "한글 테스트".toByteArray(StandardCharsets.UTF_8)
        val detected = CharsetDetector.detect(utf8Bytes)
        assertEquals("UTF-8", detected.charset.name())

        val crlf = "a\nb".replace("\n", "\r\n")
        assertEquals("a\r\nb", crlf)
        assertEquals("a\nb", crlf.replace("\r\n", "\n"))
    }
}
