package com.pocketfiles.explorer.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketfiles.explorer.data.FileFormatters
import com.pocketfiles.explorer.data.TrashItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    entries: List<TrashItem>,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onFinish: (List<TrashItem>, Boolean) -> Unit
) {
    var pending by remember { mutableStateOf(emptyList<TrashItem>()) }
    val colors = MaterialTheme.colorScheme
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Trash") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = {
                    if (entries.isNotEmpty()) TextButton(onClick = { pending = entries }) {
                        Text("Empty trash", color = colors.error)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Items use storage until restored or permanently deleted. Keep the original folder accessible. Restore items before uninstalling PocketFiles or clearing app data.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (entries.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Delete, null, Modifier.size(48.dp), tint = colors.secondary)
                    Text("Trash is empty", style = MaterialTheme.typography.titleMedium)
                }
            }
            items(entries, key = { it.id }) { item ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow)) {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FileBadge(null, folder = item.directory)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(item.location, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                Text(FileFormatters.formatDate(item.deletedAt), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { onFinish(listOf(item), true) }) { Text("Restore") }
                            TextButton(onClick = { pending = listOf(item) }) { Text("Delete forever", color = colors.error) }
                        }
                    }
                }
            }
        }
    }
    if (pending.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { pending = emptyList() },
            title = { Text("Delete permanently?") },
            text = {
                val target = if (pending.size == 1) "“${pending.first().name}”" else "all ${pending.size} items"
                Text("Permanently delete $target from Trash? This cannot be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    onFinish(pending, false)
                    pending = emptyList()
                }) { Text("Delete forever", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { pending = emptyList() }) { Text("Cancel") } }
        )
    }
}
