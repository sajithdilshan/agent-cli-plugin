package org.sajith.agentcli.plugin.review.editor

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonShortcuts
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.SystemInfo
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.Point
import javax.swing.JButton
import javax.swing.JPanel

/**
 * Small popup for writing or editing a comment: a text area plus Save / Cancel (and Delete when
 * editing). Ctrl+Enter (⌘↩ on macOS) saves, Esc cancels.
 *
 * It only needs a screen location, so any view can open it: the code editor uses [belowLine],
 * other editors (e.g. Markit) pass a point next to the commented text.
 */
internal object ReviewCommentPopup {
    /** Shows the popup and returns a handle to move or save-and-close it; the popup is disposed when it closes. */
    fun show(
        /** Where the popup's top-left corner goes. */
        location: RelativePoint,
        initialText: String,
        onSave: (String) -> Unit,
        onDelete: (() -> Unit)? = null,
    ): ShownReviewPopup {
        val textArea =
            JBTextArea(initialText, 5, 50).apply {
                lineWrap = true
                wrapStyleWord = true
                font = UIUtil.getLabelFont()
                border = JBUI.Borders.empty(6)
            }
        lateinit var popup: JBPopup

        fun save() {
            val text = textArea.text.trim()
            if (text.isEmpty()) return
            popup.closeOk(null)
            onSave(text)
        }

        val saveButton = JButton("Save").apply { addActionListener { save() } }
        val cancelButton = JButton("Cancel").apply { addActionListener { popup.cancel() } }
        val buttons =
            JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0)).apply {
                if (onDelete != null) {
                    add(
                        JButton("Delete").apply {
                            addActionListener {
                                popup.cancel()
                                onDelete()
                            }
                        },
                    )
                }
                add(cancelButton)
                add(saveButton)
            }
        val hint =
            JBLabel(if (SystemInfo.isMac) "⌘↩ to save" else "Ctrl+Enter to save").apply {
                foreground =
                    UIUtil.getContextHelpForeground()
            }
        val panel =
            JPanel(BorderLayout(0, JBUI.scale(6))).apply {
                border = JBUI.Borders.empty(8)
                add(JBScrollPane(textArea), BorderLayout.CENTER)
                add(
                    JPanel(BorderLayout()).apply {
                        add(hint, BorderLayout.WEST)
                        add(buttons, BorderLayout.EAST)
                    },
                    BorderLayout.SOUTH,
                )
            }

        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = save()

            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        }.registerCustomShortcutSet(CommonShortcuts.getCtrlEnter(), textArea)

        popup =
            JBPopupFactory
                .getInstance()
                .createComponentPopupBuilder(panel, textArea)
                .setTitle(if (onDelete == null) "Add Agent Comment" else "Edit Agent Comment")
                .setRequestFocus(true)
                .setFocusable(true)
                .setResizable(true)
                .setMovable(true)
                .setCancelOnClickOutside(false)
                .createPopup()

        popup.show(location)
        return ShownReviewPopup(popup) { if (textArea.text.isBlank()) popup.cancel() else save() }
    }

    /** The popup location just below the 0-based [line] of a code editor, slightly indented. */
    fun belowLine(
        editor: Editor,
        line: Int,
    ): RelativePoint {
        val point = editor.logicalPositionToXY(LogicalPosition(line + 1, 0))
        val visible = editor.scrollingModel.visibleArea
        val x = maxOf(point.x, visible.x) + JBUI.scale(16)
        return RelativePoint(editor.contentComponent, Point(x, point.y))
    }
}
