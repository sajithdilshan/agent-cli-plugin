package org.sajith.agentcli.plugin.toolwindow.review

import com.intellij.icons.AllIcons
import com.intellij.ide.util.treeView.TreeState
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.ui.JBColor
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.JBUI
import org.sajith.agentcli.plugin.review.ReviewPaths
import org.sajith.agentcli.plugin.review.ReviewStore
import java.awt.BorderLayout
import java.awt.Font
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath

/**
 * The "Review Comments" card of the sidebar (docs/review_comments_plan.md §7.2): pending comments grouped
 * by file, and submitted batches. Rebuilt from the [ReviewStore] on every change.
 */
class ReviewSidebarView(
    private val project: Project,
    parentDisposable: Disposable,
) : JPanel(BorderLayout()) {
    private val store = ReviewStore.getInstance(project)
    private val treeModel = DefaultTreeModel(DefaultMutableTreeNode())
    private val tree = Tree(treeModel)
    private val actions = ReviewNodeActions(project, ::selectedNodes)

    init {
        background = JBColor.PanelBackground
        add(createHeader(), BorderLayout.NORTH)
        add(ScrollPaneFactory.createScrollPane(tree, true), BorderLayout.CENTER)

        tree.apply {
            isRootVisible = false
            showsRootHandles = true
            cellRenderer = ReviewTreeCellRenderer()
            emptyText.text = "No comments yet"
            emptyText.appendSecondaryText(
                "Select code in an editor and choose Add Agent Comment",
                SimpleTextAttributes.GRAYED_ATTRIBUTES,
                null,
            )
        }
        tree.addMouseListener(
            object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    if (e.clickCount == 2 && e.button == MouseEvent.BUTTON1) actions.open()
                }
            },
        )
        tree.addKeyListener(
            object : KeyAdapter() {
                override fun keyPressed(e: KeyEvent) {
                    if (e.keyCode == KeyEvent.VK_ENTER) actions.open()
                }
            },
        )
        PopupHandler.installPopupMenu(tree, actions.contextMenu(), ActionPlaces.POPUP)

        project.messageBus
            .connect(parentDisposable)
            .subscribe(ReviewStore.REVIEW_CHANGED_TOPIC, ReviewStore.ReviewChangeListener { rebuild() })
        rebuild()
    }

    private fun createHeader(): JPanel {
        val title =
            JLabel("Review Comments").apply {
                font = font.deriveFont(Font.BOLD, JBUI.Fonts.smallFont().size2D)
                foreground = JBColor.GRAY
            }
        val group =
            DefaultActionGroup().apply {
                ActionManager.getInstance().getAction(SUBMIT_ACTION_ID)?.let(::add)
                add(MoreActions())
            }
        val toolbar = ActionManager.getInstance().createActionToolbar(ActionPlaces.TOOLWINDOW_CONTENT, group, true)
        toolbar.targetComponent = this
        return JPanel(BorderLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.empty(4, 8, 0, 4)
            add(title, BorderLayout.WEST)
            add(toolbar.component.apply { isOpaque = false }, BorderLayout.EAST)
        }
    }

    /** Rebuilds the tree, keeping the expansion of Sent batches and the selection. */
    private fun rebuild() {
        val state = TreeState.createOn(tree, treeModel.root as DefaultMutableTreeNode)
        val root =
            ReviewTreeModel.build(
                pending = store.pendingComments,
                orphanedIds = store.orphanedIds,
                sent = store.sentBatches,
                fileExists = { ReviewPaths.findFile(project, it) != null },
            )
        treeModel.setRoot(root)
        state.applyTo(tree, root)
        expandPending(root)
    }

    /** Pending comments are always fully visible; Sent stays as the user left it. */
    private fun expandPending(root: DefaultMutableTreeNode) {
        val pending =
            root
                .children()
                .asSequence()
                .filterIsInstance<DefaultMutableTreeNode>()
                .firstOrNull { it.userObject is ReviewNode.PendingHeader }
                ?: return
        tree.expandPath(TreePath(pending.path))
        pending
            .children()
            .asSequence()
            .filterIsInstance<DefaultMutableTreeNode>()
            .forEach { tree.expandPath(TreePath(it.path)) }
    }

    private fun selectedNodes(): List<ReviewNode> =
        tree.selectionPaths.orEmpty().mapNotNull { (it.lastPathComponent as? DefaultMutableTreeNode)?.userObject as? ReviewNode }

    /** The header's "⋯" menu. */
    private inner class MoreActions :
        DefaultActionGroup("More", true),
        DumbAware {
        init {
            templatePresentation.icon = AllIcons.Actions.More
            add(
                object : DumbAwareAction("Delete All Pending Comments") {
                    override fun actionPerformed(e: AnActionEvent) = actions.deleteAllPending()

                    override fun update(e: AnActionEvent) {
                        e.presentation.isEnabled = store.pendingComments.isNotEmpty()
                    }

                    override fun getActionUpdateThread() = ActionUpdateThread.EDT
                },
            )
        }
    }

    companion object {
        const val SUBMIT_ACTION_ID = "AgentCli.SubmitReview"
    }
}
