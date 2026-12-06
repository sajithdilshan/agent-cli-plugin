package org.sajith.agentcli.plugin.review.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.sajith.agentcli.plugin.review.batchComment
import org.sajith.agentcli.plugin.review.comment
import org.sajith.agentcli.plugin.review.model.DeliveryMode
import org.sajith.agentcli.plugin.review.model.ReviewBatch
import org.sajith.agentcli.plugin.review.model.SessionRef
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText

class ReviewFilesTest {
    @TempDir
    lateinit var tempDir: Path

    private val files by lazy { ReviewFiles(tempDir.resolve(".agent-cli")) }

    private fun batch(id: String) =
        ReviewBatch(
            id = id,
            submittedAt = "2026-12-06T14:30:12Z",
            session = SessionRef("1", "CLAUDE", "Session", null),
            deliveredVia = DeliveryMode.INLINE,
            prompt = "prompt",
            comments = listOf(batchComment()),
        )

    @Test
    fun `pending comments round-trip`() {
        val comments = listOf(comment(id = "a", text = "multi\nline \"quoted\" <html>"), comment(id = "b"))
        files.writePending(comments)
        assertEquals(comments, files.readPending())
    }

    @Test
    fun `missing pending file reads as empty`() {
        assertEquals(emptyList<Any>(), files.readPending())
    }

    @Test
    fun `batch writes matching json and markdown and reads back`() {
        files.writeBatch(batch("2026-12-06_14-30-12"), "# md\n")
        assertEquals("# md\n", files.markdownPath("2026-12-06_14-30-12").readText())
        assertEquals(listOf(batch("2026-12-06_14-30-12")), files.readBatches())
    }

    @Test
    fun `retention deletes only the oldest pairs`() {
        listOf("2026-01-01_00-00-00", "2026-03-01_00-00-00", "2026-02-01_00-00-00").forEach { files.writeBatch(batch(it), "md") }
        files.writePending(listOf(comment()))

        assertEquals(listOf("2026-01-01_00-00-00"), files.applyRetention(2))

        assertEquals(listOf("2026-03-01_00-00-00", "2026-02-01_00-00-00"), files.readBatches().map { it.id })
        assertFalse(files.markdownPath("2026-01-01_00-00-00").exists())
        assertEquals(1, files.readPending().size, "pending.json is never treated as a batch")
    }

    @Test
    fun `gitignore is created once and never overwritten`() {
        files.writePending(emptyList())
        val gitignore = tempDir.resolve(".agent-cli/.gitignore")
        assertEquals("*\n", gitignore.readText())

        gitignore.writeText("custom\n")
        files.writePending(emptyList())
        assertEquals("custom\n", gitignore.readText())
    }

    @Test
    fun `corrupt pending file is moved aside instead of overwritten`() {
        Files.createDirectories(files.reviewDir)
        files.reviewDir.resolve("pending.json").writeText("{ not json")

        assertEquals(emptyList<Any>(), files.readPending())

        val names = files.reviewDir.listDirectoryEntries().map { it.fileName.toString() }
        assertTrue(names.any { it.startsWith("pending.json.corrupt-") }, names.toString())
        assertFalse(names.contains("pending.json"))
    }

    @Test
    fun `incomplete entries are dropped`() {
        Files.createDirectories(files.reviewDir)
        files.reviewDir.resolve("pending.json").writeText("""{"version":1,"comments":[{"id":"x"},null]}""")
        assertEquals(emptyList<Any>(), files.readPending())
    }

    @Test
    fun `batch ids are unique within the same second`() {
        val now = LocalDateTime.of(2026, 12, 6, 14, 30, 12)
        assertEquals("2026-12-06_14-30-12", files.newBatchId(now))
        files.writeBatch(batch("2026-12-06_14-30-12"), "md")
        assertEquals("2026-12-06_14-30-12-2", files.newBatchId(now))
    }
}
