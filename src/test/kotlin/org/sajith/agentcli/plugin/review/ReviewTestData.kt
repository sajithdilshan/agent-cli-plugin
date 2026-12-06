package org.sajith.agentcli.plugin.review

import org.sajith.agentcli.plugin.review.model.BatchComment
import org.sajith.agentcli.plugin.review.model.ReviewComment
import org.sajith.agentcli.plugin.review.model.ReviewRange

/** Small builders so tests only spell out the fields they care about. */
internal fun comment(
    id: String = "id",
    file: String = "src/A.kt",
    startLine: Int = 1,
    endLine: Int = startLine,
    startColumn: Int = 1,
    endColumn: Int = 1,
    snippet: String = "snippet",
    text: String = "comment",
    contentHash: String? = null,
    createdAt: String = "2026-12-06T10:00:00Z",
) = ReviewComment(
    id = id,
    file = file,
    range = ReviewRange(startLine, startColumn, endLine, endColumn),
    snippet = snippet,
    contentHash = contentHash,
    text = text,
    createdAt = createdAt,
    updatedAt = createdAt,
)

internal fun batchComment(
    label: String = "C1",
    file: String = "src/A.kt",
    startLine: Int = 1,
    endLine: Int = startLine,
    snippet: String = "snippet",
    text: String = "comment",
    orphaned: Boolean = false,
) = BatchComment(
    label = label,
    id = label,
    file = file,
    range = ReviewRange(startLine, 1, endLine, 1),
    snippet = snippet,
    text = text,
    orphaned = orphaned,
)
