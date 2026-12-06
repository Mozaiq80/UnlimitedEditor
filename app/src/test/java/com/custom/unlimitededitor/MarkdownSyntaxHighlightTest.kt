package com.custom.unlimitededitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownSyntaxHighlightTest {

    private val defaultColor = 0xFFE6EDF3.toInt()
    private val palette = intArrayOf(
        0xFFFF7B72.toInt(),
        0xFFA5D6FF.toInt(),
        0xFF8B949E.toInt(),
        0xFF79C0FF.toInt(),
        0xFFD2A8FF.toInt(),
        0xFF58A6FF.toInt()
    )

    private fun assertFullCoverageAndVisible(line: String) {
        val tokens = SyntaxHighlighter.tokenizeMarkdownLine(line, 0, line.length, defaultColor, palette)
        assertTrue("Expected non-empty tokens for '$line'", tokens.isNotEmpty())
        var cursor = 0
        for (token in tokens) {
            assertEquals("Gap or overlap before token in '$line'", cursor, token.start)
            assertTrue("Token end must be > start in '$line'", token.end > token.start)
            assertTrue("Token color must have non-zero alpha in '$line'", (token.color ushr 24) > 0)
            cursor = token.end
        }
        assertEquals("Tokens must cover entire line '$line'", line.length, cursor)
    }

    @Test
    fun markdownBoldAndInlineCodeCoverAllCharacters() {
        assertFullCoverageAndVisible("**내용**")
        assertFullCoverageAndVisible("**내용 **")
        assertFullCoverageAndVisible("`백틱`")
        assertFullCoverageAndVisible("***굵은기울임***")
        assertFullCoverageAndVisible("*기울임*")
        assertFullCoverageAndVisible("~~취소선~~")
        assertFullCoverageAndVisible("# 제목")
        assertFullCoverageAndVisible("> 인용구")
    }

    @Test
    fun markdownBoldItalicSetsBothFlagsWithoutStrayAsterisk() {
        val line = "***굵은기울임***"
        val tokens = SyntaxHighlighter.tokenizeMarkdownLine(line, 0, line.length, defaultColor, palette)
        assertEquals(3, tokens.size)
        assertTrue(tokens[1].isBold && tokens[1].isItalic)
        assertEquals("굵은기울임", line.substring(tokens[1].start, tokens[1].end))
    }
}
