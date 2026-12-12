package org.sajith.agentcli.plugin.toolwindow.review

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.comment
import org.sajith.agentcli.plugin.toolwindow.review.ReviewNodeActions.Companion.pendingCommentIds

class ReviewNodeActionsTest {
    @Test
    fun `a multi-selection deletes only its pending comments, not headers or file rows`() {
        val nodes =
            listOf(
                ReviewNode.PendingHeader(3),
                ReviewNode.File("src/A.kt", exists = true),
                ReviewNode.PendingComment(comment(id = "a"), orphaned = false),
                ReviewNode.PendingComment(comment(id = "b"), orphaned = true),
                ReviewNode.SentHeader(2),
            )
        assertEquals(listOf("a", "b"), pendingCommentIds(nodes))
    }

    @Test
    fun `nothing pending selected means nothing to delete`() {
        assertEquals(emptyList<String>(), pendingCommentIds(listOf(ReviewNode.SentHeader(1))))
        assertEquals(emptyList<String>(), pendingCommentIds(emptyList()))
    }
}
