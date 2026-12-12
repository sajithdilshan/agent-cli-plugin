package org.sajith.agentcli.plugin.api

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.awt.RelativePoint
import org.sajith.agentcli.plugin.review.ReviewCommentEditing
import org.sajith.agentcli.plugin.review.ReviewPaths
import org.sajith.agentcli.plugin.review.ReviewStore
import org.sajith.agentcli.plugin.review.tracking.ReviewTrackers

/**
 * Entry point for other plugins that want to show and add Agent CLI review comments in their own
 * editors (docs/review_comments_markit_plan.md §4.2). Agent CLI stays the single owner of review
 * data: callers draw what [track] returns and open popups through this class, and never touch
 * storage, anchoring or submit.
 *
 * Stable from Agent CLI 1.4.0; later versions only add to it (see api/README.md).
 * Get it with [AgentReviewApi.getInstance]. Call everything on the EDT.
 */
@Service(Service.Level.PROJECT)
class AgentReviewApi(
    private val project: Project,
) {
    /** False for files that can't be commented on (outside the project, binary, > 5 MB, under .agent-cli/). */
    fun isCommentable(file: VirtualFile): Boolean = ReviewStore.getInstance(project).isAvailable && ReviewPaths.isCommentable(project, file)

    /**
     * Starts tracking [document]'s comments for as long as [disposable] lives, and calls [onChange]
     * (EDT) whenever they change: added, removed, edited, moved or orphaned. Returns the handle to
     * read them with. A document shown in several views is tracked once and shared.
     */
    fun track(
        document: Document,
        disposable: Disposable,
        onChange: () -> Unit,
    ): TrackedReviewComments {
        val tracker = ReviewTrackers.getInstance(project).acquire(document, disposable)
        tracker.addListener(onChange, disposable)
        return object : TrackedReviewComments {
            override val comments: List<AgentReviewComment>
                get() = tracker.tracked.map { it.toApiComment() }
        }
    }

    /**
     * Opens the "Add Agent Comment" popup for [startOffset, endOffset) of [file]'s Document at
     * [location]. Shows an error instead if the file isn't commentable, the range is invalid, or it
     * covers more than 20,000 characters (and returns null). The returned popup can be moved to
     * follow the text while the view scrolls; see [AgentReviewPopup].
     */
    fun showAddCommentPopup(
        file: VirtualFile,
        startOffset: Int,
        endOffset: Int,
        location: RelativePoint,
    ): AgentReviewPopup? {
        val path = ReviewPaths.relativePath(project, file)
        val document = FileDocumentManager.getInstance().getDocument(file)
        if (path == null || document == null || !isCommentable(file)) {
            ReviewCommentEditing.showError("This file can't be commented on.", location)
            return null
        }
        if (!ReviewCommentEditing.isValidRange(startOffset, endOffset, document.textLength)) {
            LOG.warn("[AgentCLI] Ignoring comment request with invalid range [$startOffset, $endOffset) for ${file.name}")
            return null
        }
        if (ReviewCommentEditing.isTooLarge(startOffset, endOffset)) {
            ReviewCommentEditing.showError(ReviewCommentEditing.tooLargeMessage, location)
            return null
        }
        return ReviewCommentEditing.add(project, path, document, startOffset, endOffset, location)
    }

    /**
     * Opens the edit popup (Save / Cancel / Delete) for a pending comment at [location]; returns null
     * if the comment is gone. The popup closes by itself if the comment is deleted elsewhere.
     */
    fun showEditCommentPopup(
        commentId: String,
        location: RelativePoint,
    ): AgentReviewPopup? = ReviewCommentEditing.edit(project, commentId, location)

    companion object {
        private val LOG = Logger.getInstance(AgentReviewApi::class.java)

        fun getInstance(project: Project): AgentReviewApi = project.getService(AgentReviewApi::class.java)
    }
}
