package com.pocketfiles.explorer.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.pocketfiles.explorer.zip.SafZipRepository
import com.pocketfiles.explorer.zip.ZipArchiveOutputSink
import com.pocketfiles.explorer.zip.ZipEngine
import com.pocketfiles.explorer.zip.ZipInputItem
import com.pocketfiles.explorer.zip.ZipOpResult
import com.pocketfiles.explorer.zip.ZipPreviewResult
import com.pocketfiles.explorer.zip.ZipProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

/**
 * Unifies SAF folder access and optional All-Files-Access Local Internal Storage
 * so browsing, copy/move (even across SAF <-> Local), and ZIP operations work seamlessly.
 */
class UnifiedStorageGateway(
    private val context: Context,
    private val safRepo: SafFileRepository,
    private val localRepo: LocalFileRepository,
    private val safZipRepo: SafZipRepository
) {
    private val resolver = context.contentResolver

    fun hasAllFilesAccess(): Boolean = localRepo.hasAllFilesAccess()

    fun buildAllFilesAccessIntent() = localRepo.buildAllFilesAccessIntent()

    fun buildAllFilesFallbackIntent() = localRepo.buildAllFilesFallbackIntent()

    fun internalStorageRootPath(): String = localRepo.internalStorageRootPath()

    fun isLocalTree(treeKey: String?): Boolean = treeKey == LocalFileRepository.LOCAL_TREE_ID

    fun openOrShareUri(entry: FileEntry): Uri {
        return if (entry.isLocal) {
            localRepo.contentUriForFile(entry.documentId)
        } else {
            Uri.parse(entry.uriString)
        }
    }

    suspend fun listChildren(treeKey: String, folderDocId: String): FolderLoadResult {
        return if (isLocalTree(treeKey)) {
            localRepo.listChildren(folderDocId)
        } else {
            safRepo.listChildren(Uri.parse(treeKey), folderDocId)
        }
    }

    suspend fun createFolder(treeKey: String, parentDocId: String, name: String): SimpleOpResult {
        return if (isLocalTree(treeKey)) {
            localRepo.createFolder(parentDocId, name)
        } else {
            safRepo.createFolder(Uri.parse(treeKey), parentDocId, name)
        }
    }

    suspend fun renameEntry(
        treeKey: String,
        parentDocId: String,
        entry: FileEntry,
        newName: String
    ): SimpleOpResult {
        return if (isLocalTree(treeKey)) {
            localRepo.renameEntry(parentDocId, entry, newName)
        } else {
            safRepo.renameEntry(Uri.parse(treeKey), parentDocId, entry, newName)
        }
    }

    suspend fun deleteEntries(treeKey: String, entries: List<FileEntry>): SimpleOpResult {
        return if (isLocalTree(treeKey)) {
            localRepo.deleteEntries(entries)
        } else {
            safRepo.deleteEntries(entries)
        }
    }

    suspend fun copyOrMoveEntries(
        sources: List<FileEntry>,
        sourceTreeKey: String,
        destTreeKey: String,
        destFolderDocId: String,
        destFolderName: String,
        isMove: Boolean,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (TransferProgress) -> Unit
    ): TransferSummary = withContext(Dispatchers.IO) {
        if (!isLocalTree(sourceTreeKey) && !isLocalTree(destTreeKey)) {
            return@withContext safRepo.copyOrMoveEntries(
                sources = sources,
                sourceTreeUri = Uri.parse(sourceTreeKey),
                destTreeUri = Uri.parse(destTreeKey),
                destFolderDocId = destFolderDocId,
                destFolderName = destFolderName,
                isMove = isMove,
                onConflict = onConflict,
                onProgress = onProgress
            )
        }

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

                if (source.isDirectory && isSameOrDescendant(sourceTreeKey, source.documentId, destTreeKey, destFolderDocId)) {
                    return@withContext TransferSummary(
                        succeededCount = completed,
                        skippedCount = skipped,
                        cancelled = false,
                        errorMessage = "Cannot ${if (isMove) "move" else "copy"} \"${source.name}\" into itself."
                    )
                }

                val destChildren = when (val res = listChildren(destTreeKey, destFolderDocId)) {
                    is FolderLoadResult.Success -> res.entries
                    is FolderLoadResult.Error -> {
                        return@withContext TransferSummary(
                            succeededCount = completed,
                            skippedCount = skipped,
                            cancelled = false,
                            errorMessage = res.message
                        )
                    }
                }

                val existing = destChildren.firstOrNull { it.name.equals(source.name, ignoreCase = true) }
                var targetName = source.name
                var overwriteExisting: FileEntry? = null

                if (existing != null) {
                    if (isSameEntry(source, existing)) {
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
                            return@withContext TransferSummary(completed, skipped, cancelled = true)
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
                        ConflictAction.OVERWRITE -> overwriteExisting = existing
                    }
                }

                val copied = if (source.isDirectory) {
                    copyDirectoryAcrossBackends(
                        sourceTreeKey = sourceTreeKey,
                        sourceDir = source,
                        destTreeKey = destTreeKey,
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
                        onFileBytes = { delta, itemName ->
                            transferredBytes += delta
                            onProgress(
                                TransferProgress(
                                    operationLabel = opLabel,
                                    currentItemName = itemName,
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
                    copyFileAcrossBackends(
                        source = source,
                        destTreeKey = destTreeKey,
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

                if (!copied) {
                    return@withContext TransferSummary(
                        succeededCount = completed,
                        skippedCount = skipped,
                        cancelled = false,
                        errorMessage = "Could not complete ${if (isMove) "move" else "copy"} for \"${source.name}\". Original kept intact."
                    )
                }

                if (isMove) {
                    val deleted = deleteSingleEntry(sourceTreeKey, source)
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
            }

            TransferSummary(completed, skipped, cancelled = false)
        } catch (_: CancellationException) {
            TransferSummary(completed, skipped, cancelled = true)
        } catch (e: Exception) {
            TransferSummary(completed, skipped, cancelled = false, errorMessage = e.message ?: "Operation failed.")
        }
    }

    suspend fun previewZip(entry: FileEntry, isCancelled: () -> Boolean): ZipPreviewResult =
        withContext(Dispatchers.IO) {
            if (entry.isLocal) {
                val file = File(entry.documentId)
                ZipEngine.previewZip(
                    openStream = { FileInputStream(file) },
                    isCancelled = isCancelled
                )
            } else {
                safZipRepo.previewZip(Uri.parse(entry.uriString), isCancelled)
            }
        }

    suspend fun createZipFromEntries(
        selectedEntries: List<FileEntry>,
        sourceTreeKey: String,
        destTreeKey: String,
        destFolderDocId: String,
        destFolderName: String,
        requestedZipName: String,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (ZipProgress) -> Unit,
        isCancelled: () -> Boolean
    ): ZipOpResult = withContext(Dispatchers.IO) {
        if (!isLocalTree(sourceTreeKey) && !isLocalTree(destTreeKey)) {
            return@withContext safZipRepo.createZipFromEntries(
                selectedEntries = selectedEntries,
                sourceTreeUri = Uri.parse(sourceTreeKey),
                destTreeUri = Uri.parse(destTreeKey),
                destFolderDocId = destFolderDocId,
                destFolderName = destFolderName,
                requestedZipName = requestedZipName,
                onConflict = onConflict,
                onProgress = onProgress,
                isCancelled = isCancelled
            )
        }

        val trimmed = requestedZipName.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            return@withContext ZipOpResult.Error("Enter a valid ZIP file name.")
        }
        val normalizedName = if (trimmed.endsWith(".zip", ignoreCase = true)) trimmed else "$trimmed.zip"

        val destChildren = when (val res = listChildren(destTreeKey, destFolderDocId)) {
            is FolderLoadResult.Success -> res.entries
            is FolderLoadResult.Error -> return@withContext ZipOpResult.Error(res.message)
        }

        val existing = destChildren.firstOrNull { it.name.equals(normalizedName, ignoreCase = true) }
        var finalName = normalizedName
        var overwriteEntry: FileEntry? = null

        if (existing != null) {
            val decision = onConflict(
                ConflictRequest(
                    itemName = normalizedName,
                    isDirectory = existing.isDirectory,
                    destinationFolderName = destFolderName
                )
            )
            when (decision.action) {
                ConflictAction.CANCEL, ConflictAction.SKIP -> return@withContext ZipOpResult.Cancelled
                ConflictAction.KEEP_BOTH -> {
                    finalName = DuplicateNameResolver.resolveUniqueName(
                        desiredName = normalizedName,
                        existingNames = destChildren.map { it.name },
                        isDirectory = false
                    )
                }
                ConflictAction.OVERWRITE -> overwriteEntry = existing
            }
        }

        val items = ArrayList<ZipInputItem>()
        try {
            for (entry in uniqueZipRoots(selectedEntries)) {
                collectZipItemsAcrossBackends(sourceTreeKey, entry, "", items, isCancelled)
            }
        } catch (e: Exception) {
            return@withContext ZipOpResult.Error(e.message ?: "Could not read selected files.")
        }

        if (items.isEmpty()) return@withContext ZipOpResult.Error("Nothing to archive.")

        val sink: ZipArchiveOutputSink = if (isLocalTree(destTreeKey)) {
            val targetFile = File(destFolderDocId, finalName)
            if (overwriteEntry != null && selectedEntries.any { it.isLocal && it.documentId == overwriteEntry.documentId }) {
                return@withContext ZipOpResult.Error("Choose a ZIP name different from the source file.")
            }
            if (overwriteEntry != null && overwriteEntry.isDirectory) {
                targetFile.deleteRecursively()
            }
            localRepo.createZipOutputSink(
                targetFile = targetFile,
                deleteOnAbort = overwriteEntry == null || overwriteEntry.isDirectory
            )
        } else {
            val destTreeUri = Uri.parse(destTreeKey)
            var createdNewUri: Uri? = null
            val targetUri: Uri = if (overwriteEntry != null) {
                if (overwriteEntry.isDirectory) {
                    safRepo.deleteSingleDocument(Uri.parse(overwriteEntry.uriString))
                    val created = DocumentsContract.createDocument(
                        resolver,
                        safRepo.buildDocumentUri(destTreeUri, destFolderDocId),
                        "application/zip",
                        finalName
                    ) ?: return@withContext ZipOpResult.Error("Could not create destination ZIP file.")
                    createdNewUri = created
                    created
                } else {
                    Uri.parse(overwriteEntry.uriString)
                }
            } else {
                val created = DocumentsContract.createDocument(
                    resolver,
                    safRepo.buildDocumentUri(destTreeUri, destFolderDocId),
                    "application/zip",
                    finalName
                ) ?: return@withContext ZipOpResult.Error("Could not create destination ZIP file.")
                createdNewUri = created
                created
            }

            object : ZipArchiveOutputSink {
                override fun openOutputStream(): OutputStream {
                    val out = if (overwriteEntry != null && !overwriteEntry.isDirectory) {
                        resolver.openOutputStream(targetUri, "wt")
                            ?: resolver.openOutputStream(targetUri, "w")
                    } else {
                        resolver.openOutputStream(targetUri, "w")
                    }
                    return out ?: throw IOException("Could not open ZIP file for writing.")
                }

                override fun deletePartialOutput() {
                    if (createdNewUri != null) {
                        safRepo.deleteSingleDocument(createdNewUri)
                    }
                }
            }
        }

        ZipEngine.createZip(
            items = items,
            outputSink = sink,
            onProgress = onProgress,
            isCancelled = isCancelled
        ).also { result ->
            if (result is ZipOpResult.Success && isLocalTree(destTreeKey)) {
                val path = File(destFolderDocId, finalName).absolutePath
                runCatching {
                    android.media.MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf("application/zip"), null)
                }
            }
        }
    }

    suspend fun extractZipToFolder(
        zipEntry: FileEntry,
        destTreeKey: String,
        destFolderDocId: String,
        destFolderName: String,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (ZipProgress) -> Unit,
        isCancelled: () -> Boolean
    ): ZipOpResult = withContext(Dispatchers.IO) {
        if (!zipEntry.isLocal && !isLocalTree(destTreeKey)) {
            return@withContext safZipRepo.extractZipToFolder(
                zipUri = Uri.parse(zipEntry.uriString),
                destTreeUri = Uri.parse(destTreeKey),
                destFolderDocId = destFolderDocId,
                destFolderName = destFolderName,
                onConflict = onConflict,
                onProgress = onProgress,
                isCancelled = isCancelled
            )
        }

        val openZipStream: () -> InputStream = {
            if (zipEntry.isLocal) {
                FileInputStream(File(zipEntry.documentId))
            } else {
                resolver.openInputStream(Uri.parse(zipEntry.uriString))
                    ?: throw IOException("Could not open ZIP archive.")
            }
        }

        if (isLocalTree(destTreeKey)) {
            val target = localRepo.createZipExtractTarget(destFolderDocId, destFolderName)
            return@withContext ZipEngine.extractZip(
                openStream = openZipStream,
                target = target,
                onConflict = onConflict,
                onProgress = onProgress,
                isCancelled = isCancelled
            )
        }

        // Local ZIP -> SAF destination folder
        // Reuse SafZipRepository extract via a content URI (FileProvider) if zipEntry is local
        val safeUri = openOrShareUri(zipEntry)
        safZipRepo.extractZipToFolder(
            zipUri = safeUri,
            destTreeUri = Uri.parse(destTreeKey),
            destFolderDocId = destFolderDocId,
            destFolderName = destFolderName,
            onConflict = onConflict,
            onProgress = onProgress,
            isCancelled = isCancelled
        )
    }

    private suspend fun collectZipItemsAcrossBackends(
        sourceTreeKey: String,
        entry: FileEntry,
        prefix: String,
        outItems: MutableList<ZipInputItem>,
        isCancelled: () -> Boolean
    ) {
        if (isCancelled()) throw InterruptedException("Cancelled")
        val archivePath = if (prefix.isEmpty()) entry.name else "$prefix/${entry.name}"

        if (entry.isDirectory) {
            outItems.add(ZipInputItem.DirectoryItem("$archivePath/", entry.lastModifiedMs))
            val children = when (val res = listChildren(sourceTreeKey, entry.documentId)) {
                is FolderLoadResult.Success -> res.entries
                is FolderLoadResult.Error -> throw IOException(res.message)
            }
            for (child in children) {
                collectZipItemsAcrossBackends(sourceTreeKey, child, archivePath, outItems, isCancelled)
            }
        } else {
            outItems.add(
                ZipInputItem.FileItem(
                    archivePath = archivePath,
                    sizeBytes = entry.sizeBytes,
                    lastModifiedMs = entry.lastModifiedMs,
                    openStream = { openEntryInputStream(entry) }
                )
            )
        }
    }

    private suspend fun copyDirectoryAcrossBackends(
        sourceTreeKey: String,
        sourceDir: FileEntry,
        destTreeKey: String,
        destParentDocId: String,
        targetFolderName: String,
        existingTarget: FileEntry?,
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onFileBytes: (Long, String) -> Unit
    ): Boolean {
        val newDirDocId = ensureTargetDirectory(
            destTreeKey = destTreeKey,
            destParentDocId = destParentDocId,
            folderName = targetFolderName,
            existingTarget = existingTarget
        ) ?: return false

        val children = when (val res = listChildren(sourceTreeKey, sourceDir.documentId)) {
            is FolderLoadResult.Success -> res.entries
            is FolderLoadResult.Error -> return false
        }

        for (child in children) {
            coroutineContext.ensureActive()
            val destKids = when (val res = listChildren(destTreeKey, newDirDocId)) {
                is FolderLoadResult.Success -> res.entries
                is FolderLoadResult.Error -> return false
            }
            val match = destKids.firstOrNull { it.name.equals(child.name, ignoreCase = true) }
            var childName = child.name
            var childOverwrite: FileEntry? = null

            if (match != null) {
                val decision = onConflict(
                    ConflictRequest(child.name, child.isDirectory, targetFolderName)
                )
                when (decision.action) {
                    ConflictAction.CANCEL -> throw CancellationException("Cancelled")
                    ConflictAction.SKIP -> continue
                    ConflictAction.KEEP_BOTH -> {
                        childName = DuplicateNameResolver.resolveUniqueName(
                            child.name,
                            destKids.map { it.name },
                            child.isDirectory
                        )
                    }
                    ConflictAction.OVERWRITE -> childOverwrite = match
                }
            }

            val ok = if (child.isDirectory) {
                copyDirectoryAcrossBackends(
                    sourceTreeKey = sourceTreeKey,
                    sourceDir = child,
                    destTreeKey = destTreeKey,
                    destParentDocId = newDirDocId,
                    targetFolderName = childName,
                    existingTarget = childOverwrite,
                    onConflict = onConflict,
                    onFileBytes = onFileBytes
                )
            } else {
                var fileBytes = 0L
                val fileOk = copyFileAcrossBackends(
                    source = child,
                    destTreeKey = destTreeKey,
                    destParentDocId = newDirDocId,
                    targetName = childName,
                    existingTarget = childOverwrite
                ) { delta ->
                    fileBytes += delta
                    onFileBytes(delta, child.name)
                }
                if (fileOk && fileBytes == 0L) {
                    onFileBytes(0L, child.name)
                }
                fileOk
            }
            if (!ok) return false
        }
        return true
    }

    private suspend fun copyFileAcrossBackends(
        source: FileEntry,
        destTreeKey: String,
        destParentDocId: String,
        targetName: String,
        existingTarget: FileEntry?,
        onBytesDelta: (Long) -> Unit
    ): Boolean {
        var cleanupOnAbort: (() -> Unit)? = null
        return try {
            val (outStream, cleanup) = openTargetOutputStream(
                destTreeKey = destTreeKey,
                destParentDocId = destParentDocId,
                targetName = targetName,
                sourceMime = source.mimeType,
                existingTarget = existingTarget
            )
            cleanupOnAbort = cleanup

            openEntryInputStream(source).use { input ->
                outStream.use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        onBytesDelta(read.toLong())
                    }
                    output.flush()
                }
            }
            true
        } catch (ce: CancellationException) {
            cleanupOnAbort?.invoke()
            throw ce
        } catch (_: Exception) {
            cleanupOnAbort?.invoke()
            false
        }
    }

    private fun openEntryInputStream(entry: FileEntry): InputStream {
        return if (entry.isLocal) {
            FileInputStream(File(entry.documentId))
        } else {
            resolver.openInputStream(Uri.parse(entry.uriString))
                ?: throw IOException("Could not open \"${entry.name}\"")
        }
    }

    private fun ensureTargetDirectory(
        destTreeKey: String,
        destParentDocId: String,
        folderName: String,
        existingTarget: FileEntry?
    ): String? {
        if (isLocalTree(destTreeKey)) {
            if (existingTarget != null) {
                if (!existingTarget.isDirectory) {
                    File(existingTarget.documentId).delete()
                } else {
                    return existingTarget.documentId
                }
            }
            val dir = File(destParentDocId, folderName)
            return if (dir.mkdir() || dir.isDirectory) dir.absolutePath else null
        } else {
            val destTreeUri = Uri.parse(destTreeKey)
            if (existingTarget != null) {
                if (!existingTarget.isDirectory) {
                    safRepo.deleteSingleDocument(Uri.parse(existingTarget.uriString))
                } else {
                    return existingTarget.documentId
                }
            }
            val created = DocumentsContract.createDocument(
                resolver,
                safRepo.buildDocumentUri(destTreeUri, destParentDocId),
                DocumentsContract.Document.MIME_TYPE_DIR,
                folderName
            ) ?: return null
            return DocumentsContract.getDocumentId(created)
        }
    }

    private fun openTargetOutputStream(
        destTreeKey: String,
        destParentDocId: String,
        targetName: String,
        sourceMime: String,
        existingTarget: FileEntry?
    ): Pair<OutputStream, (() -> Unit)?> {
        if (isLocalTree(destTreeKey)) {
            val targetFile = if (existingTarget != null) {
                if (existingTarget.isDirectory) {
                    File(existingTarget.documentId).deleteRecursively()
                }
                File(destParentDocId, targetName)
            } else {
                File(destParentDocId, targetName)
            }
            val isNew = !targetFile.exists()
            return FileOutputStream(targetFile, false) to {
                if (isNew) targetFile.delete()
            }
        } else {
            val destTreeUri = Uri.parse(destTreeKey)
            var createdNewUri: Uri? = null
            val targetUri: Uri = if (existingTarget != null) {
                if (existingTarget.isDirectory) {
                    safRepo.deleteSingleDocument(Uri.parse(existingTarget.uriString))
                    val mime = safRepo.resolveMimeType(targetName, sourceMime)
                    val created = DocumentsContract.createDocument(
                        resolver,
                        safRepo.buildDocumentUri(destTreeUri, destParentDocId),
                        mime,
                        targetName
                    ) ?: throw IOException("Could not create \"$targetName\"")
                    createdNewUri = created
                    created
                } else {
                    Uri.parse(existingTarget.uriString)
                }
            } else {
                val mime = safRepo.resolveMimeType(targetName, sourceMime)
                val created = DocumentsContract.createDocument(
                    resolver,
                    safRepo.buildDocumentUri(destTreeUri, destParentDocId),
                    mime,
                    targetName
                ) ?: throw IOException("Could not create \"$targetName\"")
                createdNewUri = created
                created
            }

            val out = if (existingTarget != null && !existingTarget.isDirectory) {
                resolver.openOutputStream(targetUri, "wt")
                    ?: resolver.openOutputStream(targetUri, "w")
            } else {
                resolver.openOutputStream(targetUri, "w")
            } ?: throw IOException("Could not open output stream for \"$targetName\"")

            return out to {
                if (createdNewUri != null) {
                    safRepo.deleteSingleDocument(createdNewUri)
                }
            }
        }
    }

    private fun deleteSingleEntry(treeKey: String, entry: FileEntry): Boolean {
        return if (isLocalTree(treeKey)) {
            val f = File(entry.documentId)
            if (f.isDirectory) f.deleteRecursively() else f.delete()
        } else {
            safRepo.deleteSingleDocument(Uri.parse(entry.uriString))
        }
    }

    private fun isSameOrDescendant(
        sourceTreeKey: String,
        sourceDocId: String,
        destTreeKey: String,
        destDocId: String
    ): Boolean {
        if (sourceTreeKey != destTreeKey) return false
        return if (isLocalTree(sourceTreeKey)) {
            localRepo.isDescendantPath(destDocId, sourceDocId)
        } else {
            sourceDocId == destDocId || destDocId.startsWith("$sourceDocId/")
        }
    }

    private fun isSameEntry(a: FileEntry, b: FileEntry): Boolean {
        return if (a.isLocal && b.isLocal) {
            File(a.documentId).canonicalPath == File(b.documentId).canonicalPath
        } else {
            a.uriString == b.uriString
        }
    }
}
