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
    fun markdownModePreservesPlainTextWithoutMutation() {
        val samples = listOf("**내용**", "내용*", "`코드`", "***굵은기울임***", "~~취소선~~", "# 제목", "> 인용구")
        for (sample in samples) {
            val tokens = SyntaxHighlighter.tokenizeMarkdownLine(sample, 0, sample.length, defaultColor, palette)
            val reconstructed = tokens.joinToString("") { sample.substring(it.start, it.end) }
            assertEquals(sample, reconstructed)
            assertTrue(tokens.all { !it.isBold && !it.isItalic })
        }
    }
}
