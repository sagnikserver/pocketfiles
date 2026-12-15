package com.pocketfiles.explorer.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import kotlin.coroutines.coroutineContext

sealed class FolderLoadResult {
    data class Success(
        val entries: List<FileEntry>,
        val isWritable: Boolean
    ) : FolderLoadResult()

    data class Error(
        val message: String,
        val isPermissionOrRestriction: Boolean
    ) : FolderLoadResult()
}

sealed class SimpleOpResult {
    data class Success(val message: String) : SimpleOpResult()
    data class Conflict(val existingName: String) : SimpleOpResult()
    data class Error(val message: String) : SimpleOpResult()
}

data class TransferSummary(
    val succeededCount: Int,
    val skippedCount: Int,
    val cancelled: Boolean,
    val errorMessage: String? = null
)

class SafFileRepository(
    private val context: Context,
    private val prefs: AppPreferences
) {
    private val resolver: ContentResolver = context.contentResolver

    suspend fun grantFolderAccess(treeUri: Uri): GrantedFolder = withContext(Dispatchers.IO) {
        val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        var writable = true
        try {
            resolver.takePersistableUriPermission(treeUri, takeFlags)
        } catch (_: SecurityException) {
            writable = false
            try {
                resolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Provider may still allow temporary access, handled on load
            }
        }

        val doc = DocumentFile.fromTreeUri(context, treeUri)
        val label = doc?.name?.takeIf { it.isNotBlank() }
            ?: treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "Folder" }
            ?: "Folder"
        val canWrite = writable && (doc?.canWrite() == true)
        prefs.saveGrantedFolder(treeUri.toString(), label)
        GrantedFolder(
            uriString = treeUri.toString(),
            label = label,
            addedAtMs = System.currentTimeMillis(),
            isAccessible = doc?.canRead() == true,
            isWritable = canWrite
        )
    }

    suspend fun getGrantedFolders(): List<GrantedFolder> = withContext(Dispatchers.IO) {
        val persisted = resolver.persistedUriPermissions.associateBy { it.uri.toString() }
        prefs.getGrantedFolders().map { saved ->
            val perm = persisted[saved.uriString]
            val uri = Uri.parse(saved.uriString)
            val doc = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
            val accessible = (perm?.isReadPermission == true) && (doc?.canRead() == true)
            val writable = (perm?.isWritePermission == true) && (doc?.canWrite() == true)
            saved.copy(
                label = doc?.name?.takeIf { it.isNotBlank() } ?: saved.label,
                isAccessible = accessible,
                isWritable = writable
            )
        }
    }

    suspend fun forgetGrantedFolder(uriString: String) = withContext(Dispatchers.IO) {
        prefs.removeGrantedFolder(uriString)
        runCatching {
            val uri = Uri.parse(uriString)
            resolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    fun rootDocumentId(treeUri: Uri): String = DocumentsContract.getTreeDocumentId(treeUri)

    fun buildDocumentUri(treeUri: Uri, documentId: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    suspend fun listChildren(
        treeUri: Uri,
        directoryDocId: String
    ): FolderLoadResult = withContext(Dispatchers.IO) {
        try {
            val dirDocUri = buildDocumentUri(treeUri, directoryDocId)
            val dirDoc = DocumentFile.fromTreeUri(context, dirDocUri)
                ?: DocumentFile.fromSingleUri(context, dirDocUri)
            val isWritable = dirDoc?.canWrite() == true

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                directoryDocId
            )

            val entries = ArrayList<FileEntry>()
            resolver.query(childrenUri, PROJECTION, null, null, null)?.use { cursor ->
                val idxId = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val idxName = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val idxMime = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val idxSize = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val idxMod = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val idxFlags = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)

                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    val docId = if (idxId >= 0) cursor.getString(idxId) else continue
                    val name = (if (idxName >= 0) cursor.getString(idxName) else null) ?: continue
                    val mime = (if (idxMime >= 0) cursor.getString(idxMime) else null)
                        ?: "application/octet-stream"
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (!isDir && idxSize >= 0 && !cursor.isNull(idxSize)) {
                        cursor.getLong(idxSize)
                    } else {
                        0L
                    }
                    val modified = if (idxMod >= 0 && !cursor.isNull(idxMod)) {
                        cursor.getLong(idxMod)
                    } else {
                        0L
                    }
                    val flags = if (idxFlags >= 0 && !cursor.isNull(idxFlags)) {
                        cursor.getInt(idxFlags)
                    } else {
                        0
                    }

                    val docUri = buildDocumentUri(treeUri, docId)
                    val canWrite = isDir && (flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0 ||
                        (!isDir && (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0)
                    val canDelete = (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0
                    val canRename = (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0

                    entries.add(
                        FileEntry(
                            documentId = docId,
                            uriString = docUri.toString(),
                            name = name,
                            mimeType = mime,
                            isDirectory = isDir,
                            sizeBytes = size,
                            lastModifiedMs = modified,
                            canWrite = canWrite,
                            canDelete = canDelete,
                            canRename = canRename
                        )
                    )
                }
            } ?: return@withContext FolderLoadResult.Error(
                message = "Android blocked or could not read this folder.",
                isPermissionOrRestriction = true
            )

            FolderLoadResult.Success(entries = entries, isWritable = isWritable)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: SecurityException) {
            FolderLoadResult.Error(
                message = "Permission to access this folder was denied or revoked by Android.",
                isPermissionOrRestriction = true
            )
        } catch (e: Exception) {
            FolderLoadResult.Error(
                message = e.message ?: "Could not open folder.",
                isPermissionOrRestriction = false
            )
        }
    }

    suspend fun createFolder(
        treeUri: Uri,
        parentDocId: String,
        folderName: String
    ): SimpleOpResult = withContext(Dispatchers.IO) {
        val cleanName = folderName.trim()
        if (cleanName.isEmpty() || cleanName.contains('/') || cleanName.contains('\\')) {
            return@withContext SimpleOpResult.Error("Enter a valid folder name without slashes.")
        }

        val existing = when (val res = listChildren(treeUri, parentDocId)) {
            is FolderLoadResult.Success -> res.entries
            is FolderLoadResult.Error -> return@withContext SimpleOpResult.Error(res.message)
        }

        val collision = existing.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
        if (collision != null) {
            return@withContext SimpleOpResult.Conflict(collision.name)
        }

        val parentUri = buildDocumentUri(treeUri, parentDocId)
        try {
            val created = DocumentsContract.createDocument(
                resolver,
                parentUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                cleanName
            )
            if (created != null) {
                SimpleOpResult.Success("Created \"$cleanName\"")
            } else {
                SimpleOpResult.Error("Folder could not be created (read-only or restricted).")
            }
        } catch (e: Exception) {
            SimpleOpResult.Error(e.message ?: "Failed to create folder.")
        }
    }

    suspend fun renameEntry(
        treeUri: Uri,
        parentDocId: String,
        entry: FileEntry,
        newName: String
    ): SimpleOpResult = withContext(Dispatchers.IO) {
        val cleanName = newName.trim()
        if (cleanName.isEmpty() || cleanName.contains('/') || cleanName.contains('\\')) {
            return@withContext SimpleOpResult.Error("Enter a valid name without slashes.")
        }
        if (cleanName == entry.name) {
            return@withContext SimpleOpResult.Success("Name unchanged")
        }

        val existing = when (val res = listChildren(treeUri, parentDocId)) {
            is FolderLoadResult.Success -> res.entries
            is FolderLoadResult.Error -> return@withContext SimpleOpResult.Error(res.message)
        }
        val collision = existing.firstOrNull {
            it.documentId != entry.documentId && it.name.equals(cleanName, ignoreCase = true)
        }
        if (collision != null) {
            return@withContext SimpleOpResult.Conflict(collision.name)
        }

        try {
            val renamedUri = DocumentsContract.renameDocument(
                resolver,
                Uri.parse(entry.uriString),
                cleanName
            )
            if (renamedUri != null) {
                SimpleOpResult.Success("Renamed to \"$cleanName\"")
            } else {
                SimpleOpResult.Error("This storage provider does not allow renaming here.")
            }
        } catch (e: Exception) {
            SimpleOpResult.Error(e.message ?: "Rename failed.")
        }
    }

    suspend fun deleteEntries(entries: List<FileEntry>): SimpleOpResult = withContext(Dispatchers.IO) {
        var deleted = 0
        var failed = 0
        for (entry in entries) {
            coroutineContext.ensureActive()
            if (deleteSingleDocument(Uri.parse(entry.uriString))) {
                deleted++
            } else {
                failed++
            }
        }
        if (failed == 0) {
            SimpleOpResult.Success("Deleted $deleted item(s)")
        } else {
            SimpleOpResult.Error("Deleted $deleted item(s), $failed could not be deleted.")
        }
    }

    suspend fun copyOrMoveEntries(
        sources: List<FileEntry>,
        sourceTreeUri: Uri,
        destTreeUri: Uri,
        destFolderDocId: String,
        destFolderName: String,
        isMove: Boolean,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (TransferProgress) -> Unit
    ): TransferSummary = withContext(Dispatchers.IO) {
        val totalCount = sources.size
        val totalBytes = sources.sumOf { if (it.isDirectory) 0L else it.sizeBytes.coerceAtLeast(0L) }
        var completed = 0
        var skipped = 0
        var transferredBytes = 0L
        var stickyDecision: ConflictDecision? = null

        val opLabel = if (isMove) "Moving" else "Copying"

        try {
            for (source in sources) {
                coroutineContext.ensureActive()

                if (source.isDirectory &&
                    sourceTreeUri == destTreeUri &&
                    (source.documentId == destFolderDocId ||
                        isDescendantFolder(destTreeUri, destFolderDocId, source.documentId))
                ) {
                    return@withContext TransferSummary(
                        succeededCount = completed,
                        skippedCount = skipped,
                        cancelled = false,
                        errorMessage = "Cannot ${if (isMove) "move" else "copy"} \"${source.name}\" into itself."
                    )
                }

                val childrenRes = listChildren(destTreeUri, destFolderDocId)
                val destChildren = when (childrenRes) {
                    is FolderLoadResult.Success -> childrenRes.entries
                    is FolderLoadResult.Error -> {
                        return@withContext TransferSummary(
                            succeededCount = completed,
                            skippedCount = skipped,
                            cancelled = false,
                            errorMessage = childrenRes.message
                        )
                    }
                }

                val existing = destChildren.firstOrNull {
                    it.name.equals(source.name, ignoreCase = true)
                }

                var targetName = source.name
                var overwriteExisting: FileEntry? = null

                if (existing != null) {
                    if (existing.uriString == source.uriString) {
                        if (isMove) {
                            skipped++
                            continue
                        }
                    }

                    val decision = stickyDecision ?: onConflict(
                        ConflictRequest(
                            itemName = source.name,
                            isDirectory = source.isDirectory,
                            destinationFolderName = destFolderName
                        )
                    ).also { chosen ->
                        if (chosen.applyToAll && chosen.action != ConflictAction.CANCEL) {
                            stickyDecision = chosen
                        }
                    }

                    when (decision.action) {
                        ConflictAction.CANCEL -> {
                            return@withContext TransferSummary(
                                succeededCount = completed,
                                skippedCount = skipped,
                                cancelled = true
                            )
                        }
                        ConflictAction.SKIP -> {
                            skipped++
                            continue
                        }
                        ConflictAction.KEEP_BOTH -> {
                            targetName = DuplicateNameResolver.resolveUniqueName(
                                desiredName = source.name,
                                existingNames = destChildren.map { it.name },
                                isDirectory = source.isDirectory
                            )
                        }
                        ConflictAction.OVERWRITE -> {
                            overwriteExisting = existing
                        }
                    }
                }

                val copySucceeded = if (source.isDirectory) {
                    copyDirectoryRecursive(
                        sourceTreeUri = sourceTreeUri,
                        sourceDir = source,
                        destTreeUri = destTreeUri,
                        destParentDocId = destFolderDocId,
                        targetFolderName = targetName,
                        existingTarget = overwriteExisting,
                        onConflict = { req ->
                            stickyDecision ?: onConflict(req).also { chosen ->
                                if (chosen.applyToAll && chosen.action != ConflictAction.CANCEL) {
                                    stickyDecision = chosen
                                }
                            }
                        },
                        onFileCopied = { bytes, name ->
                            transferredBytes += bytes
                            onProgress(
                                TransferProgress(
                                    operationLabel = opLabel,
                                    currentItemName = name,
                                    completedItems = completed,
                                    totalItems = totalCount,
                                    bytesTransferred = transferredBytes,
                                    totalBytes = totalBytes.coerceAtLeast(transferredBytes)
                                )
                            )
                        }
                    )
                } else {
                    onProgress(
                        TransferProgress(
                            operationLabel = opLabel,
                            currentItemName = source.name,
                            completedItems = completed,
                            totalItems = totalCount,
                            bytesTransferred = transferredBytes,
                            totalBytes = totalBytes
                        )
                    )
                    copySingleFile(
                        sourceUri = Uri.parse(source.uriString),
                        sourceMime = source.mimeType,
                        destTreeUri = destTreeUri,
                        destParentDocId = destFolderDocId,
                        targetName = targetName,
                        existingTarget = overwriteExisting
                    ) { delta ->
                        transferredBytes += delta
                        onProgress(
                            TransferProgress(
                                operationLabel = opLabel,
                                currentItemName = source.name,
                                completedItems = completed,
                                totalItems = totalCount,
                                bytesTransferred = transferredBytes,
                                totalBytes = totalBytes.coerceAtLeast(transferredBytes)
                            )
                        )
                    }
                }

                if (!copySucceeded) {
                    return@withContext TransferSummary(
                        succeededCount = completed,
                        skippedCount = skipped,
                        cancelled = false,
                        errorMessage = "Could not complete ${if (isMove) "move" else "copy"} for \"${source.name}\". Original kept intact."
                    )
                }

                // Critical safety invariant: delete original ONLY AFTER copy succeeds completely.
                if (isMove) {
                    val deleted = deleteSingleDocument(Uri.parse(source.uriString))
                    if (!deleted) {
                        return@withContext TransferSummary(
                            succeededCount = completed,
                            skippedCount = skipped,
                            cancelled = false,
                            errorMessage = "Copied \"${source.name}\", but failed to remove original."
                        )
                    }
                }

                completed++
                onProgress(
                    TransferProgress(
                        operationLabel = opLabel,
                        currentItemName = source.name,
                        completedItems = completed,
                        totalItems = totalCount,
                        bytesTransferred = transferredBytes,
                        totalBytes = totalBytes.coerceAtLeast(transferredBytes)
                    )
                )
            }

            TransferSummary(
                succeededCount = completed,
                skippedCount = skipped,
                cancelled = false
            )
        } catch (ce: CancellationException) {
            TransferSummary(
                succeededCount = completed,
                skippedCount = skipped,
                cancelled = true
            )
        } catch (e: Exception) {
            TransferSummary(
                succeededCount = completed,
                skippedCount = skipped,
                cancelled = false,
                errorMessage = e.message ?: "Operation failed."
            )
        }
    }

    private suspend fun copyDirectoryRecursive(
        sourceTreeUri: Uri,
        sourceDir: FileEntry,
        destTreeUri: Uri,
        destParentDocId: String,
        targetFolderName: String,
        existingTarget: FileEntry?,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onFileCopied: (Long, String) -> Unit
    ): Boolean {
        val targetDirDocId: String = if (existingTarget != null) {
            if (!existingTarget.isDirectory) {
                deleteSingleDocument(Uri.parse(existingTarget.uriString))
                val created = DocumentsContract.createDocument(
                    resolver,
                    buildDocumentUri(destTreeUri, destParentDocId),
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    targetFolderName
                ) ?: return false
                DocumentsContract.getDocumentId(created)
            } else {
                existingTarget.documentId
            }
        } else {
            val created = DocumentsContract.createDocument(
                resolver,
                buildDocumentUri(destTreeUri, destParentDocId),
                DocumentsContract.Document.MIME_TYPE_DIR,
                targetFolderName
            ) ?: return false
            DocumentsContract.getDocumentId(created)
        }

        val children = when (val res = listChildren(sourceTreeUri, sourceDir.documentId)) {
            is FolderLoadResult.Success -> res.entries
            is FolderLoadResult.Error -> return false
        }

        for (child in children) {
            coroutineContext.ensureActive()
            val destKids = when (val res = listChildren(destTreeUri, targetDirDocId)) {
                is FolderLoadResult.Success -> res.entries
                is FolderLoadResult.Error -> return false
            }
            val match = destKids.firstOrNull { it.name.equals(child.name, ignoreCase = true) }
            var childTargetName = child.name
            var childOverwrite: FileEntry? = null

            if (match != null) {
                val decision = onConflict(
                    ConflictRequest(
                        itemName = child.name,
                        isDirectory = child.isDirectory,
                        destinationFolderName = targetFolderName
                    )
                )
                when (decision.action) {
                    ConflictAction.CANCEL -> throw CancellationException("User cancelled")
                    ConflictAction.SKIP -> continue
                    ConflictAction.KEEP_BOTH -> {
                        childTargetName = DuplicateNameResolver.resolveUniqueName(
                            desiredName = child.name,
                            existingNames = destKids.map { it.name },
                            isDirectory = child.isDirectory
                        )
                    }
                    ConflictAction.OVERWRITE -> childOverwrite = match
                }
            }

            val ok = if (child.isDirectory) {
                copyDirectoryRecursive(
                    sourceTreeUri = sourceTreeUri,
                    sourceDir = child,
                    destTreeUri = destTreeUri,
                    destParentDocId = targetDirDocId,
                    targetFolderName = childTargetName,
                    existingTarget = childOverwrite,
                    onConflict = onConflict,
                    onFileCopied = onFileCopied
                )
            } else {
                var childBytes = 0L
                val fileOk = copySingleFile(
                    sourceUri = Uri.parse(child.uriString),
                    sourceMime = child.mimeType,
                    destTreeUri = destTreeUri,
                    destParentDocId = targetDirDocId,
                    targetName = childTargetName,
                    existingTarget = childOverwrite
                ) { delta ->
                    childBytes += delta
                    onFileCopied(delta, child.name)
                }
                if (fileOk && childBytes == 0L) {
                    onFileCopied(0L, child.name)
                }
                fileOk
            }
            if (!ok) return false
        }
        return true
    }

    private suspend fun copySingleFile(
        sourceUri: Uri,
        sourceMime: String,
        destTreeUri: Uri,
        destParentDocId: String,
        targetName: String,
        existingTarget: FileEntry?,
        onBytesDelta: (Long) -> Unit
    ): Boolean {
        var createdNewUri: Uri? = null
        val targetUri: Uri = if (existingTarget != null) {
            if (existingTarget.isDirectory) {
                if (!deleteSingleDocument(Uri.parse(existingTarget.uriString))) return false
                val mime = resolveMimeType(targetName, sourceMime)
                val created = DocumentsContract.createDocument(
                    resolver,
                    buildDocumentUri(destTreeUri, destParentDocId),
                    mime,
                    targetName
                ) ?: return false
                createdNewUri = created
                created
            } else {
                Uri.parse(existingTarget.uriString)
            }
        } else {
            val mime = resolveMimeType(targetName, sourceMime)
            val created = DocumentsContract.createDocument(
                resolver,
                buildDocumentUri(destTreeUri, destParentDocId),
                mime,
                targetName
            ) ?: return false
            createdNewUri = created
            created
        }

        return try {
            resolver.openInputStream(sourceUri)?.use { input ->
                val outStream = if (existingTarget != null && !existingTarget.isDirectory) {
                    resolver.openOutputStream(targetUri, "wt")
                        ?: resolver.openOutputStream(targetUri, "w")
                } else {
                    resolver.openOutputStream(targetUri, "w")
                }
                outStream?.use { output ->
                    streamCopy(input, output, onBytesDelta)
                } ?: throw IOException("Could not open output stream")
            } ?: throw IOException("Could not open source file")
            true
        } catch (ce: CancellationException) {
            if (createdNewUri != null) {
                deleteSingleDocument(createdNewUri)
            }
            throw ce
        } catch (_: Exception) {
            if (createdNewUri != null) {
                deleteSingleDocument(createdNewUri)
            }
            false
        }
    }

    private suspend fun streamCopy(
        input: InputStream,
        output: OutputStream,
        onBytesDelta: (Long) -> Unit
    ) {
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            onBytesDelta(read.toLong())
        }
        output.flush()
    }

    private fun isDescendantFolder(
        treeUri: Uri,
        candidateDocId: String,
        ancestorDocId: String
    ): Boolean {
        if (candidateDocId == ancestorDocId) return true
        // Fast string check for common external storage doc IDs plus safe URI parent walk
        if (candidateDocId.startsWith("$ancestorDocId/")) return true
        return try {
            val path = DocumentsContract.findDocumentPath(
                resolver,
                buildDocumentUri(treeUri, candidateDocId)
            )
            path?.path?.contains(ancestorDocId) == true
        } catch (_: Exception) {
            false
        }
    }

    fun deleteSingleDocument(uri: Uri): Boolean {
        return try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Exception) {
            DocumentFile.fromSingleUri(context, uri)?.delete() == true
        }
    }

    fun resolveMimeType(fileName: String, fallbackMime: String? = null): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext == "zip") return "application/zip"
        val guessed = if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        } else {
            null
        }
        return guessed ?: fallbackMime?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 64 * 1024

        private val PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )
    }
}
