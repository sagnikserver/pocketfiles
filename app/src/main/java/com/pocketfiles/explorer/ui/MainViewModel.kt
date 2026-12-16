package com.pocketfiles.explorer.ui

import android.app.Application
import android.net.Uri
import android.os.Environment
import com.pocketfiles.explorer.data.FileCategory
import com.pocketfiles.explorer.data.indexedFiles
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketfiles.explorer.data.AppPreferences
import com.pocketfiles.explorer.data.BreadcrumbSegment
import com.pocketfiles.explorer.data.ConflictAction
import com.pocketfiles.explorer.data.ConflictDecision
import com.pocketfiles.explorer.data.ConflictRequest
import com.pocketfiles.explorer.data.FileEntry
import com.pocketfiles.explorer.data.FileSorter
import com.pocketfiles.explorer.data.FolderLoadResult
import com.pocketfiles.explorer.data.GrantedFolder
import com.pocketfiles.explorer.data.LocalFileRepository
import com.pocketfiles.explorer.data.SafFileRepository
import com.pocketfiles.explorer.data.SimpleOpResult
import com.pocketfiles.explorer.data.SortField
import com.pocketfiles.explorer.data.ThemeMode
import com.pocketfiles.explorer.data.TransferProgress
import com.pocketfiles.explorer.data.TrashItem
import com.pocketfiles.explorer.data.TrashRepository
import com.pocketfiles.explorer.data.UnifiedStorageGateway
import com.pocketfiles.explorer.updater.ApkVerifier
import com.pocketfiles.explorer.updater.DownloadProgress
import com.pocketfiles.explorer.updater.GitHubUpdater
import com.pocketfiles.explorer.updater.UpdateCheckResult
import com.pocketfiles.explorer.updater.UpdateDownloadResult
import com.pocketfiles.explorer.updater.UpdateManifest
import com.pocketfiles.explorer.zip.SafZipRepository
import com.pocketfiles.explorer.zip.ZipOpResult
import com.pocketfiles.explorer.zip.ZipPreviewResult
import com.pocketfiles.explorer.zip.ZipProgress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

sealed class ActiveScreen {
    data object Explorer : ActiveScreen()
    data object Settings : ActiveScreen()
    data object Trash : ActiveScreen()
    data class ZipViewer(val zipEntry: FileEntry) : ActiveScreen()
}

enum class FolderPickerPurpose {
    COPY,
    MOVE,
    CREATE_ZIP,
    EXTRACT_ZIP
}

data class ActiveOperationProgress(
    val title: String,
    val detail: String,
    val fraction: Float?,
    val secondaryText: String
)

