package com.pocketfiles.explorer.data

import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

enum class SortField {
    NAME,
    DATE,
    SIZE
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

data class FileEntry(
    val documentId: String,
    val uriString: String,
    val name: String,
    val mimeType: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val canWrite: Boolean = true,
    val canDelete: Boolean = true,
    val canRename: Boolean = true,
    val isLocal: Boolean = false
) {
    val isZip: Boolean
        get() = !isDirectory && (
            name.endsWith(".zip", ignoreCase = true) ||
                mimeType.equals("application/zip", ignoreCase = true) ||
                mimeType.equals("application/x-zip-compressed", ignoreCase = true)
            )
}

data class BreadcrumbSegment(
    val uriString: String,
    val documentId: String,
    val name: String
)

data class GrantedFolder(
    val uriString: String,
    val label: String,
    val addedAtMs: Long,
    val isAccessible: Boolean = true,
    val isWritable: Boolean = true
)

enum class ConflictAction {
    OVERWRITE,
    KEEP_BOTH,
    SKIP,
    CANCEL
}

data class ConflictDecision(
    val action: ConflictAction,
    val applyToAll: Boolean = false
)

data class ConflictRequest(
    val itemName: String,
    val isDirectory: Boolean,
    val destinationFolderName: String
)

data class TransferProgress(
    val operationLabel: String,
    val currentItemName: String,
    val completedItems: Int,
    val totalItems: Int,
    val bytesTransferred: Long,
    val totalBytes: Long
)

object DuplicateNameResolver {

    /**
     * Returns [desiredName] if it does not collide (case-insensitively) with [existingNames],
     * otherwise generates "name (1).ext", "name (2).ext", etc.
     */
    fun resolveUniqueName(
        desiredName: String,
        existingNames: Collection<String>,
        isDirectory: Boolean
    ): String {
        val existingLower = existingNames.mapTo(HashSet(existingNames.size)) {
            it.lowercase(Locale.ROOT)
        }
        if (desiredName.lowercase(Locale.ROOT) !in existingLower) {
            return desiredName
        }

        val (stem, ext) = if (isDirectory) {
            desiredName to ""
        } else {
            val dotIndex = desiredName.lastIndexOf('.')
            if (dotIndex > 0 && dotIndex < desiredName.length - 1) {
                desiredName.substring(0, dotIndex) to desiredName.substring(dotIndex)
            } else {
                desiredName to ""
            }
        }

        var counter = 1
        while (true) {
            val candidate = "$stem ($counter)$ext"
            if (candidate.lowercase(Locale.ROOT) !in existingLower) {
                return candidate
            }
            counter++
        }
    }
}

// Multi-folder selections can contain different files with the same leaf name.
internal fun uniqueZipRoots(entries: List<FileEntry>): List<FileEntry> {
    val names = HashSet<String>()
    return entries.map { entry ->
        if (names.add(entry.name.lowercase(Locale.ROOT))) entry else {
            val unique = DuplicateNameResolver.resolveUniqueName(entry.name, names, entry.isDirectory)
            names.add(unique.lowercase(Locale.ROOT))
            entry.copy(name = unique)
        }
    }
}

object FileSorter {

    fun sort(
        entries: List<FileEntry>,
        field: SortField,
        ascending: Boolean
    ): List<FileEntry> {
        val dirs = entries.filter { it.isDirectory }
        val files = entries.filterNot { it.isDirectory }

        val dirFactor = if (ascending) 1 else -1
        val comparator = when (field) {
            SortField.NAME -> Comparator<FileEntry> { a, b ->
                dirFactor * a.name.compareTo(b.name, ignoreCase = true)
            }
            SortField.DATE -> Comparator<FileEntry> { a, b ->
                val cmp = dirFactor * a.lastModifiedMs.compareTo(b.lastModifiedMs)
                if (cmp != 0) cmp else a.name.compareTo(b.name, ignoreCase = true)
            }
            SortField.SIZE -> Comparator<FileEntry> { a, b ->
                val cmp = dirFactor * a.sizeBytes.compareTo(b.sizeBytes)
                if (cmp != 0) cmp else a.name.compareTo(b.name, ignoreCase = true)
            }
        }

        return dirs.sortedWith(comparator) + files.sortedWith(comparator)
    }
}

object FileFormatters {

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val unit = 1024.0
        val exp = (ln(bytes.toDouble()) / ln(unit)).toInt().coerceAtMost(4)
        val prefix = "KMGTPE"[exp - 1]
        val value = bytes / unit.pow(exp.toDouble())
        return if (value >= 100 || exp == 1) {
            String.format(Locale.US, "%.0f %sB", value, prefix)
        } else {
            String.format(Locale.US, "%.1f %sB", value, prefix)
        }
    }

    fun formatDate(epochMs: Long): String {
        if (epochMs <= 0L) return "Unknown date"
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(epochMs))
    }

    fun describeType(entry: FileEntry): String {
        if (entry.isDirectory) return "Folder"
        val ext = entry.name.substringAfterLast('.', "").uppercase(Locale.ROOT)
        return when {
            entry.isZip -> "ZIP archive"
            ext == "PDF" -> "PDF document"
            ext == "APK" -> "Android package"
            entry.mimeType.startsWith("image/") -> if (ext.isNotEmpty()) "$ext image" else "Image"
            entry.mimeType.startsWith("video/") -> if (ext.isNotEmpty()) "$ext video" else "Video"
            entry.mimeType.startsWith("audio/") -> if (ext.isNotEmpty()) "$ext audio" else "Audio"
            entry.mimeType.startsWith("text/") -> if (ext.isNotEmpty()) "$ext text" else "Text file"
            ext.isNotEmpty() -> "$ext file"
            else -> "File"
        }
    }
}
