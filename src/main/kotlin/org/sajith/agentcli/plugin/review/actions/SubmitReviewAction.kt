package org.sajith.agentcli.plugin.review.actions

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import org.sajith.agentcli.plugin.review.ReviewStore
import org.sajith.agentcli.plugin.review.submit.ReviewSubmitter

/** "Submit Review Comments…": sends all pending comments to an agent session. */
class SubmitReviewAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val project = e.project
        val store = project?.let { ReviewStore.getInstance(it) }
        e.presentation.isVisible = store?.isAvailable == true
        e.presentation.isEnabled = store?.pendingComments?.isNotEmpty() == true
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        ReviewSubmitter(project).submit()
    }
}
