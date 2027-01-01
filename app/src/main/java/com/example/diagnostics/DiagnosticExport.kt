package com.example.diagnostics

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Packs diagnostic session files into a cache zip and opens the Android share sheet.
 * GPS-bearing logs stay in app-private storage until the user explicitly exports.
 */
object DiagnosticExport {
    fun share(context: Context): Boolean {
        return try {
            val zip = buildExportZip(context) ?: return false
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                zip
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Celestial Sextant diagnostics")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Export diagnostics")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            DiagnosticLogger.logEvent("export", "Shared ${zip.name}")
            true
        } catch (t: Throwable) {
            DiagnosticLogger.logException("DiagnosticExport.share", t)
            false
        }
    }

    fun buildExportZip(context: Context): File? {
        return try {
            val files = DiagnosticLogger.listSessionFiles().ifEmpty {
                DiagnosticLogger.diagnosticsDir(context).listFiles()
                    ?.filter { DiagnosticLogStore.isSessionFile(it.name) }
                    ?: emptyList()
            }
            if (files.isEmpty()) return null
            val outDir = File(context.cacheDir, "diagnostics_export").apply { mkdirs() }
            outDir.listFiles()?.forEach { it.delete() }
            val zipFile = File(outDir, "sextant_diagnostics_${System.currentTimeMillis()}.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
                for (file in files) {
                    zip.putNextEntry(ZipEntry(file.name))
                    BufferedInputStream(FileInputStream(file)).use { input ->
                        input.copyTo(zip)
                    }
                    zip.closeEntry()
                }
            }
            zipFile
        } catch (_: Throwable) {
            null
        }
    }
}
