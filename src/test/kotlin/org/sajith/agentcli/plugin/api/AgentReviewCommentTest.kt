package org.sajith.agentcli.plugin.api

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.comment
import org.sajith.agentcli.plugin.review.tracking.DocumentReviewTracker.Tracked

class AgentReviewCommentTest {
    @Test
    fun `a found comment keeps its id, text and tracked offsets`() {
        val tracked = Tracked(comment(id = "c1", text = "Rename this", startLine = 7), startOffset = 40, endOffset = 52, orphaned = false)
        assertEquals(AgentReviewComment("c1", "Rename this", 40, 52, orphaned = false), tracked.toApiComment())
    }

    @Test
    fun `an orphaned comment sits on an empty range at its line start`() {
        val tracked = Tracked(comment(id = "c2", text = "Gone?"), startOffset = 18, endOffset = 18, orphaned = true)
        assertEquals(AgentReviewComment("c2", "Gone?", 18, 18, orphaned = true), tracked.toApiComment())
    }
}
