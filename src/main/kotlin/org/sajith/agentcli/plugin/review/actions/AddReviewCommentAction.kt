package org.sajith.agentcli.plugin.review.actions

import com.intellij.codeInsight.hint.HintManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAwareAction
import org.sajith.agentcli.plugin.review.ReviewPaths
import org.sajith.agentcli.plugin.review.ReviewStore
import org.sajith.agentcli.plugin.review.editor.ReviewCommentPopup
import org.sajith.agentcli.plugin.review.editor.reviewRangeOf
import org.sajith.agentcli.plugin.review.model.ReviewComment
import java.time.Instant
import java.util.UUID

/**
 * Editor action "Add Agent Comment": comments on the selection, or on the caret line when nothing
 * is selected (docs/review_comments_plan.md §5.1).
 */
class AddReviewCommentAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val project = e.project
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE)
        e.presentation.isEnabledAndVisible =
            project != null &&
            e.getData(CommonDataKeys.EDITOR) != null &&
            file != null &&
            ReviewStore.getInstance(project).isAvailable &&
            ReviewPaths.isCommentable(project, file)
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return
        val path = ReviewPaths.relativePath(project, file) ?: return

        val (start, end) = commentedRange(editor)
        if (end - start > MAX_SELECTION_LENGTH) {
            HintManager.getInstance().showErrorHint(
                editor,
                "Selection is too large to comment on (max ${"%,d".format(MAX_SELECTION_LENGTH)} characters).",
            )
            return
        }
        val document = editor.document
        val snippet = document.immutableCharSequence.subSequence(start, end).toString()
        val range = document.reviewRangeOf(start, end)

        ReviewCommentPopup.show(editor, belowLine = range.endLine - 1, initialText = "", onSave = { text ->
            val now = Instant.now().toString()
            // contentHash is filled in by the editor decorations once they have anchored the comment.
            val comment = ReviewComment(UUID.randomUUID().toString(), path, range, snippet, null, text, now, now)
            ReviewStore.getInstance(project).add(comment)
        })
    }

    /** Selection offsets, or the caret line without its line break. */
    private fun commentedRange(editor: Editor): Pair<Int, Int> {
        val selection = editor.selectionModel
        if (selection.hasSelection()) return selection.selectionStart to selection.selectionEnd
        val line = editor.caretModel.logicalPosition.line
        return editor.document.getLineStartOffset(line) to editor.document.getLineEndOffset(line)
    }

    private companion object {
        const val MAX_SELECTION_LENGTH = 20_000
    }
}
