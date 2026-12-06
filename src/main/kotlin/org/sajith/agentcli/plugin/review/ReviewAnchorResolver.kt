package org.sajith.agentcli.plugin.review

import org.sajith.agentcli.plugin.review.model.ReviewComment
import kotlin.math.abs

/** Where a comment sits in the current text. Offsets are 0-based, end exclusive. */
sealed interface Anchor {
    data class Found(
        val startOffset: Int,
        val endOffset: Int,
    ) : Anchor

    /** The snippet is gone. [line] is the stored start line (0-based, clamped) to draw the comment at. */
    data class Orphaned(
        val line: Int,
    ) : Anchor
}

/**
 * Finds where comments belong in a file's current text (docs/review_comments_plan.md §5.3):
 *
 * 1. If the text is unchanged since the range was stored (same [ContentHash]), use the stored range.
 * 2. Otherwise look for the snippet verbatim and take the occurrence closest to the stored line.
 * 3. Otherwise look for it ignoring whitespace differences (re-indented or re-wrapped code).
 * 4. Otherwise the comment is orphaned.
 *
 * Pure function over a CharSequence. Callers run it inside a read action off the EDT; all comments
 * of one file are resolved in one call so the text is indexed only once.
 */
object ReviewAnchorResolver {
    /** Anchors by comment id, plus the [ContentHash] of the text they were resolved against. */
    data class Resolution(
        val anchors: Map<String, Anchor>,
        val contentHash: String,
    )

    fun resolveAll(
        text: CharSequence,
        comments: List<ReviewComment>,
    ): Resolution {
        val context = Context(text)
        return Resolution(comments.associate { it.id to resolve(context, it) }, context.hash)
    }

    private fun resolve(
        context: Context,
        comment: ReviewComment,
    ): Anchor {
        val storedLine = (comment.range.startLine - 1).coerceIn(0, context.lines.lineCount - 1)
        if (comment.contentHash == context.hash || comment.snippet.isBlank()) {
            // Unchanged file, or nothing to search for (a comment on an empty line): trust the stored range.
            return storedRange(context, comment)
        }
        return findExact(context, comment.snippet, storedLine)
            ?: findIgnoringWhitespace(context, comment.snippet, storedLine)
            ?: Anchor.Orphaned(storedLine)
    }

    private fun storedRange(
        context: Context,
        comment: ReviewComment,
    ): Anchor.Found {
        val range = comment.range
        val start = context.lines.offsetOf(range.startLine, range.startColumn)
        val end = context.lines.offsetOf(range.endLine, range.endColumn)
        return Anchor.Found(start, maxOf(start, end))
    }

    private fun findExact(
        context: Context,
        snippet: String,
        storedLine: Int,
    ): Anchor.Found? {
        val start = closestOccurrence(context.string, snippet, storedLine) { context.lines.lineOf(it) } ?: return null
        return Anchor.Found(start, start + snippet.length)
    }

    private fun findIgnoringWhitespace(
        context: Context,
        snippet: String,
        storedLine: Int,
    ): Anchor.Found? {
        val needle = collapseWhitespace(snippet).trim()
        if (needle.isEmpty()) return null
        val normalized = context.normalized
        val start =
            closestOccurrence(normalized.text, needle, storedLine) { context.lines.lineOf(normalized.originalOffset(it)) }
                ?: return null
        val originalStart = normalized.originalOffset(start)
        val originalEnd = normalized.originalOffset(start + needle.length - 1) + 1
        return Anchor.Found(originalStart, originalEnd)
    }

    /**
     * Start index of the occurrence of [needle] in [haystack] whose line is nearest [storedLine].
     * Stops early on an exact line match. [lineOf] maps a haystack index to a 0-based file line.
     */
    private fun closestOccurrence(
        haystack: String,
        needle: String,
        storedLine: Int,
        lineOf: (Int) -> Int,
    ): Int? {
        var best: Int? = null
        var bestDistance = Int.MAX_VALUE
        var index = haystack.indexOf(needle)
        var checked = 0
        while (index >= 0 && checked < MAX_OCCURRENCES_CHECKED) {
            val distance = abs(lineOf(index) - storedLine)
            if (distance < bestDistance) {
                best = index
                bestDistance = distance
                if (distance == 0) break
            }
            index = haystack.indexOf(needle, index + 1)
            checked++
        }
        return best
    }

    /** Guards against pathological snippets (e.g. a single "}") in huge files. */
    private const val MAX_OCCURRENCES_CHECKED = 10_000

    /** Replaces every run of whitespace with a single space. */
    internal fun collapseWhitespace(text: String): String = NormalizedText.of(text).text

    private class Context(
        text: CharSequence,
    ) {
        val string: String = text.toString()
        val lines = LineIndex(text)
        val hash: String = ContentHash.of(text)

        /** Built only when a whitespace-insensitive search is actually needed. */
        val normalized: NormalizedText by lazy { NormalizedText.of(string) }
    }
}
