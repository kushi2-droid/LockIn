package com.krushi.systemd.proof

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.krushi.systemd.config.SystemDConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min

sealed interface ProofVerificationResult {
    data class Accepted(
        val sourceType: String,
        val sha256: String,
        val perceptualHash: Long?,
        val wordCount: Int,
        val matchedKeyword: String?,
        val taskId: Long?,
        val taskTitle: String
    ) : ProofVerificationResult

    data class Rejected(val reason: String) : ProofVerificationResult
}

data class ExistingProofFingerprints(
    val sha256Set: Set<String>,
    val photoHashes: List<Long>
)

/**
 * Pure PDF modification-timestamp check helper for session and standalone proof uploads.
 */
object ProofTimestampRules {
    fun validatePdfModifiedEpochMs(
        lastModifiedEpochMs: Long?,
        activeSessionStartEpochMs: Long?,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String? {
        if (lastModifiedEpochMs == null || lastModifiedEpochMs <= 0L) {
            return "Could not read when this PDF was modified. Choose a local PDF saved during your study work."
        }
        if (lastModifiedEpochMs > nowEpochMs + 120_000L) {
            return "Invalid PDF modification timestamp."
        }
        if (activeSessionStartEpochMs != null && activeSessionStartEpochMs > 0L) {
            if (lastModifiedEpochMs < activeSessionStartEpochMs) {
                return "This PDF was modified before the current focus session started."
            }
            return null
        }

        val todayStartEpochMs = Instant.ofEpochMilli(nowEpochMs)
            .atZone(zoneId)
            .toLocalDate()
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()
        if (lastModifiedEpochMs < todayStartEpochMs) {
            return "Outside a focus session, choose a PDF created or modified today."
        }
        return null
    }
}

class ProofVerifier(private val context: Context) {

    private val appContext = context.applicationContext
    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun createLivePhotoTarget(): Pair<File, Uri> {
        val dir = File(appContext.cacheDir, PROOF_CACHE_SUBDIR).apply { mkdirs() }
        val file = File(dir, "proof_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file
        )
        return file to uri
    }

    suspend fun verifyLivePhoto(
        photoFile: File,
        photoUri: Uri,
        taskId: Long?,
        taskTitle: String,
        keywordTargets: List<String>,
        existingFingerprints: ExistingProofFingerprints
    ): ProofVerificationResult = withContext(Dispatchers.IO) {
        try {
            if (!photoFile.exists() || photoFile.length() <= 0L) {
                return@withContext ProofVerificationResult.Rejected("No photo was captured.")
            }

            val sha256 = appContext.contentResolver.openInputStream(photoUri)?.use { stream ->
                ProofHashing.sha256Stream(stream)
            } ?: return@withContext ProofVerificationResult.Rejected("Could not read captured photo.")

            if (sha256 in existingFingerprints.sha256Set) {
                return@withContext ProofVerificationResult.Rejected("Duplicate file: this photo was already submitted earlier.")
            }

            val bitmap = runCatching {
                ProofHashing.decodeOrientedBitmapSafely(appContext.contentResolver, photoUri)
            }.getOrNull() ?: return@withContext ProofVerificationResult.Rejected("Could not decode captured photo.")

            try {
                val pHash = ProofHashing.computePhotoPerceptualHash(bitmap)
                if (ProofHashing.isNearDuplicatePhoto(pHash, existingFingerprints.photoHashes)) {
                    return@withContext ProofVerificationResult.Rejected(
                        "Photo looks too similar to an earlier proof. Take a fresh photo of new notes."
                    )
                }

                val ocrText = runCatching { recognizeBitmapText(bitmap) }.getOrElse { error ->
                    return@withContext ProofVerificationResult.Rejected(
                        "Offline OCR failed (${error.javaClass.simpleName}). Try retaking the photo."
                    )
                }

                val eval = ProofTextMatcher.evaluateOcrText(ocrText, keywordTargets)
                if (!eval.passed) {
                    return@withContext ProofVerificationResult.Rejected(
                        eval.failureReason ?: "Study notes did not pass OCR verification."
                    )
                }

                ProofVerificationResult.Accepted(
                    sourceType = SOURCE_PHOTO,
                    sha256 = sha256,
                    perceptualHash = pHash,
                    wordCount = eval.wordCount,
                    matchedKeyword = eval.matchedKeyword,
                    taskId = taskId,
                    taskTitle = taskTitle
                )
            } finally {
                bitmap.recycle()
            }
        } finally {
            runCatching { photoFile.delete() }
        }
    }

