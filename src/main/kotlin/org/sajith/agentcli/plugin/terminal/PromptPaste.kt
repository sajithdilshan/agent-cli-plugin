package org.sajith.agentcli.plugin.terminal

/** Turns a prompt into the bytes typed into the agent's terminal (docs/review_comments_plan.md §6.3). */
object PromptPaste {
    private const val PASTE_START = "\u001b[200~"
    private const val PASTE_END = "\u001b[201~"

    /**
     * With bracketed paste, wraps [text] in paste markers so newlines stay inside the prompt.
     * Without it, newlines would submit early, so the text is flattened to a single line.
     * The submitting Enter is not included; it is sent separately after a short delay.
     */
    fun encode(
        text: String,
        bracketedPaste: Boolean,
    ): String {
        val normalized = text.replace("\r\n", "\n").trim()
        return if (bracketedPaste) {
            // An end marker inside the text would close the paste early, so strip any.
            PASTE_START + normalized.replace(PASTE_START, "").replace(PASTE_END, "") + PASTE_END
        } else {
            normalized.replace(Regex("\\s*\n\\s*"), " ")
        }
    }

    /** What the Enter key sends. */
    const val SUBMIT = "\r"
}
