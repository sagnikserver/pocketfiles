package com.pocketfiles.explorer.zip

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.pocketfiles.explorer.data.ConflictAction
import com.pocketfiles.explorer.data.ConflictDecision
import com.pocketfiles.explorer.data.ConflictRequest
import com.pocketfiles.explorer.data.DuplicateNameResolver
import com.pocketfiles.explorer.data.FileEntry
import com.pocketfiles.explorer.data.FolderLoadResult
import com.pocketfiles.explorer.data.SafFileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import kotlin.coroutines.coroutineContext

class SafZipRepository(
    private val context: Context,
    private val fileRepo: SafFileRepository
) {
    private val resolver: ContentResolver = context.contentResolver

    suspend fun previewZip(
        zipUri: Uri,
        isCancelled: () -> Boolean
    ): ZipPreviewResult = withContext(Dispatchers.IO) {
        ZipEngine.previewZip(
            openStream = {
                resolver.openInputStream(zipUri)
                    ?: throw IOException("Could not open ZIP file.")
            },
            isCancelled = isCancelled
        )
    }

    suspend fun createZipFromEntries(
        selectedEntries: List<FileEntry>,
        sourceTreeUri: Uri,
        destTreeUri: Uri,
        destFolderDocId: String,
        destFolderName: String,
        requestedZipName: String,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (ZipProgress) -> Unit,
        isCancelled: () -> Boolean
    ): ZipOpResult = withContext(Dispatchers.IO) {
        val normalizedZipName = normalizeZipFileName(requestedZipName)
            ?: return@withContext ZipOpResult.Error("Enter a valid ZIP file name.")

        val destChildren = when (val res = fileRepo.listChildren(destTreeUri, destFolderDocId)) {
            is FolderLoadResult.Success -> res.entries
            is FolderLoadResult.Error -> return@withContext ZipOpResult.Error(res.message)
        }

        val existing = destChildren.firstOrNull {
            it.name.equals(normalizedZipName, ignoreCase = true)
        }

        var finalZipName = normalizedZipName
        var overwriteEntry: FileEntry? = null

        if (existing != null) {
            val decision = onConflict(
                ConflictRequest(
                    itemName = normalizedZipName,
                    isDirectory = existing.isDirectory,
                    destinationFolderName = destFolderName
                )
            )
            when (decision.action) {
                ConflictAction.CANCEL, ConflictAction.SKIP -> return@withContext ZipOpResult.Cancelled
                ConflictAction.KEEP_BOTH -> {
                    finalZipName = DuplicateNameResolver.resolveUniqueName(
                        desiredName = normalizedZipName,
                        existingNames = destChildren.map { it.name },
                        isDirectory = false
                    )
                }
                ConflictAction.OVERWRITE -> {
                    overwriteEntry = existing
                }
            }
        }

        val inputItems = ArrayList<ZipInputItem>()
        try {
            for (entry in selectedEntries) {
                if (isCancelled()) return@withContext ZipOpResult.Cancelled
                collectZipInputItems(
                    treeUri = sourceTreeUri,
                    entry = entry,
                    relativePrefix = "",
                    outItems = inputItems,
                    isCancelled = isCancelled
                )
            }
        } catch (e: Exception) {
            return@withContext ZipOpResult.Error(e.message ?: "Failed to read selected files.")
        }

        if (inputItems.isEmpty()) {
            return@withContext ZipOpResult.Error("Nothing to archive.")
        }

        var createdNewUri: Uri? = null
        val targetUri: Uri = if (overwriteEntry != null) {
            if (overwriteEntry.isDirectory) {
                fileRepo.deleteSingleDocument(Uri.parse(overwriteEntry.uriString))
                val created = DocumentsContract.createDocument(
                    resolver,
                    fileRepo.buildDocumentUri(destTreeUri, destFolderDocId),
                    "application/zip",
                    finalZipName
                ) ?: return@withContext ZipOpResult.Error("Could not create destination ZIP file.")
                createdNewUri = created
                created
            } else {
                Uri.parse(overwriteEntry.uriString)
            }
        } else {
            val created = DocumentsContract.createDocument(
                resolver,
                fileRepo.buildDocumentUri(destTreeUri, destFolderDocId),
                "application/zip",
                finalZipName
            ) ?: return@withContext ZipOpResult.Error("Could not create destination ZIP file.")
            createdNewUri = created
            created
        }

        val sink = object : ZipArchiveOutputSink {
            override fun openOutputStream(): OutputStream {
                val stream = if (overwriteEntry != null && !overwriteEntry.isDirectory) {
                    resolver.openOutputStream(targetUri, "wt")
                        ?: resolver.openOutputStream(targetUri, "w")
                } else {
                    resolver.openOutputStream(targetUri, "w")
                }
                return stream ?: throw IOException("Could not open ZIP file for writing.")
            }

            override fun deletePartialOutput() {
                if (createdNewUri != null) {
                    fileRepo.deleteSingleDocument(createdNewUri)
                }
            }
        }

        ZipEngine.createZip(
            items = inputItems,
            outputSink = sink,
            onProgress = onProgress,
            isCancelled = isCancelled
        )
    }

    suspend fun extractZipToFolder(
        zipUri: Uri,
        destTreeUri: Uri,
        destFolderDocId: String,
        destFolderName: String,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (ZipProgress) -> Unit,
        isCancelled: () -> Boolean
    ): ZipOpResult = withContext(Dispatchers.IO) {
        val target = SafZipExtractTarget(
            resolver = resolver,
            fileRepo = fileRepo,
            destTreeUri = destTreeUri,
            rootDocId = destFolderDocId,
            destinationFolderName = destFolderName
        )

        ZipEngine.extractZip(
            openStream = {
                resolver.openInputStream(zipUri)
                    ?: throw IOException("Could not open ZIP archive.")
            },
            target = target,
            onConflict = onConflict,
            onProgress = onProgress,
            isCancelled = isCancelled
        )
    }

    private suspend fun collectZipInputItems(
        treeUri: Uri,
        entry: FileEntry,
        relativePrefix: String,
        outItems: MutableList<ZipInputItem>,
        isCancelled: () -> Boolean
    ) {
        if (isCancelled()) throw InterruptedException("Cancelled")
        val archivePath = if (relativePrefix.isEmpty()) entry.name else "$relativePrefix/${entry.name}"

        if (entry.isDirectory) {
            outItems.add(
                ZipInputItem.DirectoryItem(
                    archivePath = "$archivePath/",
                    lastModifiedMs = entry.lastModifiedMs
                )
            )
            val children = when (val res = fileRepo.listChildren(treeUri, entry.documentId)) {
                is FolderLoadResult.Success -> res.entries
                is FolderLoadResult.Error -> throw IOException(res.message)
            }
            for (child in children) {
                collectZipInputItems(treeUri, child, archivePath, outItems, isCancelled)
            }
        } else {
            val uri = Uri.parse(entry.uriString)
            outItems.add(
                ZipInputItem.FileItem(
                    archivePath = archivePath,
                    sizeBytes = entry.sizeBytes,
                    lastModifiedMs = entry.lastModifiedMs,
                    openStream = {
                        resolver.openInputStream(uri)
                            ?: throw IOException("Could not open \"${entry.name}\"")
                    }
                )
            )
        }
    }

    private fun normalizeZipFileName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) return null
        return if (trimmed.endsWith(".zip", ignoreCase = true)) trimmed else "$trimmed.zip"
    }
}

