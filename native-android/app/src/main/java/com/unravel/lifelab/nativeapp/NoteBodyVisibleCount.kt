package com.unravel.lifelab.nativeapp

fun interface NoteGraphemeBoundaryProvider {
    fun boundaries(text: String): IntArray
}

object NoteBodyVisibleCount {
    fun count(text: String, provider: NoteGraphemeBoundaryProvider): Int {
        if (text.isEmpty()) return 0

        val boundaries = provider.boundaries(text)
        val textLength = text.length
        var clusterStart = 0
        var visibleCount = 0

        for (boundary in boundaries) {
            if (boundary <= clusterStart) continue
            val clusterEnd = boundary.coerceAtMost(textLength)
            if (clusterEnd <= clusterStart) continue
            if (hasVisibleContent(text, clusterStart, clusterEnd)) {
                visibleCount++
            }
            clusterStart = clusterEnd
            if (clusterStart == textLength) break
        }

        if (clusterStart < textLength && hasVisibleContent(text, clusterStart, textLength)) {
            visibleCount++
        }
        return visibleCount
    }

    private fun hasVisibleContent(text: String, start: Int, end: Int): Boolean {
        var index = start
        while (index < end) {
            val codePoint = text.codePointAt(index)
            if (!isWhitespace(codePoint)) return true
            index += Character.charCount(codePoint)
        }
        return false
    }

    private fun isWhitespace(codePoint: Int): Boolean =
        codePoint == 0x85 || Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
}
