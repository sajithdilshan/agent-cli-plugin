package org.sajith.agentcli.plugin.review.editor

import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.util.Disposer
import com.intellij.ui.awt.RelativePoint
import org.sajith.agentcli.plugin.api.AgentReviewPopup

/** A [ReviewCommentPopup] that is showing; [saveOrClose] saves changed text, [discard] throws it away. EDT only. */
internal class ShownReviewPopup(
    val popup: JBPopup,
    private val saveOrClose: () -> Unit,
    private val discard: () -> Unit,
) : AgentReviewPopup {
    /** Closes without saving (e.g. the comment was deleted elsewhere). */
    fun discardAndClose() {
        if (isOpen) discard()
    }

    override val isOpen: Boolean get() = popup.isVisible && !popup.isDisposed

    override fun moveTo(location: RelativePoint) {
        if (isOpen) popup.setLocation(location.screenPoint)
    }

    override fun saveAndClose() {
        if (isOpen) saveOrClose()
    }

    override fun whenClosed(listener: () -> Unit) {
        if (popup.isDisposed) listener() else Disposer.register(popup) { listener() }
    }
}
