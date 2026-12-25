package com.unravel.lifelab.nativeapp

data class NoteEditResult(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int
)

object NoteTextEdit {
    fun wrap(text: String, start: Int, end: Int, marker: String): NoteEditResult {
        val (rangeStart, rangeEnd) = normalizeRange(text, start, end)
        val result = StringBuilder(text.length + marker.length * 2)
            .append(text, 0, rangeStart)
            .append(marker)
            .append(text, rangeStart, rangeEnd)
            .append(marker)
            .append(text, rangeEnd, text.length)
            .toString()

        return NoteEditResult(
            text = result,
            selectionStart = rangeStart + marker.length,
            selectionEnd = rangeEnd + marker.length
        )
    }

    fun prefixLines(text: String, start: Int, end: Int, prefix: String): NoteEditResult {
        val (rangeStart, rangeEnd) = normalizeRange(text, start, end)
        if (prefix.isEmpty()) {
            return NoteEditResult(text, rangeStart, rangeEnd)
        }

        val lineStarts = lineStartOffsets(text)
        val targetLineStarts = if (rangeStart == rangeEnd) {
            listOf(lineStarts.last { it <= rangeStart })
        } else {
            lineStarts.filter { lineStart ->
                val lineEnd = lineEndOffset(text, lineStart)
                lineStart < rangeEnd && lineEnd >= rangeStart
            }
        }

        if (targetLineStarts.isEmpty()) {
            return NoteEditResult(text, rangeStart, rangeEnd)
        }

        val result = StringBuilder(text.length + targetLineStarts.size * prefix.length)
        var sourceIndex = 0
        for (lineStart in targetLineStarts) {
            result.append(text, sourceIndex, lineStart)
            result.append(prefix)
            sourceIndex = lineStart
        }
        result.append(text, sourceIndex, text.length)

        return NoteEditResult(
            text = result.toString(),
            selectionStart = mapIndex(rangeStart, targetLineStarts, prefix.length),
            selectionEnd = mapIndex(rangeEnd, targetLineStarts, prefix.length)
        )
    }

    private fun normalizeRange(text: String, start: Int, end: Int): Pair<Int, Int> {
        val lo = minOf(start, end).coerceIn(0, text.length)
        val hi = maxOf(start, end).coerceIn(0, text.length)
        fun splitsPair(index: Int): Boolean =
            index in 1 until text.length && text[index - 1].isHighSurrogate() && text[index].isLowSurrogate()
        val left = if (splitsPair(lo)) lo - 1 else lo
        if (lo == hi) return left to left
        val right = if (splitsPair(hi)) hi + 1 else hi
        return left to right
    }

    private fun lineStartOffsets(text: String): List<Int> {
        val starts = ArrayList<Int>()
        starts.add(0)
        for (index in text.indices) {
            if (text[index] == '\n') {
                starts.add(index + 1)
            }
        }
        return starts
    }

    private fun lineEndOffset(text: String, lineStart: Int): Int {
        val newlineIndex = text.indexOf('\n', lineStart)
        return if (newlineIndex == -1) text.length else newlineIndex
    }

    private fun mapIndex(index: Int, targetLineStarts: List<Int>, prefixLength: Int): Int {
        var inserted = 0
        for (lineStart in targetLineStarts) {
            if (lineStart <= index) {
                inserted += prefixLength
            } else {
                break
            }
        }
        return index + inserted
    }
}
