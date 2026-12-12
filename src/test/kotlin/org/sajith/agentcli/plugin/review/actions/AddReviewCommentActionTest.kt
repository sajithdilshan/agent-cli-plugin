package org.sajith.agentcli.plugin.review.actions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.actions.AddReviewCommentAction.Companion.commentSource
import org.sajith.agentcli.plugin.review.actions.AddReviewCommentAction.Source

class AddReviewCommentActionTest {
    @Test
    fun `a code editor alone is used`() {
        assertEquals(Source.EDITOR, commentSource(hasEditor = true, hasTarget = false))
    }

    @Test
    fun `a review target alone is used`() {
        assertEquals(Source.REVIEW_TARGET, commentSource(hasEditor = false, hasTarget = true))
    }

    @Test
    fun `a review target wins over a code editor in the same context`() {
        assertEquals(Source.REVIEW_TARGET, commentSource(hasEditor = true, hasTarget = true))
    }

    @Test
    fun `nothing to comment on without either`() {
        assertNull(commentSource(hasEditor = false, hasTarget = false))
    }
}
