package com.pocketfiles.explorer.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

enum class FileCategory(val title: String) {
    DOWNLOADS("Downloads"), IMAGES("Images"), VIDEOS("Videos"),
    AUDIO("Audio"), DOCUMENTS("Documents"), ZIP("ZIP archives"), SEARCH("Search")
}

internal fun literalPattern(input: String): String =
    "%" + input.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

// Query only the requested collection. The file browser itself still reads real directories.
@Suppress("DEPRECATION")
suspend fun LocalFileRepository.indexedFiles(
    context: Context, category: FileCategory, query: String
): FolderLoadResult = withContext(Dispatchers.IO) {
    if (!hasAllFilesAccess()) return@withContext FolderLoadResult.Error("Enable storage access to browse files.", true)
    if (category == FileCategory.SEARCH && query.isBlank()) {
        return@withContext FolderLoadResult.Success(emptyList(), false)
    }
    val root = internalStorageRootPath() + "/"
    val args = mutableListOf("$root%")
    val filter = when (category) {
        FileCategory.IMAGES -> "mime_type LIKE 'image/%'"
        FileCategory.VIDEOS -> "mime_type LIKE 'video/%'"
        FileCategory.AUDIO -> "mime_type LIKE 'audio/%'"
        FileCategory.ZIP -> "_display_name LIKE '%.zip' OR mime_type = 'application/zip'"
        FileCategory.DOCUMENTS -> "mime_type LIKE 'text/%' OR mime_type = 'application/pdf' OR " +
            "mime_type LIKE 'application/vnd.openxmlformats-officedocument.%' OR " +
            "mime_type LIKE 'application/vnd.oasis.opendocument.%' OR mime_type LIKE 'application/vnd.ms-%' OR mime_type = 'application/msword'"
        FileCategory.SEARCH -> {
            args.add(literalPattern(query))
            "_display_name LIKE ? ESCAPE '\\'"
        }
        FileCategory.DOWNLOADS -> error("Downloads is a directory")
    }
    try {
        val files = ArrayList<FileEntry>()
        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf("_data", "mime_type", "_size", "date_modified"),
            "_data LIKE ? AND mime_type IS NOT NULL AND ($filter)", args.toTypedArray(), null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                coroutineContext.ensureActive()
                val path = cursor.getString(0) ?: continue
                if (!path.startsWith(root) || "/../" in path) continue
                if (path.contains("/.PocketFilesTrash-", ignoreCase = true)) continue
                val file = File(path)
                files.add(FileEntry(
                    documentId = path, uriString = Uri.fromFile(file).toString(), name = file.name,
                    mimeType = cursor.getString(1) ?: resolveMimeType(file.name), isDirectory = false,
                    sizeBytes = cursor.getLong(2), lastModifiedMs = cursor.getLong(3) * 1000L, isLocal = true
                ))
            }
        } ?: return@withContext FolderLoadResult.Error("Android’s file index is unavailable.", false)
        FolderLoadResult.Success(files, false)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        FolderLoadResult.Error("Couldn’t read the file index. Try browsing Internal storage.", e is SecurityException)
    }
}
