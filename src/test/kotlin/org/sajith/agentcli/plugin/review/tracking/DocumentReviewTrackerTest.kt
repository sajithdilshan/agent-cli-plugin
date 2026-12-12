package org.sajith.agentcli.plugin.review.tracking

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.tracking.DocumentReviewTracker.Companion.isLost

class DocumentReviewTrackerTest {
    @Test
    fun `a marker that still covers text is not lost`() {
        assertFalse(isLost(valid = true, startOffset = 4, endOffset = 9, orphaned = false, snippet = "hello"))
    }

    @Test
    fun `an invalidated marker is lost`() {
        assertTrue(isLost(valid = false, startOffset = 4, endOffset = 9, orphaned = false, snippet = "hello"))
        assertTrue(isLost(valid = false, startOffset = 4, endOffset = 4, orphaned = true, snippet = "hello"))
    }

    @Test
    fun `a marker whose text was deleted is lost`() {
        assertTrue(isLost(valid = true, startOffset = 4, endOffset = 4, orphaned = false, snippet = "hello"))
    }

    @Test
    fun `an orphaned comment sits on an empty range on purpose`() {
        assertFalse(isLost(valid = true, startOffset = 4, endOffset = 4, orphaned = true, snippet = "hello"))
    }

    @Test
    fun `a comment made on a blank line may stay empty`() {
        assertFalse(isLost(valid = true, startOffset = 4, endOffset = 4, orphaned = false, snippet = ""))
        assertFalse(isLost(valid = true, startOffset = 4, endOffset = 4, orphaned = false, snippet = "  \n"))
    }
}
