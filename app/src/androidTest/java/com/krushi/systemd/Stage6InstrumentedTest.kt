package com.krushi.systemd

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.proof.ProofVerificationResult
import com.krushi.systemd.proof.ProofVerifier
import com.krushi.systemd.timer.DeviceClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

private class Stage6Clock(
    var epochMs: Long = 200_000_000L,
    var elapsedMs: Long = 1_000_000L,
    var boot: Int = 2
) : DeviceClock {
    override fun nowEpochMs(): Long = epochMs
    override fun nowElapsedMs(): Long = elapsedMs
    override fun bootCount(): Int = boot
}

@RunWith(AndroidJUnit4::class)
class Stage6InstrumentedTest {

    @Test
    fun manifestIncludesCameraAndExcludesInternetPermission() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        @Suppress("DEPRECATION")
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertFalse(perms.contains(Manifest.permission.INTERNET))
        assertTrue(perms.contains(Manifest.permission.CAMERA))
    }

    @Test
    fun offlineOcrAcceptsHandwrittenOrPrintedNotesAndRejectsShaAndPerceptualDuplicates() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val verifier = ProofVerifier(context)
        val proofsDir = File(context.cacheDir, "proofs").apply { mkdirs() }
        val file1 = File(proofsDir, "stage6_test_1.jpg")
        val file2 = File(proofsDir, "stage6_test_2.jpg")
        val file3 = File(proofsDir, "stage6_test_3.jpg")

        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Stage6Clock()
        val repo = LockInRepository(db, clock) { "2026-12-13" }

        try {
            repo.ensureDefaults()
            renderNotesImage(
                target = file1,
                lines = listOf(
                    "Calculus chapter review derivatives of polynomial functions",
                    "Product rule chain rule implicit differentiation",
                    "Related rates practice worksheet problems completed today"
                ),
                tintCorner = false
            )
            // Recreate virtually identical JPEG with tiny corner pixel tweak -> different SHA-256, same dHash
            renderNotesImage(
                target = file2,
                lines = listOf(
                    "Calculus chapter review derivatives of polynomial functions",
                    "Product rule chain rule implicit differentiation",
                    "Related rates practice worksheet problems completed today"
                ),
                tintCorner = true
            )
            // Short insufficient-word shot (< 15 words)
            renderNotesImage(
                target = file3,
                lines = listOf("Calculus short note"),
                tintCorner = false
            )

            val uri1 = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file1)
            val uri1Dup = File(proofsDir, "stage6_test_1_dup.jpg").apply {
                file1.copyTo(this, overwrite = true)
            }
            val uri1DupContent = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", uri1Dup)
            val uri2 = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file2)
            val uri3 = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file3)

            // 1. Offline ML Kit OCR accepts valid study image offline without INTERNET permission
            val first = verifier.verifyLivePhoto(
                photoFile = file1,
                photoUri = uri1,
                taskId = null,
                taskTitle = "Calculus derivatives",
                keywordTargets = listOf("Calculus derivatives"),
                existingFingerprints = repo.getExistingProofFingerprints()
            )
            assertTrue("Expected offline OCR acceptance, got $first", first is ProofVerificationResult.Accepted)
            val accepted = first as ProofVerificationResult.Accepted
            assertTrue(accepted.wordCount >= 15)
            repo.submitAcceptedProof(accepted)

            // 2. Exact byte-identical file is rejected by SHA-256
            val dupSha = verifier.verifyLivePhoto(
                photoFile = uri1Dup,
                photoUri = uri1DupContent,
                taskId = null,
                taskTitle = "Calculus derivatives",
                keywordTargets = listOf("Calculus derivatives"),
                existingFingerprints = repo.getExistingProofFingerprints()
            )
            assertTrue("Expected SHA-256 duplicate rejection, got $dupSha", dupSha is ProofVerificationResult.Rejected)

            // 3. Re-encoded near-identical photo is rejected by perceptual hash
            val dupPerceptual = verifier.verifyLivePhoto(
                photoFile = file2,
                photoUri = uri2,
                taskId = null,
                taskTitle = "Calculus derivatives",
                keywordTargets = listOf("Calculus derivatives"),
                existingFingerprints = repo.getExistingProofFingerprints()
            )
            assertTrue("Expected perceptual hash rejection, got $dupPerceptual", dupPerceptual is ProofVerificationResult.Rejected)

            // 4. Short text image (< 15 words) is rejected
            val tooShort = verifier.verifyLivePhoto(
                photoFile = file3,
                photoUri = uri3,
                taskId = null,
                taskTitle = "Calculus derivatives",
                keywordTargets = listOf("Calculus derivatives"),
                existingFingerprints = repo.getExistingProofFingerprints()
            )
            assertTrue("Expected <15 word rejection, got $tooShort", tooShort is ProofVerificationResult.Rejected)
        } finally {
            file1.delete()
            file2.delete()
            file3.delete()
            File(proofsDir, "stage6_test_1_dup.jpg").delete()
            db.close()
        }
    }

    @Test
    fun repositoryEndsLongStrictSessionEarlyOnlyAfter25MinutesAndNeverOn25MinutePreset() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Stage6Clock()
        val repo = LockInRepository(db, clock) { "2026-12-13" }

        try {
            repo.ensureDefaults()

            // 25-minute Strict session: Add proof saves to vault and keeps session running
            repo.startFocusSession(25, 0, 0, null, null, isStrictMode = true)
            val outcome25 = repo.submitAcceptedProof(
                ProofVerificationResult.Accepted(
                    sourceType = ProofVerifier.SOURCE_PHOTO,
                    sha256 = "sha-25m-proof",
                    perceptualHash = 111L,
                    wordCount = 20,
                    matchedKeyword = "calculus",
                    taskId = null,
                    taskTitle = "Calculus homework"
                )
            )
            assertFalse(outcome25.endedSessionEarly)
            assertTrue(repo.getTimerState().isSessionActive)

            // Cancel 25m via Emergency Exit so we can start a 45m Strict session
            repo.triggerEmergencyExit()
            clock.epochMs += 11 * 60_000L
            clock.elapsedMs += 11 * 60_000L

            // 45-minute Strict session: before 25m does NOT end early; at 25m ends early
            repo.startFocusSession(45, 0, 0, null, null, isStrictMode = true)
            clock.epochMs += 10 * 60_000L
            clock.elapsedMs += 10 * 60_000L
            val tooEarly45 = repo.submitAcceptedProof(
                ProofVerificationResult.Accepted(
                    sourceType = ProofVerifier.SOURCE_PDF,
                    sha256 = "sha-45m-too-early",
                    perceptualHash = null,
                    wordCount = 19,
                    matchedKeyword = "physics",
                    taskId = null,
                    taskTitle = "Physics reading"
                )
            )
            assertFalse(tooEarly45.endedSessionEarly)
            assertTrue(repo.getTimerState().isSessionActive)

            // Advance +15m -> 25m total focus elapsed -> proof now unlocks Strict session early
            clock.epochMs += 15 * 60_000L
            clock.elapsedMs += 15 * 60_000L
            val unlock45 = repo.submitAcceptedProof(
                ProofVerificationResult.Accepted(
                    sourceType = ProofVerifier.SOURCE_PHOTO,
                    sha256 = "sha-45m-unlock",
                    perceptualHash = 222L,
                    wordCount = 24,
                    matchedKeyword = "physics",
                    taskId = null,
                    taskTitle = "Physics reading"
                )
            )
            assertTrue(unlock45.endedSessionEarly)
            assertFalse(repo.getTimerState().isSessionActive)

            val latestLog = db.stateDao().getLatestSessionLog()!!
            assertTrue(latestLog.completed)
            assertTrue(latestLog.endedByProof)
            assertFalse(latestLog.endedByEmergencyExit)
            assertEquals(25 * 60_000L, latestLog.focusedDurationMs)

            val records = repo.observeProofRecords().first()
            assertEquals(3, records.size)
        } finally {
            db.close()
        }
    }

    private fun renderNotesImage(
        target: File,
        lines: List<String>,
        tintCorner: Boolean
    ) {
        val bmp = Bitmap.createBitmap(1200, 600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 36f
            typeface = Typeface.SANS_SERIF
        }
        var y = 120f
        for (line in lines) {
            canvas.drawText(line, 60f, y, paint)
            y += 90f
        }
        if (tintCorner) {
            paint.color = Color.DKGRAY
            canvas.drawPoint(1f, 1f, paint)
        }
        FileOutputStream(target).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        bmp.recycle()
    }
}
