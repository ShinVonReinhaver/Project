package com.shinmanager.app.feature.files

import android.net.Uri
import com.shinmanager.app.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Small UTF-8 editor for SAF documents; file content is never converted to a filesystem path. */
@Composable
fun SafTextEditorDialog(
    uri: Uri,
    displayName: String,
    repository: SafStorageRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var content by remember(uri) { mutableStateOf("") }
    var originalContent by remember(uri) { mutableStateOf("") }
    var showDiscardConfirmation by remember(uri) { mutableStateOf(false) }
    var loading by remember(uri) { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var loadError by remember(uri) { mutableStateOf<String?>(null) }
    var saveError by remember(uri) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(uri) {
        loading = true
        loadError = null
        val result = withContext(Dispatchers.IO) {
            runCatching { repository.openInput(uri).use { readUtf8Bounded(it) } }
        }
        result.onSuccess {
            content = it
            originalContent = it
        }.onFailure { loadError = "Tidak dapat membaca file: ${it.message.orEmpty()}" }
        loading = false
    }

    val requestDismiss = {
        if (!saving) {
            if (content != originalContent) showDiscardConfirmation = true else onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = requestDismiss,
        title = { Text("Edit dokumen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    loading -> Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator()
                            Text("Membaca dokumen…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    loadError != null -> Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            loadError.orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    else -> OutlinedTextField(
                        value = content,
                        onValueChange = {
                            content = it
                            saveError = null
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 420.dp),
                        label = { Text("UTF-8 (maks. 2 MiB)") },
                        minLines = 8,
                        maxLines = 18,
                        shape = RoundedCornerShape(14.dp),
                    )
                }
                saveError?.let {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                        Text(it, modifier = Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (saving) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                        Text("Menyimpan perubahan…", modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !loading && !saving && loadError == null, onClick = {
                val bytes = content.toByteArray(Charsets.UTF_8)
                if (bytes.size > DEFAULT_MAX_TEXT_BYTES) {
                    saveError = "Teks melebihi batas editor 2 MiB"
                } else {
                    saving = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { repository.openOutput(uri).use { it.write(bytes) } }
                        }
                        saving = false
                        result.onSuccess { onSaved() }
                            .onFailure { saveError = "Gagal menyimpan file: ${it.message.orEmpty()}" }
                    }
                }
            }) { Text(if (saving) "Menyimpan…" else "Simpan") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = requestDismiss) { Text("Tutup") } },
    )

    if (showDiscardConfirmation) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirmation = false },
            title = { Text(androidx.compose.ui.res.stringResource(R.string.discard_title)) },
            text = { Text(androidx.compose.ui.res.stringResource(R.string.discard_body)) },
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text(androidx.compose.ui.res.stringResource(R.string.discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirmation = false }) {
                    Text(androidx.compose.ui.res.stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
