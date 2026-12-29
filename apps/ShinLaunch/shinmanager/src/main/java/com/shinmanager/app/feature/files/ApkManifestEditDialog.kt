package com.shinmanager.app.feature.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shinmanager.app.R

@Composable
internal fun ApkManifestEditDialog(state: ApkManifestEditUiState, vm: FilesViewModel) {
    AlertDialog(
        onDismissRequest = { if (!state.running) vm.closeApkManifestEditor() },
        title = { Text(stringResource(R.string.apk_edit_title)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(state.source.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${stringResource(R.string.app_package)}: ${state.packageName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OutlinedTextField(
                    value = state.appLabel,
                    onValueChange = { value -> vm.updateApkManifestEdit { it.copy(appLabel = value) } },
                    label = { Text(stringResource(R.string.apk_edit_label)) },
                    singleLine = true,
                    enabled = !state.running,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.versionName,
                    onValueChange = { value -> vm.updateApkManifestEdit { it.copy(versionName = value) } },
                    label = { Text(stringResource(R.string.apk_edit_version)) },
                    singleLine = true,
                    enabled = !state.running,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        ToggleRow(
                            label = stringResource(R.string.apk_edit_debuggable),
                            checked = state.debuggable,
                            enabled = !state.running,
                            onCheckedChange = { value -> vm.updateApkManifestEdit { it.copy(debuggable = value) } },
                        )
                        ToggleRow(
                            label = stringResource(R.string.apk_edit_allow_backup),
                            checked = state.allowBackup,
                            enabled = !state.running,
                            onCheckedChange = { value -> vm.updateApkManifestEdit { it.copy(allowBackup = value) } },
                        )
                        ToggleRow(
                            label = stringResource(R.string.apk_edit_cleartext),
                            checked = state.usesCleartextTraffic,
                            enabled = !state.running,
                            onCheckedChange = { value -> vm.updateApkManifestEdit { it.copy(usesCleartextTraffic = value) } },
                        )
                    }
                }
                Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(14.dp)) {
                    Text(
                        stringResource(R.string.apk_edit_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                if (state.running) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.apk_edit_working), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !state.running, onClick = vm::saveApkManifestEdit) {
                Text(stringResource(R.string.text_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !state.running, onClick = vm::closeApkManifestEditor) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
