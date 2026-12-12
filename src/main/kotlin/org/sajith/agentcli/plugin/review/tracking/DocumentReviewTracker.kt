package org.sajith.agentcli.plugin.review.tracking

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.RangeMarker
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.util.Alarm
import com.intellij.util.concurrency.AppExecutorUtil
import org.sajith.agentcli.plugin.review.Anchor
import org.sajith.agentcli.plugin.review.ContentHash
import org.sajith.agentcli.plugin.review.ReviewAnchorResolver
import org.sajith.agentcli.plugin.review.ReviewPaths
import org.sajith.agentcli.plugin.review.ReviewStore
import org.sajith.agentcli.plugin.review.editor.reviewRangeOf
import org.sajith.agentcli.plugin.review.model.ReviewComment

/**
 * Keeps the positions of one file's pending comments current while its [Document] changes
 * (docs/review_comments_markit_plan.md §4.1).
 *
 * Every view of the file (code editors, and later Markit) shares one tracker, handed out by
 * [ReviewTrackers], so a file is anchored once however many views show it. Views track nothing
 * themselves: they read [tracked] and redraw when a listener fires.
 *
 * - New comments, and all comments after the whole text was replaced (e.g. the agent rewrote the
 *   file on disk), are anchored with [ReviewAnchorResolver] and get a [RangeMarker] on the document.
 * - After edits (debounced) the current range, snippet and content hash are written back to the
 *   [ReviewStore], and comments whose markers were lost are anchored again.
 * - Orphaned state goes to [ReviewStore.updateOrphaned], so the Review view can show it.
 *
 * The file's path is looked up on every sync rather than stored, so renames and moves need no
 * special handling: [ReviewFileListener][org.sajith.agentcli.plugin.review.editor.ReviewFileListener]
 * updates the store, and the next sync finds the same comment ids under the new path.
 *
 * Threading: EDT only, except anchoring and hashing, which run in non-blocking read actions on a
 * pooled thread so large files never freeze the IDE.
 */
