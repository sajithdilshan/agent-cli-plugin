package org.sajith.agentcli.plugin.toolwindow.review

import org.sajith.agentcli.plugin.review.model.BatchComment
import org.sajith.agentcli.plugin.review.model.ReviewBatch
import org.sajith.agentcli.plugin.review.model.ReviewComment
import javax.swing.tree.DefaultMutableTreeNode

/**
 * What each row of the Review tree represents. [toString] is a stable key per row, which
 * [com.intellij.ide.util.treeView.TreeState] uses to restore expansion and selection after a rebuild.
 */
sealed class ReviewNode {
    data class PendingHeader(
        val count: Int,
    ) : ReviewNode() {
        override fun toString() = "pending"
    }

    data class File(
        val path: String,
        val exists: Boolean,
    ) : ReviewNode() {
        override fun toString() = "file:$path"
    }

    data class PendingComment(
        val comment: ReviewComment,
        val orphaned: Boolean,
    ) : ReviewNode() {
        override fun toString() = "comment:${comment.id}"
    }

    data class SentHeader(
        val count: Int,
    ) : ReviewNode() {
        override fun toString() = "sent"
    }

    data class Batch(
        val batch: ReviewBatch,
    ) : ReviewNode() {
        override fun toString() = "batch:${batch.id}"
    }

    data class SentComment(
        val batch: ReviewBatch,
        val comment: BatchComment,
    ) : ReviewNode() {
        override fun toString() = "sent:${batch.id}:${comment.label}"
    }
}

/**
 * Builds the tree shown in the Review view (docs/review_comments_plan.md §7.2):
 *
 * ```
 * Pending (3)
 *   AgentCliPanel.kt
 *     L42–48  Extract the terminal creation…
 * Sent (12)
 *   Dec 6, 14:30 · Refactor panel · 2 comments
 *     C1 …
 * ```
 *
 * Pure function of the store's state, so it is cheap to call on every change and easy to test.
 */
object ReviewTreeModel {
    fun build(
        pending: List<ReviewComment>,
        orphanedIds: Set<String>,
        sent: List<ReviewBatch>,
        fileExists: (path: String) -> Boolean,
    ): DefaultMutableTreeNode {
        val root = DefaultMutableTreeNode()
        if (pending.isEmpty() && sent.isEmpty()) return root

        val pendingNode = DefaultMutableTreeNode(ReviewNode.PendingHeader(pending.size))
        pending
            .sortedWith(compareBy({ it.file }, { it.range.startLine }, { it.createdAt }))
            .groupBy { it.file }
            .forEach { (path, comments) ->
                val exists = fileExists(path)
                val fileNode = DefaultMutableTreeNode(ReviewNode.File(path, exists))
                comments.forEach { comment ->
                    val orphaned = !exists || comment.id in orphanedIds
                    fileNode.add(DefaultMutableTreeNode(ReviewNode.PendingComment(comment, orphaned)))
                }
                pendingNode.add(fileNode)
            }
        root.add(pendingNode)

        if (sent.isNotEmpty()) {
            val sentNode = DefaultMutableTreeNode(ReviewNode.SentHeader(sent.size))
            sent.forEach { batch ->
                val batchNode = DefaultMutableTreeNode(ReviewNode.Batch(batch))
                batch.comments.forEach { batchNode.add(DefaultMutableTreeNode(ReviewNode.SentComment(batch, it))) }
                sentNode.add(batchNode)
            }
            root.add(sentNode)
        }
        return root
    }
}
