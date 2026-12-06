package org.sajith.agentcli.plugin.review

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.settings.AgentCliSettings

class ReviewDraftTest {
    @Test
    fun `line numbers are refreshed from the current text`() {
        val files = mapOf("a.kt" to "// added\n// lines\nfun target() {}\n")
        val labelled =
            ReviewDraft.labelledComments(
                listOf(comment("c", file = "a.kt", startLine = 1, snippet = "fun target() {}", contentHash = "stale")),
            ) {
                files[it]
            }
        assertEquals(3, labelled.single().range.startLine)
        assertEquals(false, labelled.single().orphaned)
    }

    @Test
    fun `missing snippets and missing files are orphaned`() {
        val files = mapOf("a.kt" to "nothing here\n")
        val labelled =
            ReviewDraft.labelledComments(
                listOf(
                    comment("gone", file = "a.kt", snippet = "removed()", contentHash = "stale"),
                    comment("deleted", file = "deleted.kt", snippet = "x"),
                ),
            ) { files[it] }
        assertEquals(mapOf("gone" to true, "deleted" to true), labelled.associate { it.id to it.orphaned })
    }

    @Test
    fun `blank or default template is stored as blank so the built-in default can evolve`() {
        val settings = AgentCliSettings()
        assertEquals(ReviewPromptBuilder.DEFAULT_TEMPLATE, settings.reviewPromptTemplate)

        settings.reviewPromptTemplate = ReviewPromptBuilder.DEFAULT_TEMPLATE
        assertEquals("", settings.state.reviewPromptTemplate)

        settings.reviewPromptTemplate = "Custom {{comments}}"
        assertEquals("Custom {{comments}}", settings.reviewPromptTemplate)
    }
}
