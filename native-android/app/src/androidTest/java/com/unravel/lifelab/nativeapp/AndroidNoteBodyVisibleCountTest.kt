package com.unravel.lifelab.nativeapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidNoteBodyVisibleCountTest {
    private fun count(text: String): Int =
        NoteBodyVisibleCount.count(text, AndroidNoteGraphemeBoundaryProvider)

    @Test
    fun productionIcuMatchesApprovedFixtures() {
        assertEquals(3, count("你好 A"))
        assertEquals(2, count("e\u0301🙂"))
        assertEquals(2, count("\uD83D\uDC69\uD83C\uDFFD\u200D\uD83D\uDCBB \uD83C\uDDE8\uD83C\uDDF3"))
        assertEquals(2, count("A\u00A0中\r\n"))
        assertEquals(5, count("a*b_c"))
        assertEquals(6, count("**你好**"))
        assertEquals(0, count(""))
        assertEquals(1, count("A"))
        assertEquals(0, count("\u0085"))
        assertEquals(0, count(" \u00A0\r\n\t"))
    }
}
