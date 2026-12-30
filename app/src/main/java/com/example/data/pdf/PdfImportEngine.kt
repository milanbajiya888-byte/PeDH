package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.data.local.SecureTempManager
import com.example.domain.model.ImportedPdfInfo
import com.example.domain.model.PrivacyError
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

sealed class ImportResult {
    data class Success(val tempFile: File, val info: ImportedPdfInfo) : ImportResult()
    data class Failure(val error: PrivacyError, val tempFile: File? = null) : ImportResult()
}

/**
 * Handles privacy-safe PDF import via Android Storage Access Framework (SAF).
 * Never requests broad storage permissions; copies stream into an app-private
 * secure temporary file that is zero-wiped when processing ends.
 */
class PdfImportEngine(
    private val context: Context,
    private val tempManager: SecureTempManager
) {

    suspend fun importFromUri(uri: Uri, password: String? = null): ImportResult = withContext(Dispatchers.IO) {
        val (displayName, reportedSize) = queryDisplayNameAndSize(uri)
        if (!tempManager.hasSufficientStorage(reportedSize.coerceAtLeast(1024L * 1024L))) {
            return@withContext ImportResult.Failure(PrivacyError.InsufficientStorage())
        }

        val tempFile = tempManager.createTempPdf("import")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext ImportResult.Failure(
                    PrivacyError.CorruptedFile("Unable to open the selected document.")
                )
            input.use { inStream ->
                FileOutputStream(tempFile).use { outStream ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (inStream.read(buffer).also { read = it } != -1) {
                        outStream.write(buffer, 0, read)
                    }
                    outStream.fd.sync()
                }
            }
        } catch (e: IOException) {
            tempManager.secureDelete(tempFile)
            return@withContext ImportResult.Failure(
                PrivacyError.ProcessingFailed("Could not copy document to private workspace.")
            )
        } catch (e: SecurityException) {
            tempManager.secureDelete(tempFile)
            return@withContext ImportResult.Failure(
                PrivacyError.ProcessingFailed("Permission to read the selected PDF was denied.")
            )
        }

        if (!tempFile.exists() || tempFile.length() == 0L) {
            tempManager.secureDelete(tempFile)
            return@withContext ImportResult.Failure(
                PrivacyError.CorruptedFile("The selected file is empty.")
            )
        }

        return@withContext inspectPdfFile(
            file = tempFile,
            displayName = displayName,
            password = password,
            isSyntheticSample = false
        )
    }

    suspend fun inspectPdfFile(
        file: File,
        displayName: String,
        password: String? = null,
        isSyntheticSample: Boolean = false
    ): ImportResult = withContext(Dispatchers.IO) {
        var doc: PDDocument? = null
        try {
            doc = if (!password.isNullOrEmpty()) {
                PDDocument.load(file, password)
            } else {
                PDDocument.load(file)
            }

            if (doc.numberOfPages <= 0) {
                return@withContext ImportResult.Failure(
                    PrivacyError.CorruptedFile("This PDF contains no pages."),
                    tempFile = file
                )
            }

            val infoDict = doc.documentInformation
            val metaKeys = mutableListOf<String>()
            infoDict?.let {
                if (!it.author.isNullOrBlank()) metaKeys += "Author"
                if (!it.creator.isNullOrBlank()) metaKeys += "Creator"
                if (!it.producer.isNullOrBlank()) metaKeys += "Producer"
                if (!it.title.isNullOrBlank()) metaKeys += "Title"
                if (!it.subject.isNullOrBlank()) metaKeys += "Subject"
                if (!it.keywords.isNullOrBlank()) metaKeys += "Keywords"
                if (it.creationDate != null) metaKeys += "CreationDate"
                if (it.modificationDate != null) metaKeys += "ModDate"
                it.metadataKeys?.forEach { key ->
                    if (key !in metaKeys && !it.getCustomMetadataValue(key).isNullOrBlank()) {
                        metaKeys += key
                    }
                }
            }

            val catalog = doc.documentCatalog
            val hasXmp = catalog?.metadata != null
            val embeddedCount = try {
                catalog?.names?.embeddedFiles?.names?.size ?: 0
            } catch (_: Exception) {
                0
            }
            val formCount = try {
                catalog?.acroForm?.fields?.size ?: 0
            } catch (_: Exception) {
                0
            }
            var annotationCount = 0
            for (i in 0 until doc.numberOfPages) {
                annotationCount += runCatching { doc.getPage(i).annotations?.size ?: 0 }.getOrDefault(0)
            }

            // If user supplied a password to decrypt, save a decrypted private working copy
            // so Android PdfRenderer can render pages cleanly without the password prompt.
            val workingFile = if (!password.isNullOrEmpty() && doc.isEncrypted) {
                doc.setAllSecurityToBeRemoved(true)
                val decrypted = tempManager.createTempPdf("decrypted")
                doc.save(decrypted)
                tempManager.secureDelete(file)
                decrypted
            } else {
                file
            }

            val importedInfo = ImportedPdfInfo(
                displayName = displayName,
                fileSizeBytes = workingFile.length(),
                pageCount = doc.numberOfPages,
                isEncrypted = !password.isNullOrEmpty(),
                isSyntheticSample = isSyntheticSample,
                hasAttachments = embeddedCount > 0,
                attachmentCount = embeddedCount,
                annotationCount = annotationCount,
                formFieldCount = formCount,
                metadataKeys = metaKeys,
                hasXmpMetadata = hasXmp
            )
            ImportResult.Success(workingFile, importedInfo)
        } catch (_: InvalidPasswordException) {
            if (!password.isNullOrEmpty()) {
                ImportResult.Failure(PrivacyError.WrongPassword(), tempFile = file)
            } else {
                ImportResult.Failure(PrivacyError.PasswordProtected(), tempFile = file)
            }
        } catch (_: OutOfMemoryError) {
            tempManager.secureDelete(file)
            ImportResult.Failure(PrivacyError.OutOfMemory())
        } catch (_: IOException) {
            tempManager.secureDelete(file)
            ImportResult.Failure(
                PrivacyError.CorruptedFile("This file is corrupted or uses an unsupported PDF structure.")
            )
        } catch (e: Exception) {
            tempManager.secureDelete(file)
            ImportResult.Failure(
                PrivacyError.ProcessingFailed("Failed to inspect PDF (${e.javaClass.simpleName}).")
            )
        } finally {
            runCatching { doc?.close() }
        }
    }

    /**
     * Renders a single PDF page onto a white ARGB_8888 Bitmap using Android PdfRenderer
     * with OOM-safe dimension capping. Caller MUST recycle the returned Bitmap when done.
     */
    fun renderPageBitmap(
        pdfFile: File,
        pageIndex: Int,
        targetDpi: Int = 200,
        maxDimensionPx: Int = 2800
    ): Bitmap? {
        var fd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        return try {
            fd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(fd)
            if (pageIndex !in 0 until renderer.pageCount) return null
            page = renderer.openPage(pageIndex)

            val scale = targetDpi.coerceIn(72, 300) / 72f
            var width = (page.width * scale).toInt().coerceAtLeast(1)
            var height = (page.height * scale).toInt().coerceAtLeast(1)

            val maxSide = maxOf(width, height)
            if (maxSide > maxDimensionPx) {
                val factor = maxDimensionPx.toFloat() / maxSide.toFloat()
                width = (width * factor).toInt().coerceAtLeast(1)
                height = (height * factor).toInt().coerceAtLeast(1)
            }

            val bitmap = createSafeBitmap(width, height) ?: return null
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        } catch (_: OutOfMemoryError) {
            // Retry once at safer resolution
            try {
                page?.close()
                renderer?.close()
                fd?.close()
            } catch (_: Exception) {
            }
            if (targetDpi > 110) renderPageBitmap(pdfFile, pageIndex, targetDpi = 100, maxDimensionPx = 1400) else null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { page?.close() }
            runCatching { renderer?.close() }
            runCatching { fd?.close() }
        }
    }

    private fun createSafeBitmap(width: Int, height: Int): Bitmap? {
        return try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = "document.pdf"
        var size = 0L
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        val candidate = cursor.getString(nameIdx)
                        if (!candidate.isNullOrBlank()) name = sanitizeFileName(candidate)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        } catch (_: Exception) {
            // Keep safe defaults
        }
        return name to size
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim()
        return cleaned.ifEmpty { "document.pdf" }
    }
}
