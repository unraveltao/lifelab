package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteBodyVisibleCountTest {
    private object JavaRegexGraphemeBoundaryProvider : NoteGraphemeBoundaryProvider {
        private val cluster = Regex("\\X")

        override fun boundaries(text: String): IntArray {
            if (text.isEmpty()) return IntArray(0)
            val result = ArrayList<Int>()
            result.add(0)
            for (match in cluster.findAll(text)) {
                val boundary = match.range.last + 1
                if (boundary > result.last()) {
                    result.add(boundary)
                }
            }
            if (result.last() != text.length) {
                result.add(text.length)
            }
            return result.toIntArray()
        }
    }

    private fun count(text: String): Int =
        NoteBodyVisibleCount.count(text, JavaRegexGraphemeBoundaryProvider)

    @Test
    fun approvedFixturesCountVisibleGraphemeClusters() {
        assertEquals(3, count("你好 A"))
        assertEquals(2, count("e\u0301🙂"))
        assertEquals(2, count("\uD83D\uDC69\uD83C\uDFFD\u200D\uD83D\uDCBB \uD83C\uDDE8\uD83C\uDDF3"))
        assertEquals(2, count("A\u00A0中\r\n"))
        assertEquals(5, count("a*b_c"))
        assertEquals(6, count("**你好**"))
        assertEquals(0, count(""))
        assertEquals(1, count("A"))
        assertEquals(0, count("\u0085"))
    }

    @Test
    fun whitespaceOnlyContentIsNotCounted() {
        assertEquals(0, count(" \u00A0\r\n\t"))
    }
}
