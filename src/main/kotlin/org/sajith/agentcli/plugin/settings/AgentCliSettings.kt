package org.sajith.agentcli.plugin.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.util.messages.Topic
import org.sajith.agentcli.plugin.AgentType
import org.sajith.agentcli.plugin.review.ReviewPromptBuilder

@Service(Service.Level.APP)
@State(
    name = "AgentCLISettings",
    storages = [Storage("AgentCLIPlugin.xml")],
)
class AgentCliSettings : PersistentStateComponent<AgentCliSettings.State> {
    data class State(
        var claudeEnabled: Boolean = true,
        var claudeCommand: String = "claude",
        var cursorEnabled: Boolean = true,
        var cursorCommand: String = "agent",
        var codexEnabled: Boolean = true,
        var codexCommand: String = "codex",
        var sandboxEnabled: Boolean = false,
        var sandboxCommand: String = "claude-crate --workdir {dir} {project_args}",
        var sandboxHistoryDir: String = "~/.claude-crate",
        var sandboxUnderlyingAgent: String = AgentType.CLAUDE.name,
        var terminalFontSize: Int = 13,
        var flowControlEnabled: Boolean = false,
        var alwaysOpenNewSessionInEditor: Boolean = false,
        var alwaysResumeSessionInEditor: Boolean = false,
        var claudeFileLinksModEnabled: Boolean = false,
        /** Blank means "use the built-in default", so improvements to the default reach existing users. */
        var reviewPromptTemplate: String = "",
        var reviewSkipPreview: Boolean = false,
        var reviewInlineMaxChars: Int = 6000,
        var reviewHistoryLimit: Int = 50,
    )

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }

    var claudeEnabled: Boolean
        get() = state.claudeEnabled
        set(value) {
            state.claudeEnabled = value
        }

    var claudeCommand: String
        get() = state.claudeCommand
        set(value) {
            state.claudeCommand = value
        }

    var cursorEnabled: Boolean
        get() = state.cursorEnabled
        set(value) {
            state.cursorEnabled = value
        }

    var cursorCommand: String
        get() = state.cursorCommand
        set(value) {
            state.cursorCommand = value
        }

    var codexEnabled: Boolean
        get() = state.codexEnabled
        set(value) {
            state.codexEnabled = value
        }

    var codexCommand: String
        get() = state.codexCommand
        set(value) {
            state.codexCommand = value
        }

    var sandboxEnabled: Boolean
        get() = state.sandboxEnabled
        set(value) {
            state.sandboxEnabled = value
        }

    var sandboxCommand: String
        get() = state.sandboxCommand
        set(value) {
            state.sandboxCommand = value
        }

    var sandboxHistoryDir: String
        get() = state.sandboxHistoryDir
        set(value) {
            state.sandboxHistoryDir = value
        }

    /** The real agent running inside the sandbox; drives history parsing and resume syntax. */
    var sandboxUnderlyingAgent: AgentType
        get() = runCatching { AgentType.valueOf(state.sandboxUnderlyingAgent) }.getOrDefault(AgentType.CLAUDE)
        set(value) {
            state.sandboxUnderlyingAgent = value.name
        }

    fun isAgentEnabled(agentType: AgentType): Boolean =
        when (agentType) {
            AgentType.CLAUDE -> claudeEnabled
            AgentType.CURSOR -> cursorEnabled
            AgentType.CODEX -> codexEnabled
            AgentType.SANDBOX -> sandboxEnabled
        }

    val enabledAgentTypes: List<AgentType>
        get() = AgentType.entries.filter { isAgentEnabled(it) }

    var terminalFontSize: Int
        get() = state.terminalFontSize
        set(value) {
            state.terminalFontSize = value
        }

    var flowControlEnabled: Boolean
        get() = state.flowControlEnabled
        set(value) {
            state.flowControlEnabled = value
        }

    var alwaysOpenNewSessionInEditor: Boolean
        get() = state.alwaysOpenNewSessionInEditor
        set(value) {
            state.alwaysOpenNewSessionInEditor = value
        }

    var alwaysResumeSessionInEditor: Boolean
        get() = state.alwaysResumeSessionInEditor
        set(value) {
            state.alwaysResumeSessionInEditor = value
        }

    /** Loads the bundled `agent-cli-links` mod into Claude sessions (clickable file links). */
    var claudeFileLinksModEnabled: Boolean
        get() = state.claudeFileLinksModEnabled
        set(value) {
            state.claudeFileLinksModEnabled = value
        }

    /** Template for the prompt sent with review comments; see ReviewPromptBuilder for placeholders. */
    var reviewPromptTemplate: String
        get() = state.reviewPromptTemplate.ifBlank { ReviewPromptBuilder.DEFAULT_TEMPLATE }
        set(value) {
            state.reviewPromptTemplate = if (value.trim() == ReviewPromptBuilder.DEFAULT_TEMPLATE) "" else value
        }

    /** Send review comments without showing the editable prompt preview. */
    var reviewSkipPreview: Boolean
        get() = state.reviewSkipPreview
        set(value) {
            state.reviewSkipPreview = value
        }

    /** Above this many characters, the comments go into the review file instead of the prompt. */
    var reviewInlineMaxChars: Int
        get() = state.reviewInlineMaxChars
        set(value) {
            state.reviewInlineMaxChars = value
        }

    /** How many submitted reviews to keep per project. */
    var reviewHistoryLimit: Int
        get() = state.reviewHistoryLimit
        set(value) {
            state.reviewHistoryLimit = value
        }

    fun interface SettingsChangeListener {
        fun settingsChanged()
    }

    companion object {
        val SETTINGS_CHANGED_TOPIC = Topic.create("AgentCLI.SettingsChanged", SettingsChangeListener::class.java)

        fun getInstance(): AgentCliSettings = ApplicationManager.getApplication().getService(AgentCliSettings::class.java)
    }
}
