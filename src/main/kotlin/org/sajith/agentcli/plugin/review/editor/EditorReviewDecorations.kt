package org.sajith.agentcli.plugin.review.editor

import com.intellij.openapi.Disposable
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.event.EditorMouseEvent
import com.intellij.openapi.editor.event.EditorMouseListener
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import org.sajith.agentcli.plugin.review.tracking.DocumentReviewTracker
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent

/**
 * The comment decorations of one editor: a highlight, a gutter icon and an inlay per comment
 * (docs/review_comments_plan.md §5.2–5.3).
 *
 * Only draws: positions come from the file's shared [DocumentReviewTracker]
 * (docs/review_comments_markit_plan.md §4.1). When the tracker reports a change, [redraw] diffs
 * against what is shown and redraws only the comments that changed. Between reports the
 * highlighters move with the text by themselves, exactly like the tracker's markers.
 *
 * EDT only.
 */
internal class EditorReviewDecorations(
    private val editor: Editor,
    private val onEditRequested: (editor: Editor, commentId: String) -> Unit,
) : Disposable {
    /** What is currently drawn for one comment. */
    private class Shown(
        val text: String,
        val orphaned: Boolean,
        val highlighter: RangeHighlighter,
        val inlay: Inlay<ReviewCommentInlayRenderer>?,
    ) {
        /** What this shows, or null if the highlighter was invalidated and must be redrawn. */
        fun drawn(): DecorationDiff.Drawn? =
            if (highlighter.isValid) DecorationDiff.Drawn(text, orphaned, highlighter.startOffset, highlighter.endOffset) else null
    }

    private val shown = HashMap<String, Shown>()
    private var tracker: DocumentReviewTracker? = null

    init {
        editor.addEditorMouseListener(
            object : EditorMouseListener {
                override fun mouseClicked(event: EditorMouseEvent) {
                    val renderer = editor.inlayModel.getElementAt(event.mouseEvent.point)?.renderer
                    if (renderer is ReviewCommentInlayRenderer) {
                        event.consume()
                        onEditRequested(editor, renderer.commentId)
                    }
                }
            },
            this,
        )
        // Comment boxes wrap to the editor width, so re-measure them when the editor is resized.
        val resizeListener =
            object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) {
                    shown.values.forEach { it.inlay?.update() }
                }
            }
        editor.component.addComponentListener(resizeListener)
        Disposer.register(this) { editor.component.removeComponentListener(resizeListener) }
    }

    /** Starts drawing [tracker]'s comments. Called once, right after construction. */
    fun show(tracker: DocumentReviewTracker) {
        this.tracker = tracker
        tracker.addListener(::redraw, this)
        redraw()
    }

    /** Brings the decorations in line with the tracker, redrawing only comments that changed. */
    private fun redraw() {
        val current = tracker?.tracked ?: return
        val plan = DecorationDiff.plan(shown.mapValues { (_, decoration) -> decoration.drawn() }, current)
        plan.remove.forEach(::removeDecoration)
        for (item in plan.draw) {
            removeDecoration(item.comment.id)
            addDecoration(item)
        }
    }

    private fun addDecoration(item: DocumentReviewTracker.Tracked) {
        val comment = item.comment
        val start = item.startOffset
        val end = item.endOffset
        val orphaned = item.orphaned
        val document = editor.document
        val markup = editor.markupModel
        val highlighter =
            if (orphaned || start == end) {
                markup.addRangeHighlighter(start, end, LAYER, null, HighlighterTargetArea.LINES_IN_RANGE)
            } else {
                markup.addRangeHighlighter(start, end, LAYER, HIGHLIGHT, HighlighterTargetArea.EXACT_RANGE)
            }
        highlighter.gutterIconRenderer = ReviewGutterIconRenderer(comment.id, comment.text, orphaned) { onEditRequested(editor, it) }

        // A selection of whole lines ends at the start of the next line; the comment belongs above that.
        val lastOffset = if (end > start && end == document.getLineStartOffset(document.getLineNumber(end))) end - 1 else end
        val inlayOffset = document.getLineEndOffset(document.getLineNumber(lastOffset))
        val renderer = ReviewCommentInlayRenderer(comment.id, comment.text, orphaned)
        val inlay = editor.inlayModel.addBlockElement(inlayOffset, true, false, 0, renderer)
        shown[comment.id] = Shown(comment.text, orphaned, highlighter, inlay)
    }

    private fun removeDecoration(id: String) {
        val decoration = shown.remove(id) ?: return
        editor.markupModel.removeHighlighter(decoration.highlighter)
        decoration.inlay?.let(Disposer::dispose)
    }

    /** Last known location of a comment in this editor, for positioning the edit popup. */
    fun endLineOf(commentId: String): Int? =
        shown[commentId]?.highlighter?.takeIf { it.isValid }?.let { editor.document.getLineNumber(it.endOffset) }

    override fun dispose() {
        shown.keys.toList().forEach(::removeDecoration)
    }

    private companion object {
        private const val LAYER = HighlighterLayer.SELECTION - 1
        private val HIGHLIGHT =
            TextAttributes().apply {
                backgroundColor = JBColor(0xFFF4D6, 0x3D3826)
            }
    }
}
