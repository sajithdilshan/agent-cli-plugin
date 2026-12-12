package org.sajith.agentcli.plugin.review.editor

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import org.sajith.agentcli.plugin.review.ReviewCommentEditing
import org.sajith.agentcli.plugin.review.ReviewPaths
import org.sajith.agentcli.plugin.review.ReviewStore
import org.sajith.agentcli.plugin.review.tracking.DocumentReviewTracker
import org.sajith.agentcli.plugin.review.tracking.ReviewTrackers

/**
 * Attaches [EditorReviewDecorations] to every main editor showing a commentable project file. Each
 * one draws from the file's shared [DocumentReviewTracker], acquired from [ReviewTrackers]. All
 * methods run on the EDT.
 */
@Service(Service.Level.PROJECT)
class ReviewEditorDecorator(
    private val project: Project,
) : Disposable {
    private val store = ReviewStore.getInstance(project)
    private val decorations = HashMap<Editor, EditorReviewDecorations>()

    fun attach(editor: Editor) {
        if (editor.editorKind != EditorKind.MAIN_EDITOR || editor in decorations || !store.isAvailable) return
        val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return
        if (!ReviewPaths.isCommentable(project, file)) return
        val editorDecorations = EditorReviewDecorations(editor, ::editComment)
        Disposer.register(this, editorDecorations)
        decorations[editor] = editorDecorations
        editorDecorations.show(ReviewTrackers.getInstance(project).acquire(editor.document, editorDecorations))
    }

    fun detach(editor: Editor) {
        decorations.remove(editor)?.let(Disposer::dispose)
    }

    /** Opens the edit popup for a comment shown in [editor], just below the commented lines. */
    fun editComment(
        editor: Editor,
        commentId: String,
    ) {
        val comment = store.find(commentId) ?: return
        val line = decorations[editor]?.endLineOf(commentId) ?: (comment.range.endLine - 1)
        val anchorLine = line.coerceIn(0, maxOf(0, editor.document.lineCount - 1))
        val popup = ReviewCommentEditing.edit(project, commentId, ReviewCommentPopup.belowLine(editor, anchorLine)) ?: return
        EditorPopupFollower.follow(editor, popup, editor.document.getLineStartOffset(anchorLine))
    }

    override fun dispose() {
        decorations.clear() // the decorations themselves are disposed as children of this service
    }

    /** Registered in plugin.xml; forwards editor lifecycle events to the project's decorator. */
    class EditorListener : EditorFactoryListener {
        override fun editorCreated(event: EditorFactoryEvent) {
            val project = event.editor.project ?: return
            if (!project.isDisposed) getInstance(project).attach(event.editor)
        }

        override fun editorReleased(event: EditorFactoryEvent) {
            val project = event.editor.project ?: return
            if (!project.isDisposed) getInstance(project).detach(event.editor)
        }
    }

    companion object {
        fun getInstance(project: Project): ReviewEditorDecorator = project.getService(ReviewEditorDecorator::class.java)
    }
}
