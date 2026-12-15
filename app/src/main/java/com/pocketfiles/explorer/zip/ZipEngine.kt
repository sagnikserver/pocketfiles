package com.pocketfiles.explorer.zip

import com.pocketfiles.explorer.data.ConflictAction
import com.pocketfiles.explorer.data.ConflictDecision
import com.pocketfiles.explorer.data.ConflictRequest
import com.pocketfiles.explorer.data.DuplicateNameResolver
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ZipSecurityLimits(
    val maxEntries: Int = 25_000,
    val maxSingleEntryBytes: Long = 1024L * 1024L * 1024L, // 1 GiB
    val maxTotalExtractedBytes: Long = 2L * 1024L * 1024L * 1024L, // 2 GiB
    val maxCompressionRatioForLargeEntry: Double = 150.0,
    val ratioCheckThresholdBytes: Long = 10L * 1024L * 1024L // 10 MiB
)

data class ZipEntryPreview(
    val rawName: String,
    val displayPath: String,
    val isDirectory: Boolean,
    val uncompressedSize: Long,
    val compressedSize: Long,
    val lastModifiedMs: Long,
    val isUnsafePath: Boolean = false,
    val unsafeReason: String? = null
)

sealed class ZipPreviewResult {
    data class Success(
        val entries: List<ZipEntryPreview>,
        val totalUncompressedBytes: Long,
        val hasUnsafeEntries: Boolean
    ) : ZipPreviewResult()

    data class Error(val message: String) : ZipPreviewResult()
}

data class ZipProgress(
    val phaseLabel: String,
    val currentEntry: String,
    val entriesProcessed: Int,
    val totalEntries: Int,
    val bytesProcessed: Long,
    val totalBytes: Long
)

sealed class ZipOpResult {
    data class Success(
        val processedCount: Int,
        val skippedCount: Int = 0
    ) : ZipOpResult()

    data object Cancelled : ZipOpResult()
    data class Error(val message: String) : ZipOpResult()
}

sealed class ZipInputItem {
    abstract val archivePath: String

    data class DirectoryItem(
        override val archivePath: String,
        val lastModifiedMs: Long = 0L
    ) : ZipInputItem()

    data class FileItem(
        override val archivePath: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long = 0L,
        val openStream: () -> InputStream
    ) : ZipInputItem()
}

interface ZipArchiveOutputSink {
    fun openOutputStream(): OutputStream
    fun deletePartialOutput()
}

interface ZipExtractTarget {
    val destinationFolderName: String
    fun listExistingNames(parentSegments: List<String>): Set<String>
    fun entryExists(pathSegments: List<String>): Boolean
    fun isDirectory(pathSegments: List<String>): Boolean
    fun ensureDirectory(pathSegments: List<String>): CreatedHandle?
    fun openFileForWrite(pathSegments: List<String>, overwriteExisting: Boolean): Pair<OutputStream, CreatedHandle?>
    fun deleteCreated(handles: List<CreatedHandle>)
}

interface CreatedHandle

object ZipEngine {

    private const val BUFFER_SIZE = 64 * 1024

    fun hasZipMagicHeader(stream: InputStream): Boolean {
        val header = ByteArray(4)
        val read = stream.read(header)
        if (read < 4) return false
        // PK\x03\x04 (local file header), PK\x05\x06 (empty zip EOCD), PK\x07\x08 (spanned)
        return header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            ((header[2] == 0x03.toByte() && header[3] == 0x04.toByte()) ||
                (header[2] == 0x05.toByte() && header[3] == 0x06.toByte()) ||
                (header[2] == 0x07.toByte() && header[3] == 0x08.toByte()))
    }

