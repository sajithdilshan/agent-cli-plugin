package org.sajith.agentcli.plugin.terminal

/**
 * Tracks whether the program in the terminal has turned on bracketed paste mode
 * (`ESC [ ? 2004 h` to enable, `ESC [ ? 2004 l` to disable).
 *
 * With bracketed paste on, a multi-line prompt can be written wrapped in paste markers and the
 * agent treats it as one block. Without it, the first newline would submit the prompt early.
 *
 * [feed] is called from the PTY reader thread with each output chunk. It only scans the bytes for
 * the two sequences, keeping the last few bytes of the previous chunk so a sequence split across
 * two reads is still recognised.
 */
class BracketedPasteTracker {
    @Volatile
    var isEnabled: Boolean = false
        private set

    private var tail = ByteArray(0)

    fun feed(chunk: ByteArray) {
        val data = if (tail.isEmpty()) chunk else tail + chunk
        // Scan the whole window; the last sequence found wins.
        var index = indexOf(data, PREFIX, 0)
        while (index >= 0) {
            val modeIndex = index + PREFIX.size
            if (modeIndex < data.size) {
                when (data[modeIndex]) {
                    ENABLE -> isEnabled = true
                    DISABLE -> isEnabled = false
                }
            }
            index = indexOf(data, PREFIX, index + 1)
        }
        // A full sequence is PREFIX + 1 byte, so the last PREFIX.size bytes are enough to catch a split one.
        tail = data.copyOfRange(maxOf(0, data.size - PREFIX.size), data.size)
    }

    private fun indexOf(
        data: ByteArray,
        pattern: ByteArray,
        from: Int,
    ): Int {
        outer@ for (i in from..data.size - pattern.size) {
            for (j in pattern.indices) if (data[i + j] != pattern[j]) continue@outer
            return i
        }
        return -1
    }

    private companion object {
        val PREFIX = "\u001b[?2004".toByteArray(Charsets.US_ASCII)
        const val ENABLE = 'h'.code.toByte()
        const val DISABLE = 'l'.code.toByte()
    }
}
