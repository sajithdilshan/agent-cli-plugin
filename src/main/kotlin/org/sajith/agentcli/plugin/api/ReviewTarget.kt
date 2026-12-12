package org.sajith.agentcli.plugin.api

import com.intellij.openapi.actionSystem.DataKey
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.awt.RelativePoint

/**
 * Lets the Add Agent Comment action work in file editors that aren't IntelliJ text editors
 * (e.g. Markit's rendered markdown view). Such an editor provides one through its data context
 * under [AgentReviewDataKeys.REVIEW_TARGET]; the action then comments on [selection] and opens
 * its popup at [popupLocation]. Part of the public API (see api/README.md). Called on the EDT.
 */
interface ReviewTarget {
    /** The file being edited; its Document must hold the same text the user sees. */
    val file: VirtualFile

    /**
     * The current selection as offsets in the file's Document (end exclusive), or the caret line
     * when nothing is selected; null if unknown. Implementations should make sure the Document is
     * up to date with the view before answering.
     */
    fun selection(): TextRange?

    /** Where to open the comment popup for [startOffset, endOffset); null lets the IDE choose. */
    fun popupLocation(
        startOffset: Int,
        endOffset: Int,
    ): RelativePoint?

    /**
     * Called after the Add Agent Comment action opened [popup] for [startOffset, endOffset), so the
     * editor can keep it next to the text while scrolling (and save-and-close it when the text
     * scrolls out of view). Does nothing by default.
     */
    fun popupOpened(
        popup: AgentReviewPopup,
        startOffset: Int,
        endOffset: Int,
    ) {
    }
}

/** Data keys of the public API. */
object AgentReviewDataKeys {
    /** Provided by non-text file editors that support review comments; see [ReviewTarget]. */
    @JvmField
    val REVIEW_TARGET: DataKey<ReviewTarget> = DataKey.create("AgentCli.ReviewTarget")
}