    fun previewZip(
        openStream: () -> InputStream,
        limits: ZipSecurityLimits = ZipSecurityLimits(),
        isCancelled: () -> Boolean = { false }
    ): ZipPreviewResult {
        try {
            openStream().use { probe ->
                if (!hasZipMagicHeader(probe)) {
                    return ZipPreviewResult.Error("This file is not a valid ZIP archive.")
                }
            }

            val previews = ArrayList<ZipEntryPreview>()
            var totalSize = 0L
            var hasUnsafe = false

            openStream().use { raw ->
                ZipInputStream(BufferedInputStream(raw, BUFFER_SIZE)).use { zis ->
                    var count = 0
                    while (true) {
                        if (isCancelled()) {
                            return ZipPreviewResult.Error("Cancelled.")
                        }
                        val entry = zis.nextEntry ?: break
                        count++
                        if (count > limits.maxEntries) {
                            return ZipPreviewResult.Error(
                                "Archive has more than ${limits.maxEntries} entries and was stopped for safety."
                            )
                        }

                        var unsafe = false
                        var reason: String? = null
                        val displayPath = try {
                            ZipPathValidator.validate(entry.name, entry.isDirectory).normalizedPath
                        } catch (e: UnsafeZipPathException) {
                            unsafe = true
                            hasUnsafe = true
                            reason = e.reason
                            entry.name
                        }

                        val reportedSize = entry.size
                        if (reportedSize > 0) {
                            totalSize += reportedSize
                        }

                        previews.add(
                            ZipEntryPreview(
                                rawName = entry.name,
                                displayPath = displayPath,
                                isDirectory = entry.isDirectory,
                                uncompressedSize = reportedSize,
                                compressedSize = entry.compressedSize,
                                lastModifiedMs = entry.time.coerceAtLeast(0L),
                                isUnsafePath = unsafe,
                                unsafeReason = reason
                            )
                        )
                        zis.closeEntry()
                    }
                }
            }

            return ZipPreviewResult.Success(
                entries = previews,
                totalUncompressedBytes = totalSize,
                hasUnsafeEntries = hasUnsafe
            )
        } catch (_: ZipException) {
            return ZipPreviewResult.Error("Corrupt or unsupported ZIP archive.")
        } catch (_: EOFException) {
            return ZipPreviewResult.Error("ZIP archive ended unexpectedly (truncated or corrupt).")
        } catch (e: IllegalArgumentException) {
            return ZipPreviewResult.Error("Invalid ZIP entry metadata: ${e.message ?: "corrupt archive"}")
        } catch (e: IOException) {
            return ZipPreviewResult.Error(e.message ?: "Could not read ZIP archive.")
        }
    }

