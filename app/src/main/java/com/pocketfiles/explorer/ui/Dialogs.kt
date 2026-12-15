package com.pocketfiles.explorer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.pocketfiles.explorer.data.ConflictAction
import com.pocketfiles.explorer.data.ConflictRequest
import com.pocketfiles.explorer.data.FileEntry
import com.pocketfiles.explorer.data.FileFormatters
import com.pocketfiles.explorer.data.GrantedFolder

@Composable
fun CreateFolderDialog(
    title: String = "New folder",
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Folder name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun RenameDialog(
    entry: FileEntry,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit
) {
    var name by remember(entry) { mutableStateOf(entry.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("New name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onRename(name) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun DeleteConfirmDialog(
    targets: List<FileEntry>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val summary = if (targets.size == 1) {
        "Delete \"${targets.first().name}\"? This cannot be undone."
    } else {
        "Delete ${targets.size} selected items? This cannot be undone."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = { Text("Confirm deletion") },
        text = { Text(summary) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun PropertiesDialog(
    entry: FileEntry,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Properties") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PropertyRow("Name", entry.name)
                PropertyRow("Type", FileFormatters.describeType(entry))
                if (!entry.isDirectory) {
                    PropertyRow("Size", "${FileFormatters.formatSize(entry.sizeBytes)} (${entry.sizeBytes} bytes)")
                }
                PropertyRow("Modified", FileFormatters.formatDate(entry.lastModifiedMs))
                PropertyRow("Permissions", buildString {
                    append("Read")
                    if (entry.canWrite) append(" / Write")
                    if (entry.canRename) append(" / Rename")
                    if (entry.canDelete) append(" / Delete")
                })
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun PropertyRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
fun CreateZipNameDialog(
    destinationName: String,
    itemCount: Int,
    onDismiss: () -> Unit,
    onCreateZip: (String) -> Unit
) {
    var zipName by remember { mutableStateOf("archive.zip") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create ZIP archive") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Archiving $itemCount item(s) into \"$destinationName\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = zipName,
                    onValueChange = { zipName = it },
                    label = { Text("ZIP filename") },
                    supportingText = { Text("ZIP format (.zip) only") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreateZip(zipName) },
                enabled = zipName.trim().isNotEmpty()
            ) {
                Text("Create ZIP")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun FolderPickerDialog(
    state: FolderPickerState,
    hasAllFilesAccess: Boolean,
    grantedFolders: List<GrantedFolder>,
    onSelectInternalStorage: () -> Unit,
    onPickSystemFolder: () -> Unit,
    onSelectRoot: (GrantedFolder) -> Unit,
    onOpenSubfolder: (FileEntry) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onCreateSubfolder: (String) -> Unit,
    onConfirmDestination: () -> Unit,
    onDismiss: () -> Unit
) {
    var showNewSubfolder by remember { mutableStateOf(false) }

    val title = when (state.purpose) {
        FolderPickerPurpose.COPY -> "Copy to folder"
        FolderPickerPurpose.MOVE -> "Move to folder"
        FolderPickerPurpose.CREATE_ZIP -> "Choose ZIP destination"
        FolderPickerPurpose.EXTRACT_ZIP -> "Extract ZIP to folder"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (state.currentTreeUri != null) {
                    IconButton(onClick = { showNewSubfolder = true }) {
                        Icon(AppIcons.CreateNewFolder, contentDescription = "New subfolder")
                    }
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Breadcrumbs inside picker
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Folders",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { onNavigateBreadcrumb(-1) }
                            .padding(vertical = 4.dp, horizontal = 4.dp)
                    )
                    state.breadcrumbs.forEachIndexed { index, seg ->
                        Text(" / ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = seg.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (index == state.breadcrumbs.lastIndex) FontWeight.Bold else FontWeight.Normal,
                            color = if (index == state.breadcrumbs.lastIndex) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier
                                .clickable { onNavigateBreadcrumb(index) }
                                .padding(vertical = 4.dp, horizontal = 4.dp)
                        )
                    }
                }

                HorizontalDivider()

                if (state.isLoading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                } else if (state.currentTreeUri == null) {
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                        if (hasAllFilesAccess) {
                            item(key = "internal_storage_root") {
                                ListItem(
                                    headlineContent = { Text("Internal Storage", fontWeight = FontWeight.Medium) },
                                    supportingContent = { Text("All files access enabled") },
                                    leadingContent = {
                                        Icon(
                                            AppIcons.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    },
                                    modifier = Modifier.clickable { onSelectInternalStorage() }
                                )
                            }
                        }
                        items(grantedFolders, key = { it.uriString }) { folder ->
                            ListItem(
                                headlineContent = { Text(folder.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Text(
                                        when {
                                            !folder.isAccessible -> "Access revoked — tap to re-grant"
                                            !folder.isWritable -> "Read-only"
                                            else -> "Granted folder"
                                        }
                                    )
                                },
                                leadingContent = {
                                    Icon(
                                        AppIcons.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                modifier = Modifier.clickable(enabled = folder.isAccessible) {
                                    onSelectRoot(folder)
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onPickSystemFolder,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Grant another folder")
                    }
                } else {
                    if (state.errorMessage != null) {
                        Text(
                            text = state.errorMessage,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }
                    if (state.subfolders.isEmpty()) {
                        Text(
                            text = "No subfolders here. You can select this folder.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                            items(state.subfolders, key = { it.documentId }) { dir ->
                                ListItem(
                                    headlineContent = {
                                        Text(dir.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    leadingContent = {
                                        Icon(
                                            AppIcons.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    modifier = Modifier.clickable { onOpenSubfolder(dir) }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirmDestination,
                enabled = state.currentTreeUri != null && state.breadcrumbs.isNotEmpty()
            ) {
                Text("Select this folder")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )

    if (showNewSubfolder) {
        CreateFolderDialog(
            title = "New subfolder",
            onDismiss = { showNewSubfolder = false },
            onCreate = {
                showNewSubfolder = false
                onCreateSubfolder(it)
            }
        )
    }
}

@Composable
fun ConflictDialog(
    request: ConflictRequest,
    onResolve: (ConflictAction, Boolean) -> Unit
) {
    var applyToAll by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { onResolve(ConflictAction.CANCEL, false) },
        icon = {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
        },
        title = { Text("Item already exists") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "\"${request.itemName}\" already exists in \"${request.destinationFolderName}\". How should PocketFiles proceed?"
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { applyToAll = !applyToAll }
                ) {
                    Checkbox(
                        checked = applyToAll,
                        onCheckedChange = { applyToAll = it }
                    )
                    Text("Apply to remaining conflicts")
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onResolve(ConflictAction.SKIP, applyToAll) }) {
                        Text("Skip")
                    }
                    TextButton(onClick = { onResolve(ConflictAction.KEEP_BOTH, applyToAll) }) {
                        Text("Keep both")
                    }
                    TextButton(onClick = { onResolve(ConflictAction.OVERWRITE, applyToAll) }) {
                        Text("Overwrite", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { onResolve(ConflictAction.CANCEL, false) }) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun OperationProgressDialog(
    progress: ActiveOperationProgress,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(progress.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = progress.detail,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (progress.fraction != null) {
                    LinearProgressIndicator(
                        progress = { progress.fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (progress.secondaryText.isNotEmpty()) {
                    Text(
                        text = progress.secondaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun RestrictionsHelpDialog(
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Android folder access explained") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "PocketFiles supports two ways to access your files:",
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "1. All files access (Internal Storage): Lets you browse Internal Storage, Downloads, Documents, etc. directly once you turn on \"Allow access to manage all files\" in Android Settings.\n" +
                        "Note: On Android 11–15+, Android still protects Android/data and Android/obb even with All files access enabled."
                )
                Text(
                    "2. System folder picker (Remembered folders): Lets you grant individual folders (such as SD card folders or specific subfolders like Documents or Downloads/MyFiles) without enabling All files access. Android's picker blocks the top-level Internal Storage root and top-level Downloads folder."
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Got it")
            }
        }
    )
}

@Composable
fun UnknownAppsPermissionDialog(
    onOpenSettings: () -> Unit,
    onRetryInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Allow \"Install unknown apps\"") },
        text = {
            Text(
                "Android requires your permission before PocketFiles can open the system installer for an update APK.\n\n" +
                    "1. Tap \"Open Settings\" below.\n" +
                    "2. Turn ON \"Allow from this source\" for PocketFiles.\n" +
                    "3. Return here and tap \"Install update\" to confirm in Android's installer."
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onRetryInstall) {
                    Text("I enabled it")
                }
                TextButton(onClick = onOpenSettings) {
                    Text("Open Settings")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
