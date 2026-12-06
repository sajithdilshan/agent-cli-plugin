package org.sajith.agentcli.plugin.review.editor

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.event.EditorMouseEvent
import com.intellij.openapi.editor.event.EditorMouseListener
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import com.intellij.util.Alarm
import com.intellij.util.concurrency.AppExecutorUtil
import org.sajith.agentcli.plugin.review.Anchor
import org.sajith.agentcli.plugin.review.ContentHash
import org.sajith.agentcli.plugin.review.ReviewAnchorResolver
import org.sajith.agentcli.plugin.review.ReviewStore
import org.sajith.agentcli.plugin.review.model.ReviewComment
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent

/**
 * The comment decorations of one editor: a highlight, a gutter icon and an inlay per comment
 * (docs/review_comments_plan.md §5.2–5.3).
 *
 * The [ReviewStore] is the single source of truth; this class only mirrors it. [sync] is called
 * whenever the store changes and adds or removes decorations by diffing against what is shown.
 *
 * Threading: everything here runs on the EDT except the anchoring and hashing, which run in a
 * non-blocking read action on a pooled thread so large files never freeze the editor.
 */
internal class EditorReviewDecorations(
    private val editor: Editor,
    private val filePath: String,
    private val store: ReviewStore,
    private val onEditRequested: (editor: Editor, commentId: String) -> Unit,
) : Disposable {
    /** What is currently drawn for one comment. */
    private class Shown(
        val text: String,
        val orphaned: Boolean,
        val highlighter: RangeHighlighter,
        val inlay: Inlay<ReviewCommentInlayRenderer>?,
    )

    private val shown = HashMap<String, Shown>()

    /** Comments being anchored in the background right now; avoids starting the same work twice. */
    private val anchoring = HashSet<String>()

    private val rangeSyncAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)

    /** Set when the whole text was replaced (e.g. the agent rewrote the file on disk). */
    private var wholeTextReplaced = false

    init {
        editor.document.addDocumentListener(
            object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) {
                    if (shown.isEmpty()) return
                    if (event.isWholeTextReplaced) wholeTextReplaced = true
                    rangeSyncAlarm.cancelAllRequests()
                    rangeSyncAlarm.addRequest(::syncAfterEdit, RANGE_SYNC_DELAY_MS)
                }
            },
            this,
        )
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

    /** Brings the decorations in line with the store. */
    fun sync() {
        val comments = store.commentsForFile(filePath)
        val byId = comments.associateBy { it.id }
        val orphanedIds = store.orphanedIds

        // Gone from the store (deleted or submitted).
        (shown.keys - byId.keys).forEach(::removeDecoration)

        // Text edited, or orphaned state changed: redraw the inlay and gutter icon in place.
        for ((id, current) in shown.toList()) {
            val comment = byId.getValue(id)
            val orphaned = id in orphanedIds
            if (current.text != comment.text || current.orphaned != orphaned) {
                val start = current.highlighter.startOffset
                val end = current.highlighter.endOffset
                removeDecoration(id)
                addDecoration(comment, start, end, orphaned)
            }
        }

        // New comments (or ones whose markers were lost) need anchoring first.
        anchor(comments.filter { it.id !in shown && it.id !in anchoring })
    }

    /** Resolves [comments] against the current text in the background, then draws them. */
    private fun anchor(comments: List<ReviewComment>) {
        if (comments.isEmpty()) return
        val ids = comments.map { it.id }
        anchoring += ids
        val document = editor.document
        ReadAction
            .nonBlocking<ReviewAnchorResolver.Resolution> { ReviewAnchorResolver.resolveAll(document.immutableCharSequence, comments) }
            .expireWith(this)
            .finishOnUiThread(ModalityState.nonModal()) { resolution ->
                anchoring -= ids.toSet()
                applyAnchors(ids, resolution)
            }.submit(AppExecutorUtil.getAppExecutorService())
    }

    /**
     * Draws freshly anchored comments and writes their current location back to the store.
     * Runs on the EDT; the non-blocking read action guarantees the document hasn't changed since
     * [resolution] was computed.
     */
    private fun applyAnchors(
        ids: List<String>,
        resolution: ReviewAnchorResolver.Resolution,
    ) {
        val pending = store.commentsForFile(filePath).associateBy { it.id }
        val relocated = mutableListOf<ReviewComment>()
        val orphaned = mutableSetOf<String>()
        for (id in ids) {
            val comment = pending[id] ?: continue // deleted while we were anchoring
            if (id in shown) continue
            when (val anchor = resolution.anchors.getValue(id)) {
                is Anchor.Found -> {
                    addDecoration(comment, anchor.startOffset, anchor.endOffset, orphaned = false)
                    val located = locate(comment, anchor.startOffset, anchor.endOffset, resolution.contentHash)
                    if (located != comment) relocated += located
                }
                is Anchor.Orphaned -> {
                    val lineStart = editor.document.getLineStartOffset(anchor.line)
                    addDecoration(comment, lineStart, lineStart, orphaned = true)
                    orphaned += id
                }
            }
        }
        store.updateOrphaned(ids, orphaned)
        store.updateAll(relocated)
    }

    /**
     * After the user (or the agent) edited the document: re-anchor comments whose markers were
     * lost, and save the tracked location of the rest.
     */
    private fun syncAfterEdit() {
        if (editor.isDisposed) return
        val reanchorEverything = wholeTextReplaced
        wholeTextReplaced = false
        val pending = store.commentsForFile(filePath).associateBy { it.id }

        val lost =
            shown
                .filter { (id, decoration) ->
                    val highlighter = decoration.highlighter
                    val collapsed = highlighter.startOffset == highlighter.endOffset && pending[id]?.snippet?.isNotBlank() == true
                    reanchorEverything || !highlighter.isValid || (!decoration.orphaned && collapsed)
                }.keys
                .toList()
        lost.forEach(::removeDecoration)
        // A null hash forces a search by snippet instead of trusting the stored range.
        anchor(lost.mapNotNull { pending[it]?.copy(contentHash = null) })

        val tracked =
            shown
                .filterValues {
                    !it.orphaned
                }.mapNotNull { (id, decoration) -> pending[id]?.let { it to decoration.highlighter } }
        if (tracked.isEmpty()) return
        val document = editor.document
        ReadAction
            .nonBlocking<List<ReviewComment>> {
                val hash = ContentHash.of(document.immutableCharSequence)
                tracked
                    .filter { (_, highlighter) -> highlighter.isValid }
                    .map { (comment, highlighter) -> locate(comment, highlighter.startOffset, highlighter.endOffset, hash) }
                    .filter { it != pending[it.id] }
            }.expireWith(this)
            .finishOnUiThread(ModalityState.nonModal()) { store.updateAll(it) }
            .submit(AppExecutorUtil.getAppExecutorService())
    }

    /** [comment] with its range, snippet and hash taken from the current document. Needs read access. */
    private fun locate(
        comment: ReviewComment,
        start: Int,
        end: Int,
        contentHash: String,
    ): ReviewComment {
        val document = editor.document
        val text = document.immutableCharSequence.subSequence(start, end).toString()
        return comment.copy(
            range = document.reviewRangeOf(start, end),
            snippet = text.ifEmpty { comment.snippet },
            contentHash = contentHash,
        )
    }

    private fun addDecoration(
        comment: ReviewComment,
        start: Int,
        end: Int,
        orphaned: Boolean,
    ) {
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
        const val RANGE_SYNC_DELAY_MS = 500
        const val LAYER = HighlighterLayer.SELECTION - 1
        val HIGHLIGHT =
            TextAttributes().apply {
                backgroundColor = JBColor(0xFFF4D6, 0x3D3826)
            }
    }
}
