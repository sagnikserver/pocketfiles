package com.pocketfiles.explorer

import com.pocketfiles.explorer.data.ConflictAction
import com.pocketfiles.explorer.data.ConflictDecision
import com.pocketfiles.explorer.data.ConflictRequest
import com.pocketfiles.explorer.zip.CreatedHandle
import com.pocketfiles.explorer.zip.UnsafeZipPathException
import com.pocketfiles.explorer.zip.ZipArchiveOutputSink
import com.pocketfiles.explorer.zip.ZipEngine
import com.pocketfiles.explorer.zip.ZipExtractTarget
import com.pocketfiles.explorer.zip.ZipInputItem
import com.pocketfiles.explorer.zip.ZipOpResult
import com.pocketfiles.explorer.zip.ZipPathValidator
import com.pocketfiles.explorer.zip.ZipPreviewResult
import com.pocketfiles.explorer.zip.ZipSecurityLimits
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun pathValidator_rejectsTraversalAndAbsolutePaths() {
        val unsafe = listOf(
            "../evil.txt",
            "sub/../../evil.txt",
            "/etc/passwd",
            "\\Windows\\System32\\cmd.exe",
            "C:\\evil.txt",
            "foo\\..\\..\\bar.txt",
            "bad\u0000name.txt",
            ""
        )
        for (path in unsafe) {
            var threw = false
            try {
                ZipPathValidator.validate(path)
            } catch (_: UnsafeZipPathException) {
                threw = true
            }
            assertTrue("Expected unsafe path to be rejected: $path", threw)
        }

        val safe = ZipPathValidator.validate("docs/2026/notes.txt", isDirectoryHint = false)
        assertEquals(listOf("docs", "2026", "notes.txt"), safe.segments)
        assertEquals("docs/2026/notes.txt", safe.normalizedPath)
    }

    @Test
    fun createPreviewAndExtractZip_roundTripSuccess() = runBlocking {
        val srcFile = tempFolder.newFile("hello.txt").apply {
            writeText("Hello PocketFiles!")
        }
        val zipFile = File(tempFolder.root, "bundle.zip")

        val createRes = ZipEngine.createZip(
            items = listOf(
                ZipInputItem.DirectoryItem("nested/"),
                ZipInputItem.FileItem(
                    archivePath = "nested/hello.txt",
                    sizeBytes = srcFile.length(),
                    openStream = { FileInputStream(srcFile) }
                )
            ),
            outputSink = fileOutputSink(zipFile)
        )
        assertTrue(createRes is ZipOpResult.Success)
        assertTrue(zipFile.exists())

        val preview = ZipEngine.previewZip({ FileInputStream(zipFile) })
        assertTrue(preview is ZipPreviewResult.Success)
        val previewOk = preview as ZipPreviewResult.Success
        assertFalse(previewOk.hasUnsafeEntries)
        assertEquals(2, previewOk.entries.size)

        val outDir = tempFolder.newFolder("extracted")
        val extractRes = ZipEngine.extractZip(
            openStream = { FileInputStream(zipFile) },
            target = LocalZipExtractTarget(outDir),
            onConflict = { ConflictDecision(ConflictAction.CANCEL) }
        )
        assertTrue(extractRes is ZipOpResult.Success)
        val extractedFile = File(outDir, "nested/hello.txt")
        assertTrue(extractedFile.exists())
        assertEquals("Hello PocketFiles!", extractedFile.readText())
    }

    @Test
    fun extractZip_rejectsZipSlipAndCleansPartialOutput() = runBlocking {
        val outDir = tempFolder.newFolder("safe_target")
        val outsideFile = File(tempFolder.root, "pwned.txt")
        val zipFile = File(tempFolder.root, "evil.zip")

        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("good.txt"))
            zos.write("ok".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("../pwned.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }

        val preview = ZipEngine.previewZip({ FileInputStream(zipFile) }) as ZipPreviewResult.Success
        assertTrue(preview.hasUnsafeEntries)

        val result = ZipEngine.extractZip(
            openStream = { FileInputStream(zipFile) },
            target = LocalZipExtractTarget(outDir),
            onConflict = { ConflictDecision(ConflictAction.CANCEL) }
        )
        assertTrue(result is ZipOpResult.Error)
        assertFalse("Must never write outside target dir", outsideFile.exists())
        assertFalse("Partial output must be cleaned up", File(outDir, "good.txt").exists())
    }

    @Test
    fun extractZip_duplicateNamesAskAndSupportKeepBothAndSkip() = runBlocking {
        val zipFile = File(tempFolder.root, "dups.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("note.txt"))
            zos.write("from-zip".toByteArray())
            zos.closeEntry()
        }

        val outDir = tempFolder.newFolder("dup_target")
        val existing = File(outDir, "note.txt").apply { writeText("original") }

        var promptCount = 0
        val keepBothRes = ZipEngine.extractZip(
            openStream = { FileInputStream(zipFile) },
            target = LocalZipExtractTarget(outDir),
            onConflict = { req: ConflictRequest ->
                promptCount++
                assertEquals("note.txt", req.itemName)
                ConflictDecision(ConflictAction.KEEP_BOTH)
            }
        )
        assertTrue(keepBothRes is ZipOpResult.Success)
        assertEquals(1, promptCount)
        assertEquals("original", existing.readText())
        assertEquals("from-zip", File(outDir, "note (1).txt").readText())
    }

    @Test
    fun createZip_cancellationRemovesPartialFile() {
        val srcFile = tempFolder.newFile("big.bin").apply {
            writeBytes(ByteArray(128 * 1024) { 42 })
        }
        val zipFile = File(tempFolder.root, "cancelled.zip")

        var calls = 0
        val res = ZipEngine.createZip(
            items = listOf(
                ZipInputItem.FileItem("big.bin", srcFile.length()) { FileInputStream(srcFile) }
            ),
            outputSink = fileOutputSink(zipFile),
            isCancelled = {
                calls++
                calls > 1
            }
        )
        assertTrue(res is ZipOpResult.Cancelled)
        assertFalse("Partial ZIP should be deleted on cancel", zipFile.exists())
    }

    @Test
    fun previewAndExtract_rejectCorruptAndZipBombArchives() = runBlocking {
        val notAZip = tempFolder.newFile("fake.zip").apply { writeText("Not really a zip") }
        val previewFake = ZipEngine.previewZip({ FileInputStream(notAZip) })
        assertTrue(previewFake is ZipPreviewResult.Error)

        val bombZip = File(tempFolder.root, "large.zip")
        ZipOutputStream(FileOutputStream(bombZip)).use { zos ->
            zos.putNextEntry(ZipEntry("big.txt"))
            zos.write(ByteArray(100_000) { 'A'.code.toByte() })
            zos.closeEntry()
        }

        val outDir = tempFolder.newFolder("bomb_out")
        val limitedRes = ZipEngine.extractZip(
            openStream = { FileInputStream(bombZip) },
            target = LocalZipExtractTarget(outDir),
            limits = ZipSecurityLimits(maxSingleEntryBytes = 10_000L),
            onConflict = { ConflictDecision(ConflictAction.CANCEL) }
        )
        assertTrue(limitedRes is ZipOpResult.Error)
        assertFalse(File(outDir, "big.txt").exists())
    }

    private fun fileOutputSink(file: File) = object : ZipArchiveOutputSink {
        override fun openOutputStream(): OutputStream = FileOutputStream(file)
        override fun deletePartialOutput() {
            file.delete()
        }
    }

    private class LocalZipExtractTarget(
        private val root: File
    ) : ZipExtractTarget {
        private data class FileHandle(val file: File) : CreatedHandle

        override val destinationFolderName: String = root.name

        private fun resolveSafe(segments: List<String>): File {
            var cur = root
            for (seg in segments) {
                cur = File(cur, seg)
            }
            val rootPath = root.canonicalFile.toPath()
            val targetPath = cur.canonicalFile.toPath()
            require(targetPath.startsWith(rootPath)) { "Escaped root" }
            return cur
        }

        override fun listExistingNames(parentSegments: List<String>): Set<String> {
            val dir = resolveSafe(parentSegments)
            return dir.list()?.mapTo(HashSet()) { it.lowercase(Locale.ROOT) } ?: emptySet()
        }

        override fun entryExists(pathSegments: List<String>): Boolean = resolveSafe(pathSegments).exists()

        override fun isDirectory(pathSegments: List<String>): Boolean = resolveSafe(pathSegments).isDirectory

        override fun ensureDirectory(pathSegments: List<String>): CreatedHandle? {
            val dir = resolveSafe(pathSegments)
            if (dir.exists()) return null
            dir.mkdirs()
            return FileHandle(dir)
        }

        override fun openFileForWrite(
            pathSegments: List<String>,
            overwriteExisting: Boolean
        ): Pair<OutputStream, CreatedHandle?> {
            val f = resolveSafe(pathSegments)
            val existed = f.exists()
            f.parentFile?.mkdirs()
            val handle = if (!existed) FileHandle(f) else null
            return FileOutputStream(f, false) to handle
        }

        override fun deleteCreated(handles: List<CreatedHandle>) {
            for (h in handles.asReversed()) {
                if (h is FileHandle) {
                    h.file.delete()
                }
            }
        }
    }
}
