package org.sajith.agentcli.plugin.review.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.awt.Font
import java.awt.FontMetrics

class ReviewEditorHelpersTest {
    /** Every character is 10px wide, so wrapping is easy to reason about. */
    private val metrics =
        object : FontMetrics(Font(Font.MONOSPACED, Font.PLAIN, 12)) {
            override fun stringWidth(str: String): Int = str.length * 10
        }

    @Test
    fun `wraps words to the available width`() {
        assertEquals(listOf("one two", "three"), ReviewCommentInlayRenderer.wrap("one two three", metrics, 80))
    }

    @Test
    fun `keeps the user's line breaks and blank lines`() {
        assertEquals(listOf("a", "", "b"), ReviewCommentInlayRenderer.wrap("a\n\nb", metrics, 500))
    }

    @Test
    fun `a word longer than the width stays on its own line`() {
        assertEquals(listOf("x", "abcdefghijkl", "y"), ReviewCommentInlayRenderer.wrap("x abcdefghijkl y", metrics, 50))
    }

    @Test
    fun `renames apply to the file itself and to files inside a moved directory`() {
        assertEquals("src/B.kt", ReviewFileListener.renamed("src/A.kt", "src/A.kt", "src/B.kt"))
        assertEquals("lib/x/A.kt", ReviewFileListener.renamed("src/x/A.kt", "src", "lib"))
        assertNull(ReviewFileListener.renamed("srcx/A.kt", "src", "lib"))
    }

    @Test
    fun `paths outside the project are ignored`() {
        assertEquals("src/A.kt", ReviewFileListener.relativeTo("/p", "/p/src/A.kt"))
        assertNull(ReviewFileListener.relativeTo("/p", "/other/A.kt"))
        assertNull(ReviewFileListener.relativeTo("/p", "/prefix/A.kt"))
    }
}
