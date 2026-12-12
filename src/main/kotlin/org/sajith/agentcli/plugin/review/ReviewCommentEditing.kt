package org.sajith.agentcli.plugin.review

import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.MessageType
import com.intellij.openapi.ui.popup.Balloon
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.awt.RelativePoint
import org.sajith.agentcli.plugin.review.editor.ReviewCommentPopup
import org.sajith.agentcli.plugin.review.editor.ShownReviewPopup
import org.sajith.agentcli.plugin.review.editor.reviewRangeOf
import org.sajith.agentcli.plugin.review.model.ReviewComment
import java.time.Instant
import java.util.UUID

/**
 * Adding and editing a comment through [ReviewCommentPopup], shared by every place that offers it:
 * the Add Agent Comment action (code editor or another plugin's [org.sajith.agentcli.plugin.api.ReviewTarget]),
 * clicks on drawn comments, the Review view and the public API. Callers only supply where the
 * popup goes. EDT only.
 */
internal object ReviewCommentEditing {
    /** Longest text a single comment may cover. */
    const val MAX_SELECTION_LENGTH = 20_000

    val tooLargeMessage = "Selection is too large to comment on (max ${"%,d".format(MAX_SELECTION_LENGTH)} characters)."

    fun isTooLarge(
        startOffset: Int,
        endOffset: Int,
    ): Boolean = endOffset - startOffset > MAX_SELECTION_LENGTH

    /** True if [startOffset, endOffset) lies within a text of [textLength] characters. */
    fun isValidRange(
        startOffset: Int,
        endOffset: Int,
        textLength: Int,
    ): Boolean = startOffset in 0..endOffset && endOffset <= textLength

    /**
     * Opens the Add popup for [startOffset, endOffset) of [document] and, on Save, adds a comment for
     * the file at project-relative [path]. The range and snippet are taken now, when the popup opens.
     */
    fun add(
        project: Project,
        path: String,
        document: Document,
        startOffset: Int,
        endOffset: Int,
        location: RelativePoint,
    ): ShownReviewPopup {
        val snippet = document.immutableCharSequence.subSequence(startOffset, endOffset).toString()
        val range = document.reviewRangeOf(startOffset, endOffset)
        return ReviewCommentPopup.show(location, initialText = "", onSave = { text ->
            val now = Instant.now().toString()
            // contentHash is filled in by the document's tracker once it has anchored the comment.
            val comment = ReviewComment(UUID.randomUUID().toString(), path, range, snippet, null, text, now, now)
            ReviewStore.getInstance(project).add(comment)
        })
    }

    /**
     * Opens the Edit popup (Save / Cancel / Delete) for a pending comment; no-op if it's gone. The
     * popup closes by itself if the comment is deleted or submitted elsewhere while it is open
     * (e.g. from the Review view), so Save can't silently write to a comment that no longer exists.
     */
    fun edit(
        project: Project,
        commentId: String,
        location: RelativePoint,
    ): ShownReviewPopup? {
        val store = ReviewStore.getInstance(project)
        val comment = store.find(commentId) ?: return null
        val popup =
            ReviewCommentPopup.show(
                location,
                initialText = comment.text,
                onSave = { text -> store.update(comment.copy(text = text, updatedAt = Instant.now().toString())) },
                onDelete = { store.remove(commentId) },
            )
        // The connection lives as long as the popup (popups are disposed when they close).
        project.messageBus.connect(popup.popup).subscribe(
            ReviewStore.REVIEW_CHANGED_TOPIC,
            // Closing this way must not save: the comment is gone.
            ReviewStore.ReviewChangeListener { if (store.find(commentId) == null) popup.discardAndClose() },
        )
        return popup
    }

    /** Shows [message] as an error balloon at [location], for views that aren't code editors. */
    fun showError(
        message: String,
        location: RelativePoint,
    ) {
        JBPopupFactory
            .getInstance()
            .createHtmlTextBalloonBuilder(message, MessageType.ERROR, null)
            .setFadeoutTime(ERROR_FADEOUT_MS)
            .createBalloon()
            .show(location, Balloon.Position.above)
    }

    private const val ERROR_FADEOUT_MS = 5_000L
}
