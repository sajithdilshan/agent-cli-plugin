package org.sajith.agentcli.plugin.review.submit

import com.intellij.icons.AllIcons
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBRadioButton
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import com.intellij.util.ui.JBUI
import org.sajith.agentcli.plugin.review.model.DeliveryMode
import org.sajith.agentcli.plugin.session.AgentCliSession
import java.awt.Dimension
import javax.swing.ButtonGroup
import javax.swing.JComponent
import javax.swing.JTextArea
import javax.swing.event.DocumentEvent

/** A session that can receive the review, with what its terminal supports. */
data class SessionChoice(
    val session: AgentCliSession,
    val supportsBracketedPaste: Boolean,
) {
    override fun toString() = "${session.name} (${session.agentType.displayName})"
}

/**
 * Lets the user pick the target session and review or edit the prompt before sending
 * (docs/review_comments_plan.md §6.1).
 *
 * [buildPrompt] renders the template for a delivery mode; [preferredDelivery] picks the default
 * mode for a session (by size and bracketed-paste support).
 */
class SubmitReviewDialog(
    project: Project,
    choices: List<SessionChoice>,
    defaultChoice: SessionChoice,
    private val commentCount: Int,
    private val preferredDelivery: (SessionChoice) -> DeliveryMode,
    private val buildPrompt: (DeliveryMode) -> String,
) : DialogWrapper(project) {
    private val sessionCombo = ComboBox(choices.toTypedArray()).apply { selectedItem = defaultChoice }
    private val attentionLabel = JBLabel(AllIcons.General.Warning).apply { isVisible = false }
    private val inlineRadio = JBRadioButton("Paste comments into the prompt")
    private val fileRadio = JBRadioButton("Point the agent to the review file")
    private val promptArea =
        JTextArea(16, 90).apply {
            lineWrap = true
            wrapStyleWord = true
            font = EditorColorsManager.getInstance().globalScheme.getFont(EditorFontType.PLAIN)
            border = JBUI.Borders.empty(6)
        }

    /** True once the user typed in the prompt; we then ask before regenerating it. */
    private var promptEdited = false
    private var settingPrompt = false
    private var delivery: DeliveryMode = preferredDelivery(defaultChoice)

    val selectedSession: AgentCliSession get() = selectedChoice.session
    val selectedDelivery: DeliveryMode get() = delivery
    val prompt: String get() = promptArea.text

    private val selectedChoice: SessionChoice get() = sessionCombo.selectedItem as SessionChoice

    init {
        title = "Submit $commentCount Review ${if (commentCount == 1) "Comment" else "Comments"}"
        setOKButtonText("Send")
        sessionCombo.renderer = textListCellRenderer { it?.toString() }
        ButtonGroup().apply {
            add(inlineRadio)
            add(fileRadio)
        }
        inlineRadio.addActionListener { changeDelivery(DeliveryMode.INLINE) }
        fileRadio.addActionListener { changeDelivery(DeliveryMode.FILE) }
        sessionCombo.addActionListener { onSessionChanged() }
        promptArea.document.addDocumentListener(
            object : DocumentAdapter() {
                override fun textChanged(e: DocumentEvent) {
                    if (!settingPrompt) promptEdited = true
                }
            },
        )
        onSessionChanged()
        init()
    }

    override fun createCenterPanel(): JComponent =
        panel {
            row("Session:") { cell(sessionCombo).align(Align.FILL) }
            row { cell(attentionLabel) }
            buttonsGroup("Delivery:") {
                row { cell(inlineRadio) }
                row { cell(fileRadio) }
            }
            row {
                cell(JBScrollPane(promptArea).apply { preferredSize = Dimension(JBUI.scale(760), JBUI.scale(360)) })
                    .align(Align.FILL)
            }.resizableRow()
        }

    override fun getPreferredFocusedComponent(): JComponent = promptArea

    override fun doValidate(): ValidationInfo? = if (promptArea.text.isBlank()) ValidationInfo("The prompt is empty", promptArea) else null

    private fun onSessionChanged() {
        val choice = selectedChoice
        val session = choice.session
        attentionLabel.isVisible = session.needsAttention
        attentionLabel.text =
            "This session is waiting for input${session.attentionMessage?.let { " ($it)" } ?: ""}. Sending now may answer that prompt."
        // Without bracketed paste a multi-line prompt would be submitted at its first line break.
        inlineRadio.isEnabled = choice.supportsBracketedPaste
        inlineRadio.toolTipText =
            if (choice.supportsBracketedPaste) null else "This session's terminal doesn't support pasting multi-line text"
        val preferred = preferredDelivery(choice)
        if (preferred != delivery || promptArea.text.isEmpty()) changeDelivery(preferred) else syncRadios()
    }

    private fun changeDelivery(mode: DeliveryMode) {
        if (promptEdited && mode != delivery) {
            val answer =
                Messages.showYesNoDialog(
                    contentPanel,
                    "Switching delivery regenerates the prompt and discards your edits. Continue?",
                    "Replace Edited Prompt",
                    Messages.getQuestionIcon(),
                )
            if (answer != Messages.YES) {
                syncRadios()
                return
            }
        }
        delivery = mode
        syncRadios()
        settingPrompt = true
        promptArea.text = buildPrompt(mode)
        promptArea.caretPosition = 0
        settingPrompt = false
        promptEdited = false
    }

    private fun syncRadios() {
        inlineRadio.isSelected = delivery == DeliveryMode.INLINE
        fileRadio.isSelected = delivery == DeliveryMode.FILE
    }
}
