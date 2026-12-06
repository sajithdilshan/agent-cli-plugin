package org.sajith.agentcli.plugin.review

import org.sajith.agentcli.plugin.review.model.BatchComment
import org.sajith.agentcli.plugin.review.model.DeliveryMode
import org.sajith.agentcli.plugin.review.model.ReviewComment

/** Builds the prompt and the review .md file from pending comments (docs/review_comments_plan.md §4). */
object ReviewPromptBuilder {
    val DEFAULT_TEMPLATE =
        """
        Address these review comments. Line numbers may be stale; find each spot by its quoted text. "(not found)" means the quoted text is gone; use judgement or say it no longer applies.
        When done, reply one line per comment: C<n>: done | partial | skipped: what changed or why not.

        {{comments}}
        """.trimIndent()

    private const val COMMENTS = "comments"
    private val PLACEHOLDER = Regex("""\{\{(\w+)\}\}""")

    /**
     * Sorts comments by file and position and numbers them C1..Cn.
     * [orphanedIds] are the comments whose snippet could not be found at submit time.
     */
    fun label(
        comments: List<ReviewComment>,
        orphanedIds: Set<String>,
    ): List<BatchComment> =
        comments
            .sortedWith(
                compareBy<ReviewComment>({ it.file }, { it.range.startLine }, { it.range.startColumn }, { it.createdAt }),
            ).mapIndexed { index, comment ->
                BatchComment(
                    label = "C${index + 1}",
                    id = comment.id,
                    file = comment.file,
                    range = comment.range,
                    snippet = comment.snippet,
                    text = comment.text,
                    orphaned = comment.id in orphanedIds,
                )
            }

    /**
     * Fills [template] with the batch. Placeholders: {{comments}}, {{count}}, {{files}}, {{reviewFile}}.
     *
     * Substitution is a single pass over the template, so text inside the comments that happens to
     * look like a placeholder is never replaced. Unknown placeholders are left as they are. A blank
     * template falls back to [DEFAULT_TEMPLATE], and a template without {{comments}} gets the
     * comments appended, so they can never be dropped by accident.
     */
    fun buildPrompt(
        template: String,
        comments: List<BatchComment>,
        delivery: DeliveryMode,
        reviewFile: String,
    ): String {
        val effectiveTemplate = template.ifBlank { DEFAULT_TEMPLATE }
        val commentsValue =
            when (delivery) {
                DeliveryMode.INLINE -> ReviewCommentsFormatter.format(comments)
                DeliveryMode.FILE -> "Comments are in $reviewFile"
            }
        val values =
            mapOf(
                COMMENTS to commentsValue,
                "count" to comments.size.toString(),
                "files" to comments.map { it.file.substringAfterLast('/') }.distinct().joinToString(", "),
                "reviewFile" to reviewFile,
            )
        val filled = PLACEHOLDER.replace(effectiveTemplate) { match -> values[match.groupValues[1]] ?: match.value }
        val hasCommentsPlaceholder = PLACEHOLDER.findAll(effectiveTemplate).any { it.groupValues[1] == COMMENTS }
        return if (hasCommentsPlaceholder) filled.trim() else "${filled.trim()}\n\n$commentsValue"
    }

    /** Contents of the <id>.md file written next to the batch JSON. */
    fun buildReviewMarkdown(
        batchId: String,
        submittedAt: String,
        sessionName: String,
        comments: List<BatchComment>,
    ): String =
        buildString {
            append("# Review ").append(batchId).append('\n')
            append("Submitted ")
                .append(submittedAt)
                .append(" to session \"")
                .append(sessionName)
                .append("\"\n\n")
            append(ReviewCommentsFormatter.format(comments)).append('\n')
        }
}
