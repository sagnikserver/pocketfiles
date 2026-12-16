package com.pocketfiles.explorer.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.Properties
import java.util.UUID

private const val PREFIX = ".PocketFilesTrash-"
private val trashPattern = Regex("""\.PocketFilesTrash-[0-9a-fA-F-]{36}""", RegexOption.IGNORE_CASE)
internal fun isTrashFolder(name: String) = trashPattern.matches(name)

data class TrashItem(
    val id: String,
    val name: String,
    val directory: Boolean,
    val deletedAt: Long,
    val parent: String,
    val location: String,
    val tree: String? = null,
    val container: String? = null
) {
    val folderName get() = PREFIX + id
}

// Keep the restore destination private. A file placed on shared storage cannot supply it.
internal class TrashStore(private val records: File, private val root: File) {
    private fun record(item: TrashItem) = File(records, UUID.fromString(item.id).toString())

    fun list(): List<TrashItem> {
        if (!records.exists()) return emptyList()
        return (records.listFiles() ?: error("Could not read Trash")).mapNotNull { file ->
            runCatching {
                val p = Properties()
                file.inputStream().use { p.load(it) }
                TrashItem(UUID.fromString(file.name).toString(), p.getProperty("name"),
                    p.getProperty("directory").toBoolean(), p.getProperty("date").toLong(),
                    p.getProperty("parent"), p.getProperty("location"),
                    p.getProperty("tree"), p.getProperty("container"))
            }.getOrNull()
        }.sortedByDescending { it.deletedAt }
    }

    fun save(item: TrashItem) {
        val p = Properties().apply {
            setProperty("name", item.name)
            setProperty("directory", item.directory.toString())
            setProperty("date", item.deletedAt.toString())
            setProperty("parent", item.parent)
            setProperty("location", item.location)
            item.tree?.let { setProperty("tree", it) }
            item.container?.let { setProperty("container", it) }
        }
        check(records.isDirectory || records.mkdirs())
        val target = record(item)
        check(target.createNewFile())
        try {
            FileOutputStream(target).use { p.store(it, null); it.fd.sync() }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    fun forget(item: TrashItem) { record(item).delete() }

    private fun checkPath(file: File) {
        val path = file.absoluteFile.toPath()
        val base = root.absoluteFile.toPath()
        require(path != base && path.startsWith(base) && path.normalize() == path)
        require(file.canonicalFile == File(root.canonicalFile, base.relativize(path).toString()))
    }

    fun move(source: File): TrashItem {
        checkPath(source)
        require(!isTrashFolder(source.name) && source.exists())
        val item = TrashItem(UUID.randomUUID().toString(), source.name, source.isDirectory,
            System.currentTimeMillis(), source.parent!!, source.parent!!)
        val folder = File(root, item.folderName)
        check(folder.mkdir()) { "Storage does not allow Trash here." }
        try {
            save(item)
            try {
                // Rename on the same volume, without copying or deleting the source.
                check(source.renameTo(File(folder, item.name))) { "Could not move ${item.name} to Trash." }
            } catch (e: Exception) {
                forget(item)
                throw e
            }
        } catch (e: Exception) {
            folder.delete()
            throw e
        }
        return item
    }

    fun finish(item: TrashItem, restore: Boolean) {
        require(item.tree == null && record(item).isFile)
        val folder = File(root, item.folderName)
        val source = File(folder, item.name)
        checkPath(source)
        check(source.exists()) { "Item unavailable. Check storage access." }
        if (restore) {
            val destination = File(item.parent, item.name)
            checkPath(destination)
            check(destination.parentFile?.isDirectory == true) { "Recreate the original folder before restoring." }
            check(!destination.exists()) { "A file or folder with this name already exists. Rename it first." }
            Files.move(source.toPath(), destination.toPath())
        } else {
            // Never follow links when permanently removing a directory.
            Files.walkFileTree(source.toPath(), object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }
                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    if (exc != null) throw exc
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            })
        }
        folder.delete()
        forget(item)
    }
}
