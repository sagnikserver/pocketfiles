package com.pocketfiles.explorer

import com.pocketfiles.explorer.data.TrashStore
import com.pocketfiles.explorer.data.isTrashFolder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TrashStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val root by lazy { temp.newFolder("shared") }
    private val records by lazy { temp.newFolder("records") }
    private val store by lazy { TrashStore(records, root) }

    @Test fun restartAndRestoreFolder() {
        val folder = File(root, "Photos").apply { mkdir() }
        val child = File(folder, "旅行/one.jpg").apply { parentFile!!.mkdir(); writeText("photo") }
        val item = store.move(folder)
        assertFalse(folder.exists())
        assertTrue(isTrashFolder(root.list()!!.single()))
        val reopened = TrashStore(records, root)
        assertEquals(item, reopened.list().single())
        reopened.finish(item, restore = true)
        assertEquals("photo", child.readText())
        assertTrue(reopened.list().isEmpty())
    }

    @Test fun restoreNeverReplacesNewContent() {
        val file = File(root, "a.zip").apply { writeText("original") }
        val item = store.move(file)
        file.writeText("new")
        assertTrue(runCatching { store.finish(item, true) }.isFailure)
        assertEquals("new", file.readText())
        assertEquals(item, store.list().single())
        val newer = store.move(file)
        store.finish(item, true)
        store.finish(newer, false)
        assertEquals("original", file.readText())
        assertTrue(store.list().isEmpty())
    }

    @Test fun permanentRemovalIsConfinedToSelectedItem() {
        val folder = File(root, "dir").apply { mkdir() }
        File(folder, "nested.txt").writeText("nested")
        val first = store.move(folder)
        val second = store.move(File(root, "other.txt").apply { writeText("other") })
        store.finish(first, false)
        assertFalse(File(root, first.folderName).exists())
        assertEquals(second, store.list().single())
        store.finish(second, true)
        assertEquals("other", File(root, "other.txt").readText())
    }

    @Test fun missingParentLeavesItemRecoverable() {
        val parent = File(root, "parent").apply { mkdir() }
        val file = File(parent, "notes").apply { writeText("notes") }
        val item = store.move(file)
        assertTrue(parent.delete())
        assertTrue(runCatching { store.finish(item, true) }.isFailure)
        assertEquals(item, store.list().single())
        assertTrue(parent.mkdir())
        store.finish(item, true)
        assertEquals("notes", file.readText())
    }

    @Test fun refuseRootAndOutsidePaths() {
        val outside = temp.newFile("outside.txt")
        for (path in listOf(root, outside, File(root, "../outside.txt"))) {
            assertTrue(runCatching { store.move(path) }.isFailure)
        }
        assertTrue(outside.isFile)
        assertTrue(root.isDirectory)
        assertTrue(store.list().isEmpty())
    }

    @Test fun metadataWriteFailureLeavesSourceUntouched() {
        val file = File(root, "source").apply { writeText("safe") }
        val broken = TrashStore(temp.newFile("cannot-be-directory"), root)
        assertTrue(runCatching { broken.move(file) }.isFailure)
        assertEquals("safe", file.readText())
        assertEquals(listOf("source"), root.list()!!.toList())
    }
}
