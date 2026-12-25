package com.unravel.lifelab.nativeapp

import android.icu.text.BreakIterator
import java.util.Locale

object AndroidNoteGraphemeBoundaryProvider : NoteGraphemeBoundaryProvider {
    override fun boundaries(text: String): IntArray {
        if (text.isEmpty()) return IntArray(0)

        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        val result = ArrayList<Int>()
        var boundary = iterator.first()
        while (boundary != BreakIterator.DONE) {
            result.add(boundary)
            boundary = iterator.next()
        }
        if (result.isEmpty() || result.last() != text.length) {
            result.add(text.length)
        }
        return result.toIntArray()
    }
}
