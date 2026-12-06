package org.sajith.agentcli.plugin.review.model

/*
 * Data stored under <project>/.agent-cli/review/ (see docs/review_comments_plan.md §3).
 *
 * These classes are serialised with Gson. Gson does not run Kotlin constructors, so a field that is
 * missing from the JSON ends up null even if it is declared non-null here. ReviewJson validates
 * everything it reads and drops entries that are incomplete.
 */

/** A 1-based, inclusive range, matching the line and column numbers shown in the IDE. */
data class ReviewRange(
    val startLine: Int,
    val startColumn: Int,
    val endLine: Int,
    val endColumn: Int,
)

/** A comment that has not been submitted yet. */
data class ReviewComment(
    /** Stable UUID. */
    val id: String,
    /** Path relative to the project base directory, always with '/' separators. */
    val file: String,
    /** Last known location of the commented text. */
    val range: ReviewRange,
    /** The exact commented text, used to find the location again after the file changes. */
    val snippet: String,
    /** [ContentHash] of the whole file when [range] was last written; null if unknown. */
    val contentHash: String?,
    /** What the user wrote. */
    val text: String,
    /** ISO-8601 UTC timestamps. */
    val createdAt: String,
    val updatedAt: String,
)

/** Contents of pending.json. */
data class PendingFile(
    val version: Int = CURRENT_VERSION,
    val comments: List<ReviewComment> = emptyList(),
)

/** How the comments reached the agent. */
enum class DeliveryMode {
    /** The comments block was pasted into the prompt. */
    INLINE,

    /** The prompt pointed the agent at the generated .md file. */
    FILE,
}

/** The session a batch was sent to. */
data class SessionRef(
    val pluginSessionId: String,
    val agentType: String,
    val name: String,
    val agentSessionId: String?,
)

/** A comment as it was sent, with the label (C1, C2, ...) the agent sees. */
data class BatchComment(
    val label: String,
    val id: String,
    val file: String,
    val range: ReviewRange,
    val snippet: String,
    val text: String,
    /** True when the snippet could not be found in the file at submit time. */
    val orphaned: Boolean,
)

/** One submitted review: <id>.json in the review directory. */
data class ReviewBatch(
    val version: Int = CURRENT_VERSION,
    /** Timestamp-based id, also the file name without extension, e.g. "2026-12-06_14-30-12". */
    val id: String,
    val submittedAt: String,
    val session: SessionRef,
    val deliveredVia: DeliveryMode,
    /** The final prompt exactly as pasted, including any edits made in the Submit dialog. */
    val prompt: String,
    val comments: List<BatchComment>,
)

const val CURRENT_VERSION = 1
