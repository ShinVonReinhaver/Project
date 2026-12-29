package id.shinlaunch.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import id.shinlaunch.access.ShizukuAccessMonitor
import id.shinlaunch.access.ShizukuStatus
import id.shinlaunch.tools.decodeBase64Utf8
import id.shinlaunch.tools.encodeBase64Utf8
import id.shinlaunch.tools.formatJsonDocument
import id.shinlaunch.tools.generateSecurePassword
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt

private enum class ToolTab(val title: String) {
    PERCENT("Persentase"), TEXT("Analisis teks"), PASSWORD("Kata sandi"), JSON("JSON"), BASE64("Base64"), SHIZUKU("Shizuku")
}

/** Hub utilitas native ShinOS: bekerja lokal, tanpa WebView atau koneksi jaringan. */
@Composable
fun ShinToolsHub(onDismiss: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(ToolTab.PERCENT.name) }
    val selected = ToolTab.valueOf(tab)
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("ShinTools", style = MaterialTheme.typography.headlineSmall)
                        Text("Utilitas cepat • diproses di perangkat", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onDismiss) { Text("Tutup") }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ToolTab.values().forEach { item ->
                        FilterChip(
                            selected = selected == item,
                            onClick = { tab = item.name },
                            label = { Text(item.title, maxLines = 1) },
                        )
                    }
                }
                when (selected) {
                    ToolTab.PERCENT -> PercentTool()
                    ToolTab.TEXT -> TextAnalysisTool()
                    ToolTab.PASSWORD -> PasswordTool()
                    ToolTab.JSON -> JsonTool()
                    ToolTab.BASE64 -> Base64Tool()
                    ToolTab.SHIZUKU -> ShizukuTool()
                }
                Text(
                    "Privasi: input tidak dikirim ke server dan tidak disimpan otomatis.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PercentTool() {
    var amount by rememberSaveable { mutableStateOf("100000") }
    var percent by rememberSaveable { mutableStateOf("15") }
    val base = amount.toDoubleOrNull()
    val rate = percent.toDoubleOrNull()
    val result = if (base != null && rate != null) base * rate / 100.0 else null
    val clipboard = LocalClipboardManager.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Hitung persentase", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Nilai awal") }, singleLine = true)
        OutlinedTextField(percent, { percent = it }, Modifier.fillMaxWidth(), label = { Text("Persentase (%)") }, singleLine = true)
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Hasil persentase", style = MaterialTheme.typography.labelMedium)
                Text(result?.let { "%,.2f".format(it) } ?: "Masukkan angka yang valid", style = MaterialTheme.typography.headlineSmall)
                if (result != null) Text("Total setelah ditambahkan: %,.2f".format(base!! + result))
            }
        }
        if (result != null) OutlinedButton(onClick = { clipboard.setText(AnnotatedString(result.toString())) }) {
            Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("Salin hasil")
        }
    }
}

@Composable
private fun TextAnalysisTool() {
    var value by remember { mutableStateOf("") }
    val words = remember(value) { Regex("\\S+").findAll(value).count() }
    val lines = remember(value) { if (value.isEmpty()) 0 else value.count { it == '\n' } + 1 }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Analisis teks", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp), label = { Text("Tempel atau ketik teks") })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Karakter", value.length.toString(), Modifier.weight(1f))
            StatTile("Kata", words.toString(), Modifier.weight(1f))
            StatTile("Baris", lines.toString(), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PasswordTool() {
    var length by rememberSaveable { mutableIntStateOf(18) }
    // Password output is deliberately not saveable: it must not enter the saved-instance-state Bundle.
    var generated by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Generator kata sandi", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Panjang")
            Text("$length karakter", color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = length.toFloat(), onValueChange = { length = it.roundToInt() }, valueRange = 8f..48f, steps = 39)
        OutlinedButton(
            onClick = { generated = generateSecurePassword(length) },
            modifier = Modifier.fillMaxWidth(),
        ) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(8.dp)); Text("Buat kata sandi") }
        if (generated.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp)) {
                Text(generated, Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(generated)) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("Salin kata sandi")
            }
        }
    }
}

@Composable
private fun JsonTool() {
    var source by remember { mutableStateOf("") }
    var formatted by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("JSON formatter & validator", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(source, { source = it; error = ""; formatted = "" },
            Modifier.fillMaxWidth().heightIn(min = 130.dp), label = { Text("Tempel JSON") }, minLines = 4)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                try {
                    require(source.isNotBlank()) { "JSON masih kosong." }
                    formatted = formatJsonDocument(source)
                    error = ""
                } catch (e: Exception) {
                    error = e.message ?: "Format JSON tidak valid."
                    formatted = ""
                }
            }) { Text("Format & validasi") }
            OutlinedButton(onClick = { source = ""; formatted = ""; error = "" }) { Text("Bersihkan") }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (formatted.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
                Text(formatted, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(formatted)) }) {
                Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("Salin JSON")
            }
        }
    }
}

@Composable
private fun Base64Tool() {
    var source by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Encoder & decoder Base64", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(source, { source = it; result = ""; error = "" },
            Modifier.fillMaxWidth().heightIn(min = 110.dp), label = { Text("Teks atau Base64") }, minLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                result = encodeBase64Utf8(source)
                error = ""
            }, enabled = source.isNotEmpty()) { Text("Encode") }
            OutlinedButton(onClick = {
                try {
                    result = decodeBase64Utf8(source)
                    error = ""
                } catch (decodeError: IllegalArgumentException) {
                    result = ""
                    error = decodeError.message ?: "Input Base64 tidak valid."
                }
            }, enabled = source.isNotBlank()) { Text("Decode") }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (result.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp)) {
                Text(result, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(result)) }) {
                Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("Salin hasil")
            }
        }
    }
}


/**
 * Panel UI untuk status akses. Semua interaksi Shizuku berada di ShinAccess,
 * bukan tersebar di composable.
 */
@Composable
private fun ShizukuTool() {
    val context = LocalContext.current
    val monitor = remember { ShizukuAccessMonitor() }
    val state by monitor.state.collectAsState()

    DisposableEffect(monitor) {
        monitor.start()
        onDispose { monitor.close() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Bantuan Shizuku / Sui", style = MaterialTheme.typography.titleMedium)
        Text(
            state.status.label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.status == ShizukuStatus.AUTHORIZED)
                MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = { monitor.refresh() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Perbarui status")
        }

        when (state.status) {
            ShizukuStatus.PERMISSION_REQUIRED -> {
                Button(
                    onClick = { monitor.requestPermission() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Minta izin Shizuku") }
            }
            ShizukuStatus.DISCONNECTED,
            ShizukuStatus.SERVER_OUTDATED -> {
                Text(
                    "Pasang dan jalankan Shizuku atau Sui secara terpisah. Pada mode ADB, server perlu dijalankan kembali setelah reboot.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Panduan dan unduhan Shizuku") }
            }
            ShizukuStatus.AUTHORIZED -> {
                Text("Izin ShinOS diberikan. Belum ada operasi sistem istimewa yang diaktifkan.", style = MaterialTheme.typography.bodySmall)
            }
        }

        if (state.detail.isNotBlank()) {
            Text(state.detail, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "Catatan: status izin mengikuti API Shizuku. API menyimpan cache izin yang pernah diberikan; pencabutan dari luar ShinOS mungkin baru tercermin setelah proses aplikasi dimulai ulang. ShinOS tidak menjalankan shell atau mengubah sistem dari panel ini.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
