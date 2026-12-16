package com.pocketfiles.explorer.data

import android.content.ContentResolver
import android.provider.MediaStore
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import kotlin.coroutines.coroutineContext

internal fun categorySizeLabel(bytes: Long): String = when {
    bytes < 0L -> "Unavailable"
    bytes == 0L -> "0 MB"
    bytes < 1024L * 1024 -> "< 1 MB"
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f MB", bytes / 1048576.0)
    else -> String.format(Locale.getDefault(), "%.2f GB", bytes / 1073741824.0)
}

// Keep a running total per category instead of materializing every FileEntry on the home screen.
internal class CategoryTotals {
    private val sizes = LongArray(IndexedCategory.entries.size)

    fun add(mime: String, name: String, bytes: Long) {
        if (bytes <= 0L) return
        for (rule in IndexedCategory.entries) {
            if (rule.matches(mime, name)) sizes[rule.ordinal] += bytes
        }
    }

    fun snapshot() = IndexedCategory.entries.associate { it.category to sizes[it.ordinal] }
}

internal suspend fun indexedUsage(resolver: ContentResolver, root: String): Map<FileCategory, Long> {
    val totals = CategoryTotals()
    val prefix = "$root/"
    val cursor = resolver.query(
        MediaStore.Files.getContentUri("external"),
        arrayOf("_data", "_display_name", "mime_type", "_size"),
        "_data LIKE ? AND mime_type IS NOT NULL AND _size > 0", arrayOf("$prefix%"), null
    ) ?: error("File index unavailable")
    cursor.use {
        while (it.moveToNext()) {
            coroutineContext.ensureActive()
            if (!visibleIndexPath(it.getString(0) ?: continue, prefix)) continue
            totals.add(it.getString(2) ?: continue, it.getString(1).orEmpty(), it.getLong(3))
        }
    }
    return totals.snapshot()
}

// Downloads is a real folder and can include unindexed files. Never follow symbolic links.
internal suspend fun downloadsUsage(folder: File): Long {
    val context = coroutineContext
    var bytes = 0L
    if (Files.notExists(folder.toPath())) return 0L
    Files.walkFileTree(folder.toPath(), object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
            context.ensureActive()
            return if (isTrashFolder(dir.fileName.toString())) FileVisitResult.SKIP_SUBTREE
                else FileVisitResult.CONTINUE
        }

        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            context.ensureActive()
            if (attrs.isRegularFile) bytes += attrs.size()
            return FileVisitResult.CONTINUE
        }
    })
    return bytes
}
