package com.example

import com.example.diagnostics.DiagnosticJson
import com.example.diagnostics.DiagnosticLogStore
import com.example.diagnostics.DiagnosticLogWriter
import com.example.diagnostics.WindowStats
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticLogStoreUnitTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun cleanupKeepsAtMostTenNewestSessions() {
        val dir = tmp.newFolder("diagnostics")
        val store = DiagnosticLogStore(dir, maxSessions = 10, maxTotalBytes = 20L * 1024L * 1024L)
        repeat(12) { i ->
            val f = File(dir, "session_20260101T0000${"%02d".format(i)}Z.jsonl")
            f.writeText("{\"t\":\"header\",\"i\":$i}\n")
            f.setLastModified(1_700_000_000_000L + i * 1000L)
        }
        store.cleanup(keepNewest = 10)
        val remaining = store.listSessionFiles()
        assertEquals(10, remaining.size)
        assertTrue(remaining.none { it.name.contains("000000") || it.name.contains("000001") })
        assertTrue(remaining.any { it.name.contains("000011") })
    }

    @Test
    fun cleanupDropsOldestUntilTotalSizeIsUnderCap() {
        val dir = tmp.newFolder("diagnostics_size")
        val store = DiagnosticLogStore(dir, maxSessions = 10, maxTotalBytes = 2500L)
        repeat(5) { i ->
            val f = File(dir, "session_size_$i.jsonl")
            f.writeBytes(ByteArray(800) { 1 })
            f.setLastModified(1_700_000_000_000L + i * 1000L)
        }
        store.cleanup(keepNewest = 10)
        assertTrue(store.totalBytes() <= 2500L)
        assertTrue(store.listSessionFiles().isNotEmpty())
        assertTrue(store.listSessionFiles().none { it.name == "session_size_0.jsonl" })
    }

    @Test
    fun prepareNewSessionRotatesThenCreatesFreshFile() {
        val dir = tmp.newFolder("diagnostics_prep")
        val store = DiagnosticLogStore(dir, maxSessions = 3, maxTotalBytes = 20L * 1024L * 1024L)
        repeat(3) { i ->
            val f = File(dir, "session_old_$i.jsonl.gz")
            f.writeBytes(ByteArray(32) { 2 })
            f.setLastModified(1_700_000_000_000L + i * 1000L)
        }
        val created = store.prepareNewSession("20260101T120000Z")
        assertTrue(created != null && created.exists())
        assertTrue(store.listSessionFiles().size <= 3)
        assertTrue(created!!.name.endsWith(".jsonl"))
    }

    @Test
    fun writerNeverThrowsWhenDirectoryIsUnwritableOrPathIsAFile() {
        val notADir = tmp.newFile("not_a_directory")
        val store = DiagnosticLogStore(notADir)
        val session = File(notADir, "session_bad.jsonl")
        val writer = DiagnosticLogWriter(store, session)
        try {
            repeat(50) { i ->
                writer.offer("""{"t":"sensor","i":$i}""", continuous = true)
                writer.offer("""{"t":"sight","i":$i}""", continuous = false)
            }
            writer.writeSync("""{"t":"crash"}""")
            writer.flushAndStop(400L)
        } catch (t: Throwable) {
            throw AssertionError("Diagnostic writer must never throw, but threw ${t.javaClass.name}: ${t.message}", t)
        }
        assertTrue(writer.isFailed || writer.bytesWritten >= 0L)
    }

    @Test
    fun writerNeverThrowsOnClosedOrMissingParent() {
        val dir = tmp.newFolder("ok_then_gone")
        val store = DiagnosticLogStore(dir)
        val session = File(dir, "session_ok.jsonl")
        session.writeText("")
        val writer = DiagnosticLogWriter(store, session)
        dir.deleteRecursively()
        try {
            writer.offer("{\"t\":\"event\"}")
            writer.writeSync("{\"t\":\"crash\"}")
            writer.flushAndStop(400L)
        } catch (t: Throwable) {
            throw AssertionError("Writer threw after directory vanished: ${t.message}", t)
        }
    }

    @Test
    fun jsonEncoderAndWindowStatsStayFinite() {
        val stats = WindowStats()
        stats.add(1.0)
        stats.add(3.0)
        stats.add(Double.NaN)
        assertEquals(2, stats.count)
        assertEquals(2.0, stats.mean, 1e-9)
        val json = DiagnosticJson.obj(
            mapOf(
                "t" to "sensor",
                "nan" to Double.NaN,
                "inf" to Double.POSITIVE_INFINITY,
                "ok" to 1.5,
                "nested" to stats.snapshot()
            )
        )
        assertTrue(json.contains("\"nan\":null"))
        assertTrue(json.contains("\"inf\":null"))
        assertFalse(json.contains("NaN"))
    }
}
