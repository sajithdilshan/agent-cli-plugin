package org.sajith.agentcli.plugin.review.storage

import com.google.gson.JsonParseException
import com.intellij.openapi.diagnostic.Logger
import org.sajith.agentcli.plugin.review.model.PendingFile
import org.sajith.agentcli.plugin.review.model.ReviewBatch
import org.sajith.agentcli.plugin.review.model.ReviewComment
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText

/**
 * Plain file I/O for <project>/.agent-cli/review/ (docs/review_comments_plan.md §3). No IntelliJ
 * services, so it can be tested against a temp directory.
 *
 * Every method does blocking disk I/O: call from a background thread, never the EDT.
 */
class ReviewFiles(
    /** The project's .agent-cli directory. */
    private val agentCliDir: Path,
) {
    val reviewDir: Path = agentCliDir.resolve("review")
    private val pendingFile: Path = reviewDir.resolve(PENDING_FILE_NAME)

    /** Pending comments; empty if the file doesn't exist. A corrupt file is moved aside. */
    fun readPending(): List<ReviewComment> {
        if (!pendingFile.exists()) return emptyList()
        return readOrQuarantine(pendingFile) { ReviewJson.parsePending(it) } ?: emptyList()
    }

    fun writePending(comments: List<ReviewComment>) {
        ensureDirectories()
        writeAtomic(pendingFile, ReviewJson.toJson(PendingFile(comments = comments)))
    }

    fun markdownPath(batchId: String): Path = reviewDir.resolve("$batchId.md")

    /** Writes <id>.json and <id>.md. */
    fun writeBatch(
        batch: ReviewBatch,
        markdown: String,
    ) {
        ensureDirectories()
        writeAtomic(markdownPath(batch.id), markdown)
        writeAtomic(reviewDir.resolve("${batch.id}.json"), ReviewJson.toJson(batch))
    }

    /** All readable batches, newest first. */
    fun readBatches(): List<ReviewBatch> =
        batchIds().mapNotNull { id ->
            readOrQuarantine(reviewDir.resolve("$id.json")) { ReviewJson.parseBatch(it) }
        }

    fun deleteBatch(batchId: String) {
        Files.deleteIfExists(reviewDir.resolve("$batchId.json"))
        Files.deleteIfExists(markdownPath(batchId))
    }

    /** Deletes the oldest batches beyond [limit]. Returns the ids that were deleted. */
    fun applyRetention(limit: Int): List<String> {
        val excess = batchIds().drop(limit.coerceAtLeast(1))
        excess.forEach(::deleteBatch)
        return excess
    }

    /** A batch id for [now] that isn't taken yet, e.g. "2026-12-06_14-30-12" or "2026-12-06_14-30-12-2". */
    fun newBatchId(now: LocalDateTime): String {
        val base = now.format(BATCH_ID_FORMAT)
        var candidate = base
        var suffix = 2
        while (reviewDir.resolve("$candidate.json").exists()) candidate = "$base-${suffix++}"
        return candidate
    }

    /** Batch ids from file names, newest first (the timestamp format sorts lexically). */
    private fun batchIds(): List<String> {
        if (!reviewDir.exists()) return emptyList()
        return reviewDir
            .listDirectoryEntries("*.json")
            .filter { it.fileName.toString() != PENDING_FILE_NAME && it.extension == "json" }
            .map { it.nameWithoutExtension }
            .sortedDescending()
    }

    private fun ensureDirectories() {
        Files.createDirectories(reviewDir)
        val gitignore = agentCliDir.resolve(".gitignore")
        if (!gitignore.exists()) {
            // Keeps review data out of version control without touching the project's own .gitignore.
            Files.writeString(gitignore, "*\n")
        }
    }

    /**
     * Reads and parses [file]. Malformed or unreadable files are renamed to
     * <name>.corrupt-<millis> so they are never silently overwritten, and null is returned.
     */
    private fun <T> readOrQuarantine(
        file: Path,
        parse: (String) -> T?,
    ): T? =
        try {
            parse(file.readText())
        } catch (e: JsonParseException) {
            quarantine(file, e)
        } catch (e: IOException) {
            quarantine(file, e)
        }

    private fun quarantine(
        file: Path,
        cause: Exception,
    ): Nothing? {
        LOG.warn("[AgentCLI] Review file $file is unreadable; moving it aside", cause)
        runCatching { Files.move(file, file.resolveSibling("${file.fileName}.corrupt-${System.currentTimeMillis()}")) }
        return null
    }

    private fun writeAtomic(
        file: Path,
        content: String,
    ) {
        val tmp = file.resolveSibling("${file.fileName}.tmp")
        Files.writeString(tmp, content)
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val PENDING_FILE_NAME = "pending.json"
        private val BATCH_ID_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
        private val LOG = Logger.getInstance(ReviewFiles::class.java)
    }
}
