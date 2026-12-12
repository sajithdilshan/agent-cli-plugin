package org.sajith.agentcli.plugin.api

import com.intellij.ui.awt.RelativePoint

/**
 * An open Add / Edit comment popup, returned by [AgentReviewApi] and passed to
 * [ReviewTarget.popupOpened]. Lets the editor that opened it keep it next to the commented text
 * while the view scrolls. Part of the public API. EDT only.
 */
interface AgentReviewPopup {
    /** False once the popup was closed (saved, cancelled, deleted or [saveAndClose]d). */
    val isOpen: Boolean

    /** Moves the popup's top-left corner to [location], e.g. to follow the commented text while scrolling. */
    fun moveTo(location: RelativePoint)

    /**
     * Saves what was typed and closes the popup, as if Save were pressed; just closes it if the text
     * is empty or unchanged. Used when the commented text scrolls out of view.
     */
    fun saveAndClose()

    /** Calls [listener] once when the popup closes, however it was closed (immediately if it already is). */
    fun whenClosed(listener: () -> Unit)
}
