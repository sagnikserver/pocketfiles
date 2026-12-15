package com.pocketfiles.explorer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp
import com.pocketfiles.explorer.BuildConfig
import com.pocketfiles.explorer.data.FileFormatters
import com.pocketfiles.explorer.data.GrantedFolder
import com.pocketfiles.explorer.data.ThemeMode
import com.pocketfiles.explorer.updater.UpdateCheckResult

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onForgetFolder: (GrantedFolder) -> Unit,
    onShowRestrictionsHelp: () -> Unit,
    onSaveGitHubRepo: (String) -> Unit,
    onCheckForUpdates: (String) -> Unit,
    onDownloadAndInstall: (com.pocketfiles.explorer.updater.UpdateManifest) -> Unit,
    onCancelDownload: () -> Unit,
    onRetryInstall: () -> Unit
) {
    var repoInput by remember(state.githubRepo) { mutableStateOf(state.githubRepo) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Appearance
            SectionHeader("Appearance")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    ThemeOptionRow(
                        label = "System default",
                        selected = state.themeMode == ThemeMode.SYSTEM,
                        onClick = { onThemeChange(ThemeMode.SYSTEM) }
                    )
                    ThemeOptionRow(
                        label = "Light",
                        selected = state.themeMode == ThemeMode.LIGHT,
                        onClick = { onThemeChange(ThemeMode.LIGHT) }
                    )
                    ThemeOptionRow(
                        label = "Dark",
                        selected = state.themeMode == ThemeMode.DARK,
                        onClick = { onThemeChange(ThemeMode.DARK) }
                    )
                }
            }

            // Storage access
            SectionHeader("Storage access")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("All files access (Internal Storage)", fontWeight = FontWeight.Medium)
                            Text(
                                text = if (state.hasAllFilesAccess) {
                                    "Enabled — Internal Storage is accessible"
                                } else {
                                    "Disabled — only individually picked folders are accessible"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = onRequestAllFilesAccess) {
                            Text(if (state.hasAllFilesAccess) "Manage" else "Enable")
                        }
                    }
                    HorizontalDivider()
                    Text(
                        text = "Remembered folders (System Picker)",
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (state.grantedFolders.isEmpty()) {
                        Text(
                            text = "No folders granted yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        state.grantedFolders.forEach { folder ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(folder.label, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = if (folder.isAccessible) "Granted" else "Access unavailable",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onForgetFolder(folder) }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Remove")
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                    TextButton(onClick = onShowRestrictionsHelp) {
                        Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("How Android folder permissions work")
                    }
                }
            }

            // Optional GitHub Releases Updater
            SectionHeader("Check for updates")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "PocketFiles never checks the internet automatically. Updates are queried only when you tap Check for updates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "Installed: v${state.installedVersionName} (versionCode ${state.installedVersionCode})\nPackage: ${BuildConfig.APPLICATION_ID}",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    if (state.installedCertSha256.isNotEmpty()) {
                        Text(
                            text = "Signing cert SHA-256: ${state.installedCertSha256.take(16)}...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        label = { Text("GitHub Releases repository (owner/repo)") },
                        placeholder = { Text("username/pocketfiles-releases") },
                        supportingText = { Text("Leave empty to stay 100% offline. Public releases repo works even if source is private.") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = { onSaveGitHubRepo(repoInput) },
                            enabled = !state.isCheckingUpdates && !state.isDownloadingUpdate
                        ) {
                            Text("Save")
                        }
                        Button(
                            onClick = { onCheckForUpdates(repoInput) },
                            enabled = repoInput.trim().isNotEmpty() &&
                                !state.isCheckingUpdates &&
                                !state.isDownloadingUpdate,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (state.isCheckingUpdates) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Checking...")
                            } else {
                                Icon(AppIcons.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Check for updates")
                            }
                        }
                    }

                    // Update check result
                    when (val result = state.updateCheckResult) {
                        is UpdateCheckResult.UpToDate -> {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "You're up to date (v${result.installedVersionName}, code ${result.installedVersionCode}).",
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        is UpdateCheckResult.Error -> {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = result.message,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        is UpdateCheckResult.UpdateAvailable -> {
                            val manifest = result.manifest
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Update available: v${manifest.versionName} (versionCode ${manifest.versionCode})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    if (manifest.apkSizeBytes > 0L) {
                                        Text(
                                            text = "APK size: ${FileFormatters.formatSize(manifest.apkSizeBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    if (manifest.releaseNotes.isNotBlank()) {
                                        Text(
                                            text = "Release notes:\n${manifest.releaseNotes}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }

                                    if (state.isDownloadingUpdate) {
                                        val prog = state.updateDownloadProgress
                                        val frac = if (prog != null && prog.totalBytes > 0L) {
                                            (prog.bytesDownloaded.toFloat() / prog.totalBytes.toFloat()).coerceIn(0f, 1f)
                                        } else null
                                        if (frac != null) {
                                            LinearProgressIndicator(
                                                progress = { frac },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        } else {
                                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = prog?.let {
                                                    "${FileFormatters.formatSize(it.bytesDownloaded)} downloaded"
                                                } ?: "Downloading...",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            TextButton(onClick = onCancelDownload) {
                                                Text("Cancel")
                                            }
                                        }
                                    } else if (state.pendingInstallApkPath != null) {
                                        Button(
                                            onClick = onRetryInstall,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Install verified update")
                                        }
                                    } else {
                                        Button(
                                            onClick = { onDownloadAndInstall(manifest) },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Download and install")
                                        }
                                    }
                                }
                            }
                        }
                        null -> Unit
                    }

                    if (state.updateDownloadError != null) {
                        Text(
                            text = state.updateDownloadError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // Privacy summary
            SectionHeader("Privacy")
            Text(
                text = "No ads, no analytics, no accounts, no Firebase, and no background network requests. File browsing and ZIP tools operate completely offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun ThemeOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
