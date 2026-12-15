package com.pocketfiles.explorer.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketfiles.explorer.data.FileFormatters
import com.pocketfiles.explorer.zip.ZipEntryPreview
import com.pocketfiles.explorer.zip.ZipPreviewResult

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZipViewerScreen(
    zipName: String,
    previewState: ZipPreviewState,
    onBack: () -> Unit,
    onExtractAll: () -> Unit
) {
    val successResult = previewState.result as? ZipPreviewResult.Success

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(zipName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (successResult != null) {
                            Text(
                                text = "${successResult.entries.size} entries • ${FileFormatters.formatSize(successResult.totalUncompressedBytes)} uncompressed",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            if (successResult != null && !successResult.hasUnsafeEntries && successResult.entries.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onExtractAll,
                    icon = { Icon(AppIcons.Unarchive, contentDescription = null) },
                    text = { Text("Extract to...") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                previewState.isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Inspecting ZIP contents...")
                    }
                }
                previewState.result is ZipPreviewResult.Error -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = previewState.result.message,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Button(onClick = onBack) {
                            Text("Back to folder")
                        }
                    }
                }
                successResult != null -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (successResult.hasUnsafeEntries) {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = "This archive contains entries attempting to write outside the destination folder (path traversal). Extraction is blocked for safety.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }

                        if (successResult.entries.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "This ZIP archive is empty.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 96.dp)
                            ) {
                                items(successResult.entries) { entry ->
                                    ZipEntryRow(entry)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZipEntryRow(entry: ZipEntryPreview) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = when {
                entry.isUnsafePath -> Icons.Filled.Warning
                entry.isDirectory -> AppIcons.Folder
                else -> AppIcons.InsertDriveFile
            },
            contentDescription = null,
            tint = when {
                entry.isUnsafePath -> MaterialTheme.colorScheme.error
                entry.isDirectory -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(26.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.displayPath,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                color = if (entry.isUnsafePath) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val detail = if (entry.isUnsafePath) {
                "Unsafe path: ${entry.unsafeReason}"
            } else if (entry.isDirectory) {
                "Folder"
            } else {
                buildString {
                    if (entry.uncompressedSize >= 0L) {
                        append(FileFormatters.formatSize(entry.uncompressedSize))
                    } else {
                        append("Unknown size")
                    }
                    if (entry.compressedSize >= 0L) {
                        append(" (compressed ${FileFormatters.formatSize(entry.compressedSize)})")
                    }
                }
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.isUnsafePath) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}
