package com.example.diagnostics

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.GZIPOutputStream

/**
 * Session-file rotation and cleanup for diagnostic logs.
 *
 * Limits (whichever binds first):
 * - at most [maxSessions] session files
 * - at most [maxTotalBytes] across the diagnostics directory
 *
 * All methods swallow I/O errors so a full disk can never crash the app.
 */
class DiagnosticLogStore(
    val directory: File,
    val maxSessions: Int = DEFAULT_MAX_SESSIONS,
    val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    val maxSessionBytes: Long = DEFAULT_MAX_SESSION_BYTES
) {
    fun ensureDirectory(): Boolean {
        return try {
            directory.exists() || directory.mkdirs()
        } catch (_: Throwable) {
            false
        }
    }

    fun listSessionFiles(): List<File> {
        return try {
            directory.listFiles()
                ?.filter { it.isFile && isSessionFile(it.name) }
                ?.sortedBy { it.lastModified() }
                ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun totalBytes(): Long {
        return try {
            listSessionFiles().sumOf { it.length().coerceAtLeast(0L) }
        } catch (_: Throwable) {
            0L
        }
    }

    /**
     * Gzip leftover uncompressed sessions from a previous crash, then enforce limits
     * *before* opening the new session so the phone never accumulates unbounded logs.
     */
    fun prepareNewSession(sessionId: String): File? {
        return try {
            if (!ensureDirectory()) return null
            gzipLooseJsonlFiles()
            cleanup(keepNewest = maxSessions - 1)
            val file = File(directory, "session_${sessionId}.jsonl")
            if (file.exists()) file.delete()
            file.createNewFile()
            file
        } catch (_: Throwable) {
            null
        }
    }

    fun gzipIfNeeded(file: File): File {
        return try {
            if (!file.exists() || !file.name.endsWith(".jsonl")) return file
            val gz = File(file.parentFile, file.name + ".gz")
            FileInputStream(file).use { input ->
                FileOutputStream(gz).use { fos ->
                    GZIPOutputStream(fos).use { gzip ->
                        input.copyTo(gzip)
                    }
                }
            }
            if (gz.exists() && gz.length() > 0L) {
                file.delete()
                gz
            } else {
                file
            }
        } catch (_: Throwable) {
            file
        }
    }

    fun gzipLooseJsonlFiles() {
        try {
            directory.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".jsonl") }
                ?.forEach { gzipIfNeeded(it) }
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    /**
     * Drop oldest sessions until both the session-count and total-size limits hold.
     * [keepNewest] is the number of existing files to retain (the new session is extra).
     */
    fun cleanup(keepNewest: Int = maxSessions) {
        try {
            if (!directory.exists()) return
            val files = listSessionFiles().toMutableList()
            val keep = keepNewest.coerceAtLeast(0)
            while (files.size > keep) {
                val oldest = files.removeAt(0)
                oldest.delete()
            }
            var total = files.sumOf { it.length().coerceAtLeast(0L) }
            while (files.isNotEmpty() && total > maxTotalBytes) {
                val oldest = files.removeAt(0)
                total -= oldest.length().coerceAtLeast(0L)
                oldest.delete()
            }
        } catch (_: Throwable) {
            // Never throw from cleanup.
        }
    }

    fun sessionExceedsCap(file: File): Boolean {
        return try {
            file.exists() && file.length() >= maxSessionBytes
        } catch (_: Throwable) {
            true
        }
    }

    companion object {
        const val DEFAULT_MAX_SESSIONS = 10
        const val DEFAULT_MAX_TOTAL_BYTES = 20L * 1024L * 1024L
        const val DEFAULT_MAX_SESSION_BYTES = 2L * 1024L * 1024L

        fun isSessionFile(name: String): Boolean {
            return name.startsWith("session_") &&
                (name.endsWith(".jsonl") || name.endsWith(".jsonl.gz"))
        }
    }
}
