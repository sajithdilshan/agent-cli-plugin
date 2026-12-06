package org.sajith.agentcli.plugin.review.editor

import com.intellij.openapi.editor.Document
import org.sajith.agentcli.plugin.review.model.ReviewRange

/** The 1-based [ReviewRange] of [startOffset, endOffset) in this document. Needs read access. */
internal fun Document.reviewRangeOf(
    startOffset: Int,
    endOffset: Int,
): ReviewRange {
    val startLine = getLineNumber(startOffset)
    val endLine = getLineNumber(endOffset)
    return ReviewRange(
        startLine = startLine + 1,
        startColumn = startOffset - getLineStartOffset(startLine) + 1,
        endLine = endLine + 1,
        endColumn = endOffset - getLineStartOffset(endLine) + 1,
    )
}
