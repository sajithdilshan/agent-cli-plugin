package org.sajith.agentcli.plugin.toolwindow.review

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.awt.RelativePoint
import org.sajith.agentcli.plugin.api.AgentReviewApi
import org.sajith.agentcli.plugin.review.ReviewPaths
import org.sajith.agentcli.plugin.review.ReviewStore
import org.sajith.agentcli.plugin.review.editor.ReviewEditorDecorator
import org.sajith.agentcli.plugin.review.model.ReviewComment
import org.sajith.agentcli.plugin.review.model.ReviewRange
import java.time.Instant
import java.util.UUID
import javax.swing.Icon

/**
 * What the Review tree can do with the selected rows: navigate, edit, delete, re-add from history.
 * With one row selected the menu offers the actions for that row; with several, only deleting the
 * selected pending comments.
 */
internal class ReviewNodeActions(
    private val project: Project,
    private val selectedNodes: () -> List<ReviewNode>,
) {
    /** The selected row when exactly one is selected. */
    private fun selectedNode(): ReviewNode? = selectedNodes().singleOrNull()

    private val store = ReviewStore.getInstance(project)

    /** Double-click / Enter: go to the comment, or open the review file of a batch. */
    fun open() {
        when (val node = selectedNode()) {
            is ReviewNode.PendingComment -> navigate(node.comment.file, node.comment.range)
            is ReviewNode.SentComment -> navigate(node.comment.file, node.comment.range)
            is ReviewNode.Batch -> openReviewFile(node.batch.id)
            else -> Unit
        }
    }

    internal companion object {
        /** Ids of the pending comments among [nodes]; other rows (files, batches, sent comments) are ignored. */
        fun pendingCommentIds(nodes: List<ReviewNode>): List<String> =
            nodes.filterIsInstance<ReviewNode.PendingComment>().map { it.comment.id }.distinct()
    }

    fun contextMenu(): ActionGroup =
        DefaultActionGroup().apply {
            add(
                action<ReviewNode.PendingComment>(
                    "Go to Comment",
                    AllIcons.Actions.EditSource,
                ) { navigate(it.comment.file, it.comment.range) },
            )
            add(action<ReviewNode.PendingComment>("Edit Comment…", AllIcons.Actions.Edit) { edit(it.comment) })
            add(action<ReviewNode.PendingComment>("Delete Comment", AllIcons.General.Remove) { store.remove(it.comment.id) })
            add(DeleteSelectedComments())
            add(action<ReviewNode.Batch>("Open Review File", AllIcons.FileTypes.Text) { openReviewFile(it.batch.id) })
            add(action<ReviewNode.Batch>("Delete Review", AllIcons.General.Remove) { deleteBatch(it) })
            add(
                action<ReviewNode.SentComment>("Re-add as Pending", AllIcons.General.Add, isEnabled = {
                    ReviewPaths.findFile(project, it.comment.file) !=
                        null
                }) {
                    reAdd(it)
                },
            )
        }

    fun deleteAllPending() {
        val count = store.pendingComments.size
        val answer =
            Messages.showYesNoDialog(
                project,
                "Delete all $count pending comments?",
                "Delete Pending Comments",
                Messages.getQuestionIcon(),
            )
        if (answer == Messages.YES) store.removeAll()
    }

    /**
     * Opens the file at the comment's last known position. Uses [FileEditorManager.openEditor] rather
     * than openTextEditor so the file's selected editor handles navigation: that may be another
     * plugin's editor (e.g. Markit) rather than the code editor. Returns the file, or null if it's gone.
     */
    private fun navigate(
        path: String,
        range: ReviewRange,
    ): VirtualFile? {
        val file = ReviewPaths.findFile(project, path) ?: return null
        val descriptor = OpenFileDescriptor(project, file, range.startLine - 1, range.startColumn - 1)
        FileEditorManager.getInstance(project).openEditor(descriptor, true)
        return file
    }

    /** Edit popup in the code editor when that's the selected view, else centred on the selected editor. */
    private fun edit(comment: ReviewComment) {
        val file = navigate(comment.file, comment.range) ?: return
        when (val selected = FileEditorManager.getInstance(project).getSelectedEditor(file)) {
            is TextEditor -> ReviewEditorDecorator.getInstance(project).editComment(selected.editor, comment.id)
            null -> Unit
            else -> AgentReviewApi.getInstance(project).showEditCommentPopup(comment.id, RelativePoint.getCenterOf(selected.component))
        }
    }

    private fun openReviewFile(batchId: String) {
        val path = store.markdownPath(batchId) ?: return
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path) ?: return
        FileEditorManager.getInstance(project).openFile(file, true)
    }

    private fun deleteBatch(node: ReviewNode.Batch) {
        val answer =
            Messages.showYesNoDialog(
                project,
                "Delete the review submitted ${node.batch.submittedAt}?",
                "Delete Review",
                Messages.getQuestionIcon(),
            )
        if (answer != Messages.YES) return
        ApplicationManager.getApplication().executeOnPooledThread { store.deleteBatch(node.batch.id) }
    }

    /** Copies a sent comment back into pending as a new comment; it is anchored again by its snippet. */
    private fun reAdd(node: ReviewNode.SentComment) {
        val sent = node.comment
        val now = Instant.now().toString()
        store.add(ReviewComment(UUID.randomUUID().toString(), sent.file, sent.range, sent.snippet, null, sent.text, now, now))
    }

    /** Shown only for a multi-selection: deletes every selected pending comment at once. */
    private inner class DeleteSelectedComments : DumbAwareAction("Delete Comments", null, AllIcons.General.Remove) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT

        override fun update(e: AnActionEvent) {
            val nodes = selectedNodes()
            val count = pendingCommentIds(nodes).size
            e.presentation.isVisible = nodes.size > 1
            e.presentation.isEnabled = count > 0
            e.presentation.text = if (count == 1) "Delete Comment" else "Delete $count Comments"
        }

        override fun actionPerformed(e: AnActionEvent) {
            store.removeAll(pendingCommentIds(selectedNodes()))
        }
    }

    /** A context-menu action that is only visible when exactly one row of type [T] is selected. */
    private inline fun <reified T : ReviewNode> action(
        text: String,
        icon: Icon,
        crossinline isEnabled: (T) -> Boolean = { true },
        crossinline perform: (T) -> Unit,
    ) = object : DumbAwareAction(text, null, icon) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT

        override fun update(e: AnActionEvent) {
            val node = selectedNode() as? T
            e.presentation.isVisible = node != null
            e.presentation.isEnabled = node != null && isEnabled(node)
        }

        override fun actionPerformed(e: AnActionEvent) {
            (selectedNode() as? T)?.let { perform(it) }
        }
    }
}
