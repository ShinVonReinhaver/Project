package com.shinmanager.app.feature.system

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shinmanager.app.R
import com.shinmanager.app.feature.files.domain.ActivityEntry
import com.shinmanager.app.feature.files.domain.ActivityType
import java.text.DateFormat
import java.util.Date

// ============================================================ riwayat

@Composable
fun HistoryScreen(modifier: Modifier = Modifier, vm: HistoryViewModel = hiltViewModel()) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.history_note),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = entries.isNotEmpty(), onClick = { confirmClear = true }) {
                Text(stringResource(R.string.history_clear))
            }
        }
        if (entries.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    stringResource(R.string.history_empty),
                    Modifier.padding(20.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                items(entries) { e ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        ListItem(
                            headlineContent = { Text(activityLabel(e), style = MaterialTheme.typography.bodyLarge) },
                            supportingContent = {
                                val detail = if (e.detail.isNotEmpty()) " · ${e.detail}" else ""
                                Text(format.format(Date(e.time)) + detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            colors = androidx.compose.material3.ListItemDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        )
                    }
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.history_clear_title)) },
            text = { Text(stringResource(R.string.history_clear_body)) },
            confirmButton = {
                TextButton(onClick = { vm.clear(); confirmClear = false }) { Text(stringResource(R.string.history_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
internal fun activityLabel(e: ActivityEntry): String {
    val base = stringResource(activityRes(e.type), e.count)
    return if (e.ok) base else base + " " + stringResource(R.string.activity_failed)
}

@StringRes
private fun activityRes(type: ActivityType): Int = when (type) {
    ActivityType.COPY -> R.string.activity_copy
    ActivityType.MOVE -> R.string.activity_move
    ActivityType.TRASH -> R.string.activity_trash
    ActivityType.RESTORE -> R.string.activity_restore
    ActivityType.DELETE -> R.string.activity_delete
    ActivityType.RENAME -> R.string.activity_rename
    ActivityType.CREATE_FOLDER -> R.string.activity_create_folder
    ActivityType.ZIP_CREATE -> R.string.activity_zip_create
    ActivityType.ZIP_EXTRACT -> R.string.activity_zip_extract
    ActivityType.ARCHIVE_CREATE -> R.string.activity_archive_create
    ActivityType.ARCHIVE_EXTRACT -> R.string.activity_archive_extract
    ActivityType.FILE_BACKUP -> R.string.activity_file_backup
    ActivityType.APK_EXPORT -> R.string.activity_apk_export
    ActivityType.APK_CLONE -> R.string.activity_apk_clone
    ActivityType.APK_SIGN -> R.string.activity_apk_sign
    ActivityType.TEXT_SAVE -> R.string.activity_text_save
    ActivityType.HEX_EDIT -> R.string.activity_hex_edit
}

// ============================================================ cadangan

@Composable
fun BackupScreen(modifier: Modifier = Modifier, vm: BackupViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> if (uri != null) vm.export(uri) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.prepareRestore(uri) }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(stringResource(R.string.backup_includes), color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(stringResource(R.string.backup_excludes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.busy,
                    onClick = {
                        val stamp = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(Date())
                        exportLauncher.launch("shinmanager-$stamp.shinbak")
                    },
                ) { Text(stringResource(R.string.backup_export)) }
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.busy,
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                ) { Text(stringResource(R.string.backup_restore)) }
                if (state.busy) CircularProgressIndicator()
                state.message?.let { Text(stringResource(it, *state.messageArgs.toTypedArray())) }
            }
        }
        Text(stringResource(R.string.backup_files_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    state.pending?.let { snapshot ->
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text(stringResource(R.string.backup_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Pratinjau pemulihan", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(
                                stringResource(
                                    R.string.backup_confirm_body,
                                    snapshot.theme,
                                    stringResource(if (snapshot.offlineMode) R.string.value_yes else R.string.value_no),
                                    snapshot.bookmarks.size,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    Text("Pengaturan yang ada akan diganti dengan data dari cadangan setelah kamu mengonfirmasi.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = vm::confirmRestore) { Text(stringResource(R.string.backup_restore)) } },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

// ============================================================ privasi

@Composable
fun PrivacyScreen(modifier: Modifier = Modifier, vm: PrivacyViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(stringResource(R.string.privacy_network), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(if (state.hasInternet) R.string.privacy_net_yes else R.string.privacy_net_no),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(stringResource(R.string.privacy_permissions), style = MaterialTheme.typography.titleMedium)
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.permissions.forEach { p ->
                    val label = permissionRes(p.name)?.let { stringResource(it) } ?: p.name.removePrefix("android.permission.")
                    val granted = p.granted
                    val status = stringResource(if (granted) R.string.app_perm_granted else R.string.app_perm_denied)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(if (granted) "✓" else "—", style = MaterialTheme.typography.titleMedium, color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
        TextButton(onClick = {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
                )
            } catch (e: ActivityNotFoundException) {
                // Tidak ada halaman pengaturan aplikasi di perangkat ini.
            }
        }) { Text(stringResource(R.string.app_settings)) }

        Text(stringResource(R.string.privacy_data), style = MaterialTheme.typography.titleMedium)
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(stringResource(R.string.privacy_data_settings), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.privacy_data_trash, Formatter.formatShortFileSize(context, state.trashBytes)), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(if (state.cloneKeyExists) R.string.privacy_data_key_yes else R.string.privacy_data_key_no), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.privacy_data_history, state.historyCount), style = MaterialTheme.typography.bodyMedium)
            }
        }

        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.privacy_history_names), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.historyNames, onCheckedChange = vm::setHistoryNames)
                }
                Text(stringResource(R.string.privacy_history_names_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        TextButton(enabled = state.historyCount > 0, onClick = vm::clearHistory) {
            Text(stringResource(R.string.history_clear))
        }
    }
}

@StringRes
private fun permissionRes(name: String): Int? = when (name) {
    "android.permission.MANAGE_EXTERNAL_STORAGE" -> R.string.perm_manage_storage
    "android.permission.READ_EXTERNAL_STORAGE" -> R.string.perm_read_storage
    "android.permission.WRITE_EXTERNAL_STORAGE" -> R.string.perm_write_storage
    "android.permission.QUERY_ALL_PACKAGES" -> R.string.perm_query_packages
    "android.permission.REQUEST_DELETE_PACKAGES" -> R.string.perm_delete_packages
    "android.permission.REQUEST_INSTALL_PACKAGES" -> R.string.perm_install_packages
    else -> null
}
