package org.sajith.agentcli.plugin.terminal

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.util.concurrency.AppExecutorUtil
import org.jetbrains.ide.BuiltInServerManager
import org.sajith.agentcli.plugin.AgentType
import org.sajith.agentcli.plugin.mod.ClaudeModInstaller
import org.sajith.agentcli.plugin.notify.SessionAttentionService
import org.sajith.agentcli.plugin.session.AgentCliSession
import org.sajith.agentcli.plugin.settings.AgentCliSettings
import java.io.File
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.swing.JComponent
import javax.swing.SwingUtilities

/**
 * Shared wiring of [CefTerminalPanel] + [TerminalFlowController] + [PtyBridge] for a
 * single [AgentCliSession]. Used both by the tool-window panel and by the editor-hosted
 * view, so the PTY env (session id, notify URL, UTF-8 locale) stays in one place.
 */
class EmbeddedAgentTerminal(
    parentDisposable: Disposable,
    private val project: Project,
    private val session: AgentCliSession,
    private val workingDirectory: String,
    command: String,
    isResume: Boolean,
    onExit: (exitCode: Int) -> Unit,
) {
    val cefPanel: CefTerminalPanel
    private val ptyBridge: PtyBridge
    private val flowController: TerminalFlowController
    private val pasteTracker = BracketedPasteTracker()
    private val registry = SessionTerminalRegistry.getInstance(project)

    /** True once the agent has turned on bracketed paste, so a multi-line prompt can be pasted safely. */
    val supportsBracketedPaste: Boolean get() = pasteTracker.isEnabled

    val component: JComponent get() = cefPanel.component

    init {
        val attentionService = SessionAttentionService.getInstance(project)

        lateinit var ptyBridgeRef: PtyBridge
        lateinit var flowControllerRef: TerminalFlowController

        cefPanel =
            CefTerminalPanel(
                parentDisposable = parentDisposable,
                onInput = { data ->
                    ptyBridgeRef.write(data)
                    attentionService.clearByPluginSessionId(session.id)
                    registry.markActive(session.id)
                },
                onResize = { cols, rows -> ptyBridgeRef.resize(cols, rows) },
                onAck = { flowControllerRef.ack() },
                onOpenFile = ::openFile,
                loadingText = if (isResume) "Resuming Session..." else "Starting Session...",
                sandbox = session.agentType == AgentType.SANDBOX,
            )

        val flowControlEnabled = AgentCliSettings.getInstance().flowControlEnabled
        flowControllerRef =
            TerminalFlowController(
                highWatermark = 8,
                lowWatermark = 3,
                callbackByteLimit = 200_000,
                onWrite = { data, needsAck ->
                    if (needsAck && flowControlEnabled) {
                        cefPanel.writeToTerminalAck(data)
                    } else {
                        cefPanel.writeToTerminal(data)
                    }
                },
                onPause = { if (flowControlEnabled) ptyBridgeRef.pause() },
                onResume = { if (flowControlEnabled) ptyBridgeRef.resume() },
            )
        flowController = flowControllerRef

        val shellCommand = shellCommandFor(command)
        val env = buildEnv(session)

        ptyBridgeRef =
            PtyBridge(
                command = shellCommand,
                workingDirectory = workingDirectory,
                environment = env,
                onOutput = { data ->
                    pasteTracker.feed(data)
                    flowControllerRef.write(data)
                },
                onExit = { exitCode ->
                    LOG.info("[AgentCLI] Agent process exited with code $exitCode for session ${session.id}")
                    SwingUtilities.invokeLater { onExit(exitCode) }
                },
            )
        ptyBridge = ptyBridgeRef
        Disposer.register(parentDisposable, ptyBridge)

        registry.register(session.id, this)
        Disposer.register(parentDisposable) { registry.unregister(session.id, this) }
    }

    /**
     * Types [prompt] into the agent and presses Enter, as if the user had pasted it
     * (docs/review_comments_plan.md §6.3). Safe to call from any thread; returns immediately.
     */
    fun sendPrompt(prompt: String) {
        val payload = PromptPaste.encode(prompt, bracketedPaste = supportsBracketedPaste)
        val scheduler = AppExecutorUtil.getAppScheduledExecutorService()
        scheduler.execute {
            ptyBridge.write(payload)
            // Give the agent a moment to finish handling the paste, otherwise some TUIs drop the Enter.
            scheduler.schedule({ ptyBridge.write(PromptPaste.SUBMIT) }, SUBMIT_DELAY_MS, TimeUnit.MILLISECONDS)
        }
        SessionAttentionService.getInstance(project).clearByPluginSessionId(session.id)
        registry.markActive(session.id)
    }

    fun start() {
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                ptyBridge.start()
            } catch (e: Exception) {
                LOG.error("[AgentCLI] Failed to start PTY for session ${session.id}", e)
            }
        }
    }

    fun setResizeEnabled(enabled: Boolean) = cefPanel.setResizeEnabled(enabled)

    fun focus() = cefPanel.focus()

    fun applyTheme() = cefPanel.applyTheme()

    /** Opens a file link from the terminal, limited to the session's directory and the project. */
    private fun openFile(link: FileLink) {
        val path = Path.of(link.path).normalize()
        val roots = listOfNotNull(workingDirectory, project.basePath).map { Path.of(it).normalize() }
        if (!path.isAbsolute || roots.none { path.startsWith(it) }) {
            LOG.warn("[AgentCLI] Blocked file link outside the project: ${link.path}")
            return
        }
        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed) return@invokeLater
            val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)
            if (file == null || file.isDirectory) {
                LOG.warn("[AgentCLI] File link target not found: $path")
                return@invokeLater
            }
            // The agent wrote the file behind the IDE's back: a VFS file already known is
            // returned as cached above, so re-read it from disk before navigating.
            VfsUtil.markDirtyAndRefresh(false, false, false, file)
            val line = link.line?.minus(1) ?: -1
            OpenFileDescriptor(project, file, line, 0).navigate(true)
        }
    }

    private fun shellCommandFor(agentCommand: String): Array<String> {
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        return if (isWindows) {
            val shell = System.getenv("COMSPEC") ?: "cmd.exe"
            arrayOf(shell, "/c", agentCommand)
        } else {
            val shell = System.getenv("SHELL") ?: "/bin/sh"
            arrayOf(shell, "-l", "-i", "-c", "exec $agentCommand")
        }
    }

    private fun buildEnv(session: AgentCliSession): Map<String, String> {
        val env = HashMap(System.getenv())
        env["TERM"] = "xterm-256color"
        env["COLORTERM"] = "truecolor"
        // xterm.js renders OSC 8 hyperlinks, but agents cannot detect that from TERM alone.
        env["FORCE_HYPERLINK"] = "1"
        if (session.agentType == AgentType.CLAUDE) {
            ClaudeModInstaller.modDirIfEnabled()?.let { dir ->
                val existing = env["CLAUDE_CODE_PLUGIN_DIRS"]?.takeIf { it.isNotBlank() }
                env["CLAUDE_CODE_PLUGIN_DIRS"] = listOfNotNull(existing, dir.toString()).joinToString(File.pathSeparator)
            }
        }

        env["AGENT_CLI_PLUGIN_SESSION_ID"] = session.id
        env["AGENT_CLI_PLUGIN_AGENT"] = session.agentType.name.lowercase()
        val port = BuiltInServerManager.getInstance().port
        env["AGENT_CLI_PLUGIN_NOTIFY_URL"] = "http://127.0.0.1:$port/agent-cli-plugin/notify"

        // Ensure the PTY locale is UTF-8 so programs interpret I/O correctly.
        val lang = env["LANG"].orEmpty()
        val lcAll = env["LC_ALL"].orEmpty()
        val lcCtype = env["LC_CTYPE"].orEmpty()
        val hasUtf8Locale =
            listOf(lang, lcAll, lcCtype).any {
                it.contains("UTF-8", ignoreCase = true) || it.contains("utf8", ignoreCase = true)
            }
        if (!hasUtf8Locale) {
            env["LANG"] = "en_US.UTF-8"
        }
        return env
    }

    companion object {
        private val LOG = Logger.getInstance(EmbeddedAgentTerminal::class.java)
        private const val SUBMIT_DELAY_MS = 150L
    }
}
