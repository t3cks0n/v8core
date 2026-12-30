package com.v8core.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

data class EncodedChatImage(
    val thumbnailPath: String,
    val base64Jpeg: String,
    val width: Int,
    val height: Int,
    val byteCount: Int
)

/**
 * Ephemeral in-memory vision attachment (never writes a file to disk).
 */
data class InMemoryImageAttachment(
    val bitmap: Bitmap,
    val base64Jpeg: String,
    val width: Int,
    val height: Int,
    val byteCount: Int
)

/**
 * Downscales images to <= 512px longest edge, compresses to JPEG q85 base64,
 * and saves a compact persistent thumbnail under filesDir/chat_images/.
 */
object ChatImageEncoder {
    const val MAX_EDGE_PX = 512
    private const val JPEG_QUALITY = 85

    fun encodeUriInMemory(context: Context, uri: Uri, maxEdgePx: Int = MAX_EDGE_PX): InMemoryImageAttachment? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { inp ->
                BitmapFactory.decodeStream(inp, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
            }
            val raw = context.contentResolver.openInputStream(uri)?.use { inp ->
                BitmapFactory.decodeStream(inp, null, opts)
            } ?: return@runCatching null
            encodeInMemory(raw, maxEdgePx)
        }.getOrNull()
    }

    fun encodeFileInMemory(sourceFile: File, maxEdgePx: Int = MAX_EDGE_PX): InMemoryImageAttachment? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
            }
            val raw = BitmapFactory.decodeFile(sourceFile.absolutePath, opts) ?: return@runCatching null
            encodeInMemory(raw, maxEdgePx)
        }.getOrNull()
    }

    private fun encodeInMemory(decoded: Bitmap, maxEdgePx: Int): InMemoryImageAttachment {
        val scaled = scaleDownIfNeeded(decoded, maxEdgePx)
        if (scaled !== decoded) decoded.recycle()

        val jpegBytes = ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        }
        return InMemoryImageAttachment(
            bitmap = scaled,
            base64Jpeg = Base64.encodeToString(jpegBytes, Base64.NO_WRAP),
            width = scaled.width,
            height = scaled.height,
            byteCount = jpegBytes.size
        )
    }

    fun encodeFromFile(context: Context, sourceFile: File, maxEdgePx: Int = MAX_EDGE_PX): EncodedChatImage? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
            }
            val raw = BitmapFactory.decodeFile(sourceFile.absolutePath, opts) ?: return@runCatching null
            persistAndEncode(context, raw, maxEdgePx)
        }.getOrNull()
    }

    fun encodeFromUri(context: Context, uri: Uri, maxEdgePx: Int = MAX_EDGE_PX): EncodedChatImage? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { inp ->
                BitmapFactory.decodeStream(inp, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
            }
            val raw = context.contentResolver.openInputStream(uri)?.use { inp ->
                BitmapFactory.decodeStream(inp, null, opts)
            } ?: return@runCatching null
            persistAndEncode(context, raw, maxEdgePx)
        }.getOrNull()
    }

    fun decodeThumbnail(path: String): Bitmap? =
        runCatching { BitmapFactory.decodeFile(path) }.getOrNull()

    fun encodeCachedThumbnailToBase64(path: String, maxEdgePx: Int = MAX_EDGE_PX): String? {
        val file = File(path)
        if (!file.exists()) return null
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.isEmpty()) return@runCatching null
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun persistAndEncode(context: Context, decoded: Bitmap, maxEdgePx: Int): EncodedChatImage {
        val scaled = scaleDownIfNeeded(decoded, maxEdgePx)
        if (scaled !== decoded) decoded.recycle()

        val jpegBytes = ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        }
        val dir = File(context.filesDir, "chat_images").apply { mkdirs() }
        val thumbFile = File(dir, "img_${System.currentTimeMillis()}_${jpegBytes.size}.jpg")
        FileOutputStream(thumbFile).use { it.write(jpegBytes) }

        val w = scaled.width
        val h = scaled.height
        scaled.recycle()

        return EncodedChatImage(
            thumbnailPath = thumbFile.absolutePath,
            base64Jpeg = Base64.encodeToString(jpegBytes, Base64.NO_WRAP),
            width = w,
            height = h,
            byteCount = jpegBytes.size
        )
    }

    private fun scaleDownIfNeeded(src: Bitmap, maxEdgePx: Int): Bitmap {
        val maxSide = maxOf(src.width, src.height)
        if (maxSide <= maxEdgePx) return src
        val ratio = maxEdgePx.toFloat() / maxSide.toFloat()
        val matrix = Matrix().apply { postScale(ratio, ratio) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    private fun computeInSampleSize(rawWidth: Int, rawHeight: Int, maxEdgePx: Int): Int {
        var sample = 1
        val maxSide = maxOf(rawWidth, rawHeight)
        while ((maxSide / sample) > maxEdgePx * 2) {
            sample *= 2
        }
        return sample
    }
}
