package com.malek.voiceagent.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.malek.voiceagent.ai.ImagePart
import java.io.ByteArrayOutputStream

/** Turns camera frames, screenshots and picked files into small JPEG parts for the AI. */
object ImageUtils {

    /** Scales a bitmap down to [maxDim] and encodes it as a base64 JPEG. */
    fun toImagePart(bitmap: Bitmap, maxDim: Int = 1024, quality: Int = 72): ImagePart {
        val scaled = scaleDown(bitmap, maxDim)
        val out = ByteArrayOutputStream()
        try {
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            return ImagePart(
                base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP),
                mimeType = "image/jpeg"
            )
        } finally {
            // Recycle the scaled copy we created; never recycle the caller's bitmap.
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        }
    }

    /** Decodes an image picked from the gallery or a file manager. Returns null on failure. */
    fun fromUri(context: Context, uri: Uri, maxDim: Int = 1024): ImagePart? {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
            try {
                return toImagePart(bitmap, maxDim)
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Decodes raw JPEG bytes (from ImageCapture) and applies the given rotation. */
    fun fromJpegBytes(bytes: ByteArray, rotationDegrees: Int, maxDim: Int = 1024, quality: Int = 72): ImagePart? {
        return try {
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val rotated = if (rotationDegrees != 0) {
                val matrix = android.graphics.Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, false)
            } else {
                bitmap
            }
            try {
                return toImagePart(rotated, maxDim, quality)
            } finally {
                if (rotated !== bitmap && !rotated.isRecycled) rotated.recycle()
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun scaleDown(src: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(src.width, src.height)
        if (maxSide <= maxDim) return src
        val ratio = maxDim.toFloat() / maxSide
        val width = (src.width * ratio).toInt().coerceAtLeast(1)
        val height = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, width, height, true)
    }

    private fun sampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= maxDim && height / (sample * 2) >= maxDim) {
            sample *= 2
        }
        return sample
    }
}
