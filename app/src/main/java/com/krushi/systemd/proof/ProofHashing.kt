package com.krushi.systemd.proof

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.graphics.scale
import com.krushi.systemd.config.SystemDConfig
import java.io.InputStream
import java.security.MessageDigest
import kotlin.math.max

/**
 * Pure and Android-bitmap hashing helpers for duplicate file (SHA-256) and
 * near-identical photo (64-bit difference hash / dHash) proof validation.
 */
object ProofHashing {

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(separator = "") { b ->
            ((b.toInt() and 0xFF) + 0x100).toString(16).substring(1)
        }
    }

    fun sha256Stream(inputStream: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        while (true) {
            val read = inputStream.read(buffer)
            if (read <= 0) break
            md.update(buffer, 0, read)
        }
        return md.digest().joinToString(separator = "") { b ->
            ((b.toInt() and 0xFF) + 0x100).toString(16).substring(1)
        }
    }

    /**
     * Computes a 64-bit dHash from a 9x8 row-major luminance grid.
     * Adjacent horizontal differences capture structural layout while tolerating minor hand tremor.
     */
    fun computeDHashFromLuma(luma9x8: IntArray): Long {
        require(luma9x8.size == 9 * 8) { "Expected 9x8 luminance array (72 pixels), got ${luma9x8.size}" }
        var hash = 0L
        var bitIndex = 0
        for (y in 0 until 8) {
            val rowOffset = y * 9
            for (x in 0 until 8) {
                val left = luma9x8[rowOffset + x]
                val right = luma9x8[rowOffset + x + 1]
                if (left > right) {
                    hash = hash or (1L shl bitIndex)
                }
                bitIndex++
            }
        }
        return hash
    }

    fun hammingDistance(first: Long, second: Long): Int =
        java.lang.Long.bitCount(first xor second)

    fun isNearDuplicatePhoto(
        candidateHash: Long,
        existingHashes: Iterable<Long>,
        maxDistance: Int = SystemDConfig.PROOF_MAX_PERCEPTUAL_DISTANCE
    ): Boolean = existingHashes.any { existing ->
        hammingDistance(candidateHash, existing) <= maxDistance
    }

    fun computePhotoPerceptualHash(bitmap: Bitmap): Long {
        val scaled = bitmap.scale(9, 8, filter = true)
        return try {
            val pixels = IntArray(9 * 8)
            scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
            val luma = IntArray(9 * 8) { idx ->
                val c = pixels[idx]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                (299 * r + 587 * g + 114 * b) / 1000
            }
            computeDHashFromLuma(luma)
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }

    fun decodeOrientedBitmapSafely(
        contentResolver: ContentResolver,
        uri: Uri,
        maxDimensionPx: Int = 1600
    ): Bitmap {
        val source = ImageDecoder.createSource(contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val longest = max(w, h)
            if (longest > maxDimensionPx && longest > 0) {
                val scale = maxDimensionPx.toFloat() / longest.toFloat()
                decoder.setTargetSize(
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1)
                )
            }
        }
    }
}
