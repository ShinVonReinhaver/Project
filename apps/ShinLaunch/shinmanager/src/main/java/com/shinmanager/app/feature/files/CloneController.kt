package com.shinmanager.app.feature.files

import com.shinmanager.app.R
import com.shinmanager.app.feature.files.domain.ActivityType
import com.shinmanager.app.feature.files.domain.ApkCloner
import com.shinmanager.app.feature.files.domain.ApkSetCloner
import com.shinmanager.app.feature.files.domain.ApkSetInspection
import com.shinmanager.app.feature.files.domain.AppDetails
import com.shinmanager.app.feature.files.domain.CloneKeyStore
import com.shinmanager.app.feature.files.domain.CloneProblem
import com.shinmanager.app.feature.files.domain.CloneRequest
import com.shinmanager.app.feature.files.domain.CloneResult
import com.shinmanager.app.feature.files.domain.CloneSetRequest
import com.shinmanager.app.feature.files.domain.CloneSetCloneResult
import com.shinmanager.app.feature.files.domain.ApkSetCloneProblem
import com.shinmanager.app.feature.files.domain.ApkSetInspector
import com.shinmanager.app.feature.files.domain.PackageNames
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Kloning APK tunggal dan satu set base + split secara offline. */
internal class CloneController(
    private val scope: CoroutineScope,
    private val _state: MutableStateFlow<FilesUiState>,
    private val storage: StorageAccess,
    private val selectedFiles: () -> List<File>,
    private val activePane: () -> PaneState?,
    private val record: (ActivityType, Boolean, Int, String) -> Unit,
    private val reloadAll: () -> Unit,
) {

    fun openCloneForSelectedApk() {
        val sources = selectedFiles().takeIf { files ->
            files.isNotEmpty() && files.all { it.extension.equals("apk", ignoreCase = true) }
        } ?: return
        val outDir = activePane()?.path ?: return
        startClone(sources, outDir, null)
    }

    fun openCloneForInstalled(details: AppDetails) {
        val sources = details.sourcePaths.map(::File)
        val outDir = _state.value.tools?.root ?: activePane()?.path ?: return
        startClone(sources, outDir, details.entry.label)
    }

    fun updateClone(transform: (CloneUiState) -> CloneUiState) {
        _state.update { s -> s.clone?.let { s.copy(clone = transform(it)) } ?: s }
    }

    fun closeClone() {
        _state.update { it.copy(clone = null) }
    }

    fun runClone() {
        val c = _state.value.clone ?: return
        if (c.running || !PackageNames.isValid(c.newPackage) || c.newPackage == c.oldPackage) return
        updateClone { it.copy(running = true) }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val key = CloneKeyStore(storage.cloneKeyDirectory()).loadOrCreate()
                    if (c.sourceFiles.size == 1) {
                        ApkCloner.clone(CloneRequest(c.sourceFiles.single(), c.outDir, c.newPackage, c.label), key)
                    } else {
                        ApkSetCloner.clone(CloneSetRequest(c.sourceFiles, c.outDir, c.newPackage, c.label), key)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (c.sourceFiles.size == 1) {
                        CloneResult.Failed(CloneProblem.IO_ERROR, error.message ?: error.javaClass.simpleName)
                    } else {
                        CloneSetCloneResult.Failed(
                            ApkSetCloneProblem.IO_ERROR,
                            error.message ?: error.javaClass.simpleName,
                        )
                    }
                }
            }
            val succeeded = when (result) {
                is CloneResult.Ok, is CloneSetCloneResult.Ok -> true
                else -> false
            }
            val outputCount = when (result) {
                is CloneResult.Ok -> 1
                is CloneSetCloneResult.Ok -> result.files.size
                else -> 0
            }
            record(ActivityType.APK_CLONE, succeeded, outputCount, c.newPackage)
            val message = when (result) {
                is CloneResult.Ok -> UiMessage(
                    R.string.msg_clone_done,
                    listOf(result.file.name),
                    installPath = result.file.absolutePath,
                )
                is CloneResult.Failed -> UiMessage(R.string.msg_clone_failed, cloneProblem = result.problem)
                is CloneSetCloneResult.Ok -> UiMessage(
                    R.string.msg_clone_set_done,
                    listOf(result.directory.name, result.files.size),
                    installSetDirectory = result.directory.absolutePath,
                )
                is CloneSetCloneResult.Failed -> UiMessage(R.string.msg_clone_failed)
                else -> UiMessage(R.string.msg_clone_failed)
            }
            _state.update { it.copy(clone = null, message = message) }
            reloadAll()
        }
    }

    private fun startClone(sources: List<File>, outDir: File, labelHint: String?) {
        if (sources.isEmpty()) {
            _state.update { it.copy(message = UiMessage(R.string.clone_not_apk)) }
            return
        }
        scope.launch {
            val inspection = withContext(Dispatchers.IO) { ApkSetInspector.inspect(sources) }
            when (inspection) {
                is ApkSetInspection.Invalid -> {
                    _state.update { it.copy(message = UiMessage(R.string.msg_clone_failed)) }
                }
                is ApkSetInspection.Valid -> {
                    val packageName = inspection.apkSet.packageName
                    val label = (labelHint ?: packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }) + " Clone"
                    _state.update {
                        it.copy(
                            clone = CloneUiState(
                                sourceFiles = inspection.apkSet.files,
                                outDir = outDir,
                                oldPackage = packageName,
                                newPackage = "$packageName.clone",
                                label = label,
                            ),
                        )
                    }
                }
            }
        }
    }
}
