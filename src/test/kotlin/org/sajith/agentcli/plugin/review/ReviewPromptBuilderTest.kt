package org.sajith.agentcli.plugin.review

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.model.DeliveryMode

class ReviewPromptBuilderTest {
    private val reviewFile = ".agent-cli/review/2026-12-06_14-30-12.md"

    @Test
    fun `labels are ordered by file then position`() {
        val labelled =
            ReviewPromptBuilder.label(
                listOf(
                    comment(id = "b2", file = "b.kt", startLine = 5),
                    comment(id = "a9", file = "a.kt", startLine = 9),
                    comment(id = "a1", file = "a.kt", startLine = 1),
                ),
                orphanedIds = setOf("b2"),
            )
        assertEquals(listOf("a1" to "C1", "a9" to "C2", "b2" to "C3"), labelled.map { it.id to it.label })
        assertEquals(listOf(false, false, true), labelled.map { it.orphaned })
    }

    @Test
    fun `fills every placeholder in one pass`() {
        val comments = listOf(batchComment(file = "src/A.kt", snippet = "x", text = "keep {{count}} literally"))
        val prompt =
            ReviewPromptBuilder.buildPrompt(
                "{{count}} in {{files}} ({{reviewFile}}) {{unknown}}\n{{comments}}",
                comments,
                DeliveryMode.INLINE,
                reviewFile,
            )
        assertEquals("1 in A.kt ($reviewFile) {{unknown}}\n## src/A.kt\nC1 L1: `x`\n→ keep {{count}} literally", prompt)
    }

    @Test
    fun `comments are appended when the template has no placeholder for them`() {
        val prompt = ReviewPromptBuilder.buildPrompt("Fix these.", listOf(batchComment(snippet = "x")), DeliveryMode.INLINE, reviewFile)
        assertEquals("Fix these.\n\n## src/A.kt\nC1 L1: `x`\n→ comment", prompt)
    }

    @Test
    fun `blank template falls back to the default`() {
        val prompt = ReviewPromptBuilder.buildPrompt("  ", listOf(batchComment(snippet = "x")), DeliveryMode.INLINE, reviewFile)
        assertTrue(prompt.startsWith("Address these review comments."))
        assertTrue(prompt.endsWith("## src/A.kt\nC1 L1: `x`\n→ comment"))
    }

    @Test
    fun `file delivery points the agent at the review file`() {
        val prompt =
            ReviewPromptBuilder.buildPrompt(ReviewPromptBuilder.DEFAULT_TEMPLATE, listOf(batchComment()), DeliveryMode.FILE, reviewFile)
        assertTrue(prompt.endsWith("Comments are in $reviewFile"))
        assertTrue("## src/A.kt" !in prompt)
    }

    @Test
    fun `review markdown has a header and the comments block`() {
        val markdown =
            ReviewPromptBuilder.buildReviewMarkdown("id1", "2026-12-06T14:30:12Z", "My session", listOf(batchComment(snippet = "x")))
        assertEquals(
            "# Review id1\nSubmitted 2026-12-06T14:30:12Z to session \"My session\"\n\n## src/A.kt\nC1 L1: `x`\n→ comment\n",
            markdown,
        )
    }
}
