package com.custom.unlimitededitor

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorShortcutTest {

    private fun simulateCtrlBackspace(text: String, cursorCol: Int): Pair<String, Int> {
        var idx = cursorCol.coerceIn(0, text.length)
        if (idx == 0) return text to 0
        while (idx > 0 && text[idx - 1].isWhitespace()) idx--
        if (idx > 0) {
            val isWord = text[idx - 1].isLetterOrDigit() || text[idx - 1] == '_'
            while (idx > 0) {
                val ch = text[idx - 1]
                if (ch.isWhitespace()) break
                val curWord = ch.isLetterOrDigit() || ch == '_'
                if (curWord != isWord) break
                idx--
            }
        }
        val newText = text.removeRange(idx, cursorCol)
        return newText to idx
    }

    @Test
    fun ctrlBackspaceDeletesPreviousWord() {
        val (result, newCol) = simulateCtrlBackspace("Hello World", 11)
        assertEquals("Hello ", result)
        assertEquals(6, newCol)
    }

    private fun containsHangul(text: String): Boolean {
        for (i in 0 until text.length) {
            val ch = text[i]
            if (ch in '\uAC00'..'\uD7A3' ||
                ch in '\u3130'..'\u318F' ||
                ch in '\u1100'..'\u11FF' ||
                ch in '\uA960'..'\uA97F' ||
                ch in '\uD7B0'..'\uD7FF'
            ) {
                return true
            }
        }
        return false
    }

    private inner class ComposingSimulator {
        var line: String = ""
        var cursorCol: Int = 0
        var composingStart: Int = -1
        var composingEnd: Int = -1

        fun insertOrReplace(rawText: String, isComposing: Boolean) {
            if (composingStart >= 0 && composingEnd > composingStart && !containsHangul(rawText)) {
                composingStart = -1
                composingEnd = -1
            }
            val replaceStart = if (composingStart >= 0 && composingEnd >= composingStart && composingEnd <= line.length) composingStart else cursorCol
            val replaceEnd = if (composingStart >= 0 && composingEnd >= composingStart && composingEnd <= line.length) composingEnd else cursorCol
            line = line.substring(0, replaceStart) + rawText + line.substring(replaceEnd)
            val endCol = replaceStart + rawText.length
            cursorCol = endCol
            if (isComposing && rawText.isNotEmpty() && containsHangul(rawText)) {
                composingStart = replaceStart
                composingEnd = endCol
            } else {
                composingStart = -1
                composingEnd = -1
            }
        }
    }

    @Test
    fun hangulComposingFollowedByAsteriskPreservesHangulAndClearsComposing() {
        val simCommit = ComposingSimulator()
        simCommit.insertOrReplace("내용", isComposing = true)
        assertEquals(0, simCommit.composingStart)
        assertEquals(2, simCommit.composingEnd)

        simCommit.insertOrReplace("*", isComposing = false)
        assertEquals("내용*", simCommit.line)
        assertEquals(-1, simCommit.composingStart)

        val simComposingSymbol = ComposingSimulator()
        simComposingSymbol.insertOrReplace("내용", isComposing = true)
        simComposingSymbol.insertOrReplace("*", isComposing = true)
        assertEquals("내용*", simComposingSymbol.line)
        assertEquals(-1, simComposingSymbol.composingStart)
    }
}
