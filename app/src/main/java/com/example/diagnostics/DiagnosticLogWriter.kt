package com.example.diagnostics

import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Background JSON Lines writer. The producer never blocks and never throws:
 * if the queue is full the oldest line is dropped, and any I/O error disables
 * further writes for this session.
 */
class DiagnosticLogWriter(
    private val store: DiagnosticLogStore,
    private val sessionFile: File,
    queueCapacity: Int = 512
) {
    private val queue = ArrayBlockingQueue<String>(queueCapacity.coerceAtLeast(16))
    private val running = AtomicBoolean(true)
    private val failed = AtomicBoolean(false)
    private val dropped = AtomicInteger(0)
    private val writtenBytes = AtomicLong(0L)
    private val continuousCapped = AtomicBoolean(false)
    private val thread: Thread

    init {
        thread = Thread({
            drainLoop()
        }, "SextantDiagWriter").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
            start()
        }
    }

    val isFailed: Boolean get() = failed.get()
    val droppedCount: Int get() = dropped.get()
    val bytesWritten: Long get() = writtenBytes.get()
    val isContinuousCapped: Boolean get() = continuousCapped.get()

    /**
     * Enqueue one JSON object (no trailing newline). [continuous] lines are skipped
     * once the per-session size cap is hit so sight/crash records still have room.
     */
    fun offer(line: String, continuous: Boolean = false) {
        try {
            if (!running.get() || failed.get()) return
            if (continuous && continuousCapped.get()) return
            if (line.isEmpty()) return
            if (!queue.offer(line)) {
                queue.poll()
                dropped.incrementAndGet()
                queue.offer(line)
            }
        } catch (_: Throwable) {
            // Never throw to callers.
        }
    }

    /**
     * Best-effort synchronous write used by the uncaught-exception handler.
     */
    fun writeSync(line: String) {
        try {
            if (failed.get()) return
            appendLine(line)
        } catch (_: Throwable) {
            failed.set(true)
        }
    }

    fun flushAndStop(timeoutMs: Long = 1500L) {
        try {
            running.set(false)
            thread.join(timeoutMs.coerceAtLeast(50L))
        } catch (_: Throwable) {
            // Ignore.
        }
        try {
            drainRemaining()
        } catch (_: Throwable) {
            // Ignore.
        }
        try {
            store.gzipIfNeeded(sessionFile)
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    private fun drainLoop() {
        var writer: BufferedWriter? = null
        try {
            writer = openWriter()
            var sinceFlush = 0
            while (running.get() || queue.isNotEmpty()) {
                val line = try {
                    queue.poll(200L, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    break
                } ?: continue
                if (failed.get()) continue
                try {
                    writer.write(line)
                    writer.newLine()
                    writtenBytes.addAndGet(line.length.toLong() + 1L)
                    sinceFlush++
                    if (sinceFlush >= 20) {
                        writer.flush()
                        sinceFlush = 0
                        maybeCapContinuous()
                    }
                } catch (_: Throwable) {
                    failed.set(true)
                }
            }
            try {
                writer.flush()
            } catch (_: Throwable) {
                failed.set(true)
            }
        } catch (_: Throwable) {
            failed.set(true)
        } finally {
            try {
                writer?.close()
            } catch (_: Throwable) {
                // Ignore.
            }
        }
    }

    private fun drainRemaining() {
        if (failed.get()) {
            queue.clear()
            return
        }
        var writer: BufferedWriter? = null
        try {
            writer = openWriter()
            while (true) {
                val line = queue.poll() ?: break
                writer.write(line)
                writer.newLine()
                writtenBytes.addAndGet(line.length.toLong() + 1L)
            }
            writer.flush()
        } catch (_: Throwable) {
            failed.set(true)
        } finally {
            try {
                writer?.close()
            } catch (_: Throwable) {
                // Ignore.
            }
        }
    }

    private fun appendLine(line: String) {
        FileOutputStream(sessionFile, true).use { fos ->
            OutputStreamWriter(fos, StandardCharsets.UTF_8).use { osw ->
                BufferedWriter(osw).use { writer ->
                    writer.write(line)
                    writer.newLine()
                    writer.flush()
                }
            }
        }
        writtenBytes.addAndGet(line.length.toLong() + 1L)
    }

    private fun openWriter(): BufferedWriter {
        val fos = FileOutputStream(sessionFile, true)
        return BufferedWriter(OutputStreamWriter(fos, StandardCharsets.UTF_8), 8 * 1024)
    }

    private fun maybeCapContinuous() {
        try {
            if (store.sessionExceedsCap(sessionFile) || writtenBytes.get() >= store.maxSessionBytes) {
                continuousCapped.set(true)
            }
            if (store.totalBytes() > store.maxTotalBytes) {
                store.cleanup(keepNewest = store.maxSessions)
            }
        } catch (_: Throwable) {
            continuousCapped.set(true)
        }
    }
}
