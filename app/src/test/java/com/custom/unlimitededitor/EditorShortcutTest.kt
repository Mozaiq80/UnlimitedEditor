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
}
