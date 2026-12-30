package com.v8core.app.data

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

data class GalleryImageItem(
    val id: String,
    val uriString: String,
    val filePath: String,
    val displayName: String,
    val sizeBytes: Long,
    val timestampMs: Long
)

/**
 * Lists non-incognito renders from MediaStore (Pictures/v8core/) with direct File fallback.
 */
class DiffusionGalleryRepository(private val context: Context) {

    fun listGalleryImages(): List<GalleryImageItem> {
        val byKey = LinkedHashMap<String, GalleryImageItem>()

        // 1. MediaStore Pictures/v8core/
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val projection = arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.SIZE,
                    MediaStore.Images.Media.DATE_MODIFIED,
                    MediaStore.Images.Media.RELATIVE_PATH
                )
                val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
                val selectionArgs = arrayOf("%v8core%")
                val sortOrder = "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
                context.contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                    val modCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol) ?: continue
                        val size = cursor.getLong(sizeCol)
                        val tsMs = cursor.getLong(modCol) * 1000L
                        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        val guessedFile = File(
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                            "v8core/$name"
                        )
                        val item = GalleryImageItem(
                            id = "ms:$id",
                            uriString = uri.toString(),
                            filePath = if (guessedFile.exists()) guessedFile.absolutePath else "",
                            displayName = name,
                            sizeBytes = size,
                            timestampMs = tsMs
                        )
                        byKey[name] = item
                    }
                }
            }
        }

        // 2. Direct File fallback (Pictures/v8core/ + private outputs/ + sd_gallery/)
        val fallbackDirs = listOfNotNull(
            runCatching {
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "v8core")
            }.getOrNull(),
            File(context.filesDir, "sd_gallery"),
            File(context.filesDir, "outputs")
        )
        for (dir in fallbackDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val files = dir.listFiles { f ->
                f.isFile && f.length() > 0L && (
                    f.extension.equals("png", ignoreCase = true) ||
                        f.extension.equals("jpg", ignoreCase = true) ||
                        f.extension.equals("jpeg", ignoreCase = true)
                    )
            } ?: continue
            for (f in files) {
                if (byKey.containsKey(f.name)) continue
                byKey[f.name] = GalleryImageItem(
                    id = "file:${f.absolutePath}",
                    uriString = "",
                    filePath = f.absolutePath,
                    displayName = f.name,
                    sizeBytes = f.length(),
                    timestampMs = f.lastModified()
                )
            }
        }

        return byKey.values.sortedByDescending { it.timestampMs }
    }

    fun delete(item: GalleryImageItem): Boolean {
        var ok = false
        if (item.uriString.isNotBlank()) {
            ok = runCatching {
                val uri = Uri.parse(item.uriString)
                context.contentResolver.delete(uri, null, null) > 0
            }.getOrDefault(false) || ok
        }
        if (item.filePath.isNotBlank()) {
            val f = File(item.filePath)
            if (f.exists()) {
                ok = f.delete() || ok
            }
        }
        return ok
    }

    fun buildShareIntent(item: GalleryImageItem): Intent? {
        val shareUri: Uri = when {
            item.uriString.isNotBlank() -> Uri.parse(item.uriString)
            item.filePath.isNotBlank() && File(item.filePath).exists() -> runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    File(item.filePath)
                )
            }.getOrNull() ?: return null
            else -> return null
        }
        val mime = if (item.displayName.endsWith(".jpg", ignoreCase = true) ||
            item.displayName.endsWith(".jpeg", ignoreCase = true)
        ) "image/jpeg" else "image/png"
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
