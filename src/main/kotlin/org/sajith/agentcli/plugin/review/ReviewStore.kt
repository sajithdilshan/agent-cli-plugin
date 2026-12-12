package org.sajith.agentcli.plugin.review

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.util.Alarm
import com.intellij.util.messages.Topic
import org.sajith.agentcli.plugin.review.model.ReviewBatch
import org.sajith.agentcli.plugin.review.model.ReviewComment
import org.sajith.agentcli.plugin.review.storage.ReviewFiles
import java.nio.file.Path
import java.time.LocalDateTime

/**
 * Holds the project's review comments and keeps them in sync with .agent-cli/review/.
 *
 * - State lives in memory as immutable lists, so any thread can read [pendingComments] and
 *   [sentBatches] cheaply.
 * - Mutations replace the list under [lock] and schedule a debounced write of pending.json on a
 *   pooled thread. Disk I/O never happens on the EDT, apart from the final flush on project close.
 * - Every change is announced on [REVIEW_CHANGED_TOPIC], always on the EDT.
 */
@Service(Service.Level.PROJECT)
class ReviewStore(
    private val project: Project,
) : Disposable {
    private val files: ReviewFiles? = project.basePath?.let { ReviewFiles(Path.of(it, ".agent-cli")) }
    private val lock = Any()
    private val saveAlarm = Alarm(Alarm.ThreadToUse.POOLED_THREAD, this)

    @Volatile private var pending: List<ReviewComment> = emptyList()

    @Volatile private var sent: List<ReviewBatch> = emptyList()

    @Volatile private var dirty = false

    /** Comments whose text couldn't be found in their (open) file. Not persisted; recomputed on open. */
    @Volatile private var orphaned: Set<String> = emptySet()

    /** False for projects without a base directory (e.g. the default project); the feature is off there. */
    val isAvailable: Boolean get() = files != null

    val pendingComments: List<ReviewComment> get() = pending

    /** Newest first. */
    val sentBatches: List<ReviewBatch> get() = sent

    init {
        if (files != null) ApplicationManager.getApplication().executeOnPooledThread { loadFromDisk(files) }
    }

    /** Ids of pending comments currently known to be orphaned. */
    val orphanedIds: Set<String> get() = orphaned

    fun commentsForFile(path: String): List<ReviewComment> = pending.filter { it.file == path }

    fun find(id: String): ReviewComment? = pending.firstOrNull { it.id == id }

    fun add(comment: ReviewComment) = updatePending { it + comment }

    /** Replaces the comment with the same id; no-op if it's gone. */
    fun update(comment: ReviewComment) = updatePending { list -> list.map { if (it.id == comment.id) comment else it } }

    /** Replaces several comments at once (e.g. new ranges after an edit) with a single notification. */
    fun updateAll(changed: Collection<ReviewComment>) {
        if (changed.isEmpty()) return
        val byId = changed.associateBy { it.id }
        updatePending { list -> list.map { byId[it.id] ?: it } }
    }

    /**
     * Records the anchoring result for [resolvedIds]: those in [nowOrphaned] are orphaned, the rest
     * are not. Notifies listeners only if something changed.
     */
    fun updateOrphaned(
        resolvedIds: Collection<String>,
        nowOrphaned: Set<String>,
    ) {
        val changed =
            synchronized(lock) {
                val updated = orphaned - resolvedIds.toSet() + nowOrphaned
                (updated != orphaned).also { orphaned = updated }
            }
        if (changed) fireChanged()
    }

    fun remove(id: String) = updatePending { list -> list.filterNot { it.id == id } }

    /** Removes several comments with a single notification (e.g. a multi-selection in the Review view). */
    fun removeAll(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val toRemove = ids.toSet()
        updatePending { list -> list.filterNot { it.id in toRemove } }
    }

    fun removeAll() = updatePending { emptyList() }

    /**
     * Records a submitted batch: writes <id>.json and <id>.md, removes the submitted comments from
     * pending, and prunes old batches. Blocking; call from a background thread. Throws on I/O
     * failure, in which case nothing is cleared.
     */
    fun commitBatch(
        batch: ReviewBatch,
        markdown: String,
        historyLimit: Int,
    ) {
        ApplicationManager.getApplication().assertIsNonDispatchThread()
        val files = files ?: error("Review store is not available for this project")
        files.writeBatch(batch, markdown)
        val submittedIds = batch.comments.map { it.id }.toSet()
        synchronized(lock) {
            pending = pending.filterNot { it.id in submittedIds }
            dirty = true
        }
        saveNow(files)
        val deleted = files.applyRetention(historyLimit).toSet()
        synchronized(lock) { sent = (listOf(batch) + sent).filterNot { it.id in deleted } }
        fireChanged()
    }

    /** Deletes a sent batch from disk and history. Blocking; call from a background thread. */
    fun deleteBatch(batchId: String) {
        ApplicationManager.getApplication().assertIsNonDispatchThread()
        files?.deleteBatch(batchId)
        synchronized(lock) { sent = sent.filterNot { it.id == batchId } }
        fireChanged()
    }

    /** A new, unused batch id. Blocking (checks the disk). */
    fun newBatchId(now: LocalDateTime): String = files?.newBatchId(now) ?: error("Review store is not available")

    /** Project-relative path of the review .md for [batchId], e.g. ".agent-cli/review/<id>.md". */
    fun relativeMarkdownPath(batchId: String): String = ".agent-cli/review/$batchId.md"

    fun markdownPath(batchId: String): Path? = files?.markdownPath(batchId)

    private fun updatePending(change: (List<ReviewComment>) -> List<ReviewComment>) {
        synchronized(lock) {
            pending = change(pending)
            dirty = true
        }
        saveAlarm.cancelAllRequests()
        saveAlarm.addRequest({ files?.let(::saveNow) }, SAVE_DELAY_MS)
        fireChanged()
    }

    private fun loadFromDisk(files: ReviewFiles) {
        val loadedPending = files.readPending()
        val loadedBatches = files.readBatches()
        synchronized(lock) {
            // Comments added before loading finished are kept; loaded ones with the same id lose.
            val addedMeanwhile = pending.map { it.id }.toSet()
            pending = loadedPending.filterNot { it.id in addedMeanwhile } + pending
            sent = loadedBatches
        }
        LOG.info("[AgentCLI] Review store loaded: ${loadedPending.size} pending, ${loadedBatches.size} sent")
        fireChanged()
    }

    private fun saveNow(files: ReviewFiles) {
        val snapshot =
            synchronized(lock) {
                if (!dirty) return
                dirty = false
                pending
            }
        try {
            files.writePending(snapshot)
        } catch (e: Exception) {
            LOG.warn("[AgentCLI] Failed to save pending review comments", e)
            synchronized(lock) { dirty = true }
        }
    }

    private fun fireChanged() {
        ApplicationManager.getApplication().invokeLater(
            { project.messageBus.syncPublisher(REVIEW_CHANGED_TOPIC).reviewChanged() },
            project.disposed,
        )
    }

    override fun dispose() {
        // Last chance to persist edits made within the debounce window.
        files?.let(::saveNow)
    }

    fun interface ReviewChangeListener {
        /** Called on the EDT after pending comments or sent batches changed. Read the new state from the store. */
        fun reviewChanged()
    }

    companion object {
        private const val SAVE_DELAY_MS = 500
        private val LOG = Logger.getInstance(ReviewStore::class.java)

        val REVIEW_CHANGED_TOPIC: Topic<ReviewChangeListener> =
            Topic.create("AgentCLI.ReviewChanged", ReviewChangeListener::class.java)

        fun getInstance(project: Project): ReviewStore = project.getService(ReviewStore::class.java)
    }
}
