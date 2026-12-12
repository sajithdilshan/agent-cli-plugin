package org.sajith.agentcli.plugin.review.editor

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.editor.EditorPopupFollower.isLineVisible

class EditorPopupFollowerTest {
    // Visible band: y = 100 .. 500; lines are 20px high.

    @Test
    fun `a line inside the visible area is visible`() {
        assertTrue(isLineVisible(lineTop = 240, lineHeight = 20, visibleTop = 100, visibleHeight = 400))
    }

    @Test
    fun `a partly visible line at either edge still counts`() {
        assertTrue(isLineVisible(lineTop = 90, lineHeight = 20, visibleTop = 100, visibleHeight = 400))
        assertTrue(isLineVisible(lineTop = 490, lineHeight = 20, visibleTop = 100, visibleHeight = 400))
    }

    @Test
    fun `a line scrolled out above or below is not visible`() {
        assertFalse(isLineVisible(lineTop = 80, lineHeight = 20, visibleTop = 100, visibleHeight = 400))
        assertFalse(isLineVisible(lineTop = 500, lineHeight = 20, visibleTop = 100, visibleHeight = 400))
        assertFalse(isLineVisible(lineTop = 900, lineHeight = 20, visibleTop = 100, visibleHeight = 400))
    }
}
