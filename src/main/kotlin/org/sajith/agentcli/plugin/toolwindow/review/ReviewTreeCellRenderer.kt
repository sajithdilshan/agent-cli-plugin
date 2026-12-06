package org.sajith.agentcli.plugin.toolwindow.review

import com.intellij.icons.AllIcons
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.SimpleTextAttributes
import org.sajith.agentcli.plugin.review.model.ReviewRange
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.swing.JTree
import javax.swing.tree.DefaultMutableTreeNode

/** Renders [ReviewNode] rows: bold section headers, file rows with file-type icons, one-line comment previews. */
class ReviewTreeCellRenderer : ColoredTreeCellRenderer() {
    override fun customizeCellRenderer(
        tree: JTree,
        value: Any?,
        selected: Boolean,
        expanded: Boolean,
        leaf: Boolean,
        row: Int,
        hasFocus: Boolean,
    ) {
        when (val node = (value as? DefaultMutableTreeNode)?.userObject as? ReviewNode) {
            is ReviewNode.PendingHeader -> header("Pending", node.count)
            is ReviewNode.SentHeader -> header("Sent", node.count)
            is ReviewNode.File -> {
                val name = node.path.substringAfterLast('/')
                icon = FileTypeManager.getInstance().getFileTypeByFileName(name).icon
                append(name)
                val directory = node.path.substringBeforeLast('/', "")
                if (directory.isNotEmpty()) append("  $directory", SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
                if (!node.exists) append("  (deleted)", SimpleTextAttributes.ERROR_ATTRIBUTES)
            }
            is ReviewNode.PendingComment -> {
                icon = if (node.orphaned) AllIcons.General.Warning else null
                append(lines(node.comment.range), SimpleTextAttributes.GRAYED_ATTRIBUTES)
                append("  ")
                append(preview(node.comment.text))
                if (node.orphaned) append("  (not found)", SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES)
                toolTipText = node.comment.text
            }
            is ReviewNode.Batch -> {
                icon = AllIcons.Vcs.History
                val count = node.batch.comments.size
                append(formatTime(node.batch.submittedAt))
                append(" · ${node.batch.session.name}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                append(" · $count ${if (count == 1) "comment" else "comments"}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            }
            is ReviewNode.SentComment -> {
                append(node.comment.label, SimpleTextAttributes.GRAYED_ATTRIBUTES)
                append(
                    "  ${node.comment.file.substringAfterLast('/')}:${node.comment.range.startLine}",
                    SimpleTextAttributes.GRAYED_ATTRIBUTES,
                )
                append("  ")
                append(preview(node.comment.text))
                toolTipText = node.comment.text
            }
            null -> Unit
        }
    }

    private fun header(
        title: String,
        count: Int,
    ) {
        append(title, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
        append(" ($count)", SimpleTextAttributes.GRAYED_ATTRIBUTES)
    }

    private companion object {
        const val PREVIEW_LENGTH = 80
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.getDefault())

        fun lines(range: ReviewRange): String {
            val multiLine = range.endLine > range.startLine
            return if (multiLine) "L${range.startLine}–${range.endLine}" else "L${range.startLine}"
        }

        /** First line of the comment, shortened for a single tree row. */
        fun preview(text: String): String {
            val firstLine = text.trim().lineSequence().first()
            return if (firstLine.length > PREVIEW_LENGTH) firstLine.take(PREVIEW_LENGTH - 1) + "…" else firstLine
        }

        fun formatTime(isoInstant: String): String =
            runCatching { TIME_FORMAT.format(Instant.parse(isoInstant).atZone(ZoneId.systemDefault())) }.getOrDefault(isoInstant)
    }
}
