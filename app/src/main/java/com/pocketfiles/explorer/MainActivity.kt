package com.pocketfiles.explorer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketfiles.explorer.ui.ActiveScreen
import com.pocketfiles.explorer.ui.ConflictDialog
import com.pocketfiles.explorer.ui.CreateFolderDialog
import com.pocketfiles.explorer.ui.CreateZipNameDialog
import com.pocketfiles.explorer.ui.DeleteConfirmDialog
import com.pocketfiles.explorer.ui.ExplorerScreen
import com.pocketfiles.explorer.ui.FolderPickerDialog
import com.pocketfiles.explorer.ui.FolderPickerPurpose
import com.pocketfiles.explorer.ui.MainViewModel
import com.pocketfiles.explorer.ui.OperationProgressDialog
import com.pocketfiles.explorer.ui.PropertiesDialog
import com.pocketfiles.explorer.ui.RenameDialog
import com.pocketfiles.explorer.ui.RestrictionsHelpDialog
import com.pocketfiles.explorer.ui.SettingsScreen
import com.pocketfiles.explorer.ui.UiEvent
import com.pocketfiles.explorer.ui.UnknownAppsPermissionDialog
import com.pocketfiles.explorer.ui.ZipViewerScreen
import com.pocketfiles.explorer.ui.theme.PocketFilesTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onResume() {
        super.onResume()
        viewModel.refreshStorageAccess()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }

            val folderPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree()
            ) { uri: Uri? ->
                if (uri != null) {
                    viewModel.onFolderGranted(uri)
                }
            }

            val allFilesSettingsLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) {
                viewModel.refreshStorageAccess()
            }

            val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) {
                viewModel.refreshStorageAccess()
            }

            val unknownAppsLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) {
                viewModel.retryInstallPendingApk()
            }

            LaunchedEffect(Unit) {
                viewModel.events.collect { event ->
                    when (event) {
                        is UiEvent.ShowMessage -> {
                            snackbarHostState.showSnackbar(event.message)
                        }
                        is UiEvent.OpenFileExternally -> {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(event.uri, event.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            try {
                                startActivity(Intent.createChooser(intent, "Open with"))
                            } catch (_: ActivityNotFoundException) {
                                snackbarHostState.showSnackbar("No compatible app found to open this file.")
                            }
                        }
                        is UiEvent.ShareFiles -> {
                            val intent = if (event.uris.size == 1) {
                                Intent(Intent.ACTION_SEND).apply {
                                    type = event.mimeTypes.firstOrNull() ?: "*/*"
                                    putExtra(Intent.EXTRA_STREAM, event.uris.first())
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            } else {
                                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                    type = "*/*"
                                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(event.uris))
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            }
                            try {
                                startActivity(Intent.createChooser(intent, "Share"))
                            } catch (_: ActivityNotFoundException) {
                                snackbarHostState.showSnackbar("No compatible app found to share these files.")
                            }
                        }
                        is UiEvent.LaunchSystemInstaller -> {
                            try {
                                startActivity(viewModel.buildSystemInstallerIntent(event.apkFilePath))
                            } catch (e: Exception) {
                                snackbarHostState.showSnackbar(
                                    e.message ?: "Could not open Android's package installer."
                                )
                            }
                        }
                        is UiEvent.RequestAllFilesAccess -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                try {
                                    allFilesSettingsLauncher.launch(viewModel.buildAllFilesAccessIntent())
                                } catch (_: Exception) {
                                    allFilesSettingsLauncher.launch(viewModel.buildAllFilesFallbackIntent())
                                }
                            } else {
                                legacyStoragePermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_EXTERNAL_STORAGE,
                                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                                    )
                                )
                            }
                        }
                    }
                }
            }

            BackHandler(
                enabled = state.screen !is ActiveScreen.Explorer ||
                    state.selectedIds.isNotEmpty() ||
                    state.searchActive ||
                    state.currentTreeUri != null
            ) {
                viewModel.navigateUpOrHome()
            }

            PocketFilesTheme(themeMode = state.themeMode) {
                when (val screen = state.screen) {
                    is ActiveScreen.Explorer -> {
                        ExplorerScreen(
                            state = state,
                            snackbarHostState = snackbarHostState,
                            onOpenInternalStorage = viewModel::openInternalStorage,
                            onRequestAllFilesAccess = viewModel::requestAllFilesAccess,
                            onAddFolder = { folderPickerLauncher.launch(null) },
                            onOpenGrantedFolder = viewModel::openGrantedFolder,
                            onForgetGrantedFolder = viewModel::forgetGrantedFolder,
                            onNavigateHome = viewModel::navigateHome,
                            onNavigateBreadcrumb = viewModel::navigateToBreadcrumb,
                            onRefresh = viewModel::reloadCurrentDirectory,
                            onToggleSearch = viewModel::toggleSearch,
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onSortChange = viewModel::setSort,
                            onEntryTap = viewModel::onEntryTap,
                            onEntryLongPress = viewModel::onEntryLongPress,
                            onSelectAll = viewModel::selectAll,
                            onClearSelection = viewModel::clearSelection,
                            onCreateFolderClick = { viewModel.setShowCreateFolderDialog(true) },
                            onRenameClick = { viewModel.setRenameTarget(it) },
                            onCopyClick = { entries ->
                                viewModel.startFolderPicker(FolderPickerPurpose.COPY, entries)
                            },
                            onMoveClick = { entries ->
                                viewModel.startFolderPicker(FolderPickerPurpose.MOVE, entries)
                            },
                            onCreateZipClick = { entries ->
                                viewModel.startFolderPicker(FolderPickerPurpose.CREATE_ZIP, entries)
                            },
                            onShareClick = viewModel::shareEntries,
                            onDeleteClick = viewModel::requestDelete,
                            onPropertiesClick = { viewModel.setPropertiesTarget(it) },
                            onOpenExternallyClick = viewModel::openExternally,
                            onShowRestrictionsHelp = { viewModel.setShowRestrictionsHelp(true) },
                            onOpenSettings = viewModel::openSettings
                        )
                    }
                    is ActiveScreen.ZipViewer -> {
                        ZipViewerScreen(
                            zipName = screen.zipEntry.name,
                            previewState = state.zipPreview,
                            onBack = viewModel::closeZipViewer,
                            onExtractAll = {
                                viewModel.startFolderPicker(
                                    purpose = FolderPickerPurpose.EXTRACT_ZIP,
                                    zipEntry = screen.zipEntry
                                )
                            }
                        )
                    }
                    is ActiveScreen.Settings -> {
                        SettingsScreen(
                            state = state,
                            onBack = viewModel::closeSettings,
                            onThemeChange = viewModel::setThemeMode,
                            onRequestAllFilesAccess = viewModel::requestAllFilesAccess,
                            onForgetFolder = viewModel::forgetGrantedFolder,
                            onShowRestrictionsHelp = { viewModel.setShowRestrictionsHelp(true) },
                            onSaveGitHubRepo = viewModel::saveGitHubRepo,
                            onCheckForUpdates = viewModel::checkForUpdates,
                            onDownloadAndInstall = viewModel::downloadAndInstallUpdate,
                            onCancelDownload = viewModel::cancelUpdateDownload,
                            onRetryInstall = viewModel::retryInstallPendingApk
                        )
                    }
                }

                // Shared modal dialogs
                if (state.showRestrictionsHelp) {
                    RestrictionsHelpDialog(onDismiss = { viewModel.setShowRestrictionsHelp(false) })
                }
                if (state.showCreateFolderDialog) {
                    CreateFolderDialog(
                        onDismiss = { viewModel.setShowCreateFolderDialog(false) },
                        onCreate = viewModel::createFolder
                    )
                }
                state.renameTarget?.let { target ->
                    RenameDialog(
                        entry = target,
                        onDismiss = { viewModel.setRenameTarget(null) },
                        onRename = { newName -> viewModel.renameEntry(target, newName) }
                    )
                }
                state.propertiesTarget?.let { target ->
                    PropertiesDialog(
                        entry = target,
                        onDismiss = { viewModel.setPropertiesTarget(null) }
                    )
                }
                if (state.deleteConfirmTargets.isNotEmpty()) {
                    DeleteConfirmDialog(
                        targets = state.deleteConfirmTargets,
                        onDismiss = viewModel::dismissDeleteConfirm,
                        onConfirm = viewModel::confirmDelete
                    )
                }
                state.folderPicker?.let { picker ->
                    FolderPickerDialog(
                        state = picker,
                        hasAllFilesAccess = state.hasAllFilesAccess,
                        grantedFolders = state.grantedFolders,
                        onSelectInternalStorage = viewModel::openPickerInternalStorage,
                        onPickSystemFolder = { folderPickerLauncher.launch(null) },
                        onSelectRoot = viewModel::openPickerTree,
                        onOpenSubfolder = viewModel::openPickerSubfolder,
                        onNavigateBreadcrumb = viewModel::navigatePickerBreadcrumb,
                        onCreateSubfolder = viewModel::createPickerSubfolder,
                        onConfirmDestination = viewModel::confirmFolderPickerDestination,
                        onDismiss = viewModel::dismissFolderPicker
                    )
                }
                state.createZipNameTarget?.let { (_, destSeg) ->
                    CreateZipNameDialog(
                        destinationName = destSeg.name,
                        itemCount = state.createZipSelectedEntries.size,
                        onDismiss = viewModel::dismissCreateZipDialog,
                        onCreateZip = viewModel::startCreateZip
                    )
                }
                state.conflictPrompt?.let { req ->
                    ConflictDialog(
                        request = req,
                        onResolve = viewModel::resolveConflict
                    )
                }
                state.activeProgress?.let { prog ->
                    OperationProgressDialog(
                        progress = prog,
                        onCancel = viewModel::cancelActiveOperation
                    )
                }
                if (state.showUnknownAppsPermissionDialog) {
                    UnknownAppsPermissionDialog(
                        onOpenSettings = {
                            unknownAppsLauncher.launch(viewModel.buildInstallPermissionSettingsIntent())
                        },
                        onRetryInstall = viewModel::retryInstallPendingApk,
                        onDismiss = viewModel::dismissUnknownAppsDialog
                    )
                }
            }
        }
    }
}
