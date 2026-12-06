package org.sajith.agentcli.plugin.review

import org.sajith.agentcli.plugin.review.model.ReviewRange

/**
 * Converts between character offsets (0-based) and the 1-based line/column numbers stored in
 * review JSON. Built once per text in a single pass; lookups are a binary search.
 *
 * Kept independent of IntelliJ's Document so the anchoring logic can be unit-tested with plain strings.
 */
class LineIndex(
    private val text: CharSequence,
) {
    private val lineStarts: IntArray = computeLineStarts(text)

    val lineCount: Int get() = lineStarts.size

    /** 0-based line containing [offset]. */
    fun lineOf(offset: Int): Int {
        val index = lineStarts.binarySearch(offset.coerceIn(0, text.length))
        return if (index >= 0) index else -index - 2
    }

    /** Offset of a 1-based line and column, clamped to the text. */
    fun offsetOf(
        line: Int,
        column: Int,
    ): Int {
        val lineIndex = (line - 1).coerceIn(0, lineCount - 1)
        val start = lineStarts[lineIndex]
        return (start + column - 1).coerceIn(start, lineEnd(lineIndex))
    }

    /** Offset just before the line break of a 0-based line. */
    fun lineEnd(lineIndex: Int): Int {
        if (lineIndex + 1 >= lineCount) return text.length
        val nextStart = lineStarts[lineIndex + 1]
        val beforeBreak = nextStart - 1
        return if (beforeBreak > 0 && text[beforeBreak - 1] == '\r') beforeBreak - 1 else beforeBreak
    }

    fun lineStart(lineIndex: Int): Int = lineStarts[lineIndex.coerceIn(0, lineCount - 1)]

    /** Range for [startOffset, endOffset); the end column is the position after the last character. */
    fun rangeOf(
        startOffset: Int,
        endOffset: Int,
    ): ReviewRange {
        val startLine = lineOf(startOffset)
        val endLine = lineOf(endOffset)
        return ReviewRange(
            startLine = startLine + 1,
            startColumn = startOffset - lineStarts[startLine] + 1,
            endLine = endLine + 1,
            endColumn = endOffset - lineStarts[endLine] + 1,
        )
    }

    private companion object {
        fun computeLineStarts(text: CharSequence): IntArray {
            var count = 1
            for (i in 0 until text.length) if (text[i] == '\n') count++
            val starts = IntArray(count)
            var line = 1
            for (i in 0 until text.length) if (text[i] == '\n') starts[line++] = i + 1
            return starts
        }
    }
}
