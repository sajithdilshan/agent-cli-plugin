package org.sajith.agentcli.plugin.review.actions

import com.intellij.codeInsight.hint.HintManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.vfs.VirtualFile
import org.sajith.agentcli.plugin.api.AgentReviewApi
import org.sajith.agentcli.plugin.api.AgentReviewDataKeys
import org.sajith.agentcli.plugin.api.ReviewTarget
import org.sajith.agentcli.plugin.review.ReviewCommentEditing
import org.sajith.agentcli.plugin.review.ReviewPaths
import org.sajith.agentcli.plugin.review.ReviewStore
import org.sajith.agentcli.plugin.review.editor.EditorPopupFollower
import org.sajith.agentcli.plugin.review.editor.ReviewCommentPopup

/**
 * Action "Add Agent Comment": comments on the selection, or on the caret line when nothing is
 * selected (docs/review_comments_plan.md §5.1).
 *
 * Works in two kinds of editors (docs/review_comments_markit_plan.md §4.3): IntelliJ code editors
 * ([CommonDataKeys.EDITOR]), and other plugins' file editors that provide a [ReviewTarget]
 * (e.g. Markit's rendered markdown view). [commentSource] decides which one to use.
 */
class AddReviewCommentAction : DumbAwareAction() {
    /** Where the comment comes from. */
    internal enum class Source { EDITOR, REVIEW_TARGET }

    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val project = e.project
        val target = e.getData(AgentReviewDataKeys.REVIEW_TARGET)
        val editor = e.getData(CommonDataKeys.EDITOR)
        val file =
            when (commentSource(hasEditor = editor != null, hasTarget = target != null)) {
                Source.REVIEW_TARGET -> target?.file
                Source.EDITOR -> e.getData(CommonDataKeys.VIRTUAL_FILE)
                null -> null
            }
        e.presentation.isEnabledAndVisible = project != null && file != null && isCommentable(project, file)
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val target = e.getData(AgentReviewDataKeys.REVIEW_TARGET)
        val editor = e.getData(CommonDataKeys.EDITOR)
        when (commentSource(hasEditor = editor != null, hasTarget = target != null)) {
            Source.REVIEW_TARGET -> commentOnTarget(project, target ?: return, e)
            Source.EDITOR -> commentInEditor(project, editor ?: return, e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return)
            null -> Unit
        }
    }

    private fun isCommentable(
        project: Project,
        file: VirtualFile,
    ): Boolean = ReviewStore.getInstance(project).isAvailable && ReviewPaths.isCommentable(project, file)

    private fun commentInEditor(
        project: Project,
        editor: Editor,
        file: VirtualFile,
    ) {
        val path = ReviewPaths.relativePath(project, file) ?: return
        val (start, end) = commentedRange(editor)
        if (ReviewCommentEditing.isTooLarge(start, end)) {
            HintManager.getInstance().showErrorHint(editor, ReviewCommentEditing.tooLargeMessage)
            return
        }
        val endLine = editor.document.getLineNumber(end)
        val popup = ReviewCommentEditing.add(project, path, editor.document, start, end, ReviewCommentPopup.belowLine(editor, endLine))
        EditorPopupFollower.follow(editor, popup, end)
    }

    /** Selection offsets, or the caret line without its line break. */
    private fun commentedRange(editor: Editor): Pair<Int, Int> {
        val selection = editor.selectionModel
        if (selection.hasSelection()) return selection.selectionStart to selection.selectionEnd
        val line = editor.caretModel.logicalPosition.line
        return editor.document.getLineStartOffset(line) to editor.document.getLineEndOffset(line)
    }

    /** Comments on a [ReviewTarget]'s selection; the API checks the range and shows errors. */
    private fun commentOnTarget(
        project: Project,
        target: ReviewTarget,
        e: AnActionEvent,
    ) {
        val selection = target.selection() ?: return
        val location =
            target.popupLocation(selection.startOffset, selection.endOffset)
                ?: JBPopupFactory.getInstance().guessBestPopupLocation(e.dataContext)
        val popup =
            AgentReviewApi.getInstance(project).showAddCommentPopup(target.file, selection.startOffset, selection.endOffset, location)
                ?: return
        target.popupOpened(popup, selection.startOffset, selection.endOffset)
    }

    internal companion object {
        /**
         * Which editor to comment in. A [ReviewTarget] wins over a text editor: it is provided by
         * the focused non-text editor itself, while an EDITOR in the same data context may come from
         * further up (e.g. a hidden code editor tab of the same file).
         */
        fun commentSource(
            hasEditor: Boolean,
            hasTarget: Boolean,
        ): Source? =
            when {
                hasTarget -> Source.REVIEW_TARGET
                hasEditor -> Source.EDITOR
                else -> null
            }
    }
}