data class FolderPickerState(
    val purpose: FolderPickerPurpose,
    val sourceEntries: List<FileEntry> = emptyList(),
    val zipEntry: FileEntry? = null,
    val currentTreeUri: String? = null,
    val breadcrumbs: List<BreadcrumbSegment> = emptyList(),
    val subfolders: List<FileEntry> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class ZipPreviewState(
    val isLoading: Boolean = false,
    val result: ZipPreviewResult? = null
)

sealed class UiEvent {
    data class ShowMessage(val message: String) : UiEvent()
    data class OpenFileExternally(val uri: Uri, val mimeType: String) : UiEvent()
    data class ShareFiles(val uris: List<Uri>, val mimeTypes: List<String>) : UiEvent()
    data class LaunchSystemInstaller(val apkFilePath: String) : UiEvent()
}

data class MainUiState(
    val screen: ActiveScreen = ActiveScreen.Explorer,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val sortField: SortField = SortField.NAME,
    val sortAscending: Boolean = true,
    val hasAllFilesAccess: Boolean = false,
    val grantedFolders: List<GrantedFolder> = emptyList(),
    val currentTreeUri: String? = null,
    val breadcrumbs: List<BreadcrumbSegment> = emptyList(),
    val category: FileCategory? = null,
    val rawEntries: List<FileEntry> = emptyList(),
    val visibleEntries: List<FileEntry> = emptyList(),
    val isCurrentFolderWritable: Boolean = true,
    val isLoadingFolder: Boolean = false,
    val folderError: FolderLoadResult.Error? = null,
    val searchActive: Boolean = false,
    val searchQuery: String = "",
    val selectedIds: Set<String> = emptySet(),
    val showRestrictionsHelp: Boolean = false,
    val showCreateFolderDialog: Boolean = false,
    val renameTarget: FileEntry? = null,
    val propertiesTarget: FileEntry? = null,
    val trashItems: List<TrashItem> = emptyList(),
    val trashBusy: Boolean = false,
    val deleteConfirmTargets: List<FileEntry> = emptyList(),
    val folderPicker: FolderPickerState? = null,
    val createZipNameTarget: Pair<String, BreadcrumbSegment>? = null,
    val createZipSelectedEntries: List<FileEntry> = emptyList(),
    val conflictPrompt: ConflictRequest? = null,
    val activeProgress: ActiveOperationProgress? = null,
    val zipPreview: ZipPreviewState = ZipPreviewState(),
    val githubRepo: String = "",
    val installedVersionCode: Long = 1L,
    val installedVersionName: String = "1.0.0",
    val installedCertSha256: String = "",
    val isCheckingUpdates: Boolean = false,
    val updateCheckResult: UpdateCheckResult? = null,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: DownloadProgress? = null,
    val updateDownloadError: String? = null,
    val pendingInstallApkPath: String? = null,
    val showUnknownAppsPermissionDialog: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = AppPreferences(application)
    private val safRepo = SafFileRepository(application, prefs)
    private val localRepo = LocalFileRepository(application)
    private val trash = TrashRepository(application, localRepo, safRepo)
    private val safZipRepo = SafZipRepository(application, safRepo)
    private val gateway = UnifiedStorageGateway(application, safRepo, localRepo, safZipRepo)
    private val updater = GitHubUpdater(application)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var previewJob: Job? = null
    private var listingJob: Job? = null
    private var activeBackgroundJob: Job? = null
    private var cancelFlag = AtomicBoolean(false)
    private var pendingConflictDeferred: CompletableDeferred<ConflictDecision>? = null
    private var updateDownloadJob: Job? = null
    private var updateDownloadCancelled = AtomicBoolean(false)

    init {
        val (verCode, verName) = updater.installedVersionInfo()
        val certHash = runCatching {
            ApkVerifier.getInstalledSigningCertSha256(application).firstOrNull().orEmpty()
        }.getOrDefault("")

        _uiState.update {
            it.copy(
                themeMode = prefs.getThemeMode(),
                sortField = prefs.getSortField(),
                sortAscending = prefs.isSortAscending(),
                hasAllFilesAccess = gateway.hasAllFilesAccess(),
                githubRepo = prefs.getGitHubRepo(),
                installedVersionCode = verCode,
                installedVersionName = verName,
                installedCertSha256 = certHash
            )
        }
        refreshStorageAccess()
    }

    fun refreshStorageAccess() {
        val hasAll = gateway.hasAllFilesAccess()
        _uiState.update { it.copy(hasAllFilesAccess = hasAll) }
        viewModelScope.launch {
            val folders = safRepo.getGrantedFolders()
            _uiState.update {
                it.copy(
                    grantedFolders = folders
                )
            }
        }
    }

    fun onStorageAccessResult(category: FileCategory?) {
        refreshStorageAccess()
        val state = _uiState.value
        if (!state.hasAllFilesAccess || state.screen !is ActiveScreen.Explorer) return
        when {
            state.folderPicker != null -> openPickerInternalStorage()
            category != null -> openCategory(category)
            else -> openInternalStorage()
        }
    }

    fun buildAllFilesAccessIntent() = gateway.buildAllFilesAccessIntent()

    fun buildAllFilesFallbackIntent() = gateway.buildAllFilesFallbackIntent()

    fun openInternalStorage() {
        if (!gateway.hasAllFilesAccess()) {
            refreshStorageAccess()
            return
        }
        val rootPath = gateway.internalStorageRootPath()
        val rootSeg = BreadcrumbSegment(
            uriString = rootPath,
            documentId = rootPath,
            name = "Internal Storage"
        )
        loadDirectory(LocalFileRepository.LOCAL_TREE_ID, listOf(rootSeg))
    }

    fun onFolderGranted(treeUri: Uri) {
        viewModelScope.launch {
            val granted = safRepo.grantFolderAccess(treeUri)
            refreshStorageAccess()
            if (_uiState.value.folderPicker != null) {
                openPickerTree(granted)
            } else {
                openGrantedFolder(granted)
            }
        }
    }

    fun forgetGrantedFolder(folder: GrantedFolder) {
        viewModelScope.launch {
            safRepo.forgetGrantedFolder(folder.uriString)
            if (_uiState.value.currentTreeUri == folder.uriString) {
                navigateHome()
            }
            refreshStorageAccess()
            _events.tryEmit(UiEvent.ShowMessage("Removed \"${folder.label}\" from remembered folders"))
        }
    }

    fun openGrantedFolder(folder: GrantedFolder) {
        val treeUri = Uri.parse(folder.uriString)
        val rootDocId = runCatching { safRepo.rootDocumentId(treeUri) }.getOrNull()
        if (rootDocId == null) {
            _uiState.update {
                it.copy(
                    folderError = FolderLoadResult.Error(
                        message = "Could not resolve folder access. Please re-select the folder.",
                        isPermissionOrRestriction = true
                    )
                )
            }
            return
        }
        val rootSeg = BreadcrumbSegment(
            uriString = safRepo.buildDocumentUri(treeUri, rootDocId).toString(),
            documentId = rootDocId,
            name = folder.label
        )
        loadDirectory(folder.uriString, listOf(rootSeg))
    }

    fun openDirectory(entry: FileEntry) {
        if (!entry.isDirectory) return
        val treeKey = _uiState.value.currentTreeUri ?: return
        val newCrumbs = _uiState.value.breadcrumbs + BreadcrumbSegment(
            uriString = entry.uriString,
            documentId = entry.documentId,
            name = entry.name
        )
        loadDirectory(treeKey, newCrumbs)
    }

    fun navigateToBreadcrumb(index: Int) {
        val treeKey = _uiState.value.currentTreeUri ?: return
        val crumbs = _uiState.value.breadcrumbs
        if (index !in crumbs.indices) return
        loadDirectory(treeKey, crumbs.take(index + 1))
    }

    fun navigateUpOrHome(): Boolean {
        val state = _uiState.value
        if (state.screen is ActiveScreen.ZipViewer) {
            closeZipViewer()
            return true
        }
        if (state.screen !is ActiveScreen.Explorer) {
            _uiState.update { it.copy(screen = ActiveScreen.Explorer) }
            return true
        }
        if (state.selectedIds.isNotEmpty()) {
            clearSelection()
            return true
        }
        if (state.searchActive) {
            toggleSearch(false)
            return true
        }
        if (state.breadcrumbs.size > 1) {
            navigateToBreadcrumb(state.breadcrumbs.lastIndex - 1)
            return true
        }
        if (state.currentTreeUri != null) {
            navigateHome()
            return true
        }
        return false
    }

    fun openCategory(category: FileCategory) {
        val root = gateway.internalStorageRootPath()
        if (category == FileCategory.DOWNLOADS) {
            val path = File(root, Environment.DIRECTORY_DOWNLOADS).absolutePath
            loadDirectory(LocalFileRepository.LOCAL_TREE_ID, listOf(
                BreadcrumbSegment(root, root, "Internal storage"),
                BreadcrumbSegment(path, path, category.title)
            ))
        } else {
            loadDirectory(LocalFileRepository.LOCAL_TREE_ID, listOf(BreadcrumbSegment(root, root, category.title)), category)
        }
    }

    fun navigateHome() {
        listingJob?.cancel()
        _uiState.update {
            it.copy(
                currentTreeUri = null,
                breadcrumbs = emptyList(),
                category = null,
                isLoadingFolder = false,
                rawEntries = emptyList(),
                visibleEntries = emptyList(),
                folderError = null,
                selectedIds = emptySet(),
                searchActive = false,
                searchQuery = ""
            )
        }
        refreshStorageAccess()
    }

    fun reloadCurrentDirectory() {
        val treeKey = _uiState.value.currentTreeUri ?: run {
            refreshStorageAccess()
            return
        }
        val crumbs = _uiState.value.breadcrumbs
        if (crumbs.isEmpty()) return
        val state = _uiState.value
        loadDirectory(treeKey, crumbs, state.category, state.searchQuery, state.searchActive)
    }

    private fun loadDirectory(
        treeKey: String, breadcrumbs: List<BreadcrumbSegment>, category: FileCategory? = null,
        query: String = "", searching: Boolean = category == FileCategory.SEARCH
    ) {
        listingJob?.cancel()
        _uiState.update {
            it.copy(
                currentTreeUri = treeKey, breadcrumbs = breadcrumbs, category = category,
                isLoadingFolder = true, folderError = null, selectedIds = emptySet(),
                rawEntries = emptyList(), visibleEntries = emptyList(), isCurrentFolderWritable = false,
                searchQuery = query, searchActive = searching
            )
        }
        val sort = _uiState.value
        listingJob = viewModelScope.launch {
            if (category == FileCategory.SEARCH && query.isNotBlank()) delay(250)
            val result = if (category != null) localRepo.indexedFiles(getApplication(), category, query)
                else gateway.listChildren(treeKey, breadcrumbs.last().documentId)
            when (result) {
                is FolderLoadResult.Success -> {
                    val sorted = withContext(Dispatchers.Default) {
                        FileSorter.sort(result.entries, sort.sortField, sort.sortAscending)
                    }
                    _uiState.update {
                        it.copy(isLoadingFolder = false, rawEntries = sorted,
                            visibleEntries = if (category == FileCategory.SEARCH) sorted else filterFiles(sorted, it.searchQuery),
                            isCurrentFolderWritable = result.isWritable)
                    }
                }
                is FolderLoadResult.Error -> _uiState.update {
                    it.copy(isLoadingFolder = false, folderError = result)
                }
            }
        }
    }

    fun toggleSearch(active: Boolean) {
        if (!active && _uiState.value.category == FileCategory.SEARCH) return navigateHome()
        _uiState.update { it.copy(searchActive = active) }
        if (!active) updateSearchQuery("")
    }

    fun updateSearchQuery(query: String) {
        val state = _uiState.value
        if (state.category == FileCategory.SEARCH) {
            loadDirectory(LocalFileRepository.LOCAL_TREE_ID, state.breadcrumbs, state.category, query)
        } else {
            _uiState.update { it.copy(searchQuery = query, visibleEntries = filterFiles(it.rawEntries, query)) }
        }
    }

    fun setSort(field: SortField, ascending: Boolean) {
        prefs.setSortField(field)
        prefs.setSortAscending(ascending)
        _uiState.update { it.copy(sortField = field, sortAscending = ascending) }
        val state = _uiState.value
        if (state.isLoadingFolder) return reloadCurrentDirectory()
        listingJob?.cancel()
        listingJob = viewModelScope.launch {
            val sorted = withContext(Dispatchers.Default) { FileSorter.sort(state.rawEntries, field, ascending) }
            _uiState.update {
                it.copy(rawEntries = sorted,
                    visibleEntries = if (it.category == FileCategory.SEARCH) sorted else filterFiles(sorted, it.searchQuery))
            }
        }
    }

    private fun filterFiles(entries: List<FileEntry>, query: String): List<FileEntry> {
        val term = query.trim()
        return if (term.isEmpty()) entries else entries.filter { it.name.contains(term, ignoreCase = true) }
    }

    fun onEntryTap(entry: FileEntry) {
        val state = _uiState.value
        if (state.selectedIds.isNotEmpty()) {
            toggleSelection(entry)
            return
        }
        if (entry.isDirectory) {
            openDirectory(entry)
        } else if (entry.isZip) {
            openZipPreview(entry)
        } else {
            openExternally(entry)
        }
    }

    fun openExternally(entry: FileEntry) {
        if (entry.isDirectory) return
        val uri = runCatching { gateway.openOrShareUri(entry) }.getOrNull() ?: return
        _events.tryEmit(UiEvent.OpenFileExternally(uri, entry.mimeType))
    }

    fun onEntryLongPress(entry: FileEntry) {
        toggleSelection(entry)
    }

    fun toggleSelection(entry: FileEntry) {
        _uiState.update { state ->
            val updated = state.selectedIds.toMutableSet()
            if (!updated.add(entry.documentId)) {
                updated.remove(entry.documentId)
            }
            state.copy(selectedIds = updated)
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            state.copy(selectedIds = state.visibleEntries.mapTo(LinkedHashSet()) { it.documentId })
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    fun shareEntries(entries: List<FileEntry>) {
        val filesOnly = entries.filterNot { it.isDirectory }
        if (filesOnly.isEmpty()) {
            _events.tryEmit(UiEvent.ShowMessage("Select files to share (create a ZIP first to share folders)."))
            return
        }
        val uris = filesOnly.mapNotNull { runCatching { gateway.openOrShareUri(it) }.getOrNull() }
        if (uris.isEmpty()) return
        _events.tryEmit(
            UiEvent.ShareFiles(
                uris = uris,
                mimeTypes = filesOnly.map { it.mimeType }
            )
        )
        clearSelection()
    }

    fun setShowRestrictionsHelp(show: Boolean) {
        _uiState.update { it.copy(showRestrictionsHelp = show) }
    }

    fun setShowCreateFolderDialog(show: Boolean) {
        _uiState.update { it.copy(showCreateFolderDialog = show) }
    }

    fun createFolder(name: String) {
        val treeKey = _uiState.value.currentTreeUri ?: return
        val parentDocId = _uiState.value.breadcrumbs.lastOrNull()?.documentId ?: return
        viewModelScope.launch {
            when (val res = gateway.createFolder(treeKey, parentDocId, name)) {
                is SimpleOpResult.Success -> {
                    _uiState.update { it.copy(showCreateFolderDialog = false) }
                    _events.tryEmit(UiEvent.ShowMessage(res.message))
                    reloadCurrentDirectory()
                }
                is SimpleOpResult.Conflict -> {
                    _events.tryEmit(UiEvent.ShowMessage("A folder or file named \"${res.existingName}\" already exists."))
                }
                is SimpleOpResult.Error -> {
                    _events.tryEmit(UiEvent.ShowMessage(res.message))
                }
            }
        }
    }

    fun setRenameTarget(entry: FileEntry?) {
        _uiState.update { it.copy(renameTarget = entry) }
    }

    fun renameEntry(entry: FileEntry, newName: String) {
        val treeKey = _uiState.value.currentTreeUri ?: return
        val parentDocId = _uiState.value.breadcrumbs.lastOrNull()?.documentId ?: return
        viewModelScope.launch {
            val parent = if (entry.isLocal) File(entry.documentId).parent ?: return@launch else parentDocId
            when (val res = gateway.renameEntry(treeKey, parent, entry, newName)) {
                is SimpleOpResult.Success -> {
                    _uiState.update { it.copy(renameTarget = null, selectedIds = emptySet()) }
                    _events.tryEmit(UiEvent.ShowMessage(res.message))
                    reloadCurrentDirectory()
                }
                is SimpleOpResult.Conflict -> {
                    _events.tryEmit(UiEvent.ShowMessage("\"${res.existingName}\" already exists. Choose a different name."))
                }
                is SimpleOpResult.Error -> {
                    _events.tryEmit(UiEvent.ShowMessage(res.message))
                }
            }
        }
    }

    fun setPropertiesTarget(entry: FileEntry?) {
        _uiState.update { it.copy(propertiesTarget = entry) }
    }

    fun requestDelete(entries: List<FileEntry>) {
        if (entries.isEmpty()) return
        _uiState.update { it.copy(deleteConfirmTargets = entries) }
    }

    fun dismissDeleteConfirm() {
        _uiState.update { it.copy(deleteConfirmTargets = emptyList()) }
    }

    fun confirmDelete() {
        val state = _uiState.value
        val tree = state.currentTreeUri ?: return
        if (state.deleteConfirmTargets.isEmpty() || state.trashBusy) return
        dismissDeleteConfirm()
        runTrashAction {
            val result = trash.move(state.deleteConfirmTargets, tree, state.breadcrumbs)
            clearSelection()
            reloadCurrentDirectory()
            result
        }
    }

    fun openTrash() {
        _uiState.update { it.copy(screen = ActiveScreen.Trash) }
        runTrashAction { null }
    }

    fun finishTrash(items: List<TrashItem>, restore: Boolean) {
        runTrashAction { trash.finish(items, restore) }
    }

    private fun runTrashAction(action: suspend () -> String?) {
        if (_uiState.value.trashBusy) return
        _uiState.update { it.copy(trashBusy = true) }
        viewModelScope.launch {
            try {
                val message = action()
                if (_uiState.value.screen is ActiveScreen.Trash) {
                    val items = trash.list()
                    _uiState.update { it.copy(trashItems = items) }
                }
                if (message != null) _events.tryEmit(UiEvent.ShowMessage(message))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.tryEmit(UiEvent.ShowMessage("Could not access Trash. Check storage permissions."))
            } finally {
                _uiState.update { it.copy(trashBusy = false) }
            }
        }
    }

    // --- Destination Folder Picker (for Copy, Move, Create ZIP, Extract ZIP) ---

    fun startFolderPicker(
        purpose: FolderPickerPurpose,
        sourceEntries: List<FileEntry> = emptyList(),
        zipEntry: FileEntry? = null
    ) {
        val state = _uiState.value
        val currentTree = state.currentTreeUri
        val currentCrumbs = state.breadcrumbs

        if (state.category == null && currentTree != null && currentCrumbs.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    folderPicker = FolderPickerState(
                        purpose = purpose,
                        sourceEntries = sourceEntries,
                        zipEntry = zipEntry,
                        currentTreeUri = currentTree,
                        breadcrumbs = currentCrumbs,
                        isLoading = true
                    )
                )
            }
            loadPickerSubfolders(currentTree, currentCrumbs.last().documentId)
        } else {
            _uiState.update {
                it.copy(
                    folderPicker = FolderPickerState(
                        purpose = purpose,
                        sourceEntries = sourceEntries,
                        zipEntry = zipEntry,
                        currentTreeUri = null,
                        breadcrumbs = emptyList()
                    )
                )
            }
        }
    }

    fun openPickerInternalStorage() {
        if (!gateway.hasAllFilesAccess()) {
            refreshStorageAccess()
            return
        }
        val rootPath = gateway.internalStorageRootPath()
        val rootSeg = BreadcrumbSegment(rootPath, rootPath, "Internal Storage")
        _uiState.update {
            val picker = it.folderPicker ?: return@update it
            it.copy(
                folderPicker = picker.copy(
                    currentTreeUri = LocalFileRepository.LOCAL_TREE_ID,
                    breadcrumbs = listOf(rootSeg),
                    isLoading = true,
                    errorMessage = null
                )
            )
        }
        loadPickerSubfolders(LocalFileRepository.LOCAL_TREE_ID, rootPath)
    }

    fun openPickerTree(folder: GrantedFolder) {
        val treeUri = Uri.parse(folder.uriString)
        val rootDocId = runCatching { safRepo.rootDocumentId(treeUri) }.getOrNull() ?: return
        val rootSeg = BreadcrumbSegment(
            uriString = safRepo.buildDocumentUri(treeUri, rootDocId).toString(),
            documentId = rootDocId,
            name = folder.label
        )
        _uiState.update {
            val picker = it.folderPicker ?: return@update it
            it.copy(
                folderPicker = picker.copy(
                    currentTreeUri = folder.uriString,
                    breadcrumbs = listOf(rootSeg),
                    isLoading = true,
                    errorMessage = null
                )
            )
        }
        loadPickerSubfolders(folder.uriString, rootDocId)
    }

    fun openPickerSubfolder(folderEntry: FileEntry) {
        val picker = _uiState.value.folderPicker ?: return
        val treeKey = picker.currentTreeUri ?: return
        val newCrumbs = picker.breadcrumbs + BreadcrumbSegment(
            uriString = folderEntry.uriString,
            documentId = folderEntry.documentId,
            name = folderEntry.name
        )
        _uiState.update {
            it.copy(
                folderPicker = picker.copy(
                    breadcrumbs = newCrumbs,
                    isLoading = true,
                    errorMessage = null
                )
            )
        }
        loadPickerSubfolders(treeKey, folderEntry.documentId)
    }

    fun navigatePickerBreadcrumb(index: Int) {
        val picker = _uiState.value.folderPicker ?: return
        if (index < 0) {
            _uiState.update {
                it.copy(
                    folderPicker = picker.copy(
                        currentTreeUri = null,
                        breadcrumbs = emptyList(),
                        subfolders = emptyList(),
                        errorMessage = null
                    )
                )
            }
            return
        }
        val treeKey = picker.currentTreeUri ?: return
        val crumbs = picker.breadcrumbs.take(index + 1)
        _uiState.update {
            it.copy(
                folderPicker = picker.copy(
                    breadcrumbs = crumbs,
                    isLoading = true,
                    errorMessage = null
                )
            )
        }
        loadPickerSubfolders(treeKey, crumbs.last().documentId)
    }

    fun createPickerSubfolder(name: String) {
        val picker = _uiState.value.folderPicker ?: return
        val treeKey = picker.currentTreeUri ?: return
        val parentDocId = picker.breadcrumbs.lastOrNull()?.documentId ?: return
        viewModelScope.launch {
            when (val res = gateway.createFolder(treeKey, parentDocId, name)) {
                is SimpleOpResult.Success -> {
                    loadPickerSubfolders(treeKey, parentDocId)
                    _events.tryEmit(UiEvent.ShowMessage(res.message))
                }
                is SimpleOpResult.Conflict -> {
                    _events.tryEmit(UiEvent.ShowMessage("\"${res.existingName}\" already exists."))
                }
                is SimpleOpResult.Error -> {
                    _events.tryEmit(UiEvent.ShowMessage(res.message))
                }
            }
        }
    }

    private fun loadPickerSubfolders(treeKey: String, dirDocId: String) {
        viewModelScope.launch {
            when (val res = gateway.listChildren(treeKey, dirDocId)) {
                is FolderLoadResult.Success -> {
                    val dirs = FileSorter.sort(
                        res.entries.filter { it.isDirectory },
                        SortField.NAME,
                        true
                    )
                    _uiState.update { state ->
                        val picker = state.folderPicker ?: return@update state
                        state.copy(
                            folderPicker = picker.copy(
                                subfolders = dirs,
                                isLoading = false,
                                errorMessage = if (!res.isWritable) {
                                    "This folder may be read-only."
                                } else {
                                    null
                                }
                            )
                        )
                    }
                }
                is FolderLoadResult.Error -> {
                    _uiState.update { state ->
                        val picker = state.folderPicker ?: return@update state
                        state.copy(
                            folderPicker = picker.copy(
                                subfolders = emptyList(),
                                isLoading = false,
                                errorMessage = res.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun dismissFolderPicker() {
        _uiState.update { it.copy(folderPicker = null) }
    }

    fun confirmFolderPickerDestination() {
        val picker = _uiState.value.folderPicker ?: return
        val destTreeKey = picker.currentTreeUri ?: return
        val destFolder = picker.breadcrumbs.lastOrNull() ?: return

        when (picker.purpose) {
            FolderPickerPurpose.COPY, FolderPickerPurpose.MOVE -> {
                _uiState.update { it.copy(folderPicker = null) }
                executeCopyOrMove(
                    sources = picker.sourceEntries,
                    destTreeKey = destTreeKey,
                    destFolder = destFolder,
                    isMove = picker.purpose == FolderPickerPurpose.MOVE
                )
            }
            FolderPickerPurpose.CREATE_ZIP -> {
                _uiState.update {
                    it.copy(
                        folderPicker = null,
                        createZipNameTarget = destTreeKey to destFolder,
                        createZipSelectedEntries = picker.sourceEntries
                    )
                }
            }
            FolderPickerPurpose.EXTRACT_ZIP -> {
                val zipEntry = picker.zipEntry ?: return
                _uiState.update { it.copy(folderPicker = null) }
                executeExtractZip(
                    zipEntry = zipEntry,
                    destTreeKey = destTreeKey,
                    destFolder = destFolder
                )
            }
        }
    }

    private fun executeCopyOrMove(
        sources: List<FileEntry>,
        destTreeKey: String,
        destFolder: BreadcrumbSegment,
        isMove: Boolean
    ) {
        val sourceTreeKey = _uiState.value.currentTreeUri ?: return
        cancelFlag.set(false)
        activeBackgroundJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeProgress = ActiveOperationProgress(
                        title = if (isMove) "Moving items" else "Copying items",
                        detail = "Preparing...",
                        fraction = null,
                        secondaryText = ""
                    )
                )
            }

            val summary = gateway.copyOrMoveEntries(
                sources = sources,
                sourceTreeKey = sourceTreeKey,
                destTreeKey = destTreeKey,
                destFolderDocId = destFolder.documentId,
                destFolderName = destFolder.name,
                isMove = isMove,
                onConflict = { req -> awaitConflictDecision(req) },
                onProgress = { progress: TransferProgress ->
                    val frac = if (progress.totalBytes > 0L) {
                        (progress.bytesTransferred.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else null
                    _uiState.update {
                        it.copy(
                            activeProgress = ActiveOperationProgress(
                                title = progress.operationLabel,
                                detail = progress.currentItemName,
                                fraction = frac,
                                secondaryText = "${progress.completedItems}/${progress.totalItems} item(s)"
                            )
                        )
                    }
                }
            )

            _uiState.update { it.copy(activeProgress = null, selectedIds = emptySet()) }
            reloadCurrentDirectory()

            val msg = when {
                summary.cancelled -> "Cancelled. Incomplete files were cleaned up."
                summary.errorMessage != null -> summary.errorMessage
                else -> buildString {
                    append(if (isMove) "Moved " else "Copied ")
                    append("${summary.succeededCount} item(s)")
                    if (summary.skippedCount > 0) append(" (${summary.skippedCount} skipped)")
                }
            }
            _events.tryEmit(UiEvent.ShowMessage(msg))
        }
    }

    // --- ZIP Creation & Viewing ---

    fun dismissCreateZipDialog() {
        _uiState.update {
            it.copy(createZipNameTarget = null, createZipSelectedEntries = emptyList())
        }
    }

    fun startCreateZip(archiveName: String) {
        val target = _uiState.value.createZipNameTarget ?: return
        val entries = _uiState.value.createZipSelectedEntries
        val sourceTreeKey = _uiState.value.currentTreeUri ?: return
        _uiState.update {
            it.copy(createZipNameTarget = null, createZipSelectedEntries = emptyList())
        }

        cancelFlag.set(false)
        activeBackgroundJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeProgress = ActiveOperationProgress(
                        title = "Creating ZIP",
                        detail = archiveName,
                        fraction = null,
                        secondaryText = "Reading files..."
                    )
                )
            }

            val result = gateway.createZipFromEntries(
                selectedEntries = entries,
                sourceTreeKey = sourceTreeKey,
                destTreeKey = target.first,
                destFolderDocId = target.second.documentId,
                destFolderName = target.second.name,
                requestedZipName = archiveName,
                onConflict = { req -> awaitConflictDecision(req) },
                onProgress = { progress: ZipProgress ->
                    val frac = if (progress.totalBytes > 0L) {
                        (progress.bytesProcessed.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else null
                    _uiState.update {
                        it.copy(
                            activeProgress = ActiveOperationProgress(
                                title = progress.phaseLabel,
                                detail = progress.currentEntry,
                                fraction = frac,
                                secondaryText = "${progress.entriesProcessed}/${progress.totalEntries} entries"
                            )
                        )
                    }
                },
                isCancelled = { cancelFlag.get() }
            )

            _uiState.update { it.copy(activeProgress = null, selectedIds = emptySet()) }
            reloadCurrentDirectory()

            val msg = when (result) {
                is ZipOpResult.Success -> "Created ZIP with ${result.processedCount} entry(s)."
                is ZipOpResult.Cancelled -> "ZIP creation cancelled. Partial output removed."
                is ZipOpResult.Error -> result.message
            }
            _events.tryEmit(UiEvent.ShowMessage(msg))
        }
    }

    fun openZipPreview(entry: FileEntry) {
        _uiState.update {
            it.copy(
                screen = ActiveScreen.ZipViewer(zipEntry = entry),
                zipPreview = ZipPreviewState(isLoading = true, result = null)
            )
        }
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val job = coroutineContext[Job]!!
            val preview = gateway.previewZip(entry) { !job.isActive }
            if (!job.isActive) return@launch
            _uiState.update {
                it.copy(zipPreview = ZipPreviewState(isLoading = false, result = preview))
            }
        }
    }

    fun closeZipViewer() {
        previewJob?.cancel()
        _uiState.update {
            it.copy(
                screen = ActiveScreen.Explorer,
                zipPreview = ZipPreviewState()
            )
        }
    }

    private fun executeExtractZip(
        zipEntry: FileEntry,
        destTreeKey: String,
        destFolder: BreadcrumbSegment
    ) {
        cancelFlag.set(false)
        activeBackgroundJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeProgress = ActiveOperationProgress(
                        title = "Extracting ZIP",
                        detail = "Opening archive...",
                        fraction = null,
                        secondaryText = ""
                    )
                )
            }

            val result = gateway.extractZipToFolder(
                zipEntry = zipEntry,
                destTreeKey = destTreeKey,
                destFolderDocId = destFolder.documentId,
                destFolderName = destFolder.name,
                onConflict = { req -> awaitConflictDecision(req) },
                onProgress = { progress: ZipProgress ->
                    _uiState.update {
                        it.copy(
                            activeProgress = ActiveOperationProgress(
                                title = progress.phaseLabel,
                                detail = progress.currentEntry,
                                fraction = null,
                                secondaryText = "${progress.entriesProcessed} entries processed"
                            )
                        )
                    }
                },
                isCancelled = { cancelFlag.get() }
            )

            _uiState.update { it.copy(activeProgress = null) }
            reloadCurrentDirectory()

            val msg = when (result) {
                is ZipOpResult.Success -> buildString {
                    append("Extracted ${result.processedCount} item(s) to \"${destFolder.name}\"")
                    if (result.skippedCount > 0) append(" (${result.skippedCount} skipped)")
                }
                is ZipOpResult.Cancelled -> "Extraction cancelled. Partial files removed."
                is ZipOpResult.Error -> result.message
            }
            _events.tryEmit(UiEvent.ShowMessage(msg))
        }
    }

    private suspend fun awaitConflictDecision(request: ConflictRequest): ConflictDecision {
        val deferred = CompletableDeferred<ConflictDecision>()
        pendingConflictDeferred = deferred
        _uiState.update { it.copy(conflictPrompt = request) }
        return try {
            deferred.await()
        } finally {
            pendingConflictDeferred = null
            _uiState.update { it.copy(conflictPrompt = null) }
        }
    }

    fun resolveConflict(action: ConflictAction, applyToAll: Boolean) {
        pendingConflictDeferred?.complete(ConflictDecision(action, applyToAll))
    }

    fun cancelActiveOperation() {
        cancelFlag.set(true)
        pendingConflictDeferred?.complete(ConflictDecision(ConflictAction.CANCEL, false))
        activeBackgroundJob?.cancel()
    }

    // --- Settings & Optional GitHub Updater ---

    fun openSettings() {
        _uiState.update { it.copy(screen = ActiveScreen.Settings) }
        refreshStorageAccess()
    }

    fun closeSettings() {
        _uiState.update { it.copy(screen = ActiveScreen.Explorer) }
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.setThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun saveGitHubRepo(repo: String) {
        val trimmed = repo.trim()
        prefs.setGitHubRepo(trimmed)
        _uiState.update {
            it.copy(
                githubRepo = trimmed,
                updateCheckResult = null,
                updateDownloadError = null
            )
        }
        _events.tryEmit(UiEvent.ShowMessage("Saved update repository"))
    }

    fun checkForUpdates(repoInput: String) {
        val trimmed = repoInput.trim()
        prefs.setGitHubRepo(trimmed)
        _uiState.update {
            it.copy(
                githubRepo = trimmed,
                isCheckingUpdates = true,
                updateCheckResult = null,
                updateDownloadError = null,
                pendingInstallApkPath = null
            )
        }
        viewModelScope.launch {
            val result = updater.checkForUpdates(trimmed)
            _uiState.update {
                it.copy(
                    isCheckingUpdates = false,
                    updateCheckResult = result
                )
            }
        }
    }

    fun downloadAndInstallUpdate(manifest: UpdateManifest) {
        updateDownloadCancelled.set(false)
        updateDownloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloadingUpdate = true,
                    updateDownloadProgress = DownloadProgress(0L, manifest.apkSizeBytes),
                    updateDownloadError = null,
                    pendingInstallApkPath = null
                )
            }

            val result = updater.downloadAndVerifyUpdate(
                manifest = manifest,
                onProgress = { progress ->
                    _uiState.update { it.copy(updateDownloadProgress = progress) }
                },
                isCancelled = { updateDownloadCancelled.get() }
            )

            when (result) {
                is UpdateDownloadResult.ReadyToInstall -> {
                    _uiState.update {
                        it.copy(
                            isDownloadingUpdate = false,
                            updateDownloadProgress = null,
                            pendingInstallApkPath = result.apkFilePath
                        )
                    }
                    triggerInstallerIfPermitted(result.apkFilePath)
                }
                is UpdateDownloadResult.Cancelled -> {
                    _uiState.update {
                        it.copy(
                            isDownloadingUpdate = false,
                            updateDownloadProgress = null,
                            updateDownloadError = "Download cancelled."
                        )
                    }
                }
                is UpdateDownloadResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isDownloadingUpdate = false,
                            updateDownloadProgress = null,
                            updateDownloadError = result.message
                        )
                    }
                }
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadCancelled.set(true)
        updateDownloadJob?.cancel()
    }

    fun retryInstallPendingApk() {
        val path = _uiState.value.pendingInstallApkPath ?: return
        triggerInstallerIfPermitted(path)
    }

    fun dismissUnknownAppsDialog() {
        _uiState.update { it.copy(showUnknownAppsPermissionDialog = false) }
    }

    private fun triggerInstallerIfPermitted(apkFilePath: String) {
        if (!updater.canRequestPackageInstalls()) {
            _uiState.update { it.copy(showUnknownAppsPermissionDialog = true) }
        } else {
            _uiState.update { it.copy(showUnknownAppsPermissionDialog = false) }
            _events.tryEmit(UiEvent.LaunchSystemInstaller(apkFilePath))
        }
    }

    fun buildInstallPermissionSettingsIntent() = updater.buildInstallUnknownAppsSettingsIntent()

    fun buildSystemInstallerIntent(apkFilePath: String) = updater.buildSystemInstallerIntent(apkFilePath)
}
