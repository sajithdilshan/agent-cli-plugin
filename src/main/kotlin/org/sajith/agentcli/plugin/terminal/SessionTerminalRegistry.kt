package org.sajith.agentcli.plugin.terminal

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds the live terminal of a session, wherever it is hosted (tool window or editor tab).
 *
 * [EmbeddedAgentTerminal] registers itself when created and unregisters when disposed. The registry
 * also remembers which session the user typed into last, which the Submit dialog uses as its default.
 */
@Service(Service.Level.PROJECT)
class SessionTerminalRegistry {
    private val terminals = ConcurrentHashMap<String, EmbeddedAgentTerminal>()

    @Volatile
    var lastActiveSessionId: String? = null
        private set

    fun register(
        sessionId: String,
        terminal: EmbeddedAgentTerminal,
    ) {
        terminals[sessionId] = terminal
    }

    /** Only removes the entry if it is still [terminal]; a session moved to an editor tab re-registers first. */
    fun unregister(
        sessionId: String,
        terminal: EmbeddedAgentTerminal,
    ) {
        terminals.remove(sessionId, terminal)
        if (lastActiveSessionId == sessionId && !terminals.containsKey(sessionId)) lastActiveSessionId = null
    }

    fun find(sessionId: String): EmbeddedAgentTerminal? = terminals[sessionId]

    fun markActive(sessionId: String) {
        lastActiveSessionId = sessionId
    }

    companion object {
        fun getInstance(project: Project): SessionTerminalRegistry = project.getService(SessionTerminalRegistry::class.java)
    }
}
