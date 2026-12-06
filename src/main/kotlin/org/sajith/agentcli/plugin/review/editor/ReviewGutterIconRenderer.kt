package org.sajith.agentcli.plugin.review.editor

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.util.text.StringUtil
import javax.swing.Icon

/** Gutter icon on the first commented line. Clicking it opens the comment for editing. */
class ReviewGutterIconRenderer(
    private val commentId: String,
    private val commentText: String,
    private val orphaned: Boolean,
    private val onClick: (commentId: String) -> Unit,
) : GutterIconRenderer() {
    override fun getIcon(): Icon = if (orphaned) AllIcons.General.Warning else AllIcons.General.Balloon

    override fun getTooltipText(): String {
        val prefix = if (orphaned) "Agent comment (commented text not found)" else "Agent comment"
        return "<html><b>$prefix</b><br>${StringUtil.escapeXmlEntities(commentText).replace("\n", "<br>")}</html>"
    }

    override fun isNavigateAction(): Boolean = true

    override fun getClickAction(): AnAction =
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = onClick(commentId)
        }

    override fun getAlignment(): Alignment = Alignment.RIGHT

    // GutterIconRenderer requires equals/hashCode so the gutter can tell renderers apart.
    override fun equals(other: Any?): Boolean =
        other is ReviewGutterIconRenderer && other.commentId == commentId && other.commentText == commentText && other.orphaned == orphaned

    override fun hashCode(): Int = commentId.hashCode()
}
