package org.sajith.agentcli.plugin.toolwindow.review

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sajith.agentcli.plugin.review.batchComment
import org.sajith.agentcli.plugin.review.comment
import org.sajith.agentcli.plugin.review.model.DeliveryMode
import org.sajith.agentcli.plugin.review.model.ReviewBatch
import org.sajith.agentcli.plugin.review.model.SessionRef
import javax.swing.tree.DefaultMutableTreeNode

class ReviewTreeModelTest {
    /** Renders the tree as indented node keys, which is easy to compare. */
    private fun outline(
        node: DefaultMutableTreeNode,
        depth: Int = 0,
    ): List<String> {
        val self = if (node.userObject == null) emptyList() else listOf("  ".repeat(depth) + node.userObject.toString())
        val childDepth = if (node.userObject == null) depth else depth + 1
        return self + node.children().toList().flatMap { outline(it as DefaultMutableTreeNode, childDepth) }
    }

    @Test
    fun `empty store gives an empty tree`() {
        assertEquals(0, ReviewTreeModel.build(emptyList(), emptySet(), emptyList()) { true }.childCount)
    }

    @Test
    fun `pending comments are grouped by file and ordered by line`() {
        val root =
            ReviewTreeModel.build(
                pending =
                    listOf(
                        comment("b", file = "z.kt", startLine = 1),
                        comment("a2", file = "a.kt", startLine = 9),
                        comment("a1", file = "a.kt", startLine = 2),
                    ),
                orphanedIds = emptySet(),
                sent = emptyList(),
            ) { true }
        assertEquals(listOf("pending", "  file:a.kt", "    comment:a1", "    comment:a2", "  file:z.kt", "    comment:b"), outline(root))
    }

    @Test
    fun `comments are orphaned when anchoring failed or their file is gone`() {
        val root =
            ReviewTreeModel.build(
                pending = listOf(comment("x", file = "gone.kt"), comment("y", file = "a.kt"), comment("z", file = "a.kt", startLine = 2)),
                orphanedIds = setOf("z"),
                sent = emptyList(),
            ) { it != "gone.kt" }
        val orphaned =
            root
                .depthFirstEnumeration()
                .toList()
                .mapNotNull { ((it as DefaultMutableTreeNode).userObject as? ReviewNode.PendingComment) }
                .associate { it.comment.id to it.orphaned }
        assertEquals(mapOf("x" to true, "y" to false, "z" to true), orphaned)
    }

    @Test
    fun `sent batches list their comments`() {
        val batch =
            ReviewBatch(
                id = "b1",
                submittedAt = "2026-12-06T14:30:12Z",
                session = SessionRef("1", "CLAUDE", "S", null),
                deliveredVia = DeliveryMode.INLINE,
                prompt = "p",
                comments = listOf(batchComment("C1")),
            )
        val root = ReviewTreeModel.build(emptyList(), emptySet(), listOf(batch)) { true }
        assertEquals(listOf("pending", "sent", "  batch:b1", "    sent:b1:C1"), outline(root))
    }
}
