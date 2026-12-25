package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteTextEditTest {
    @Test
    fun wrap_boldSelection_keepsOriginalSelectionAndAddsMarkers() {
        val result = NoteTextEdit.wrap("hello world", 6, 11, "**")

        assertEquals("hello **world**", result.text)
        assertEquals(8, result.selectionStart)
        assertEquals(13, result.selectionEnd)
        assertEquals("world", result.text.substring(result.selectionStart, result.selectionEnd))
    }

    @Test
    fun wrap_emptySelection_placesCaretBetweenMarkers() {
        val result = NoteTextEdit.wrap("abc", 1, 1, "**")

        assertEquals("a****bc", result.text)
        assertEquals(3, result.selectionStart)
        assertEquals(3, result.selectionEnd)
    }

    @Test
    fun wrap_reversedAndOutOfRangeSelection_clampsAndNormalizes() {
        val reversed = NoteTextEdit.wrap("abcdef", 5, 2, "*")
        assertEquals("ab*cde*f", reversed.text)
        assertEquals(3, reversed.selectionStart)
        assertEquals(6, reversed.selectionEnd)

        val outOfRange = NoteTextEdit.wrap("abc", -10, 99, "**")
        assertEquals("**abc**", outOfRange.text)
        assertEquals(2, outOfRange.selectionStart)
        assertEquals(5, outOfRange.selectionEnd)
    }

    @Test
    fun wrap_chineseAndEmojiSelection_usesUtf16OffsetsWithoutSplittingCharacters() {
        val result = NoteTextEdit.wrap("你好😀世界", 1, 4, "**")

        assertEquals("你**好😀**世界", result.text)
        assertEquals(3, result.selectionStart)
        assertEquals(6, result.selectionEnd)
        assertEquals("好😀", result.text.substring(result.selectionStart, result.selectionEnd))
    }

    @Test
    fun prefixLines_multiLineSelection_skipsLineStartingAtSelectionEnd() {
        val result = NoteTextEdit.prefixLines("one\ntwo\nthree", 0, 8, "> ")

        assertEquals("> one\n> two\nthree", result.text)
        assertEquals(2, result.selectionStart)
        assertEquals(12, result.selectionEnd)
        assertEquals("one\n> two\n", result.text.substring(result.selectionStart, result.selectionEnd))
    }

    @Test
    fun prefixLines_selectionAcrossTrailingNewline_doesNotPrefixFinalEmptyLine() {
        val result = NoteTextEdit.prefixLines("a\nb\n", 0, 4, "> ")

        assertEquals("> a\n> b\n", result.text)
        assertEquals(2, result.selectionStart)
        assertEquals(8, result.selectionEnd)
        assertEquals("a\n> b\n", result.text.substring(result.selectionStart, result.selectionEnd))
    }

    @Test
    fun prefixLines_collapsedCaretOnEmptyLineAfterTrailingNewline_prefixesThatLine() {
        val result = NoteTextEdit.prefixLines("a\n", 2, 2, "- ")

        assertEquals("a\n- ", result.text)
        assertEquals(4, result.selectionStart)
        assertEquals(4, result.selectionEnd)
    }

    @Test
    fun prefixLines_collapsedCaretAtLineStart_prefixesCursorLineAndMovesCaretAfterPrefix() {
        val result = NoteTextEdit.prefixLines("hello\nworld", 6, 6, "- ")

        assertEquals("hello\n- world", result.text)
        assertEquals(8, result.selectionStart)
        assertEquals(8, result.selectionEnd)
    }

    @Test
    fun prefixLines_reversedOutOfRangeSelection_clampsAndNormalizes() {
        val result = NoteTextEdit.prefixLines("first\nsecond", 99, -5, "- ")

        assertEquals("- first\n- second", result.text)
        assertEquals(2, result.selectionStart)
        assertEquals(16, result.selectionEnd)
        assertEquals("first\n- second", result.text.substring(result.selectionStart, result.selectionEnd))
    }

    @Test
    fun wrap_cursorInsideSurrogatePair_neverSplitsEmoji() {
        val text = "a😀b"
        val caret = NoteTextEdit.wrap(text, 2, 2, "**")
        assertEquals("a****😀b", caret.text)
        assertEquals(3, caret.selectionStart)
        assertEquals(3, caret.selectionEnd)
        val selection = NoteTextEdit.wrap(text, 2, 3, "*")
        assertEquals("a*😀*b", selection.text)
        assertEquals("😀", selection.text.substring(selection.selectionStart, selection.selectionEnd))
    }

    @Test
    fun emptyInput_hasDeterministicResults() {
        val wrapped = NoteTextEdit.wrap("", 0, 0, "**")
        assertEquals("****", wrapped.text)
        assertEquals(2, wrapped.selectionStart)
        assertEquals(2, wrapped.selectionEnd)

        val prefixed = NoteTextEdit.prefixLines("", 0, 0, "- ")
        assertEquals("- ", prefixed.text)
        assertEquals(2, prefixed.selectionStart)
        assertEquals(2, prefixed.selectionEnd)
    }
}
