package com.example.data.local

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

/**
 * Manages app-private temporary files for confidential PDFs.
 * Overwrites file contents with zeros before deletion to reduce residual data exposure.
 * Never exposes files outside the app's private cache directory.
 */
class SecureTempManager(private val context: Context) {

    private val vaultDir: File
        get() = File(context.cacheDir, "vault_tmp").apply {
            if (!exists()) mkdirs()
        }

    fun createTempPdf(prefix: String): File {
        val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9_]"), "_")
        return File(vaultDir, "${safePrefix}_${UUID.randomUUID().toString().take(8)}.pdf")
    }

    fun createPreviewDir(): File {
        val dir = File(vaultDir, "previews_${UUID.randomUUID().toString().take(8)}")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun hasSufficientStorage(requiredBytes: Long): Boolean {
        return try {
            val stat = StatFs(context.cacheDir.absolutePath)
            val available = stat.availableBlocksLong * stat.blockSizeLong
            // Reserve a generous safety cushion for rasterization & rebuild
            available > maxOf(requiredBytes * 4L, 25L * 1024L * 1024L)
        } catch (_: Exception) {
            true
        }
    }

    fun secureDelete(file: File?) {
        if (file == null || !file.exists()) return
        try {
            if (file.isDirectory) {
                file.listFiles()?.forEach { child -> secureDelete(child) }
                file.delete()
                return
            }
            val length = file.length()
            if (length in 1L..MAX_WIPE_BYTES) {
                RandomAccessFile(file, "rw").use { raf ->
                    val chunk = ByteArray(minOf(length.toInt(), 64 * 1024))
                    var remaining = length
                    while (remaining > 0) {
                        val toWrite = minOf(remaining, chunk.size.toLong()).toInt()
                        raf.write(chunk, 0, toWrite)
                        remaining -= toWrite
                    }
                    raf.fd.sync()
                }
            }
        } catch (_: Exception) {
            // Best-effort overwrite before unlink
        } finally {
            file.delete()
        }
    }

    fun wipeAllTempFiles() {
        try {
            val dir = File(context.cacheDir, "vault_tmp")
            if (dir.exists()) {
                dir.listFiles()?.forEach { child -> secureDelete(child) }
            }
        } catch (_: Exception) {
            // Ignore cleanup errors on startup
        }
    }

    fun tempUsageBytes(): Long {
        val dir = File(context.cacheDir, "vault_tmp")
        if (!dir.exists()) return 0L
        return computeDirSize(dir)
    }

    private fun computeDirSize(file: File): Long {
        if (!file.isDirectory) return file.length()
        return file.listFiles()?.sumOf { computeDirSize(it) } ?: 0L
    }

    companion object {
        private const val MAX_WIPE_BYTES = 128L * 1024L * 1024L
    }
}
