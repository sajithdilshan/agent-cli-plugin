package org.sajith.agentcli.plugin.review.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.comment
import org.sajith.agentcli.plugin.review.editor.DecorationDiff.Drawn
import org.sajith.agentcli.plugin.review.tracking.DocumentReviewTracker.Tracked

class DecorationDiffTest {
    private fun tracked(
        id: String,
        start: Int = 0,
        end: Int = 5,
        text: String = "comment",
        orphaned: Boolean = false,
    ) = Tracked(comment(id = id, text = text), start, end, orphaned)

    private fun drawn(
        start: Int = 0,
        end: Int = 5,
        text: String = "comment",
        orphaned: Boolean = false,
    ) = Drawn(text, orphaned, start, end)

    @Test
    fun `nothing changes when the editor already shows what the tracker has`() {
        val plan = DecorationDiff.plan(mapOf("a" to drawn()), listOf(tracked("a")))
        assertEquals(emptySet<String>(), plan.remove)
        assertEquals(emptyList<Tracked>(), plan.draw)
    }

    @Test
    fun `new comments are drawn and comments the tracker dropped are removed`() {
        val plan = DecorationDiff.plan(mapOf("old" to drawn()), listOf(tracked("new")))
        assertEquals(setOf("old"), plan.remove)
        assertEquals(listOf("new"), plan.draw.map { it.comment.id })
    }

    @Test
    fun `edited text, orphaned state or moved offsets cause a redraw`() {
        val drawn = mapOf("t" to drawn(), "o" to drawn(), "m" to drawn())
        val current = listOf(tracked("t", text = "edited"), tracked("o", orphaned = true), tracked("m", start = 2, end = 7))
        val plan = DecorationDiff.plan(drawn, current)
        assertEquals(emptySet<String>(), plan.remove)
        assertEquals(listOf("t", "o", "m"), plan.draw.map { it.comment.id })
    }

    @Test
    fun `an invalidated highlighter is redrawn`() {
        val plan = DecorationDiff.plan(mapOf("a" to null), listOf(tracked("a")))
        assertEquals(emptySet<String>(), plan.remove)
        assertEquals(listOf("a"), plan.draw.map { it.comment.id })
    }
}
