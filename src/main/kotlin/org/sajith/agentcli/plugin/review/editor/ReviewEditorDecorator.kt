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
import org.sajith.agentcli.plugin.review.ReviewPaths
import org.sajith.agentcli.plugin.review.ReviewStore
import java.time.Instant

/**
 * Attaches [EditorReviewDecorations] to every main editor showing a commentable project file, and
 * keeps them in sync with the [ReviewStore]. All methods run on the EDT.
 */
@Service(Service.Level.PROJECT)
class ReviewEditorDecorator(
    private val project: Project,
) : Disposable {
    private val store = ReviewStore.getInstance(project)
    private val decorations = HashMap<Editor, EditorReviewDecorations>()

    init {
        project.messageBus.connect(this).subscribe(
            ReviewStore.REVIEW_CHANGED_TOPIC,
            ReviewStore.ReviewChangeListener { decorations.values.forEach { it.sync() } },
        )
    }

    fun attach(editor: Editor) {
        if (editor.editorKind != EditorKind.MAIN_EDITOR || editor in decorations || !store.isAvailable) return
        val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return
        if (!ReviewPaths.isCommentable(project, file)) return
        val path = ReviewPaths.relativePath(project, file) ?: return
        val editorDecorations = EditorReviewDecorations(editor, path, store, ::editComment)
        Disposer.register(this, editorDecorations)
        decorations[editor] = editorDecorations
        editorDecorations.sync()
    }

    fun detach(editor: Editor) {
        decorations.remove(editor)?.let(Disposer::dispose)
    }

    /** Re-attaches all editors after files were renamed or moved, so they pick up the new paths. */
    fun reattachAll() {
        decorations.keys.toList().forEach { editor ->
            detach(editor)
            attach(editor)
        }
    }

    /** Opens the edit popup for a comment shown in [editor]. */
    fun editComment(
        editor: Editor,
        commentId: String,
    ) {
        val comment = store.find(commentId) ?: return
        val line = decorations[editor]?.endLineOf(commentId) ?: (comment.range.endLine - 1)
        ReviewCommentPopup.show(
            editor = editor,
            belowLine = line.coerceIn(0, maxOf(0, editor.document.lineCount - 1)),
            initialText = comment.text,
            onSave = { text -> store.update(comment.copy(text = text, updatedAt = Instant.now().toString())) },
            onDelete = { store.remove(commentId) },
        )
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
