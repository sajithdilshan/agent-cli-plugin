package org.sajith.agentcli.plugin.review.submit

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Computable
import com.intellij.openapi.vfs.VfsUtilCore
import org.sajith.agentcli.plugin.review.ReviewCommentsFormatter
import org.sajith.agentcli.plugin.review.ReviewDraft
import org.sajith.agentcli.plugin.review.ReviewPaths
import org.sajith.agentcli.plugin.review.ReviewPromptBuilder
import org.sajith.agentcli.plugin.review.ReviewStore
import org.sajith.agentcli.plugin.review.model.BatchComment
import org.sajith.agentcli.plugin.review.model.DeliveryMode
import org.sajith.agentcli.plugin.review.model.ReviewBatch
import org.sajith.agentcli.plugin.review.model.SessionRef
import org.sajith.agentcli.plugin.session.AgentCliSession
import org.sajith.agentcli.plugin.session.SessionManager
import org.sajith.agentcli.plugin.settings.AgentCliSettings
import org.sajith.agentcli.plugin.terminal.SessionTerminalRegistry
import java.time.Instant
import java.time.LocalDateTime

/**
 * Runs the Submit flow (docs/review_comments_plan.md §6.2):
 *
 * 1. Check the comments against the current file text and reserve a batch id (background).
 * 2. Show the Submit dialog, unless the user chose to skip the preview (EDT).
 * 3. Write the batch .json/.md and clear the submitted comments (background).
 * 4. Paste the prompt into the session and bring it to the front (EDT).
 */
class ReviewSubmitter(
    private val project: Project,
) {
    private val store = ReviewStore.getInstance(project)
    private val registry = SessionTerminalRegistry.getInstance(project)
    private val settings = AgentCliSettings.getInstance()

    /** The comments to send, labelled C1..Cn, and the id their batch will be saved under. */
    private class Draft(
        val batchId: String,
        val comments: List<BatchComment>,
    )

    /** Entry point; call on the EDT. */
    fun submit() {
        val pending = store.pendingComments
        if (pending.isEmpty()) return
        val choices = sessionChoices()
        if (choices.isEmpty()) {
            Messages.showInfoMessage(project, "Start an agent session first, then submit your comments.", "No Active Session")
            return
        }
        ApplicationManager.getApplication().executeOnPooledThread {
            val draft =
                try {
                    Draft(store.newBatchId(LocalDateTime.now()), ReviewDraft.labelledComments(pending, ::currentText))
                } catch (e: Exception) {
                    LOG.warn("[AgentCLI] Failed to prepare review comments", e)
                    notifyError("Couldn't prepare the review comments: ${e.message}")
                    return@executeOnPooledThread
                }
            ApplicationManager.getApplication().invokeLater({ confirmAndSend(draft, choices) }, project.disposed)
        }
    }

    private fun sessionChoices(): List<SessionChoice> =
        SessionManager.getInstance(project).sessions.mapNotNull { session ->
            registry.find(session.id)?.let { SessionChoice(session, it.supportsBracketedPaste) }
        }

    /** Current text of a commented file: the open document if there is one, else the file on disk. */
    private fun currentText(path: String): CharSequence? {
        val file = ReviewPaths.findFile(project, path) ?: return null
        val document = FileDocumentManager.getInstance().getCachedDocument(file)
        return if (document !=
            null
        ) {
            ApplicationManager.getApplication().runReadAction(Computable { document.immutableCharSequence })
        } else {
            VfsUtilCore.loadText(file)
        }
    }

    private fun confirmAndSend(
        draft: Draft,
        choices: List<SessionChoice>,
    ) {
        val lastActive = choices.firstOrNull { it.session.id == registry.lastActiveSessionId }
        val defaultChoice = lastActive ?: choices.first()
        val reviewFile = store.relativeMarkdownPath(draft.batchId)
        val inlineLength = ReviewCommentsFormatter.format(draft.comments).length

        fun preferredDelivery(choice: SessionChoice) =
            if (!choice.supportsBracketedPaste || inlineLength > settings.reviewInlineMaxChars) DeliveryMode.FILE else DeliveryMode.INLINE

        fun buildPrompt(mode: DeliveryMode) =
            ReviewPromptBuilder.buildPrompt(settings.reviewPromptTemplate, draft.comments, mode, reviewFile)

        // Skipping the preview is only safe when the target is obvious.
        if (settings.reviewSkipPreview && (choices.size == 1 || lastActive != null)) {
            val mode = preferredDelivery(defaultChoice)
            send(defaultChoice.session, mode, buildPrompt(mode), draft)
            return
        }
        val dialog = SubmitReviewDialog(project, choices, defaultChoice, draft.comments.size, ::preferredDelivery, ::buildPrompt)
        if (dialog.showAndGet()) send(dialog.selectedSession, dialog.selectedDelivery, dialog.prompt, draft)
    }

    private fun send(
        session: AgentCliSession,
        delivery: DeliveryMode,
        prompt: String,
        draft: Draft,
    ) {
        if (registry.find(session.id) == null) {
            notifyError("\"${session.name}\" was closed. Your comments were not sent.")
            return
        }
        val submittedAt = Instant.now().toString()
        val batch =
            ReviewBatch(
                id = draft.batchId,
                submittedAt = submittedAt,
                session = SessionRef(session.id, session.agentType.name, session.name, session.agentSessionId),
                deliveredVia = delivery,
                prompt = prompt,
                comments = draft.comments,
            )
        val markdown = ReviewPromptBuilder.buildReviewMarkdown(batch.id, submittedAt, session.name, draft.comments)

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                store.commitBatch(batch, markdown, settings.reviewHistoryLimit)
            } catch (e: Exception) {
                LOG.warn("[AgentCLI] Failed to save review ${batch.id}", e)
                notifyError("Couldn't save the review, so nothing was sent: ${e.message}")
                return@executeOnPooledThread
            }
            ApplicationManager.getApplication().invokeLater({ paste(session, prompt) }, project.disposed)
        }
    }

    private fun paste(
        session: AgentCliSession,
        prompt: String,
    ) {
        val terminal = registry.find(session.id)
        if (terminal == null) {
            notifyError("\"${session.name}\" was closed before the prompt could be sent. The comments are saved under Sent.")
            return
        }
        terminal.sendPrompt(prompt)
        SessionManager.getInstance(project).requestFocus(session)
    }

    private fun notifyError(message: String) {
        NotificationGroupManager
            .getInstance()
            .getNotificationGroup(NOTIFICATION_GROUP_ID)
            .createNotification("Review comments", message, NotificationType.ERROR)
            .notify(project)
    }

    private companion object {
        val LOG = Logger.getInstance(ReviewSubmitter::class.java)

        /** Declared in plugin.xml. */
        const val NOTIFICATION_GROUP_ID = "Agent CLI"
    }
}
