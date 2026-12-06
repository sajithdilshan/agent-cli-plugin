package org.sajith.agentcli.plugin.review.editor

import com.intellij.icons.AllIcons
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorCustomElementRenderer
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.ui.JBColor
import com.intellij.util.ui.GraphicsUtil
import com.intellij.util.ui.JBValue
import java.awt.FontMetrics
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Rectangle
import javax.swing.Icon

/**
 * Draws a comment as a rounded box below the commented lines, aligned with the code's indentation:
 *
 * ```
 *     val x = compute()
 *     ╭──────────────────────────────╮
 *     │ 💬 Rename this to something  │
 *     │    more descriptive.         │
 *     ╰──────────────────────────────╯
 * ```
 */
class ReviewCommentInlayRenderer(
    val commentId: String,
    val text: String,
    val orphaned: Boolean,
) : EditorCustomElementRenderer {
    override fun calcWidthInPixels(inlay: Inlay<*>): Int = layout(inlay).let { it.indent + it.boxWidth }

    override fun calcHeightInPixels(inlay: Inlay<*>): Int = layout(inlay).boxHeight + MARGIN_BOTTOM.get()

    override fun paint(
        inlay: Inlay<*>,
        g: Graphics,
        targetRegion: Rectangle,
        textAttributes: TextAttributes,
    ) {
        val layout = layout(inlay)
        val g2 = g.create() as Graphics2D
        try {
            GraphicsUtil.setupAntialiasing(g2)
            val x = targetRegion.x + layout.indent
            val y = targetRegion.y
            val arc = ARC.get()
            g2.color = if (orphaned) ORPHANED_BACKGROUND else BACKGROUND
            g2.fillRoundRect(x, y, layout.boxWidth, layout.boxHeight, arc, arc)
            g2.color = if (orphaned) ORPHANED_BORDER else BORDER
            g2.drawRoundRect(x, y, layout.boxWidth - 1, layout.boxHeight - 1, arc, arc)

            val padding = PADDING.get()
            icon.paintIcon(inlay.editor.contentComponent, g2, x + padding, y + padding + (layout.lineHeight - icon.iconHeight) / 2)

            g2.font = layout.metrics.font
            g2.color = if (orphaned) JBColor.GRAY else inlay.editor.colorsScheme.defaultForeground
            val textX = x + padding + icon.iconWidth + ICON_GAP.get()
            layout.lines.forEachIndexed { index, line ->
                val baseline = y + padding + index * layout.lineHeight + layout.metrics.ascent
                g2.drawString(line, textX, baseline)
            }
        } finally {
            g2.dispose()
        }
    }

    private val icon: Icon get() = if (orphaned) AllIcons.General.Warning else AllIcons.General.Balloon

    private class Layout(
        val indent: Int,
        val boxWidth: Int,
        val boxHeight: Int,
        val lineHeight: Int,
        val lines: List<String>,
        val metrics: FontMetrics,
    )

    /** Cheap to recompute: comments are short, and the editor only asks on updates and repaints. */
    private fun layout(inlay: Inlay<*>): Layout {
        val editor = inlay.editor
        val metrics = editor.contentComponent.getFontMetrics(editor.colorsScheme.getFont(EditorFontType.PLAIN))
        val indent = indentOf(editor, inlay.offset)
        val padding = PADDING.get()
        val chrome = padding * 2 + icon.iconWidth + ICON_GAP.get()
        // Before the editor is laid out the visible width is 0; fall back to the maximum until the next resize.
        val editorWidth = editor.scrollingModel.visibleArea.width
        val visibleWidth = if (editorWidth > 0) editorWidth else MAX_BOX_WIDTH.get()
        val maxTextWidth = (minOf(visibleWidth, MAX_BOX_WIDTH.get()) - indent - chrome).coerceAtLeast(MIN_TEXT_WIDTH.get())
        val lines = wrap(text, metrics, maxTextWidth)
        val textWidth = lines.maxOfOrNull { metrics.stringWidth(it) } ?: 0
        val lineHeight = maxOf(metrics.height, icon.iconHeight)
        return Layout(
            indent = indent,
            boxWidth = chrome + textWidth,
            boxHeight = padding * 2 + lines.size * lineHeight,
            lineHeight = lineHeight,
            lines = lines,
            metrics = metrics,
        )
    }

    /** X position of the first non-blank character on the inlay's line. */
    private fun indentOf(
        editor: Editor,
        offset: Int,
    ): Int {
        val document = editor.document
        val line = document.getLineNumber(offset.coerceIn(0, document.textLength))
        val start = document.getLineStartOffset(line)
        val end = document.getLineEndOffset(line)
        val chars = document.immutableCharSequence
        var firstNonBlank = start
        while (firstNonBlank < end && chars[firstNonBlank].isWhitespace()) firstNonBlank++
        return editor.offsetToXY(firstNonBlank).x
    }

    companion object {
        // JBValue scales with the IDE zoom level each time get() is called.
        private val PADDING = JBValue.Float(6f)
        private val ICON_GAP = JBValue.Float(6f)
        private val ARC = JBValue.Float(10f)
        private val MARGIN_BOTTOM = JBValue.Float(4f)
        private val MAX_BOX_WIDTH = JBValue.Float(720f)
        private val MIN_TEXT_WIDTH = JBValue.Float(160f)

        private val BACKGROUND = JBColor(0xFFF6DD, 0x3B3523)
        private val BORDER = JBColor(0xE8CF8A, 0x6E5F33)
        private val ORPHANED_BACKGROUND = JBColor(0xF2F2F2, 0x2F3033)
        private val ORPHANED_BORDER = JBColor(0xD0D0D0, 0x4A4C50)

        /** Word-wraps [text] to [maxWidth] pixels, keeping the user's own line breaks. */
        internal fun wrap(
            text: String,
            metrics: FontMetrics,
            maxWidth: Int,
        ): List<String> =
            text.trim().lines().flatMap { paragraph ->
                if (paragraph.isBlank()) return@flatMap listOf("")
                val lines = mutableListOf<String>()
                var current = StringBuilder()
                for (word in paragraph.split(' ')) {
                    val candidate = if (current.isEmpty()) word else "$current $word"
                    if (current.isNotEmpty() && metrics.stringWidth(candidate) > maxWidth) {
                        lines += current.toString()
                        current = StringBuilder(word)
                    } else {
                        current = StringBuilder(candidate)
                    }
                }
                lines += current.toString()
                lines
            }
    }
}
