package org.sajith.agentcli.plugin.review

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.model.ReviewComment
import org.sajith.agentcli.plugin.review.model.ReviewRange

class ReviewAnchorResolverTest {
    private fun resolve(
        text: String,
        comment: ReviewComment,
    ): Anchor = ReviewAnchorResolver.resolveAll(text, listOf(comment)).anchors.getValue(comment.id)

    private fun foundText(
        text: String,
        anchor: Anchor,
    ): String {
        anchor as Anchor.Found
        return text.substring(anchor.startOffset, anchor.endOffset)
    }

    @Test
    fun `unchanged file uses the stored range even if the snippet is elsewhere too`() {
        val text = "val a = 1\nval a = 1\n"
        val stored =
            comment(startLine = 2, startColumn = 1, endLine = 2, endColumn = 10, snippet = "val a = 1", contentHash = ContentHash.of(text))
        assertEquals(Anchor.Found(10, 19), resolve(text, stored))
    }

    @Test
    fun `changed file finds the snippet verbatim`() {
        val text = "// new header\n\nfun target() {}\n"
        val anchor = resolve(text, comment(startLine = 1, snippet = "fun target() {}", contentHash = "stale"))
        assertEquals("fun target() {}", foundText(text, anchor))
    }

    @Test
    fun `picks the occurrence closest to the stored line`() {
        val text = (1..30).joinToString("\n") { if (it == 5 || it == 20 || it == 28) "dup()" else "line$it" }
        val anchor = resolve(text, comment(startLine = 22, snippet = "dup()", contentHash = "stale"))
        assertEquals(19, LineIndex(text).lineOf((anchor as Anchor.Found).startOffset))
    }

    @Test
    fun `matches re-indented code ignoring whitespace differences`() {
        val text = "class A {\n    fun b(\n        x: Int,\n    ) {}\n}\n"
        val anchor = resolve(text, comment(startLine = 2, snippet = "fun b(\n  x: Int,\n) {}", contentHash = "stale"))
        assertEquals("fun b(\n        x: Int,\n    ) {}", foundText(text, anchor))
    }

    @Test
    fun `missing snippet is orphaned at the stored line clamped to the file`() {
        val text = "one\ntwo\n"
        assertEquals(Anchor.Orphaned(1), resolve(text, comment(startLine = 2, snippet = "gone", contentHash = "stale")))
        assertEquals(Anchor.Orphaned(2), resolve(text, comment(startLine = 99, snippet = "gone", contentHash = "stale")))
    }

    @Test
    fun `stored ranges past the end of the file are clamped`() {
        val text = "short"
        val anchor = resolve(text, comment(startLine = 5, endLine = 7, endColumn = 40, snippet = " ", contentHash = "stale"))
        assertEquals(Anchor.Found(0, 5), anchor)
    }

    @Test
    fun `line index converts both ways`() {
        val index = LineIndex("ab\ncd\n")
        assertEquals(3, index.lineCount)
        assertEquals(1, index.lineOf(3))
        assertEquals(4, index.offsetOf(2, 2))
        assertEquals(ReviewRange(1, 2, 2, 3), index.rangeOf(1, 5))
    }

    @Test
    fun `content hash is stable and sensitive to changes`() {
        assertEquals(ContentHash.of("abc"), ContentHash.of(StringBuilder("abc")))
        assert(ContentHash.of("abc") != ContentHash.of("abd"))
    }
}
