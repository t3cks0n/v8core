package com.v8core.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileOutputStream

enum class ModelSource(val label: String) {
    SAF("SAF"),
    ADB("ADB"),
    SHARED("SHARED")
}

data class InstalledModel(
    val id: String,
    val name: String,
    val kind: ModelKind,
    val source: ModelSource,
    val path: String,
    val validation: ModelValidationResult,
    val relativeGroup: String = "",
    val storageMode: StorageMode = StorageMode.IN_PLACE,
    val autoDiffusionType: Int? = validation.autoDiffusionType,
    val supportsImg2Img: Boolean = validation.supportsImg2Img,
    val metadataSummary: String = validation.metadataSummary,
    val backendTag: String = validation.backendTag,
    val quantTag: String? = validation.quantTag,
    val pairedMmprojPath: String? = validation.pairedMmprojPath
) {
    val configPath: String
        get() = File(path, "config.json").absolutePath

    val displayPathLabel: String
        get() = if (relativeGroup.isNotEmpty()) "$relativeGroup / $name" else name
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

    fun scanModels(
        customRoots: Set<String> = emptySet(),
        hasAllFilesAccess: Boolean = false
    ): List<InstalledModel> {
        ensureDirectories()
        val seenCanonical = mutableSetOf<String>()
        val result = mutableListOf<InstalledModel>()

        fun addDiscovered(
            root: File,
            source: ModelSource,
            storageMode: StorageMode,
            forcedKind: ModelKind? = null
        ) {
            val discovered = ModelValidator.discoverModels(root, maxDepth = 4)
            for (d in discovered) {
                val canonical = runCatching { File(d.path).canonicalPath }.getOrDefault(d.path)
                if (!seenCanonical.add(canonical)) continue
                val kind = forcedKind ?: d.kind
                result.add(
                    InstalledModel(
                        id = "${source.name}:${kind.name}:$canonical",
                        name = d.name,
                        kind = kind,
                        source = source,
                        path = d.path,
                        validation = d.validation,
                        relativeGroup = d.relativeGroup,
                        storageMode = storageMode,
                        autoDiffusionType = d.validation.autoDiffusionType,
                        supportsImg2Img = d.validation.supportsImg2Img,
                        metadataSummary = d.validation.metadataSummary,
                        backendTag = d.validation.backendTag,
                        quantTag = d.validation.quantTag,
                        pairedMmprojPath = d.validation.pairedMmprojPath
                    )
                )
            }
        }

        // 1. App-private SAF-copied models
        addDiscovered(
            root = internalModelsRoot,
            source = ModelSource.SAF,
            storageMode = StorageMode.APP_PRIVATE
        )

        // 2. External ADB-pushable app folder
        externalModelsRoot?.let { ext ->
            addDiscovered(
                root = ext,
                source = ModelSource.ADB,
                storageMode = StorageMode.IN_PLACE
            )
        }

        // 3. Shared roots (default + user-linked) when All Files Access is granted
        if (hasAllFilesAccess) {
            val allShared = LinkedHashSet<String>()
            allShared.add(DEFAULT_SHARED_ROOT)
            allShared.addAll(customRoots)
            for (rootPath in allShared) {
                val rootFile = File(rootPath)
                if (rootFile.exists() && rootFile.isDirectory) {
                    addDiscovered(
                        root = rootFile,
                        source = ModelSource.SHARED,
                        storageMode = StorageMode.IN_PLACE
                    )
                }
            }
        }

        return result.sortedWith(
            compareBy({ it.kind.ordinal }, { it.relativeGroup.lowercase() }, { it.name.lowercase() })
        )
    }

    fun resolveTreeUriToPath(treeUri: Uri): String? {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri) ?: return@runCatching null
            if (!docId.startsWith("primary:", ignoreCase = false)) {
                return@runCatching null
            }
            val rel = docId.removePrefix("primary:").trim('/')
            val path = if (rel.isEmpty()) "/storage/emulated/0" else "/storage/emulated/0/$rel"
            if (File(path).isDirectory) path else null
        }.getOrNull()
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
            validation = validation,
            relativeGroup = kind.dirName,
            storageMode = StorageMode.APP_PRIVATE
        )
    }

    fun deleteModel(model: InstalledModel): Boolean {
        val target = File(model.path)
        if (!target.exists()) return true
        return if (target.isFile) target.delete() else target.deleteRecursively()
    }

    fun copyUriToCacheFile(uri: Uri, prefix: String = "sd_input"): String? {
        return runCatching {
            val outFile = File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.png")
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(outFile).use { out -> inp.copyTo(out) }
            } ?: return@runCatching null
            outFile.absolutePath
        }.getOrNull()
    }

    fun listGeneratedImages(): List<File> =
        outputsDir.listFiles { f ->
            f.isFile && (f.extension.equals("png", ignoreCase = true) || f.extension.equals("jpg", ignoreCase = true))
        }?.sortedByDescending { it.lastModified() } ?: emptyList()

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

    companion object {
        const val DEFAULT_SHARED_ROOT = "/storage/emulated/0/v8core_models"
    }
}
