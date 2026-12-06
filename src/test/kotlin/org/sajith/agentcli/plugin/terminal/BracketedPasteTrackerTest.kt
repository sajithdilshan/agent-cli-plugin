package org.sajith.agentcli.plugin.terminal

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BracketedPasteTrackerTest {
    private fun BracketedPasteTracker.feed(text: String) = feed(text.toByteArray())

    @Test
    fun `follows enable and disable sequences`() {
        val tracker = BracketedPasteTracker()
        assertFalse(tracker.isEnabled)
        tracker.feed("hello \u001b[?2004h world")
        assertTrue(tracker.isEnabled)
        tracker.feed("bye \u001b[?2004l")
        assertFalse(tracker.isEnabled)
    }

    @Test
    fun `last sequence in a chunk wins`() {
        val tracker = BracketedPasteTracker()
        tracker.feed("\u001b[?2004l\u001b[?2004h")
        assertTrue(tracker.isEnabled)
    }

    @Test
    fun `sequence split across chunks is recognised at every split point`() {
        val sequence = "abc\u001b[?2004hxyz"
        for (split in 1 until sequence.length) {
            val tracker = BracketedPasteTracker()
            tracker.feed(sequence.substring(0, split))
            tracker.feed(sequence.substring(split))
            assertTrue(tracker.isEnabled, "split at $split")
        }
    }

    @Test
    fun `unrelated escape sequences are ignored`() {
        val tracker = BracketedPasteTracker()
        tracker.feed("\u001b[?25h\u001b[?1049h\u001b[?2004")
        assertFalse(tracker.isEnabled)
        tracker.feed("q")
        assertFalse(tracker.isEnabled)
    }
}
