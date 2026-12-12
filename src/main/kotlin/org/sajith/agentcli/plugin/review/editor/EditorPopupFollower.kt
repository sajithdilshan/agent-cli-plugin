package org.sajith.agentcli.plugin.review.editor

import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.editor.event.VisibleAreaListener

/**
 * Keeps a comment popup in a code editor just below the commented text while the editor scrolls.
 * When that text scrolls out of view the popup is saved (if anything was typed) and closed, so it
 * never floats over unrelated code. EDT only.
 */
internal object EditorPopupFollower {
    /** Follows the line containing [anchorOffset] (tracked through edits) until [popup] closes. */
    fun follow(
        editor: Editor,
        popup: ShownReviewPopup,
        anchorOffset: Int,
    ) {
        val document = editor.document
        val anchor = document.createRangeMarker(anchorOffset, anchorOffset)
        val listener =
            VisibleAreaListener {
                if (!anchor.isValid) return@VisibleAreaListener popup.saveAndClose()
                val line = document.getLineNumber(anchor.startOffset)
                val lineTop = editor.logicalPositionToXY(LogicalPosition(line, 0)).y
                val visible = editor.scrollingModel.visibleArea
                if (isLineVisible(lineTop, editor.lineHeight, visible.y, visible.height)) {
                    popup.moveTo(ReviewCommentPopup.belowLine(editor, line))
                } else {
                    popup.saveAndClose()
                }
            }
        editor.scrollingModel.addVisibleAreaListener(listener, popup.popup)
        popup.whenClosed { anchor.dispose() }
    }

    /** True if any part of a line [lineTop, lineTop + lineHeight) lies in the visible band [visibleTop, visibleTop + visibleHeight). */
    fun isLineVisible(
        lineTop: Int,
        lineHeight: Int,
        visibleTop: Int,
        visibleHeight: Int,
    ): Boolean = lineTop + lineHeight > visibleTop && lineTop < visibleTop + visibleHeight
}
