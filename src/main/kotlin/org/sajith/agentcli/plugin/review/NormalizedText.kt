package org.sajith.agentcli.plugin.review

/**
 * A copy of some text where every run of whitespace is collapsed to a single space, plus a map
 * back to the original offsets. Used to find snippets after code was re-indented or re-wrapped.
 */
internal class NormalizedText private constructor(
    val text: String,
    private val originalOffsets: IntArray,
) {
    /** Offset in the original text of the character at [index] in [text]. */
    fun originalOffset(index: Int): Int = originalOffsets[index]

    companion object {
        fun of(original: String): NormalizedText {
            val builder = StringBuilder(original.length)
            val offsets = IntArray(original.length)
            var previousWasSpace = false
            for (i in original.indices) {
                val ch = original[i]
                if (ch.isWhitespace()) {
                    if (previousWasSpace) continue
                    offsets[builder.length] = i
                    builder.append(' ')
                    previousWasSpace = true
                } else {
                    offsets[builder.length] = i
                    builder.append(ch)
                    previousWasSpace = false
                }
            }
            return NormalizedText(builder.toString(), offsets.copyOf(builder.length))
        }
    }
}
