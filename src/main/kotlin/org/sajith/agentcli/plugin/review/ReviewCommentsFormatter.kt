package org.sajith.agentcli.plugin.review

import org.sajith.agentcli.plugin.review.model.BatchComment

/**
 * Renders labelled comments as the compact markdown block the agent reads
 * (docs/review_comments_plan.md §4.2):
 *
 * ```
 * ## README.md
 * C3 L10: `Agent CLI is the ultimate way…`
 * → Tone this down, keep it factual.
 * ```
 */
object ReviewCommentsFormatter {
    /** Quotes longer than this go in a fenced block instead of inline. */
    const val MAX_INLINE_QUOTE_LENGTH = 160

    /** Snippets with more lines than this are trimmed to the first and last few lines. */
    const val MAX_QUOTE_LINES = 8
    private const val KEPT_HEAD_LINES = 4
    private const val KEPT_TAIL_LINES = 2

    private val FENCE_LANGUAGES =
        mapOf(
            "kt" to "kotlin",
            "kts" to "kotlin",
            "md" to "markdown",
            "ts" to "typescript",
            "tsx" to "tsx",
            "js" to "javascript",
            "jsx" to "jsx",
            "py" to "python",
            "rs" to "rust",
            "rb" to "ruby",
            "sh" to "bash",
            "zsh" to "bash",
            "yml" to "yaml",
            "gradle" to "groovy",
            "h" to "c",
            "hpp" to "cpp",
            "cs" to "csharp",
        )

    /** Comments must already be in label order; consecutive comments on the same file share a heading. */
    fun format(comments: List<BatchComment>): String =
        comments
            .groupBy { it.file } // groupBy keeps first-seen order, which is label order
            .map { (file, fileComments) ->
                buildString {
                    append("## ").append(file)
                    fileComments.forEach { appendComment(it) }
                }
            }.joinToString("\n\n")

    private fun StringBuilder.appendComment(comment: BatchComment) {
        append('\n').append(header(comment))
        val snippet = comment.snippet
        when {
            snippet.isBlank() -> append(" (empty line)")
            isInlineQuote(snippet) -> append(" `").append(snippet.trim()).append('`')
            else -> append('\n').append(fencedQuote(snippet, comment.file))
        }
        append('\n').append(commentText(comment.text))
    }

    /** e.g. "C4 L88-90 (not found):" */
    private fun header(comment: BatchComment): String {
        val range = comment.range
        val lines = if (range.endLine > range.startLine) "L${range.startLine}-${range.endLine}" else "L${range.startLine}"
        val notFound = if (comment.orphaned) " (not found)" else ""
        return "${comment.label} $lines$notFound:"
    }

    private fun isInlineQuote(snippet: String): Boolean {
        val trimmed = snippet.trim()
        return '\n' !in trimmed && '`' !in trimmed && trimmed.length <= MAX_INLINE_QUOTE_LENGTH
    }

    private fun fencedQuote(
        snippet: String,
        file: String,
    ): String {
        val body = trimLines(snippet.trimEnd('\n', '\r'))
        // One backtick longer than any run inside the snippet, so ``` in markdown files can't close it early.
        val fence = "`".repeat(maxOf(3, longestBacktickRun(body) + 1))
        return "$fence${fenceLanguage(file)}\n$body\n$fence"
    }

    internal fun trimLines(text: String): String {
        val lines = text.lines()
        if (lines.size <= MAX_QUOTE_LINES) return text
        return (lines.take(KEPT_HEAD_LINES) + "…" + lines.takeLast(KEPT_TAIL_LINES)).joinToString("\n")
    }

    private fun longestBacktickRun(text: String): Int {
        var longest = 0
        var current = 0
        for (ch in text) {
            current = if (ch == '`') current + 1 else 0
            longest = maxOf(longest, current)
        }
        return longest
    }

    internal fun fenceLanguage(file: String): String {
        val name = file.substringAfterLast('/')
        if ('.' !in name) return ""
        val extension = name.substringAfterLast('.').lowercase()
        return FENCE_LANGUAGES[extension] ?: extension
    }

    /** "→ first line", with continuation lines indented two spaces. */
    private fun commentText(text: String): String =
        text
            .trim()
            .lines()
            .mapIndexed { index, line -> if (index == 0) "→ $line" else "  $line".trimEnd() }
            .joinToString("\n")
}