private class SafZipExtractTarget(
    private val resolver: ContentResolver,
    private val fileRepo: SafFileRepository,
    private val destTreeUri: Uri,
    private val rootDocId: String,
    override val destinationFolderName: String
) : ZipExtractTarget {

    private data class SafHandle(val uri: Uri) : CreatedHandle

    private val docCache = HashMap<List<String>, Pair<String, Boolean>>().apply {
        put(emptyList(), rootDocId to true)
    }

    private val childrenCache = HashMap<List<String>, MutableMap<String, Triple<String, Uri, Boolean>>>()

    private fun loadChildren(parentSegments: List<String>): MutableMap<String, Triple<String, Uri, Boolean>> {
        childrenCache[parentSegments]?.let { return it }
        val parentDocId = docCache[parentSegments]?.first
            ?: throw IOException("Missing parent directory for $parentSegments")
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(destTreeUri, parentDocId)
        val map = LinkedHashMap<String, Triple<String, Uri, Boolean>>()
        val proj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        resolver.query(childrenUri, proj, null, null, null)?.use { cursor ->
            val idxId = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val idxName = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val idxMime = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val id = if (idxId >= 0) cursor.getString(idxId) else continue
                val name = (if (idxName >= 0) cursor.getString(idxName) else null) ?: continue
                val mime = if (idxMime >= 0) cursor.getString(idxMime) else ""
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                val uri = fileRepo.buildDocumentUri(destTreeUri, id)
                map[name.lowercase(Locale.ROOT)] = Triple(id, uri, isDir)
                docCache[parentSegments + name] = id to isDir
            }
        }
        childrenCache[parentSegments] = map
        return map
    }

    override fun listExistingNames(parentSegments: List<String>): Set<String> {
        return loadChildren(parentSegments).keys
    }

    override fun entryExists(pathSegments: List<String>): Boolean {
        if (pathSegments.isEmpty()) return true
        val parent = pathSegments.dropLast(1)
        val nameLower = pathSegments.last().lowercase(Locale.ROOT)
        return loadChildren(parent).containsKey(nameLower)
    }

    override fun isDirectory(pathSegments: List<String>): Boolean {
        if (pathSegments.isEmpty()) return true
        val parent = pathSegments.dropLast(1)
        val nameLower = pathSegments.last().lowercase(Locale.ROOT)
        return loadChildren(parent)[nameLower]?.third == true
    }

    override fun ensureDirectory(pathSegments: List<String>): CreatedHandle? {
        val parent = pathSegments.dropLast(1)
        val name = pathSegments.last()
        val kids = loadChildren(parent)
        val existing = kids[name.lowercase(Locale.ROOT)]
        if (existing != null) {
            if (!existing.third) {
                throw IOException("Cannot create folder \"$name\" because a file with the same name exists.")
            }
            docCache[pathSegments] = existing.first to true
            return null
        }

        val parentDocId = docCache[parent]?.first
            ?: throw IOException("Parent folder missing for \"$name\"")
        val createdUri = DocumentsContract.createDocument(
            resolver,
            fileRepo.buildDocumentUri(destTreeUri, parentDocId),
            DocumentsContract.Document.MIME_TYPE_DIR,
            name
        ) ?: throw IOException("Failed to create folder \"$name\"")

        val createdId = DocumentsContract.getDocumentId(createdUri)
        kids[name.lowercase(Locale.ROOT)] = Triple(createdId, createdUri, true)
        docCache[pathSegments] = createdId to true
        childrenCache[pathSegments] = LinkedHashMap()
        return SafHandle(createdUri)
    }

    override fun openFileForWrite(
        pathSegments: List<String>,
        overwriteExisting: Boolean
    ): Pair<OutputStream, CreatedHandle?> {
        val parent = pathSegments.dropLast(1)
        val name = pathSegments.last()
        val kids = loadChildren(parent)
        val existing = kids[name.lowercase(Locale.ROOT)]

        if (existing != null && overwriteExisting) {
            if (existing.third) {
                fileRepo.deleteSingleDocument(existing.second)
                kids.remove(name.lowercase(Locale.ROOT))
            } else {
                val out = resolver.openOutputStream(existing.second, "wt")
                    ?: resolver.openOutputStream(existing.second, "w")
                    ?: throw IOException("Could not overwrite \"$name\"")
                return out to null
            }
        }

        val parentDocId = docCache[parent]?.first
            ?: throw IOException("Parent folder missing for \"$name\"")
        val mime = fileRepo.resolveMimeType(name)
        val createdUri = DocumentsContract.createDocument(
            resolver,
            fileRepo.buildDocumentUri(destTreeUri, parentDocId),
            mime,
            name
        ) ?: throw IOException("Could not create \"$name\"")

        val createdId = DocumentsContract.getDocumentId(createdUri)
        kids[name.lowercase(Locale.ROOT)] = Triple(createdId, createdUri, false)

        val out = resolver.openOutputStream(createdUri, "w")
            ?: run {
                fileRepo.deleteSingleDocument(createdUri)
                throw IOException("Could not open \"$name\" for writing.")
            }
        return out to SafHandle(createdUri)
    }

    override fun deleteCreated(handles: List<CreatedHandle>) {
        for (handle in handles.asReversed()) {
            if (handle is SafHandle) {
                fileRepo.deleteSingleDocument(handle.uri)
            }
        }
    }
}
