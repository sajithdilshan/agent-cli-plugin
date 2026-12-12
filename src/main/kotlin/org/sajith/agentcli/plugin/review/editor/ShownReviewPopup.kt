package org.sajith.agentcli.plugin.review.editor

import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.util.Disposer
import com.intellij.ui.awt.RelativePoint
import org.sajith.agentcli.plugin.api.AgentReviewPopup

/** A [ReviewCommentPopup] that is showing; [saveOrClose] saves the typed text if there is any. EDT only. */
internal class ShownReviewPopup(
    val popup: JBPopup,
    private val saveOrClose: () -> Unit,
) : AgentReviewPopup {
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
