package com.pocketfiles.explorer

import com.pocketfiles.explorer.data.DuplicateNameResolver
import com.pocketfiles.explorer.data.FileEntry
import com.pocketfiles.explorer.data.FileFormatters
import com.pocketfiles.explorer.data.FileSorter
import com.pocketfiles.explorer.data.SortField
import org.junit.Assert.assertEquals
import org.junit.Test

class FileOperationsTest {

    @Test
    fun duplicateNameResolver_generatesUniqueNamesCaseInsensitively() {
        val existing = listOf("Report.pdf", "Report (1).pdf", "Photos", ".gitignore")

        assertEquals(
            "Notes.txt",
            DuplicateNameResolver.resolveUniqueName("Notes.txt", existing, isDirectory = false)
        )
        assertEquals(
            "report (2).pdf",
            DuplicateNameResolver.resolveUniqueName("report.pdf", existing, isDirectory = false)
        )
        assertEquals(
            "photos (1)",
            DuplicateNameResolver.resolveUniqueName("photos", existing, isDirectory = true)
        )
        assertEquals(
            ".gitignore (1)",
            DuplicateNameResolver.resolveUniqueName(".gitignore", existing, isDirectory = false)
        )
    }

    @Test
    fun fileSorter_keepsFoldersFirstInAllModes() {
        val entries = listOf(
            file("b.txt", size = 300, modified = 100),
            dir("z_folder", modified = 50),
            file("a.txt", size = 100, modified = 200),
            dir("a_folder", modified = 400)
        )

        val byNameAsc = FileSorter.sort(entries, SortField.NAME, ascending = true)
        assertEquals(listOf("a_folder", "z_folder", "a.txt", "b.txt"), byNameAsc.map { it.name })

        val byNameDesc = FileSorter.sort(entries, SortField.NAME, ascending = false)
        assertEquals(listOf("z_folder", "a_folder", "b.txt", "a.txt"), byNameDesc.map { it.name })

        val bySizeDesc = FileSorter.sort(entries, SortField.SIZE, ascending = false)
        assertEquals(listOf("a_folder", "z_folder", "b.txt", "a.txt"), bySizeDesc.map { it.name })

        val byDateDesc = FileSorter.sort(entries, SortField.DATE, ascending = false)
        assertEquals(listOf("a_folder", "z_folder", "a.txt", "b.txt"), byDateDesc.map { it.name })
    }

    @Test
    fun formatters_formatSizesAndTypes() {
        assertEquals("512 B", FileFormatters.formatSize(512))
        assertEquals("2 KB", FileFormatters.formatSize(2048))
        assertEquals("ZIP archive", FileFormatters.describeType(file("backup.zip", 10, 10)))
        assertEquals("Folder", FileFormatters.describeType(dir("Docs", 10)))
    }

    private fun dir(name: String, modified: Long) = FileEntry(
        documentId = name,
        uriString = "content://test/$name",
        name = name,
        mimeType = "vnd.android.document/directory",
        isDirectory = true,
        sizeBytes = 0L,
        lastModifiedMs = modified
    )

    private fun file(name: String, size: Long, modified: Long) = FileEntry(
        documentId = name,
        uriString = "content://test/$name",
        name = name,
        mimeType = "application/octet-stream",
        isDirectory = false,
        sizeBytes = size,
        lastModifiedMs = modified
    )
}
