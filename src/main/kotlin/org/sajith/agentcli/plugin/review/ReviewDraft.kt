package org.sajith.agentcli.plugin.review

import org.sajith.agentcli.plugin.review.model.BatchComment
import org.sajith.agentcli.plugin.review.model.ReviewComment

/**
 * The comments about to be submitted, checked against the files' current text so the agent gets
 * up-to-date line numbers and an honest "(not found)" marker (docs/review_comments_plan.md §6.2 step 2).
 */
object ReviewDraft {
    /**
     * [textOf] returns a file's current text (open document or disk), or null if the file is gone.
     * Called once per file. Blocking; run off the EDT.
     */
    fun labelledComments(
        pending: List<ReviewComment>,
        textOf: (path: String) -> CharSequence?,
    ): List<BatchComment> {
        val orphanedIds = mutableSetOf<String>()
        val refreshed =
            pending.groupBy { it.file }.flatMap { (path, comments) ->
                val text = textOf(path)
                if (text == null) {
                    orphanedIds += comments.map { it.id }
                    return@flatMap comments
                }
                val lines = LineIndex(text)
                val anchors = ReviewAnchorResolver.resolveAll(text, comments).anchors
                comments.map { comment ->
                    when (val anchor = anchors.getValue(comment.id)) {
                        is Anchor.Found -> comment.copy(range = lines.rangeOf(anchor.startOffset, anchor.endOffset))
                        is Anchor.Orphaned -> comment.also { orphanedIds += it.id }
                    }
                }
            }
        return ReviewPromptBuilder.label(refreshed, orphanedIds)
    }
}
