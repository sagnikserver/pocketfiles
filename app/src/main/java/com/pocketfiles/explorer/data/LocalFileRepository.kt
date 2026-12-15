package com.pocketfiles.explorer.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.pocketfiles.explorer.zip.CreatedHandle
import com.pocketfiles.explorer.zip.ZipArchiveOutputSink
import com.pocketfiles.explorer.zip.ZipExtractTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import kotlin.coroutines.coroutineContext

class LocalFileRepository(private val context: Context) {

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun buildAllFilesAccessIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }
    }

    fun buildAllFilesFallbackIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }
    }

    fun internalStorageRootPath(): String =
        Environment.getExternalStorageDirectory().absolutePath

    fun contentUriForFile(path: String): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            File(path)
        )
    }

    suspend fun listChildren(dirPath: String): FolderLoadResult = withContext(Dispatchers.IO) {
        if (!hasAllFilesAccess()) {
            return@withContext FolderLoadResult.Error(
                message = "All files access is not enabled for PocketFiles.",
                isPermissionOrRestriction = true
            )
        }
        try {
            val dir = File(dirPath)
            if (!dir.exists() || !dir.isDirectory) {
                return@withContext FolderLoadResult.Error(
                    message = "Folder does not exist.",
                    isPermissionOrRestriction = false
                )
            }

            val children = dir.listFiles()
            if (children == null) {
                val isAndroidPrivate = dirPath.contains("/Android/data", ignoreCase = true) ||
                    dirPath.contains("/Android/obb", ignoreCase = true)
                val msg = if (isAndroidPrivate) {
                    "Android blocks access to Android/data and Android/obb even when All files access is enabled."
                } else {
                    "Android denied listing this folder."
                }
                return@withContext FolderLoadResult.Error(
                    message = msg,
                    isPermissionOrRestriction = true
                )
            }

            val entries = ArrayList<FileEntry>(children.size)
            for (child in children) {
                coroutineContext.ensureActive()
                val isDir = child.isDirectory
                val mime = if (isDir) {
                    "vnd.android.document/directory"
                } else {
                    resolveMimeType(child.name)
                }
                val writable = child.canWrite()
                entries.add(
                    FileEntry(
                        documentId = child.absolutePath,
                        uriString = Uri.fromFile(child).toString(),
                        name = child.name,
                        mimeType = mime,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else child.length(),
                        lastModifiedMs = child.lastModified(),
                        canWrite = writable,
                        canDelete = writable,
                        canRename = writable,
                        isLocal = true
                    )
                )
            }
            FolderLoadResult.Success(entries = entries, isWritable = dir.canWrite())
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            FolderLoadResult.Error(
                message = e.message ?: "Could not open folder.",
                isPermissionOrRestriction = false
            )
        }
    }

    suspend fun createFolder(parentPath: String, folderName: String): SimpleOpResult = withContext(Dispatchers.IO) {
        val cleanName = folderName.trim()
        if (cleanName.isEmpty() || cleanName.contains('/') || cleanName.contains('\\')) {
            return@withContext SimpleOpResult.Error("Enter a valid folder name without slashes.")
        }
        val parent = File(parentPath)
        val existing = parent.listFiles()?.firstOrNull {
            it.name.equals(cleanName, ignoreCase = true)
        }
        if (existing != null) {
            return@withContext SimpleOpResult.Conflict(existing.name)
        }
        val target = File(parent, cleanName)
        if (target.mkdir()) {
            SimpleOpResult.Success("Created \"$cleanName\"")
        } else {
            SimpleOpResult.Error("Could not create folder (check permissions).")
        }
    }

    suspend fun renameEntry(parentPath: String, entry: FileEntry, newName: String): SimpleOpResult =
        withContext(Dispatchers.IO) {
            val cleanName = newName.trim()
            if (cleanName.isEmpty() || cleanName.contains('/') || cleanName.contains('\\')) {
                return@withContext SimpleOpResult.Error("Enter a valid name without slashes.")
            }
            if (cleanName == entry.name) {
                return@withContext SimpleOpResult.Success("Name unchanged")
            }
            val parent = File(parentPath)
            val src = File(entry.documentId)
            val collision = parent.listFiles()?.firstOrNull {
                it.absolutePath != src.absolutePath && it.name.equals(cleanName, ignoreCase = true)
            }
            if (collision != null) {
                return@withContext SimpleOpResult.Conflict(collision.name)
            }
            val dest = File(parent, cleanName)
            if (src.renameTo(dest)) {
                SimpleOpResult.Success("Renamed to \"$cleanName\"")
            } else {
                SimpleOpResult.Error("Could not rename \"${entry.name}\".")
            }
        }

    suspend fun deleteEntries(entries: List<FileEntry>): SimpleOpResult = withContext(Dispatchers.IO) {
        var deleted = 0
        var failed = 0
        for (entry in entries) {
            coroutineContext.ensureActive()
            val f = File(entry.documentId)
            val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
            if (ok) deleted++ else failed++
        }
        if (failed == 0) {
            SimpleOpResult.Success("Deleted $deleted item(s)")
        } else {
            SimpleOpResult.Error("Deleted $deleted item(s), $failed could not be deleted.")
        }
    }

    fun isDescendantPath(candidatePath: String, ancestorPath: String): Boolean {
        return try {
            val cand = File(candidatePath).canonicalFile.toPath()
            val anc = File(ancestorPath).canonicalFile.toPath()
            cand.startsWith(anc)
        } catch (_: Exception) {
            false
        }
    }

    fun resolveMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext == "zip") return "application/zip"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    fun createZipExtractTarget(destDirPath: String, destinationFolderName: String): ZipExtractTarget {
        val root = File(destDirPath)
        return object : ZipExtractTarget {
            private val created = ArrayList<File>()
            override val destinationFolderName: String = destinationFolderName

            private fun resolveSafe(segments: List<String>): File {
                var cur = root
                for (seg in segments) {
                    cur = File(cur, seg)
                }
                val rootCanon = root.canonicalFile.toPath()
                val curCanon = cur.canonicalFile.toPath()
                require(curCanon.startsWith(rootCanon)) { "Path escapes destination folder" }
                return cur
            }

            override fun listExistingNames(parentSegments: List<String>): Set<String> {
                val dir = resolveSafe(parentSegments)
                return dir.list()?.mapTo(HashSet()) { it.lowercase(Locale.ROOT) } ?: emptySet()
            }

            override fun entryExists(pathSegments: List<String>): Boolean =
                resolveSafe(pathSegments).exists()

            override fun isDirectory(pathSegments: List<String>): Boolean =
                resolveSafe(pathSegments).isDirectory

            override fun ensureDirectory(pathSegments: List<String>): CreatedHandle? {
                val dir = resolveSafe(pathSegments)
                if (dir.exists()) {
                    if (!dir.isDirectory) {
                        throw IOException("Cannot create folder \"${dir.name}\" because a file exists.")
                    }
                    return null
                }
                if (!dir.mkdirs() && !dir.isDirectory) {
                    throw IOException("Failed to create folder \"${dir.name}\"")
                }
                return LocalHandle(dir)
            }

            override fun openFileForWrite(
                pathSegments: List<String>,
                overwriteExisting: Boolean
            ): Pair<OutputStream, CreatedHandle?> {
                val file = resolveSafe(pathSegments)
                val existed = file.exists()
                if (existed && file.isDirectory && overwriteExisting) {
                    file.deleteRecursively()
                }
                file.parentFile?.mkdirs()
                val handle = if (!existed || file.isDirectory) LocalHandle(file) else null
                return FileOutputStream(file, false) to handle
            }

            override fun deleteCreated(handles: List<CreatedHandle>) {
                for (h in handles.asReversed()) {
                    if (h is LocalHandle) {
                        if (h.file.isDirectory) {
                            h.file.delete()
                        } else {
                            h.file.delete()
                        }
                    }
                }
            }
        }
    }

    fun createZipOutputSink(targetFile: File, deleteOnAbort: Boolean): ZipArchiveOutputSink {
        return object : ZipArchiveOutputSink {
            override fun openOutputStream(): OutputStream = FileOutputStream(targetFile, false)
            override fun deletePartialOutput() {
                if (deleteOnAbort) {
                    targetFile.delete()
                }
            }
        }
    }

    private data class LocalHandle(val file: File) : CreatedHandle

    companion object {
        const val LOCAL_TREE_ID = "local://internal"
    }
}
