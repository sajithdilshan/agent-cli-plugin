package org.sajith.agentcli.plugin.api

import org.sajith.agentcli.plugin.review.tracking.DocumentReviewTracker

/** A pending review comment of a tracked document, as other plugins see it. Part of the public API. */
data class AgentReviewComment(
    val id: String,
    /** What the user wrote. */
    val text: String,
    /** 0-based offset in the current Document text. When [orphaned], the start of the stored line. */
    val startOffset: Int,
    /** End offset, exclusive. Equal to [startOffset] when [orphaned]. */
    val endOffset: Int,
    /** The commented text is gone from the file; the comment is shown as "(not found)". */
    val orphaned: Boolean,
)

/** The comments of one document, kept current by Agent CLI. Returned by [AgentReviewApi.track]. */
interface TrackedReviewComments {
    /** Current comments, ordered by position. Offsets are valid for the Document's current text. EDT only. */
    val comments: List<AgentReviewComment>
}

/** Maps the internal tracker state to the public type, so internal models never leak through the API. */
internal fun DocumentReviewTracker.Tracked.toApiComment(): AgentReviewComment =
    AgentReviewComment(
        id = comment.id,
        text = comment.text,
        startOffset = startOffset,
        endOffset = endOffset,
        orphaned = orphaned,
    )
