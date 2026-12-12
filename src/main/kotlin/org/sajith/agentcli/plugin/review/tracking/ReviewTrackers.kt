package org.sajith.agentcli.plugin.review.tracking

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer

/**
 * Hands out one [DocumentReviewTracker] per [Document], shared by every view of that file
 * (docs/review_comments_markit_plan.md §4.1).
 *
 * A file can be shown by several views at once (two split code editors, or Markit plus its hidden
 * code editor tab). Sharing the tracker means the file is anchored once and every view draws the
 * same positions. Trackers are reference counted: each view acquires one with its own disposable,
 * and the tracker is disposed when the last view goes away.
 *
 * EDT only.
 */
@Service(Service.Level.PROJECT)
internal class ReviewTrackers(
    private val project: Project,
) : Disposable {
    /** A tracker and the number of views currently using it. */
    private class Shared(
        val tracker: DocumentReviewTracker,
        var users: Int,
    )

    private val shared = HashMap<Document, Shared>()

    /** Returns the tracker for [document], creating it if needed; released when [user] is disposed. */
    fun acquire(
        document: Document,
        user: Disposable,
    ): DocumentReviewTracker {
        val entry =
            shared.getOrPut(document) {
                val tracker = DocumentReviewTracker(project, document)
                Disposer.register(this, tracker)
                Shared(tracker, users = 0)
            }
        entry.users++
        Disposer.register(user) { release(document) }
        return entry.tracker
    }

    private fun release(document: Document) {
        val entry = shared[document] ?: return // already gone with the project
        entry.users--
        if (entry.users > 0) return
        shared.remove(document)
        Disposer.dispose(entry.tracker)
    }

    override fun dispose() {
        shared.clear() // the trackers themselves are disposed as children of this service
    }

    companion object {
        fun getInstance(project: Project): ReviewTrackers = project.getService(ReviewTrackers::class.java)
    }
}
