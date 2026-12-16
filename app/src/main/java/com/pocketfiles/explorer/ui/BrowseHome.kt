package com.pocketfiles.explorer.ui

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketfiles.explorer.data.FileCategory
import com.pocketfiles.explorer.data.FileFormatters
import com.pocketfiles.explorer.data.GrantedFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun FileBadge(category: FileCategory?, folder: Boolean = false) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val (icon, tint) = when (category) {
        FileCategory.DOWNLOADS -> AppIcons.Download to Color(if (dark) 0xFF80D9B0 else 0xFF087952)
        FileCategory.IMAGES -> AppIcons.Photo to Color(if (dark) 0xFFFFB4AB else 0xFFC04436)
        FileCategory.VIDEOS -> AppIcons.Video to Color(if (dark) 0xFFD3BBFF else 0xFF7750B7)
        FileCategory.AUDIO -> AppIcons.Music to Color(if (dark) 0xFFFFB0CE else 0xFFB52B68)
        FileCategory.ZIP -> AppIcons.FolderZip to Color(if (dark) 0xFFFFCA78 else 0xFFA75A00)
        else -> (if (folder) AppIcons.Folder else AppIcons.InsertDriveFile) to MaterialTheme.colorScheme.primary
    }
    BadgeIcon(icon, tint)
}

@Composable
private fun BadgeIcon(icon: ImageVector, tint: Color) {
    Box(Modifier.size(40.dp).background(tint.copy(alpha = 0.11f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(23.dp))
    }
}

@Composable
internal fun BrowseHome(
    hasAccess: Boolean, folders: List<GrantedFolder>,
    onStorage: () -> Unit, onCategory: (FileCategory) -> Unit, onTrash: () -> Unit, onAdd: () -> Unit,
    onOpen: (GrantedFolder) -> Unit, onForget: (GrantedFolder) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val capacity by produceState<Pair<Long, Long>?>(null, hasAccess) {
        value = if (!hasAccess) null else withContext(Dispatchers.IO) {
            val root = Environment.getExternalStorageDirectory()
            val total = root.totalSpace
            if (total > 0) total to root.usableSpace else null
        }
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Surface(onClick = { onCategory(FileCategory.SEARCH) }, shape = CircleShape, color = colors.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Filled.Search, null)
                    Text("Search files", color = colors.onSurfaceVariant)
                }
            }
        }
        item { SectionLabel("Categories") }
        FileCategory.entries.filterNot { it == FileCategory.SEARCH }.chunked(2).forEach { row ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { category ->
                        Surface(
                            onClick = { onCategory(category) }, modifier = Modifier.weight(1f),
                            color = colors.surfaceContainerLow, shape = RoundedCornerShape(20.dp)
                        ) {
                            Row(Modifier.heightIn(min = 68.dp).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                FileBadge(category)
                                Text(category.title, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
        item { SectionLabel("Storage") }
        item {
            Surface(onClick = onStorage, color = colors.surfaceContainerLow, shape = RoundedCornerShape(22.dp)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    BadgeIcon(AppIcons.Phone, colors.primary)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Internal storage", style = MaterialTheme.typography.titleMedium)
                        val space = capacity
                        if (hasAccess && space != null) {
                            val (total, free) = space
                            LinearProgressIndicator(progress = { 1f - free.toFloat() / total },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                trackColor = colors.surfaceContainerHigh)
                            Text("${FileFormatters.formatSize(free)} free of ${FileFormatters.formatSize(total)}",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        } else if (!hasAccess) {
                            Text("Tap to enable All files access", color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        item {
            Surface(onClick = onTrash, color = colors.surfaceContainerLow, shape = RoundedCornerShape(22.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BadgeIcon(Icons.Filled.Delete, colors.secondary)
                    Text("Trash", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Saved folders", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onAdd) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Text(" Add folder")
                }
            }
        }
        if (folders.isEmpty()) item {
            Text("Add a folder from your phone or SD card for quick access.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        items(folders, key = { it.uriString }) { folder ->
            Surface(onClick = { onOpen(folder) }, color = colors.surfaceContainerLow, shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    FileBadge(null, folder = true)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(folder.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!folder.isAccessible || !folder.isWritable) {
                            Text(if (!folder.isAccessible) "Access unavailable" else "Read only",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = { onForget(folder) }) { Icon(Icons.Filled.Close, "Remove saved folder") }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(title: String) {
    Text(title, Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Medium)
}
