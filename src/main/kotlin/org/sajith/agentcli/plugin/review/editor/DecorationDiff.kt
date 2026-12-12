package org.sajith.agentcli.plugin.review.editor

import org.sajith.agentcli.plugin.review.tracking.DocumentReviewTracker

/**
 * Decides which comment decorations an editor must remove or (re)draw so that it matches its
 * [DocumentReviewTracker]. Pure, so the rules can be unit tested without an editor.
 */
internal object DecorationDiff {
    /** The parts of a drawn comment that matter for deciding whether to redraw it. */
    data class Drawn(
        val text: String,
        val orphaned: Boolean,
        val startOffset: Int,
        val endOffset: Int,
    )

    /** Ids whose decorations should be removed, and comments to draw (or redraw in place). */
    data class Plan(
        val remove: Set<String>,
        val draw: List<DocumentReviewTracker.Tracked>,
    )

    /**
     * Compares what is [drawn] (null = highlighter invalidated) with the tracker's [current]
     * comments. A comment is drawn if it is new, invalidated, or its text, orphaned state or
     * offsets differ; comments no longer tracked are removed.
     */
    fun plan(
        drawn: Map<String, Drawn?>,
        current: List<DocumentReviewTracker.Tracked>,
    ): Plan {
        val currentIds = current.mapTo(HashSet()) { it.comment.id }
        val draw =
            current.filter { item ->
                drawn[item.comment.id] != Drawn(item.comment.text, item.orphaned, item.startOffset, item.endOffset)
            }
        return Plan(remove = drawn.keys - currentIds, draw = draw)
    }
}
