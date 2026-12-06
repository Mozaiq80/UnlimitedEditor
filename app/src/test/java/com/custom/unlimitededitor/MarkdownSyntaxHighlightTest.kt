package com.custom.unlimitededitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownSyntaxHighlightTest {

    private val defaultColor = 0xFF1F2937.toInt()
    private val bgColor = 0xFFFFFFFF.toInt()
    private val palette = intArrayOf(
        0xFF0369A1.toInt(),
        0xFF15803D.toInt(),
        0xFF64748B.toInt(),
        0xFFB45309.toInt(),
        0xFF7E22CE.toInt(),
        0xFF0284C7.toInt()
    )

    private fun assertFullCoverageAndVisible(line: String) {
        val tokens = SyntaxHighlighter.tokenizeMarkdownLine(
            fullLine = line,
            segStart = 0,
            segEnd = line.length,
            defaultColor = defaultColor,
            palette = palette
        )
        assertTrue("Tokens should not be empty for '$line'", tokens.isNotEmpty())
        var expectedStart = 0
        val reconstructed = StringBuilder()
        for (token in tokens) {
            assertEquals("Gap or overlap in '$line'", expectedStart, token.start)
            assertTrue("Token end must be > start in '$line'", token.end > token.start)
            assertNotEquals("Token color must not be transparent in '$line'", 0, token.color ushr 24)
            assertNotEquals("Token color must not match background in '$line'", bgColor, token.color)
            reconstructed.append(line.substring(token.start, token.end))
            expectedStart = token.end
        }
        assertEquals("Tokens must cover entire line '$line'", line.length, expectedStart)
        assertEquals("Reconstructed text must match original", line, reconstructed.toString())
    }

    @Test
    fun testBoldAndMalformedMarkdownCoverage() {
        val cases = listOf(
            "**글쓰고**",
            "***굵은기울임***",
            "**쓰고 **",
            "**md **",
            "#qwewe",
            "## asdsad",
            "    >",
            ">>dassdsa",
            "```kotlin",
            "*기울임*",
            "~~취소선~~",
            "`인라인코드`",
            "**닫히지않은 굵게",
            "혼합 **굵게** *기울임* ~~취소~~ `코드` 끝"
        )
        for (line in cases) {
            assertFullCoverageAndVisible(line)
        }
    }
}