internal class DocumentReviewTracker(
    private val project: Project,
    private val document: Document,
) : Disposable {
    /** One comment's position in the current text. Offsets are 0-based, end exclusive. */
    data class Tracked(
        val comment: ReviewComment,
        val startOffset: Int,
        val endOffset: Int,
        /** The snippet wasn't found; both offsets are the start of the stored line. */
        val orphaned: Boolean,
    )

    /** A comment and the marker that follows it through edits. */
    private class Entry(
        var comment: ReviewComment,
        val marker: RangeMarker,
        val orphaned: Boolean,
    )

    private val store = ReviewStore.getInstance(project)
    private val entries = HashMap<String, Entry>()

    /** Comments being anchored in the background right now; avoids starting the same work twice. */
    private val anchoring = HashSet<String>()

    private val listeners = mutableListOf<() -> Unit>()
    private val rangeSyncAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)

    /** Set when the whole text was replaced (e.g. the agent rewrote the file on disk). */
    private var wholeTextReplaced = false

    /** Comments anchored so far, ordered by position. */
    val tracked: List<Tracked>
        get() =
            entries.values
                .filter { it.marker.isValid }
                .map { Tracked(it.comment, it.marker.startOffset, it.marker.endOffset, it.orphaned) }
                .sortedBy { it.startOffset }

    init {
        document.addDocumentListener(
            object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) {
                    if (entries.isEmpty()) return
                    if (event.isWholeTextReplaced) wholeTextReplaced = true
                    rangeSyncAlarm.cancelAllRequests()
                    rangeSyncAlarm.addRequest(::syncAfterEdit, RANGE_SYNC_DELAY_MS)
                }
            },
            this,
        )
        project.messageBus.connect(this).subscribe(
            ReviewStore.REVIEW_CHANGED_TOPIC,
            ReviewStore.ReviewChangeListener { sync() },
        )
        sync()
    }

    /** Calls [listener] (EDT) whenever [tracked] changed, until [disposable] is disposed. */
    fun addListener(
        listener: () -> Unit,
        disposable: Disposable,
    ) {
        listeners += listener
        Disposer.register(disposable) { listeners -= listener }
    }

    private fun notifyListeners() {
        listeners.toList().forEach { it() }
    }

    /** Brings the tracked comments in line with the store: drops removed ones, picks up text edits, anchors new ones. */
    private fun sync() {
        val comments = commentsOfFile()
        val byId = comments.associateBy { it.id }
        var changed = false

        // Gone from the store (deleted or submitted).
        for (id in entries.keys - byId.keys) {
            removeEntry(id)
            changed = true
        }

        // Keep the latest copy of each comment; only a text edit is visible to views.
        for (entry in entries.values) {
            val current = byId.getValue(entry.comment.id)
            if (current.text != entry.comment.text) changed = true
            entry.comment = current
        }

        if (changed) notifyListeners()
        anchor(comments.filter { it.id !in entries && it.id !in anchoring })
    }

    /** The store's pending comments for this document's file, under its current path. */
    private fun commentsOfFile(): List<ReviewComment> {
        val file = FileDocumentManager.getInstance().getFile(document) ?: return emptyList()
        val path = ReviewPaths.relativePath(project, file) ?: return emptyList()
        return store.commentsForFile(path)
    }

    /** Resolves [comments] against the current text in the background, then starts tracking them. */
    private fun anchor(comments: List<ReviewComment>) {
        if (comments.isEmpty()) return
        val ids = comments.map { it.id }
        anchoring += ids
        ReadAction
            .nonBlocking<ReviewAnchorResolver.Resolution> { ReviewAnchorResolver.resolveAll(document.immutableCharSequence, comments) }
            .expireWith(this)
            .finishOnUiThread(ModalityState.nonModal()) { resolution ->
                anchoring -= ids.toSet()
                applyAnchors(ids, resolution)
            }.submit(AppExecutorUtil.getAppExecutorService())
    }

    /**
     * Creates markers for freshly anchored comments and writes their current location back to the
     * store. Runs on the EDT; the non-blocking read action guarantees the document hasn't changed
     * since [resolution] was computed.
     */
    private fun applyAnchors(
        ids: List<String>,
        resolution: ReviewAnchorResolver.Resolution,
    ) {
        val pending = commentsOfFile().associateBy { it.id }
        val relocated = mutableListOf<ReviewComment>()
        val orphaned = mutableSetOf<String>()
        for (id in ids) {
            val comment = pending[id] ?: continue // deleted while we were anchoring
            if (id in entries) continue
            when (val anchor = resolution.anchors.getValue(id)) {
                is Anchor.Found -> {
                    addEntry(comment, anchor.startOffset, anchor.endOffset, orphaned = false)
                    val located = locate(comment, anchor.startOffset, anchor.endOffset, resolution.contentHash)
                    if (located != comment) relocated += located
                }
                is Anchor.Orphaned -> {
                    val lineStart = document.getLineStartOffset(anchor.line)
                    addEntry(comment, lineStart, lineStart, orphaned = true)
                    orphaned += id
                }
            }
        }
        store.updateOrphaned(ids, orphaned)
        store.updateAll(relocated)
        notifyListeners()
    }

    /**
     * After the user (or the agent) edited the document: re-anchor comments whose markers were
     * lost, tell views the positions moved, and save the tracked location of the rest.
     */
    private fun syncAfterEdit() {
        val reanchorEverything = wholeTextReplaced
        wholeTextReplaced = false
        val pending = commentsOfFile().associateBy { it.id }

        val lost =
            entries
                .filter { (_, entry) ->
                    val marker = entry.marker
                    reanchorEverything ||
                        isLost(marker.isValid, marker.startOffset, marker.endOffset, entry.orphaned, entry.comment.snippet)
                }.keys
                .toList()
        lost.forEach(::removeEntry)
        // A null hash forces a search by snippet instead of trusting the stored range.
        anchor(lost.mapNotNull { pending[it]?.copy(contentHash = null) })

        notifyListeners()
        writeBack(pending)
    }

    /** Saves the marker positions of all found comments to the store, if they differ from [pending]. */
    private fun writeBack(pending: Map<String, ReviewComment>) {
        val located =
            entries.values
                .filter { !it.orphaned }
                .mapNotNull { entry -> pending[entry.comment.id]?.let { it to entry.marker } }
        if (located.isEmpty()) return
        ReadAction
            .nonBlocking<List<ReviewComment>> {
                val hash = ContentHash.of(document.immutableCharSequence)
                located
                    .filter { (_, marker) -> marker.isValid }
                    .map { (comment, marker) -> locate(comment, marker.startOffset, marker.endOffset, hash) }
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
        val text = document.immutableCharSequence.subSequence(start, end).toString()
        return comment.copy(
            range = document.reviewRangeOf(start, end),
            snippet = text.ifEmpty { comment.snippet },
            contentHash = contentHash,
        )
    }

    private fun addEntry(
        comment: ReviewComment,
        start: Int,
        end: Int,
        orphaned: Boolean,
    ) {
        entries[comment.id] = Entry(comment, document.createRangeMarker(start, end), orphaned)
    }

    private fun removeEntry(id: String) {
        entries.remove(id)?.marker?.dispose()
    }

    override fun dispose() {
        entries.keys.toList().forEach(::removeEntry)
        listeners.clear()
    }

    internal companion object {
        private const val RANGE_SYNC_DELAY_MS = 500

        /**
         * True if a comment's marker no longer says where the comment is, so it must be found again
         * by snippet: the marker was invalidated, or its text was deleted (it collapsed to an empty
         * range although the comment was made on non-blank text). Orphaned comments sit on an empty
         * range on purpose, so they are never lost this way.
         */
        internal fun isLost(
            valid: Boolean,
            startOffset: Int,
            endOffset: Int,
            orphaned: Boolean,
            snippet: String,
        ): Boolean = !valid || (!orphaned && startOffset == endOffset && snippet.isNotBlank())
    }
}
