package com.v8core.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileOutputStream

enum class ModelSource(val label: String) {
    SAF("SAF"),
    ADB("ADB")
}

data class InstalledModel(
    val id: String,
    val name: String,
    val kind: ModelKind,
    val source: ModelSource,
    val path: String,
    val validation: ModelValidationResult
) {
    val configPath: String
        get() = File(path, "config.json").absolutePath
}

class ModelRepository(private val context: Context) {
    val internalModelsRoot: File = File(context.filesDir, "models").apply {
        File(this, ModelKind.LLM.dirName).mkdirs()
        File(this, ModelKind.DIFFUSION.dirName).mkdirs()
    }

    val externalModelsRoot: File? = context.getExternalFilesDir(null)?.let { base ->
        File(base, "models").apply {
            File(this, ModelKind.LLM.dirName).mkdirs()
            File(this, ModelKind.DIFFUSION.dirName).mkdirs()
        }
    }

    val outputsDir: File = File(context.filesDir, "outputs").apply { mkdirs() }

    fun ensureDirectories() {
        for (kind in ModelKind.entries) {
            File(internalModelsRoot, kind.dirName).mkdirs()
            externalModelsRoot?.let { File(it, kind.dirName).mkdirs() }
        }
        outputsDir.mkdirs()
    }

    fun adbPushPath(): String =
        externalModelsRoot?.absolutePath
            ?: "/sdcard/Android/data/${context.packageName}/files/models"

    fun scanModels(): List<InstalledModel> {
        ensureDirectories()
        val result = mutableListOf<InstalledModel>()
        for (kind in ModelKind.entries) {
            scanRoot(File(internalModelsRoot, kind.dirName), kind, ModelSource.SAF, result)
            externalModelsRoot?.let { root ->
                scanRoot(File(root, kind.dirName), kind, ModelSource.ADB, result)
            }
        }
        return result.sortedWith(compareBy({ it.kind.ordinal }, { it.name.lowercase() }))
    }

    private fun scanRoot(
        dir: File,
        kind: ModelKind,
        source: ModelSource,
        out: MutableList<InstalledModel>
    ) {
        val children = dir.listFiles { f -> f.isDirectory } ?: return
        for (folder in children) {
            val validation = ModelValidator.validate(folder, kind)
            out.add(
                InstalledModel(
                    id = "${source.name}:${kind.name}:${folder.absolutePath}",
                    name = folder.name,
                    kind = kind,
                    source = source,
                    path = folder.absolutePath,
                    validation = validation
                )
            )
        }
    }

    fun importFromTreeUri(
        treeUri: Uri,
        kind: ModelKind,
        onProgress: (fileName: String, copiedBytes: Long, totalBytes: Long) -> Unit
    ): InstalledModel? {
        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootName = queryDisplayName(treeUri, rootDocId)
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.takeIf { it.isNotBlank() }
            ?: "${kind.dirName}_${System.currentTimeMillis()}"

        val targetBase = File(internalModelsRoot, kind.dirName).apply { mkdirs() }
        val targetDir = uniqueFolder(targetBase, rootName)
        targetDir.mkdirs()

        val entries = mutableListOf<TreeEntry>()
        collectTreeEntries(treeUri, rootDocId, "", entries)
        val totalBytes = entries.sumOf { it.size.coerceAtLeast(0L) }
        var copiedBytes = 0L
        val buffer = ByteArray(64 * 1024)

        for (entry in entries) {
            val destFile = File(targetDir, entry.relativePath)
            destFile.parentFile?.mkdirs()
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.documentId)
            resolver.openInputStream(docUri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copiedBytes += read
                        onProgress(entry.relativePath, copiedBytes, totalBytes)
                    }
                }
            }
        }

        val validation = ModelValidator.validate(targetDir, kind)
        return InstalledModel(
            id = "${ModelSource.SAF.name}:${kind.name}:${targetDir.absolutePath}",
            name = targetDir.name,
            kind = kind,
            source = ModelSource.SAF,
            path = targetDir.absolutePath,
            validation = validation
        )
    }

    fun deleteModel(model: InstalledModel): Boolean {
        val dir = File(model.path)
        return !dir.exists() || dir.deleteRecursively()
    }

    fun listGeneratedImages(): List<File> =
        outputsDir.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    private fun uniqueFolder(parent: File, baseName: String): File {
        var candidate = File(parent, baseName)
        var idx = 1
        while (candidate.exists()) {
            candidate = File(parent, "${baseName}_$idx")
            idx++
        }
        return candidate
    }

    private data class TreeEntry(
        val documentId: String,
        val relativePath: String,
        val size: Long
    )

    private fun collectTreeEntries(
        treeUri: Uri,
        parentDocId: String,
        relativePrefix: String,
        out: MutableList<TreeEntry>
    ) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val docId = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mime = cursor.getString(2) ?: ""
                val size = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                val rel = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    collectTreeEntries(treeUri, docId, rel, out)
                } else {
                    out.add(TreeEntry(docId, rel, size))
                }
            }
        }
    }

    private fun queryDisplayName(treeUri: Uri, docId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        return context.contentResolver.query(
            docUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }
}
