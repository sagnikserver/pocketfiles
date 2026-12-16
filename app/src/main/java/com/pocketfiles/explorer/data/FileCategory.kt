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

// The category list and the storage summary share these MIME rules.
internal enum class IndexedCategory(
    val category: FileCategory,
    private vararg val types: String
) {
    IMAGES(FileCategory.IMAGES, "image/%"),
    VIDEOS(FileCategory.VIDEOS, "video/%"),
    AUDIO(FileCategory.AUDIO, "audio/%"),
    DOCUMENTS(FileCategory.DOCUMENTS, "text/%", "application/pdf",
        "application/vnd.openxmlformats-officedocument.%", "application/vnd.oasis.opendocument.%",
        "application/vnd.ms-%", "application/msword"),
    ZIP(FileCategory.ZIP, "application/zip");

    val selection = types.joinToString(" OR ") { "mime_type LIKE '$it'" } +
        if (category == FileCategory.ZIP) " OR _display_name LIKE '%.zip'" else ""

    private val prefixes = types.filter { it.endsWith('%') }.map { it.dropLast(1) }
    private val exact = types.filterNot { it.endsWith('%') }

    fun matches(mime: String, name: String): Boolean =
        prefixes.any { mime.startsWith(it, ignoreCase = true) } ||
            exact.any { mime.equals(it, ignoreCase = true) } ||
            (category == FileCategory.ZIP && name.endsWith(".zip", ignoreCase = true))
}

internal fun visibleIndexPath(path: String, root: String): Boolean =
    path.startsWith(root) && "/../" !in path && !path.contains("/.PocketFilesTrash-", ignoreCase = true)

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
        FileCategory.SEARCH -> {
            args.add(literalPattern(query))
            "_display_name LIKE ? ESCAPE '\\'"
        }
        FileCategory.DOWNLOADS -> error("Downloads is a directory")
        else -> IndexedCategory.entries.first { it.category == category }.selection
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
                if (!visibleIndexPath(path, root)) continue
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
