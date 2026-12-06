package org.sajith.agentcli.plugin.review.storage

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.sajith.agentcli.plugin.review.model.BatchComment
import org.sajith.agentcli.plugin.review.model.PendingFile
import org.sajith.agentcli.plugin.review.model.ReviewBatch
import org.sajith.agentcli.plugin.review.model.ReviewComment
import org.sajith.agentcli.plugin.review.model.ReviewRange

/**
 * Gson (de)serialisation for review files.
 *
 * Gson bypasses Kotlin constructors, so fields missing from a hand-edited or older file come back
 * as null despite the non-null types. Every parsed entry is checked with the `isComplete` helpers
 * and incomplete ones are dropped instead of failing later with a NullPointerException.
 * Malformed JSON throws [com.google.gson.JsonParseException]; [ReviewFiles] handles that.
 */
internal object ReviewJson {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    fun toJson(pending: PendingFile): String = gson.toJson(pending) + "\n"

    fun toJson(batch: ReviewBatch): String = gson.toJson(batch) + "\n"

    fun parsePending(json: String): List<ReviewComment> {
        val parsed = gson.fromJson(json, PendingFile::class.java) ?: return emptyList()
        val comments: List<ReviewComment?> = parsed.comments.orEmptyList()
        return comments.filterNotNull().filter(::isComplete)
    }

    /** Null when the file is structurally incomplete (missing id, session, comments, ...). */
    fun parseBatch(json: String): ReviewBatch? {
        val batch = gson.fromJson(json, ReviewBatch::class.java) ?: return null
        if (!batch.isComplete()) return null
        val comments: List<BatchComment?> = batch.comments.orEmptyList()
        return batch.copy(comments = comments.filterNotNull().filter(::isComplete))
    }

    // The null checks below look redundant to the compiler but are needed for Gson-created objects.

    @Suppress("SENSELESS_COMPARISON")
    private fun isComplete(comment: ReviewComment): Boolean =
        comment.id != null &&
            comment.file != null &&
            isComplete(comment.range) &&
            comment.snippet != null &&
            comment.text != null &&
            comment.createdAt != null &&
            comment.updatedAt != null

    @Suppress("SENSELESS_COMPARISON")
    private fun isComplete(comment: BatchComment): Boolean =
        comment.label != null &&
            comment.id != null &&
            comment.file != null &&
            isComplete(comment.range) &&
            comment.snippet != null &&
            comment.text != null

    @Suppress("SENSELESS_COMPARISON")
    private fun isComplete(range: ReviewRange?): Boolean = range != null && range.startLine >= 1 && range.endLine >= range.startLine

    @Suppress("SENSELESS_COMPARISON")
    private fun ReviewBatch.isComplete(): Boolean =
        id != null &&
            submittedAt != null &&
            session != null &&
            session.pluginSessionId != null &&
            session.name != null &&
            deliveredVia != null &&
            prompt != null

    /** A Gson-created list field may be null. */
    @Suppress("USELESS_ELVIS")
    private fun <T> List<T>?.orEmptyList(): List<T> = this ?: emptyList()
}
