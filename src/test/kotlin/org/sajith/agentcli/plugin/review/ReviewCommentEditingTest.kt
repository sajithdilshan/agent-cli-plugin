package org.sajith.agentcli.plugin.review

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.ReviewCommentEditing.MAX_SELECTION_LENGTH

class ReviewCommentEditingTest {
    @Test
    fun `ranges inside the text are valid, including empty ones and the very end`() {
        assertTrue(ReviewCommentEditing.isValidRange(0, 10, textLength = 10))
        assertTrue(ReviewCommentEditing.isValidRange(4, 4, textLength = 10))
        assertTrue(ReviewCommentEditing.isValidRange(10, 10, textLength = 10))
        assertTrue(ReviewCommentEditing.isValidRange(0, 0, textLength = 0))
    }

    @Test
    fun `negative, reversed or too long ranges are invalid`() {
        assertFalse(ReviewCommentEditing.isValidRange(-1, 3, textLength = 10))
        assertFalse(ReviewCommentEditing.isValidRange(5, 4, textLength = 10))
        assertFalse(ReviewCommentEditing.isValidRange(0, 11, textLength = 10))
    }

    @Test
    fun `the selection limit is inclusive`() {
        assertFalse(ReviewCommentEditing.isTooLarge(0, MAX_SELECTION_LENGTH))
        assertTrue(ReviewCommentEditing.isTooLarge(0, MAX_SELECTION_LENGTH + 1))
        assertFalse(ReviewCommentEditing.isTooLarge(100, 100 + MAX_SELECTION_LENGTH))
    }
}
