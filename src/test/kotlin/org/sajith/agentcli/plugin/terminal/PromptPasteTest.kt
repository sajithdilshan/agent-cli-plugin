package org.sajith.agentcli.plugin.terminal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PromptPasteTest {
    @Test
    fun `paste wraps text and strips markers inside it`() {
        assertEquals("\u001b[200~a\nb\u001b[201~", PromptPaste.encode("a\r\nb\n", bracketedPaste = true))
        assertEquals("\u001b[200~ab\u001b[201~", PromptPaste.encode("a\u001b[201~b", bracketedPaste = true))
    }

    @Test
    fun `without bracketed paste the prompt is flattened to one line`() {
        assertEquals("Fix these: C1 L1: x → y", PromptPaste.encode("Fix these:\n\nC1 L1: x\n  → y\n", bracketedPaste = false))
    }
}
