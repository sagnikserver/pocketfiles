package com.pocketfiles.explorer.data

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class TrashRepository(
    private val context: Context,
    private val local: LocalFileRepository,
    private val saf: SafFileRepository
) {
    private val resolver = context.contentResolver
    private val store = TrashStore(File(context.noBackupFilesDir, "trash"), File(local.internalStorageRootPath()))

    suspend fun list() = withContext(Dispatchers.IO) { store.list() }

    suspend fun move(entries: List<FileEntry>, treeKey: String, crumbs: List<BreadcrumbSegment>) =
        batch(entries, "Moved to Trash") { entry, scans ->
            if (entry.isLocal) {
                check(local.hasAllFilesAccess()) { "Enable storage access first." }
                store.move(File(entry.documentId))
                scans.add(entry.documentId)
            } else {
                val tree = Uri.parse(treeKey)
                val source = Uri.parse(entry.uriString)
                val flags = resolver.query(source, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getInt(0) else 0 } ?: 0
                check(flags and DocumentsContract.Document.FLAG_SUPPORTS_MOVE != 0) {
                    "This provider does not support moving to Trash."
                }
                val parent = crumbs.last().documentId
                val item = TrashItem(UUID.randomUUID().toString(), entry.name, entry.isDirectory,
                    System.currentTimeMillis(), parent, crumbs.joinToString(" / ") { it.name }, treeKey)
                val root = saf.buildDocumentUri(tree, saf.rootDocumentId(tree))
                val folder = DocumentsContract.createDocument(resolver, root,
                    DocumentsContract.Document.MIME_TYPE_DIR, item.folderName)
                    ?: error("This provider cannot create Trash.")
                val saved = item.copy(container = DocumentsContract.getDocumentId(folder))
                try {
                    check(displayName(folder) == item.folderName) { "This provider cannot create a hidden Trash folder." }
                    store.save(saved)
                    checkNotNull(DocumentsContract.moveDocument(resolver, source,
                        saf.buildDocumentUri(tree, parent), folder)) { "This provider does not support moving to Trash." }
                } catch (e: Exception) {
                    // A provider can fail after moving the document. Keep its record unless known empty.
                    runCatching {
                        if (children(tree, saved.container!!).isEmpty()) {
                            store.forget(saved)
                            DocumentsContract.deleteDocument(resolver, folder)
                        }
                    }
                    throw e
                }
            }
        }

    private fun displayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    private suspend fun children(tree: Uri, parent: String): List<FileEntry> =
        (saf.listChildren(tree, parent, includeTrash = true) as? FolderLoadResult.Success)?.entries
            ?: error("Grant access to the original folder again.")

    suspend fun finish(items: List<TrashItem>, restore: Boolean) =
        batch(items, if (restore) "Restored" else "Permanently deleted") { item, scans ->
            if (item.tree == null) {
                check(local.hasAllFilesAccess()) { "Enable storage access first." }
                store.finish(item, restore)
                if (restore) scans.add(File(item.parent, item.name).absolutePath)
            } else {
                val tree = Uri.parse(item.tree)
                val folder = saf.buildDocumentUri(tree, requireNotNull(item.container))
                check(displayName(folder) == item.folderName) { "Trash unavailable. Check saved folder access." }
                val entry = children(tree, item.container).singleOrNull { it.name == item.name }
                    ?: error("Item unavailable in Trash.")
                val source = Uri.parse(entry.uriString)
                if (restore) {
                    check(children(tree, item.parent).none { it.name.equals(item.name, true) }) {
                        "This name already exists. Rename the existing item first."
                    }
                    checkNotNull(DocumentsContract.moveDocument(resolver, source, folder,
                        saf.buildDocumentUri(tree, item.parent))) { "Could not restore this item." }
                } else {
                    check(DocumentsContract.deleteDocument(resolver, source)) { "Could not delete this item." }
                }
                store.forget(item)
                runCatching {
                    if (children(tree, item.container).isEmpty()) DocumentsContract.deleteDocument(resolver, folder)
                }
            }
        }

    private suspend fun <T> batch(items: List<T>, label: String, action: suspend (T, MutableList<String>) -> Unit) =
        withContext(Dispatchers.IO) {
            val scans = mutableListOf<String>()
            var done = 0
            var problem = ""
            for (item in items) {
                try {
                    action(item, scans)
                    done++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    problem = if (e is IllegalStateException) e.message.orEmpty()
                        else "Check permissions and storage provider support."
                }
            }
            if (scans.isNotEmpty()) runCatching {
                MediaScannerConnection.scanFile(context, scans.toTypedArray(), null, null)
            }
            if (done == items.size) "$label · $done" else "$label · $done of ${items.size}. $problem"
        }
}
