package com.pocketfiles.explorer

import com.pocketfiles.explorer.data.CategoryTotals
import com.pocketfiles.explorer.data.FileCategory
import com.pocketfiles.explorer.data.categorySizeLabel
import com.pocketfiles.explorer.data.downloadsUsage
import com.pocketfiles.explorer.data.visibleIndexPath
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

class CategoryUsageTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun totalsMatchCategoriesAndUseLongs() {
        val totals = CategoryTotals()
        totals.add("image/jpeg", "photo.jpg", 21)
        totals.add("video/mp4", "film.mp4", 4_000_000_000L)
        totals.add("video/mp4", "clip.mp4", 50)
        totals.add("audio/mpeg", "song.mp3", 32)
        totals.add("text/plain", "readme.txt", 7)
        totals.add("application/pdf", "doc.pdf", 15)
        totals.add("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "letter.docx", 10)
        totals.add("application/zip", "data.zip", 300)
        totals.add("application/octet-stream", "data.ZIP", 15)
        totals.add("application/octet-stream", "other.bin", 20)
        totals.add("audio/mpeg", "missing.mp3", -1)
        assertEquals(mapOf(
            FileCategory.IMAGES to 21L, FileCategory.VIDEOS to 4_000_000_050L,
            FileCategory.AUDIO to 32L, FileCategory.DOCUMENTS to 32L, FileCategory.ZIP to 315L
        ), totals.snapshot())
    }

    @Test fun downloadsIncludesSubfoldersButExcludesTrash() = runBlocking {
        val root = temp.newFolder("Download")
        assertEquals(0L, downloadsUsage(root))
        File(root, "a").writeBytes(ByteArray(52))
        val sub = File(root, "sub").apply { mkdir() }
        File(sub, "b").writeBytes(ByteArray(40))
        val trash = File(root, ".PocketFilesTrash-12345678-1234-1234-1234-123456789012").apply { mkdir() }
        File(trash, "data").writeBytes(ByteArray(70))
        assertEquals(92L, downloadsUsage(root))
    }

    @Test fun indexIgnoresTrashAndOtherVolumes() {
        val root = "/storage/emulated/0/"
        assertTrue(visibleIndexPath(root + "Music/song.mp3", root))
        assertFalse(visibleIndexPath(root + "Music/.PocketFilesTrash-123/song.mp3", root))
        assertFalse(visibleIndexPath("/storage/other/song.mp3", root))
    }

    @Test fun unitsDistinguishEmptySmallAndUnavailable() {
        assertEquals("Unavailable", categorySizeLabel(-1))
        assertEquals("0 MB", categorySizeLabel(0))
        assertEquals("< 1 MB", categorySizeLabel(512))
        assertEquals(String.format(Locale.getDefault(), "%.1f MB", 1.5), categorySizeLabel(1_572_864))
        assertEquals(String.format(Locale.getDefault(), "%.2f GB", 1.0), categorySizeLabel(1_073_741_824))
    }
}