    fun createZip(
        items: List<ZipInputItem>,
        outputSink: ZipArchiveOutputSink,
        onProgress: (ZipProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): ZipOpResult {
        val totalEntries = items.size
        val totalBytes = items.sumOf { (it as? ZipInputItem.FileItem)?.sizeBytes?.coerceAtLeast(0L) ?: 0L }
        var processedEntries = 0
        var processedBytes = 0L
        val buffer = ByteArray(BUFFER_SIZE)

        return try {
            outputSink.openOutputStream().use { rawOut ->
                ZipOutputStream(BufferedOutputStream(rawOut, BUFFER_SIZE)).use { zos ->
                    for (item in items) {
                        if (isCancelled()) {
                            throw CancelledOperationException()
                        }

                        when (item) {
                            is ZipInputItem.DirectoryItem -> {
                                val normalized = item.archivePath.trimEnd('/') + "/"
                                val entry = ZipEntry(normalized).apply {
                                    if (item.lastModifiedMs > 0L) time = item.lastModifiedMs
                                }
                                zos.putNextEntry(entry)
                                zos.closeEntry()
                            }
                            is ZipInputItem.FileItem -> {
                                val entry = ZipEntry(item.archivePath).apply {
                                    if (item.lastModifiedMs > 0L) time = item.lastModifiedMs
                                }
                                zos.putNextEntry(entry)
                                item.openStream().use { input ->
                                    while (true) {
                                        if (isCancelled()) {
                                            throw CancelledOperationException()
                                        }
                                        val read = input.read(buffer)
                                        if (read == -1) break
                                        zos.write(buffer, 0, read)
                                        processedBytes += read
                                        onProgress(
                                            ZipProgress(
                                                phaseLabel = "Creating ZIP",
                                                currentEntry = item.archivePath,
                                                entriesProcessed = processedEntries,
                                                totalEntries = totalEntries,
                                                bytesProcessed = processedBytes,
                                                totalBytes = totalBytes.coerceAtLeast(processedBytes)
                                            )
                                        )
                                    }
                                }
                                zos.closeEntry()
                            }
                        }

                        processedEntries++
                        onProgress(
                            ZipProgress(
                                phaseLabel = "Creating ZIP",
                                currentEntry = item.archivePath,
                                entriesProcessed = processedEntries,
                                totalEntries = totalEntries,
                                bytesProcessed = processedBytes,
                                totalBytes = totalBytes.coerceAtLeast(processedBytes)
                            )
                        )
                    }
                    zos.finish()
                }
            }
            ZipOpResult.Success(processedCount = processedEntries)
        } catch (_: CancelledOperationException) {
            outputSink.deletePartialOutput()
            ZipOpResult.Cancelled
        } catch (e: Exception) {
            outputSink.deletePartialOutput()
            ZipOpResult.Error(e.message ?: "Failed to create ZIP archive.")
        }
    }

    suspend fun extractZip(
        openStream: () -> InputStream,
        target: ZipExtractTarget,
        limits: ZipSecurityLimits = ZipSecurityLimits(),
        onConflict: suspend (ConflictRequest) -> ConflictDecision,
        onProgress: (ZipProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): ZipOpResult {
        val createdHandles = ArrayList<CreatedHandle>()

        try {
            openStream().use { probe ->
                if (!hasZipMagicHeader(probe)) {
                    return ZipOpResult.Error("This file is not a valid ZIP archive.")
                }
            }

            var stickyDecision: ConflictDecision? = null
            var entryCount = 0
            var extractedCount = 0
            var skippedCount = 0
            var totalExtractedBytes = 0L
            val buffer = ByteArray(BUFFER_SIZE)

            openStream().use { raw ->
                ZipInputStream(BufferedInputStream(raw, BUFFER_SIZE)).use { zis ->
                    while (true) {
                        if (isCancelled()) {
                            throw CancelledOperationException()
                        }

                        val entry = zis.nextEntry ?: break
                        entryCount++
                        if (entryCount > limits.maxEntries) {
                            throw ZipSecurityException(
                                "Archive exceeds safe limit of ${limits.maxEntries} entries."
                            )
                        }

                        val validated = ZipPathValidator.validate(entry.name, entry.isDirectory)

                        if (validated.isDirectory) {
                            ensureDirectories(validated.segments, target, createdHandles)
                            extractedCount++
                            onProgress(
                                ZipProgress(
                                    phaseLabel = "Extracting ZIP",
                                    currentEntry = validated.normalizedPath,
                                    entriesProcessed = entryCount,
                                    totalEntries = 0,
                                    bytesProcessed = totalExtractedBytes,
                                    totalBytes = 0L
                                )
                            )
                            zis.closeEntry()
                            continue
                        }

                        val parentSegments = validated.segments.dropLast(1)
                        if (parentSegments.isNotEmpty()) {
                            ensureDirectories(parentSegments, target, createdHandles)
                        }

                        var targetSegments = validated.segments
                        var overwriteExisting = false

                        if (target.entryExists(targetSegments)) {
                            val decision = stickyDecision ?: onConflict(
                                ConflictRequest(
                                    itemName = validated.segments.last(),
                                    isDirectory = target.isDirectory(targetSegments),
                                    destinationFolderName = target.destinationFolderName
                                )
                            ).also { chosen ->
                                if (chosen.applyToAll && chosen.action != ConflictAction.CANCEL) {
                                    stickyDecision = chosen
                                }
                            }

                            when (decision.action) {
                                ConflictAction.CANCEL -> throw CancelledOperationException()
                                ConflictAction.SKIP -> {
                                    skippedCount++
                                    zis.closeEntry()
                                    continue
                                }
                                ConflictAction.KEEP_BOTH -> {
                                    val existingNames = target.listExistingNames(parentSegments)
                                    val unique = DuplicateNameResolver.resolveUniqueName(
                                        desiredName = validated.segments.last(),
                                        existingNames = existingNames,
                                        isDirectory = false
                                    )
                                    targetSegments = parentSegments + unique
                                }
                                ConflictAction.OVERWRITE -> {
                                    overwriteExisting = true
                                }
                            }
                        }

                        val (outStream, createdHandle) = target.openFileForWrite(
                            pathSegments = targetSegments,
                            overwriteExisting = overwriteExisting
                        )
                        if (createdHandle != null) {
                            createdHandles.add(createdHandle)
                        }

                        var entryBytes = 0L
                        outStream.use { out ->
                            while (true) {
                                if (isCancelled()) {
                                    throw CancelledOperationException()
                                }
                                val read = zis.read(buffer)
                                if (read == -1) break

                                entryBytes += read
                                totalExtractedBytes += read

                                if (entryBytes > limits.maxSingleEntryBytes) {
                                    throw ZipSecurityException(
                                        "Entry \"${validated.normalizedPath}\" exceeds maximum safe file size."
                                    )
                                }
                                if (totalExtractedBytes > limits.maxTotalExtractedBytes) {
                                    throw ZipSecurityException(
                                        "Archive total extracted size exceeds safety limit."
                                    )
                                }
                                val compressed = entry.compressedSize
                                if (entryBytes > limits.ratioCheckThresholdBytes &&
                                    compressed > 0 &&
                                    (entryBytes.toDouble() / compressed.toDouble()) > limits.maxCompressionRatioForLargeEntry
                                ) {
                                    throw ZipSecurityException(
                                        "Entry \"${validated.normalizedPath}\" has a suspicious compression ratio (possible ZIP bomb)."
                                    )
                                }

                                out.write(buffer, 0, read)
                                onProgress(
                                    ZipProgress(
                                        phaseLabel = "Extracting ZIP",
                                        currentEntry = validated.normalizedPath,
                                        entriesProcessed = entryCount,
                                        totalEntries = 0,
                                        bytesProcessed = totalExtractedBytes,
                                        totalBytes = 0L
                                    )
                                )
                            }
                            out.flush()
                        }

                        extractedCount++
                        zis.closeEntry()
                    }
                }
            }

            return ZipOpResult.Success(
                processedCount = extractedCount,
                skippedCount = skippedCount
            )
        } catch (_: CancelledOperationException) {
            target.deleteCreated(createdHandles)
            return ZipOpResult.Cancelled
        } catch (e: UnsafeZipPathException) {
            target.deleteCreated(createdHandles)
            return ZipOpResult.Error(e.message ?: "Rejected unsafe ZIP path.")
        } catch (e: ZipSecurityException) {
            target.deleteCreated(createdHandles)
            return ZipOpResult.Error(e.message ?: "Archive blocked by safety limits.")
        } catch (_: ZipException) {
            target.deleteCreated(createdHandles)
            return ZipOpResult.Error("Corrupt or unsupported ZIP archive.")
        } catch (_: EOFException) {
            target.deleteCreated(createdHandles)
            return ZipOpResult.Error("ZIP archive ended unexpectedly (truncated or corrupt).")
        } catch (e: IllegalArgumentException) {
            target.deleteCreated(createdHandles)
            return ZipOpResult.Error("Invalid ZIP entry metadata: ${e.message ?: "corrupt archive"}")
        } catch (e: Exception) {
            target.deleteCreated(createdHandles)
            return ZipOpResult.Error(e.message ?: "Extraction failed.")
        }
    }

    private fun ensureDirectories(
        segments: List<String>,
        target: ZipExtractTarget,
        createdHandles: MutableList<CreatedHandle>
    ) {
        val current = ArrayList<String>(segments.size)
        for (segment in segments) {
            current.add(segment)
            val handle = target.ensureDirectory(current.toList())
            if (handle != null) {
                createdHandles.add(handle)
            }
        }
    }

    private class CancelledOperationException : RuntimeException()
    private class ZipSecurityException(message: String) : SecurityException(message)
}
