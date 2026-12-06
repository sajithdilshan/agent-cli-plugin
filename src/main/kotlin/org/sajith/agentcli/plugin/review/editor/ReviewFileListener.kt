package org.sajith.agentcli.plugin.review.editor

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent
import org.sajith.agentcli.plugin.review.ReviewStore

/**
 * Keeps comment paths correct when files or directories are renamed or moved
 * (docs/review_comments_plan.md §5.4). Deleted files need nothing here: their comments stay pending and
 * show as orphaned in the Review view.
 */
class ReviewFileListener(
    private val project: Project,
) : BulkFileListener {
    override fun after(events: List<VFileEvent>) {
        // Don't create the store just for VFS traffic; if it doesn't exist, no comments are loaded.
        val store = project.getServiceIfCreated(ReviewStore::class.java) ?: return
        val basePath = project.basePath ?: return
        if (store.pendingComments.isEmpty()) return

        val renames =
            events
                .mapNotNull { event ->
                    when {
                        event is VFileMoveEvent -> event.oldPath to event.newPath
                        event is VFilePropertyChangeEvent && event.propertyName == VirtualFile.PROP_NAME -> event.oldPath to event.newPath
                        else -> null
                    }
                }.mapNotNull { (oldPath, newPath) ->
                    val oldRelative = relativeTo(basePath, oldPath)
                    val newRelative = relativeTo(basePath, newPath)
                    if (oldRelative != null && newRelative != null) oldRelative to newRelative else null
                }
        if (renames.isEmpty()) return

        val moved =
            store.pendingComments.mapNotNull { comment ->
                val newPath = renames.firstNotNullOfOrNull { (from, to) -> renamed(comment.file, from, to) }
                newPath?.let { comment.copy(file = it) }
            }
        if (moved.isEmpty()) return
        store.updateAll(moved)
        ApplicationManager.getApplication().invokeLater(
            { ReviewEditorDecorator.getInstance(project).reattachAll() },
            project.disposed,
        )
    }

    internal companion object {
        internal fun relativeTo(
            basePath: String,
            path: String,
        ): String? = path.removePrefix("$basePath/").takeIf { it != path }

        /** New path of [file] if it is [from] itself or lives inside the directory [from]. */
        internal fun renamed(
            file: String,
            from: String,
            to: String,
        ): String? =
            when {
                file == from -> to
                file.startsWith("$from/") -> to + file.removePrefix(from)
                else -> null
            }
    }
}