    suspend fun verifyPdf(
        pdfUri: Uri,
        taskId: Long?,
        taskTitle: String,
        keywordTargets: List<String>,
        existingFingerprints: ExistingProofFingerprints,
        activeSessionStartEpochMs: Long?,
        nowEpochMs: Long
    ): ProofVerificationResult = withContext(Dispatchers.IO) {
        val metadata = readPdfMetadata(pdfUri)
        if (!metadata.isPdfLikely) {
            return@withContext ProofVerificationResult.Rejected("Selected file must be a PDF document.")
        }

        val timestampError = ProofTimestampRules.validatePdfModifiedEpochMs(
            lastModifiedEpochMs = metadata.lastModifiedEpochMs,
            activeSessionStartEpochMs = activeSessionStartEpochMs,
            nowEpochMs = nowEpochMs
        )
        if (timestampError != null) {
            return@withContext ProofVerificationResult.Rejected(timestampError)
        }

        val sha256 = appContext.contentResolver.openInputStream(pdfUri)?.use { stream ->
            ProofHashing.sha256Stream(stream)
        } ?: return@withContext ProofVerificationResult.Rejected("Could not read selected PDF.")

        if (sha256 in existingFingerprints.sha256Set) {
            return@withContext ProofVerificationResult.Rejected("Duplicate PDF: this file was already submitted earlier.")
        }

        val combinedText = StringBuilder()
        val pfd = appContext.contentResolver.openFileDescriptor(pdfUri, "r")
            ?: return@withContext ProofVerificationResult.Rejected("Could not open PDF for reading.")

        try {
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount <= 0) {
                    return@withContext ProofVerificationResult.Rejected("PDF has no readable pages.")
                }
                val pagesToCheck = min(renderer.pageCount, SystemDConfig.PROOF_MAX_PDF_PAGES_FOR_OCR)
                for (index in 0 until pagesToCheck) {
                    renderer.openPage(index).use { page ->
                        val bitmap = renderPdfPageToBitmap(page)
                        try {
                            val pageText = recognizeBitmapText(bitmap)
                            if (pageText.isNotBlank()) {
                                combinedText.append(pageText).append('\n')
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        } catch (e: SecurityException) {
            return@withContext ProofVerificationResult.Rejected("Password-protected or restricted PDFs cannot be verified.")
        } catch (e: Exception) {
            return@withContext ProofVerificationResult.Rejected("Could not render PDF (${e.javaClass.simpleName}).")
        } finally {
            runCatching { pfd.close() }
        }

        val eval = ProofTextMatcher.evaluateOcrText(combinedText.toString(), keywordTargets)
        if (!eval.passed) {
            return@withContext ProofVerificationResult.Rejected(
                eval.failureReason ?: "PDF text did not pass verification."
            )
        }

        ProofVerificationResult.Accepted(
            sourceType = SOURCE_PDF,
            sha256 = sha256,
            perceptualHash = null,
            wordCount = eval.wordCount,
            matchedKeyword = eval.matchedKeyword,
            taskId = taskId,
            taskTitle = taskTitle
        )
    }

    private fun renderPdfPageToBitmap(page: PdfRenderer.Page): Bitmap {
        val maxSide = 1600f
        val scale = (maxSide / maxOf(page.width, page.height).coerceAtLeast(1)).coerceIn(1f, 3f)
        val width = (page.width * scale).toInt().coerceAtLeast(1)
        val height = (page.height * scale).toInt().coerceAtLeast(1)
        val bitmap = createBitmap(width, height)
        // PDFs render transparent backgrounds; fill white so dark text remains high-contrast for ML Kit OCR.
        Canvas(bitmap).drawColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }

    private suspend fun recognizeBitmapText(bitmap: Bitmap): String =
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(bitmap, 0)
            textRecognizer.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) {
                        cont.resume(result.text.orEmpty())
                    }
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) {
                        cont.resumeWithException(error)
                    }
                }
        }

    private data class PdfMetadata(
        val isPdfLikely: Boolean,
        val lastModifiedEpochMs: Long?
    )

    private fun readPdfMetadata(uri: Uri): PdfMetadata {
        val mime = appContext.contentResolver.getType(uri)
        var displayName: String? = null
        var lastModified: Long? = null

        val projection = arrayOf(
            OpenableColumns.DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        runCatching {
            appContext.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                        lastModified = cursor.getLong(modIdx)
                    }
                }
            }
        }

        val isPdf = mime == "application/pdf" ||
            displayName?.lowercase()?.endsWith(".pdf") == true ||
            uri.lastPathSegment?.lowercase()?.endsWith(".pdf") == true

        return PdfMetadata(
            isPdfLikely = isPdf,
            lastModifiedEpochMs = lastModified
        )
    }

    companion object {
        const val SOURCE_PHOTO = "PHOTO"
        const val SOURCE_PDF = "PDF"
        private const val PROOF_CACHE_SUBDIR = "proofs"
    }
}
