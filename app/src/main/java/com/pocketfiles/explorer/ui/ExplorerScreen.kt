package com.pocketfiles.explorer.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketfiles.explorer.data.BreadcrumbSegment
import com.pocketfiles.explorer.data.FileEntry
import com.pocketfiles.explorer.data.FileFormatters
import com.pocketfiles.explorer.data.FolderLoadResult
import com.pocketfiles.explorer.data.GrantedFolder
import com.pocketfiles.explorer.data.SortField

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplorerScreen(
    state: MainUiState,
    snackbarHostState: SnackbarHostState,
    onOpenInternalStorage: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onAddFolder: () -> Unit,
    onOpenGrantedFolder: (GrantedFolder) -> Unit,
    onForgetGrantedFolder: (GrantedFolder) -> Unit,
    onNavigateHome: () -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onRefresh: () -> Unit,
    onToggleSearch: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSortChange: (SortField, Boolean) -> Unit,
    onEntryTap: (FileEntry) -> Unit,
    onEntryLongPress: (FileEntry) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onCreateFolderClick: () -> Unit,
    onRenameClick: (FileEntry) -> Unit,
    onCopyClick: (List<FileEntry>) -> Unit,
    onMoveClick: (List<FileEntry>) -> Unit,
    onCreateZipClick: (List<FileEntry>) -> Unit,
    onShareClick: (List<FileEntry>) -> Unit,
    onDeleteClick: (List<FileEntry>) -> Unit,
    onPropertiesClick: (FileEntry) -> Unit,
    onOpenExternallyClick: (FileEntry) -> Unit,
    onShowRestrictionsHelp: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val inFolder = state.currentTreeUri != null
    val inSelectionMode = state.selectedIds.isNotEmpty()
    var showSortMenu by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (inSelectionMode) {
                TopAppBar(
                    title = { Text("${state.selectedIds.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = onClearSelection) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear selection")
                        }
                    },
                    actions = {
                        TextButton(onClick = onSelectAll) {
                            Text("All")
                        }
                        if (state.selectedIds.size == 1) {
                            val single = state.rawEntries.firstOrNull { it.documentId in state.selectedIds }
                            if (single != null) {
                                TextButton(onClick = { onRenameClick(single) }) {
                                    Text("Rename")
                                }
                            }
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = state.breadcrumbs.lastOrNull()?.name ?: "PocketFiles",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        if (inFolder) {
                            IconButton(
                                onClick = {
                                    if (state.breadcrumbs.size > 1) {
                                        onNavigateBreadcrumb(state.breadcrumbs.lastIndex - 1)
                                    } else {
                                        onNavigateHome()
                                    }
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (inFolder) {
                            IconButton(onClick = { onToggleSearch(!state.searchActive) }) {
                                Icon(Icons.Filled.Search, contentDescription = "Search folder")
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(AppIcons.Sort, contentDescription = "Sort")
                                }
                                SortDropdownMenu(
                                    expanded = showSortMenu,
                                    currentField = state.sortField,
                                    currentAscending = state.sortAscending,
                                    onSelect = { f, asc ->
                                        showSortMenu = false
                                        onSortChange(f, asc)
                                    },
                                    onDismiss = { showSortMenu = false }
                                )
                            }
                            IconButton(onClick = onRefresh) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                            }
                        } else {
                            IconButton(onClick = onShowRestrictionsHelp) {
                                Icon(Icons.Filled.Info, contentDescription = "Folder access help")
                            }
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            if (!inSelectionMode) {
                if (inFolder && state.isCurrentFolderWritable && state.folderError == null) {
                    FloatingActionButton(onClick = onCreateFolderClick) {
                        Icon(AppIcons.CreateNewFolder, contentDescription = "Create folder")
                    }
                } else if (!inFolder) {
                    FloatingActionButton(onClick = onAddFolder) {
                        Icon(Icons.Filled.Add, contentDescription = "Add folder")
                    }
                }
            }
        },
        bottomBar = {
            if (inSelectionMode) {
                val chosen = state.rawEntries.filter { it.documentId in state.selectedIds }
                BottomAppBar {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        ActionIconLabel(
                            icon = AppIcons.ContentCopy,
                            label = "Copy",
                            onClick = { onCopyClick(chosen) }
                        )
                        ActionIconLabel(
                            icon = AppIcons.DriveFileMove,
                            label = "Move",
                            onClick = { onMoveClick(chosen) }
                        )
                        ActionIconLabel(
                            icon = AppIcons.FolderZip,
                            label = "ZIP",
                            onClick = { onCreateZipClick(chosen) }
                        )
                        ActionIconLabel(
                            icon = Icons.Filled.Share,
                            label = "Share",
                            onClick = { onShareClick(chosen) }
                        )
                        ActionIconLabel(
                            icon = Icons.Filled.Delete,
                            label = "Delete",
                            tintError = true,
                            onClick = { onDeleteClick(chosen) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!inFolder) {
                GrantedFoldersHome(
                    hasAllFilesAccess = state.hasAllFilesAccess,
                    folders = state.grantedFolders,
                    onOpenInternalStorage = onOpenInternalStorage,
                    onRequestAllFilesAccess = onRequestAllFilesAccess,
                    onAddFolder = onAddFolder,
                    onOpenFolder = onOpenGrantedFolder,
                    onForgetFolder = onForgetGrantedFolder,
                    onShowHelp = onShowRestrictionsHelp
                )
            } else {
                BreadcrumbBar(
                    breadcrumbs = state.breadcrumbs,
                    onHomeClick = onNavigateHome,
                    onSegmentClick = onNavigateBreadcrumb
                )
                HorizontalDivider()

                if (state.searchActive) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("Search in this folder...") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (state.searchQuery.isNotEmpty()) {
                                        onSearchQueryChange("")
                                    } else {
                                        onToggleSearch(false)
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                when {
                    state.isLoadingFolder -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    state.folderError != null -> {
                        FolderErrorState(
                            error = state.folderError,
                            onPickAnotherFolder = onAddFolder,
                            onShowHelp = onShowRestrictionsHelp,
                            onRetry = onRefresh
                        )
                    }
                    state.visibleEntries.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (state.searchQuery.isNotBlank()) {
                                    "No items match \"${state.searchQuery}\"."
                                } else {
                                    "This folder is empty."
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 88.dp)
                        ) {
                            items(state.visibleEntries, key = { it.documentId }) { entry ->
                                val selected = entry.documentId in state.selectedIds
                                FileEntryRow(
                                    entry = entry,
                                    inSelectionMode = inSelectionMode,
                                    isSelected = selected,
                                    onTap = { onEntryTap(entry) },
                                    onLongPress = { onEntryLongPress(entry) },
                                    onOpenExternally = { onOpenExternallyClick(entry) },
                                    onRename = { onRenameClick(entry) },
                                    onCopy = { onCopyClick(listOf(entry)) },
                                    onMove = { onMoveClick(listOf(entry)) },
                                    onZip = { onCreateZipClick(listOf(entry)) },
                                    onShare = { onShareClick(listOf(entry)) },
                                    onProperties = { onPropertiesClick(entry) },
                                    onDelete = { onDeleteClick(listOf(entry)) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GrantedFoldersHome(
    hasAllFilesAccess: Boolean,
    folders: List<GrantedFolder>,
    onOpenInternalStorage: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onAddFolder: () -> Unit,
    onOpenFolder: (GrantedFolder) -> Unit,
    onForgetFolder: (GrantedFolder) -> Unit,
    onShowHelp: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .let { base ->
                        if (hasAllFilesAccess) base.clickable { onOpenInternalStorage() } else base
                    }
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = AppIcons.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (hasAllFilesAccess) "Internal Storage" else "Internal Storage (All files access)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = if (hasAllFilesAccess) {
                            "All files access is enabled. Tap here to browse Internal Storage, Downloads, Documents, and more."
                        } else {
                            "Android blocks the folder picker from opening the Internal Storage root or Downloads root. Enable All files access to browse Internal Storage directly, or grant individual subfolders below."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasAllFilesAccess) {
                            Button(onClick = onOpenInternalStorage) {
                                Text("Browse Internal Storage")
                            }
                        } else {
                            Button(onClick = onRequestAllFilesAccess) {
                                Text("Enable All files access")
                            }
                        }
                        TextButton(onClick = onShowHelp) {
                            Text("Folder rules")
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Remembered folders (System Picker)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onAddFolder) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add folder")
                }
            }
        }

        if (folders.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No folders added yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Tap \"Grant folder access\" or the + button to choose a folder (for example, a folder in Documents, Downloads, or an SD card).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(folders, key = { it.uriString }) { folder ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenFolder(folder) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = AppIcons.Folder,
                            contentDescription = null,
                            tint = if (folder.isAccessible) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = folder.label,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    !folder.isAccessible -> "Access unavailable — tap to inspect or re-grant"
                                    !folder.isWritable -> "Read-only access"
                                    else -> "Read & write access"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (folder.isAccessible) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                        IconButton(onClick = { onForgetFolder(folder) }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Remove remembered folder",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BreadcrumbBar(
    breadcrumbs: List<BreadcrumbSegment>,
    onHomeClick: () -> Unit,
    onSegmentClick: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Folders",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clickable(onClick = onHomeClick)
                .padding(horizontal = 4.dp, vertical = 2.dp)
        )
        breadcrumbs.forEachIndexed { idx, seg ->
            Text(
                text = " / ",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val isLast = idx == breadcrumbs.lastIndex
            Text(
                text = seg.name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                color = if (isLast) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier
                    .clickable(enabled = !isLast) { onSegmentClick(idx) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileEntryRow(
    entry: FileEntry,
    inSelectionMode: Boolean,
    isSelected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onOpenExternally: () -> Unit,
    onRename: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onZip: () -> Unit,
    onShare: () -> Unit,
    onProperties: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val rowBg = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (inSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onTap() }
            )
            Spacer(Modifier.width(6.dp))
        }

        val icon = when {
            entry.isDirectory -> AppIcons.Folder
            entry.isZip -> AppIcons.FolderZip
            else -> AppIcons.InsertDriveFile
        }
        val iconTint = when {
            entry.isDirectory -> MaterialTheme.colorScheme.primary
            entry.isZip -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }

        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(32.dp)
        )
        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildString {
                append(FileFormatters.describeType(entry))
                if (!entry.isDirectory) {
                    append(" • ")
                    append(FileFormatters.formatSize(entry.sizeBytes))
                }
                if (entry.lastModifiedMs > 0L) {
                    append(" • ")
                    append(FileFormatters.formatDate(entry.lastModifiedMs))
                }
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!inSelectionMode) {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More actions")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (entry.isZip) {
                        DropdownMenuItem(
                            text = { Text("Preview / Extract ZIP") },
                            onClick = {
                                menuExpanded = false
                                onTap()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Open with another app") },
                            onClick = {
                                menuExpanded = false
                                onOpenExternally()
                            }
                        )
                    } else if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Open") },
                            onClick = {
                                menuExpanded = false
                                onOpenExternally()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Copy to...") },
                        onClick = {
                            menuExpanded = false
                            onCopy()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Move to...") },
                        onClick = {
                            menuExpanded = false
                            onMove()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Create ZIP...") },
                        onClick = {
                            menuExpanded = false
                            onZip()
                        }
                    )
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Share") },
                            onClick = {
                                menuExpanded = false
                                onShare()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Properties") },
                        onClick = {
                            menuExpanded = false
                            onProperties()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

@Composable
private fun FolderErrorState(
    error: FolderLoadResult.Error,
    onPickAnotherFolder: () -> Unit,
    onShowHelp: () -> Unit,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = error.message,
            style = MaterialTheme.typography.titleMedium
        )
        if (error.isPermissionOrRestriction) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Android restricts access to system folders (like Android/data, Android/obb, and storage roots) unless a specific subfolder is granted through the system picker.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRetry) {
                Text("Retry")
            }
            Button(onClick = onPickAnotherFolder) {
                Text("Pick folder")
            }
        }
        if (error.isPermissionOrRestriction) {
            TextButton(onClick = onShowHelp) {
                Text("Learn about Android folder rules")
            }
        }
    }
}

@Composable
private fun SortDropdownMenu(
    expanded: Boolean,
    currentField: SortField,
    currentAscending: Boolean,
    onSelect: (SortField, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        SortField.entries.forEach { field ->
            val label = when (field) {
                SortField.NAME -> "Sort by Name"
                SortField.DATE -> "Sort by Date"
                SortField.SIZE -> "Sort by Size"
            }
            DropdownMenuItem(
                text = { Text(label) },
                trailingIcon = {
                    if (currentField == field) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                    }
                },
                onClick = { onSelect(field, currentAscending) }
            )
        }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(if (currentAscending) "Order: Ascending (tap to flip)" else "Order: Descending (tap to flip)") },
            onClick = { onSelect(currentField, !currentAscending) }
        )
    }
}

@Composable
private fun ActionIconLabel(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tintError: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (tintError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}
