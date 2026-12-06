package org.sajith.agentcli.plugin.review

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ReviewCommentsFormatterTest {
    @Test
    fun `groups comments by file and prints each path once`() {
        val block =
            ReviewCommentsFormatter.format(
                listOf(
                    batchComment("C1", file = "src/A.kt", startLine = 3, snippet = "val a = 1", text = "rename"),
                    batchComment("C2", file = "src/A.kt", startLine = 9, snippet = "val b = 2", text = "inline"),
                    batchComment("C3", file = "README.md", startLine = 10, snippet = "Hello", text = "tone down"),
                ),
            )
        val expected =
            """
            ## src/A.kt
            C1 L3: `val a = 1`
            → rename
            C2 L9: `val b = 2`
            → inline

            ## README.md
            C3 L10: `Hello`
            → tone down
            """.trimIndent()
        assertEquals(expected, block)
    }

    @Test
    fun `multi-line snippets go in a fenced block with the file language`() {
        val block =
            ReviewCommentsFormatter.format(
                listOf(batchComment(file = "src/A.kt", startLine = 2, endLine = 3, snippet = "fun a() {\n}", text = "x")),
            )
        assertEquals("## src/A.kt\nC1 L2-3:\n```kotlin\nfun a() {\n}\n```\n→ x", block)
    }

    @Test
    fun `long or backticked single lines are fenced too`() {
        val long = "x".repeat(ReviewCommentsFormatter.MAX_INLINE_QUOTE_LENGTH + 1)
        val longBlock = ReviewCommentsFormatter.format(listOf(batchComment(file = "a.txt", snippet = long)))
        assertEquals("## a.txt\nC1 L1:\n```txt\n$long\n```\n→ comment", longBlock)

        val ticked = ReviewCommentsFormatter.format(listOf(batchComment(file = "a", snippet = "use `x`")))
        assertEquals("## a\nC1 L1:\n```\nuse `x`\n```\n→ comment", ticked)
    }

    @Test
    fun `fence is longer than any backtick run in the snippet`() {
        val snippet = "text\n```kotlin\ncode\n```"
        val block = ReviewCommentsFormatter.format(listOf(batchComment(file = "README.md", snippet = snippet)))
        assertEquals("## README.md\nC1 L1:\n````markdown\n$snippet\n````\n→ comment", block)
    }

    @Test
    fun `snippets over the line limit keep the first four and last two lines`() {
        val snippet = (1..10).joinToString("\n") { "line$it" }
        assertEquals("line1\nline2\nline3\nline4\n…\nline9\nline10", ReviewCommentsFormatter.trimLines(snippet))
        val eight = (1..8).joinToString("\n") { "line$it" }
        assertEquals(eight, ReviewCommentsFormatter.trimLines(eight))
    }

    @Test
    fun `orphaned comments are marked not found and empty lines are labelled`() {
        val block =
            ReviewCommentsFormatter.format(
                listOf(
                    batchComment("C1", startLine = 88, snippet = "gone", orphaned = true),
                    batchComment("C2", startLine = 90, snippet = "   "),
                ),
            )
        assertEquals("## src/A.kt\nC1 L88 (not found): `gone`\n→ comment\nC2 L90: (empty line)\n→ comment", block)
    }

    @Test
    fun `multi-line comments indent continuation lines`() {
        val block = ReviewCommentsFormatter.format(listOf(batchComment(snippet = "a", text = "first\nsecond\n\nthird")))
        assertEquals("## src/A.kt\nC1 L1: `a`\n→ first\n  second\n\n  third", block)
    }

    @Test
    fun `fence language falls back to the extension or nothing`() {
        assertEquals("kotlin", ReviewCommentsFormatter.fenceLanguage("src/A.KT"))
        assertEquals("go", ReviewCommentsFormatter.fenceLanguage("main.go"))
        assertEquals("", ReviewCommentsFormatter.fenceLanguage("Makefile"))
        assertEquals("", ReviewCommentsFormatter.fenceLanguage("dir.d/Makefile"))
    }
}
