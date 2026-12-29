package com.shinmanager.app.feature.files

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shinmanager.app.R
import com.shinmanager.app.feature.files.domain.AdvancedArchiveEngine
import com.shinmanager.app.feature.files.domain.AdvancedArchiveFormat
import com.shinmanager.app.feature.files.domain.AppliedRename
import com.shinmanager.app.feature.files.domain.ApkSignRequest
import com.shinmanager.app.feature.files.domain.ApkSigner
import com.shinmanager.app.feature.files.domain.ApkSignResult
import com.shinmanager.app.feature.files.domain.ApkSetSigner
import com.shinmanager.app.feature.files.domain.ApkSetSignResult
import com.shinmanager.app.feature.files.domain.CloneKeyStore
import com.shinmanager.app.feature.files.domain.EncryptedZipEngine
import com.shinmanager.app.feature.files.domain.HexEditor
import com.shinmanager.app.feature.files.domain.HexEditResult
import com.shinmanager.app.core.datastore.SettingsRepository
import com.shinmanager.app.feature.files.domain.ActivityEntry
import com.shinmanager.app.feature.files.domain.ActivityType
import com.shinmanager.app.feature.system.ActivityLogRepository
import com.shinmanager.app.feature.files.domain.CloneProblem
import com.shinmanager.app.feature.files.domain.AppDetails
import com.shinmanager.app.feature.files.domain.ArchiveProblem
import com.shinmanager.app.feature.files.domain.RenamePlanItem
import com.shinmanager.app.feature.files.domain.RenameSpec
import com.shinmanager.app.feature.files.domain.ChecksumAlgorithm
import com.shinmanager.app.feature.files.domain.Checksums
import com.shinmanager.app.feature.files.domain.ConflictPolicy
import com.shinmanager.app.feature.files.domain.FailureReason
import com.shinmanager.app.feature.files.domain.FileEntry
import com.shinmanager.app.feature.files.domain.FileLister
import com.shinmanager.app.feature.files.domain.FileOperations
import com.shinmanager.app.feature.files.domain.FolderStats
import com.shinmanager.app.feature.files.domain.FolderStatsCalculator
import com.shinmanager.app.feature.files.domain.ListFailure
import com.shinmanager.app.feature.files.domain.ListResult
import com.shinmanager.app.feature.files.domain.ArchiveReport
import com.shinmanager.app.feature.files.domain.OpReport
import com.shinmanager.app.feature.files.domain.OpResult
import com.shinmanager.app.feature.files.domain.SelectionLogic
import com.shinmanager.app.feature.files.domain.SortSpec
import com.shinmanager.app.feature.files.domain.ZipEngine
import com.shinmanager.app.feature.files.domain.TabSet
import com.shinmanager.app.feature.files.domain.TrashItem
import com.shinmanager.app.feature.files.domain.TrashStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PaneState(
    val path: File,
    val tabs: TabSet = TabSet(listOf(path.absolutePath)),
    val entries: List<FileEntry> = emptyList(),
    val selection: Set<String> = emptySet(),
    val loading: Boolean = false,
    val error: ListFailure? = null,
)

data class UiMessage(
    @StringRes val textRes: Int,
    val args: List<Any> = emptyList(),
    val detail: FailureReason? = null,
    /** Bila tidak kosong, banner menampilkan tombol Urungkan untuk memulihkan item sampah ini. */
    val undoIds: List<String> = emptyList(),
    val archiveProblem: ArchiveProblem? = null,
    val undoRenames: List<AppliedRename> = emptyList(),
    val cloneProblem: CloneProblem? = null,
    /** Bila diisi, banner menampilkan tombol Pasang untuk APK ini. */
    val installPath: String? = null,
    /** Folder berisi base + split APK yang harus dipasang dalam satu sesi. */
    val installSetDirectory: String? = null,
)

data class CloneUiState(
    val sourceFiles: List<File>,
    val outDir: File,
    val oldPackage: String,
    val newPackage: String,
    val label: String,
    val running: Boolean = false,
)

data class FileHashUiState(
    val source: File,
    val hashes: com.shinmanager.app.feature.files.domain.FileHashes? = null,
    val bytesRead: Long = 0,
    val loading: Boolean = true,
    val failed: Boolean = false,
)

data class ApkInfoUiState(
    val source: File,
    val metadata: com.shinmanager.app.feature.files.domain.ApkMetadata? = null,
    val loading: Boolean = true,
    val failed: Boolean = false,
)

data class ApkManifestEditUiState(
    val source: File,
    val outDir: File,
    val packageName: String,
    val appLabel: String,
    val versionName: String,
    val debuggable: Boolean,
    val allowBackup: Boolean,
    val usesCleartextTraffic: Boolean,
    val running: Boolean = false,
)

data class RenameUiState(
    val files: List<File>,
    val spec: RenameSpec = RenameSpec(),
    val plan: List<RenamePlanItem> = emptyList(),
)

data class TrashUiState(
    val items: List<TrashItem> = emptyList(),
    val loading: Boolean = true,
)

data class PropertiesState(
    val entry: FileEntry,
    val stats: FolderStats? = null,
    val statsFailed: Boolean = false,
    val computing: Boolean = false,
    val checksums: Map<ChecksumAlgorithm, String>? = null,
    val checksumsFailed: Boolean = false,
)

data class FilesUiState(
    val hasAccess: Boolean = false,
    val rootPath: String = "",
    val dualPane: Boolean = false,
    val activePane: Int = 0,
    val panes: List<PaneState> = emptyList(),
    val sort: SortSpec = SortSpec(),
    val showHidden: Boolean = false,
    val message: UiMessage? = null,
    val properties: PropertiesState? = null,
    val bookmarks: List<String> = emptyList(),
    val trash: TrashUiState? = null,
    val busy: Boolean = false,
    val viewer: ViewerState? = null,
    val tools: ToolsUiState? = null,
    val rename: RenameUiState? = null,
    val clone: CloneUiState? = null,
    val apkEdit: ApkManifestEditUiState? = null,
    val apkInfo: ApkInfoUiState? = null,
    val fileHashes: FileHashUiState? = null,
)

@HiltViewModel
class FilesViewModel @Inject constructor(
    private val storage: StorageAccess,
    private val bookmarkRepository: BookmarkRepository,
    private val appRepository: AppRepository,
    private val activityLog: ActivityLogRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private var includeNames = false

    private val _state = MutableStateFlow(FilesUiState())
    val state: StateFlow<FilesUiState> = _state.asStateFlow()

    private val trashStore by lazy { TrashStore(storage.trashDirectory()) }

    init {
        viewModelScope.launch { settingsRepository.historyNames.collect { includeNames = it } }
        viewModelScope.launch {
            bookmarkRepository.bookmarks.collect { list -> _state.update { it.copy(bookmarks = list) } }
        }
    }

    /** Dipanggil saat layar dibuka/dilanjutkan, termasuk setelah pengguna kembali dari Settings Android. */
    fun refreshAccess() {
        val granted = storage.hasAllFilesAccess()
        val current = _state.value
        if (granted && current.panes.isEmpty()) {
            val root = storage.rootDirectory()
            _state.update {
                it.copy(
                    hasAccess = true,
                    rootPath = root.absolutePath,
                    panes = listOf(PaneState(root), PaneState(root)),
                )
            }
            reloadAll()
        } else if (granted != current.hasAccess) {
            _state.update { it.copy(hasAccess = granted) }
            if (granted) reloadAll()
        } else if (granted) {
            reloadAll()
        }
    }

    // ---- navigasi dan tampilan ----

    fun openDirectory(index: Int, dir: File) {
        updatePane(index) {
            it.copy(path = dir, tabs = it.tabs.navigate(dir.absolutePath), selection = emptySet(), error = null)
        }
        setActive(index)
        load(index)
    }

    fun navigateUp(index: Int) {
        val pane = _state.value.panes.getOrNull(index) ?: return
        val parent = pane.path.parentFile ?: return
        if (pane.path.absolutePath == _state.value.rootPath) return
        openDirectory(index, parent)
    }

    fun toggleSelect(index: Int, path: String) {
        setActive(index)
        updatePane(index) {
            it.copy(selection = if (path in it.selection) it.selection - path else it.selection + path)
        }
    }

    fun setActive(index: Int) {
        _state.update { if (index in it.panes.indices) it.copy(activePane = index) else it }
    }

    fun toggleDual() {
        _state.update { it.copy(dualPane = !it.dualPane, activePane = 0) }
    }

    fun setSort(sort: SortSpec) {
        _state.update { it.copy(sort = sort) }
        reloadAll()
    }

    fun toggleHidden() {
        _state.update { it.copy(showHidden = !it.showHidden) }
        reloadAll()
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    fun postMessage(message: UiMessage) {
        _state.update { it.copy(message = message) }
    }

    // ---- seleksi ----

    fun selectAll() {
        val pane = activePane() ?: return
        val all = SelectionLogic.selectAll(pane.entries)
        updatePane(_state.value.activePane) { it.copy(selection = all) }
    }

    fun invertSelection() {
        val pane = activePane() ?: return
        val inverted = SelectionLogic.invert(pane.entries, pane.selection)
        updatePane(_state.value.activePane) { it.copy(selection = inverted) }
    }

    fun clearSelection() {
        updatePane(_state.value.activePane) { it.copy(selection = emptySet()) }
    }

    // ---- properti dan checksum ----

    private var propertiesJob: Job? = null

    fun showProperties() {
        val pane = activePane() ?: return
        val entry = pane.entries.filter { it.path in pane.selection }.singleOrNull() ?: return
        propertiesJob?.cancel()
        _state.update { it.copy(properties = PropertiesState(entry)) }
        if (entry.isDirectory) {
            propertiesJob = viewModelScope.launch {
                val stats = withContext(Dispatchers.IO) {
                    FolderStatsCalculator.compute(entry.file) { isActive }
                }
                updateProperties(entry.path) { it.copy(stats = stats, statsFailed = stats == null) }
            }
        }
    }

    fun computeChecksums() {
        val current = _state.value.properties ?: return
        if (current.entry.isDirectory || current.computing) return
        val entry = current.entry
        updateProperties(entry.path) { it.copy(computing = true, checksumsFailed = false) }
        propertiesJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { Checksums.compute(entry.file) { isActive } }
            updateProperties(entry.path) {
                it.copy(computing = false, checksums = result, checksumsFailed = result == null)
            }
        }
    }

    fun closeProperties() {
        propertiesJob?.cancel()
        _state.update { it.copy(properties = null) }
    }

    private fun updateProperties(path: String, transform: (PropertiesState) -> PropertiesState) {
        _state.update { s ->
            val p = s.properties
            if (p != null && p.entry.path == path) s.copy(properties = transform(p)) else s
        }
    }

    // ---- tab ----

    fun selectTab(index: Int, tab: Int) {
        val pane = _state.value.panes.getOrNull(index) ?: return
        if (tab == pane.tabs.active) return
        switchTabs(index, pane.tabs.select(tab))
    }

    fun openNewTab(index: Int, dir: File? = null) {
        val pane = _state.value.panes.getOrNull(index) ?: return
        switchTabs(index, pane.tabs.openNew(dir?.absolutePath ?: pane.tabs.current))
    }

    fun closeTab(index: Int, tab: Int) {
        val pane = _state.value.panes.getOrNull(index) ?: return
        switchTabs(index, pane.tabs.close(tab))
    }

    fun reopenClosedTab(index: Int) {
        val pane = _state.value.panes.getOrNull(index) ?: return
        switchTabs(index, pane.tabs.reopenClosed())
    }

    /** Membuka satu folder terpilih di tab baru pada pane aktif. */
    fun openSelectedFolderInNewTab() {
        val s = _state.value
        val pane = activePane() ?: return
        val folder = pane.entries.filter { it.path in pane.selection }.singleOrNull()?.takeIf { it.isDirectory } ?: return
        openNewTab(s.activePane, folder.file)
    }

    private fun switchTabs(index: Int, tabs: TabSet) {
        updatePane(index) { it.copy(tabs = tabs, path = File(tabs.current), selection = emptySet(), error = null) }
        setActive(index)
        load(index)
    }

    // ---- arsip ZIP ----

    fun compressSelected() {
        val files = selectedFiles()
        val parent = activePane()?.path ?: return
        if (files.isEmpty()) return
        runOp {
            val base = if (files.size == 1) files[0].name else "Archive"
            val out = FileOperations.uniqueTarget(parent, "$base.zip", false)
                ?: return@runOp UiMessage(R.string.msg_failed, detail = FailureReason.IO_ERROR)
            val report = ZipEngine.create(files, out)
            record(ActivityType.ZIP_CREATE, report.aborted == null && report.issues.isEmpty(), report.files, out.name)
            archiveMessage(report, out.name)
        }
    }

    fun compressSelectedAdvanced(format: AdvancedArchiveFormat) {
        val files = selectedFiles()
        val parent = activePane()?.path ?: return
        if (files.isEmpty()) return
        runOp {
            val base = if (files.size == 1) files.single().name else "Archive"
            val extension = when (format) {
                AdvancedArchiveFormat.TAR -> "tar"
                AdvancedArchiveFormat.TAR_GZ -> "tar.gz"
                AdvancedArchiveFormat.SEVEN_ZIP -> "7z"
            }
            val out = FileOperations.uniqueTarget(parent, "$base.$extension", false)
                ?: return@runOp UiMessage(R.string.msg_failed, detail = FailureReason.IO_ERROR)
            val report = AdvancedArchiveEngine.create(files, out, format)
            record(ActivityType.ARCHIVE_CREATE, report.aborted == null && report.issues.isEmpty(), report.files, out.name)
            archiveMessage(report, out.name)
        }
    }

    fun backupSelectedFiles() {
        val files = selectedFiles()
        val parent = activePane()?.path ?: return
        if (files.isEmpty()) return
        runOp {
            val name = "ShinManager-backup-${System.currentTimeMillis()}.tar.gz"
            val out = FileOperations.uniqueTarget(parent, name, false)
                ?: return@runOp UiMessage(R.string.msg_failed, detail = FailureReason.IO_ERROR)
            val report = AdvancedArchiveEngine.create(files, out, AdvancedArchiveFormat.TAR_GZ)
            record(ActivityType.FILE_BACKUP, report.aborted == null && report.issues.isEmpty(), report.files, out.name)
            archiveMessage(report, out.name)
        }
    }

    fun compressSelectedEncryptedZip(password: CharArray) {
        val files = selectedFiles()
        val parent = activePane()?.path ?: run { password.fill(0.toChar()); return }
        if (files.isEmpty()) {
            password.fill(0.toChar())
            return
        }
        runOp {
            val base = if (files.size == 1) files.single().nameWithoutExtension else "Archive"
            val out = FileOperations.uniqueTarget(parent, "$base.secure.zip", false)
            if (out == null) {
                password.fill(0.toChar())
                UiMessage(R.string.msg_failed, detail = FailureReason.IO_ERROR)
            } else {
                val report = EncryptedZipEngine.create(files, out, password)
                record(ActivityType.ARCHIVE_CREATE, report.aborted == null && report.issues.isEmpty(), report.files, out.name)
                archiveMessage(report, out.name)
            }
        }
    }

    fun extractSelected(password: CharArray? = null) {
        val archive = selectedFiles().singleOrNull()?.takeIf { it.isExtractableArchive() } ?: run { password?.fill(0.toChar()); return }
        val parent = activePane()?.path ?: run { password?.fill(0.toChar()); return }
        runOp {
            try {
                val dest = FileOperations.uniqueTarget(parent, archive.nameWithoutExtension.ifBlank { "Extracted" }, true)
                if (dest == null || !dest.mkdir()) {
                    UiMessage(R.string.msg_failed, detail = FailureReason.IO_ERROR)
                } else {
                    val advanced = archive.isAdvancedArchive()
                    val report = if (advanced) {
                        AdvancedArchiveEngine.extract(archive, dest, password = password)
                    } else {
                        ZipEngine.extract(archive, dest)
                    }
                    if (report.aborted != null) dest.delete()
                    val type = if (advanced) ActivityType.ARCHIVE_EXTRACT else ActivityType.ZIP_EXTRACT
                    record(type, report.aborted == null && report.issues.isEmpty(), report.files, dest.name)
                    archiveMessage(report, dest.name)
                }
            } finally {
                password?.fill(0.toChar())
            }
        }
    }

    private fun archiveMessage(report: ArchiveReport, name: String): UiMessage = when {
        report.aborted != null -> UiMessage(R.string.msg_archive_failed, archiveProblem = report.aborted)
        report.issues.isEmpty() ->
            UiMessage(R.string.msg_archive_done, listOf(report.files, report.folders, name))
        else -> UiMessage(
            R.string.msg_archive_issues,
            listOf(report.files, report.issues.size, name),
            archiveProblem = report.issues.first().problem,
        )
    }

    private fun File.isZipLike(): Boolean = extension.lowercase() in ZIP_EXTENSIONS

    private fun File.isAdvancedArchive(): Boolean =
        extension.equals("7z", true) || extension.equals("rar", true) || extension.equals("tar", true) ||
            name.endsWith(".tar.gz", true) || extension.equals("tgz", true)

    private fun File.isExtractableArchive(): Boolean =
        isZipLike() || isAdvancedArchive()

    // ---- operasi file pada pane aktif ----

    fun createFolder(name: String) {
        val parent = activePane()?.path ?: return
        runOp {
            when (val result = FileOperations.createFolder(parent, name)) {
                is OpResult.Ok -> {
                    record(ActivityType.CREATE_FOLDER, true, 1, result.file.name)
                    UiMessage(R.string.msg_folder_created, listOf(result.file.name))
                }
                is OpResult.Failed -> UiMessage(R.string.msg_failed, detail = result.reason)
            }
        }
    }

    fun renameSelected(newName: String) {
        val file = selectedFiles().singleOrNull() ?: return
        runOp {
            when (val result = FileOperations.rename(file, newName)) {
                is OpResult.Ok -> {
                    record(ActivityType.RENAME, true, 1, result.file.name)
                    UiMessage(R.string.msg_done, listOf(1))
                }
                is OpResult.Failed -> UiMessage(R.string.msg_failed, detail = result.reason)
            }
        }
    }

    /** Hapus aman: pindah ke sampah internal, bisa diurungkan. */
    fun trashSelected() {
        val files = selectedFiles()
        if (files.isEmpty()) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { trashStore.moveToTrash(files) }
            val ids = result.trashed.map { it.id }
            record(ActivityType.TRASH, result.failures.isEmpty(), result.trashed.size, files.singleOrNull()?.name.orEmpty())
            val message = if (result.failures.isEmpty()) {
                UiMessage(R.string.msg_trashed, listOf(result.trashed.size), undoIds = ids)
            } else {
                UiMessage(
                    R.string.msg_trash_summary,
                    listOf(result.trashed.size, result.failures.size),
                    result.failures.first().reason,
                    undoIds = ids,
                )
            }
            _state.update { it.copy(message = message) }
            reloadAll()
        }
    }

    fun undoTrash(ids: List<String>) {
        runOp { reportMessage(trashStore.restore(ids), ActivityType.RESTORE) }
    }

    /** Hapus permanen (tanpa sampah). UI wajib meminta konfirmasi sebelum memanggil ini. */
    fun deleteSelected() {
        val files = selectedFiles()
        if (files.isEmpty()) return
        runOp { reportMessage(FileOperations.delete(files), ActivityType.DELETE) }
    }

    fun transferSelected(move: Boolean, policy: ConflictPolicy) {
        val s = _state.value
        if (!s.dualPane) return
        val files = selectedFiles()
        val destination = s.panes.getOrNull(1 - s.activePane)?.path ?: return
        if (files.isEmpty()) return
        runOp {
            val report = if (move) {
                FileOperations.move(files, destination, policy)
            } else {
                FileOperations.copy(files, destination, policy)
            }
            reportMessage(report, if (move) ActivityType.MOVE else ActivityType.COPY, destination.name)
        }
    }

    // ---- panel sampah ----

    // ---- panel sampah: didelegasikan ke TrashController ----

    private val trashPanel = TrashController(
        viewModelScope, _state, { trashStore }, { report, type -> reportMessage(report, type) }, ::reloadAll,
    )

    fun openTrash() = trashPanel.openTrash()
    fun closeTrash() = trashPanel.closeTrash()
    fun restoreFromTrash(ids: List<String>) = trashPanel.restoreFromTrash(ids)
    fun purgeFromTrash(ids: List<String>) = trashPanel.purgeFromTrash(ids)
    fun emptyTrash() = trashPanel.emptyTrash()

    // ---- bookmark ----

    fun addBookmark() {
        val path = activePane()?.path?.absolutePath ?: return
        viewModelScope.launch {
            bookmarkRepository.add(path)
            _state.update { it.copy(message = UiMessage(R.string.msg_bookmark_added)) }
        }
    }

    fun removeBookmark(path: String) {
        viewModelScope.launch { bookmarkRepository.remove(path) }
    }

    fun openBookmark(path: String) {
        viewModelScope.launch {
            val exists = withContext(Dispatchers.IO) { File(path).isDirectory }
            if (exists) {
                openDirectory(_state.value.activePane, File(path))
            } else {
                _state.update { it.copy(message = UiMessage(R.string.msg_bookmark_missing)) }
            }
        }
    }

    // ---- alat dan pengelola aplikasi: didelegasikan ke controller ----

    private val toolPanel = ToolsController(
        viewModelScope, _state, { trashStore }, ::activePane,
        { index, dir -> openDirectory(index, dir) }, ::record, ::reloadAll,
    )
    private val apps = AppsController(
        viewModelScope, _state, appRepository,
        { report, type, detail -> reportMessage(report, type, detail) },
    )

    fun openTools() = toolPanel.openTools()
    fun runCompare() = toolPanel.runCompare()
    fun closeTools() = toolPanel.closeTools()
    fun updateTools(transform: (ToolsUiState) -> ToolsUiState) = toolPanel.updateTools(transform)
    fun cancelTool() = toolPanel.cancelTool()
    fun runSearch() = toolPanel.runSearch()
    fun runStorageAnalysis() = toolPanel.runStorageAnalysis()
    fun runDuplicateScan() = toolPanel.runDuplicateScan()
    fun toggleDuplicate(path: String) = toolPanel.toggleDuplicate(path)
    fun selectDuplicateExtras() = toolPanel.selectDuplicateExtras()
    fun clearDuplicateSelection() = toolPanel.clearDuplicateSelection()
    fun trashSelectedDuplicates() = toolPanel.trashSelectedDuplicates()
    fun revealInPane(file: File) = toolPanel.revealInPane(file)

    fun ensureAppsLoaded() = apps.ensureAppsLoaded()
    fun showAppDetails(packageName: String) = apps.showAppDetails(packageName)
    fun closeAppDetails() = apps.closeAppDetails()
    fun exportApk(packageName: String) = apps.exportApk(packageName)

    // ---- penampil, ganti nama massal, kloning: didelegasikan ke controller ----

    private val viewers = ViewerController(viewModelScope, _state, ::record, ::reloadAll)
    private val renamer = BatchRenameController(viewModelScope, _state, ::selectedFiles, ::runOp, ::record, ::reloadAll)
    private val cloner = CloneController(viewModelScope, _state, storage, ::selectedFiles, ::activePane, ::record, ::reloadAll)
    private val apkEditor = ApkEditorController(viewModelScope, _state, storage, ::reloadAll)
    private val apkInfoController = ApkInfoController(viewModelScope, _state)
    private val fileHashController = FileHashController(viewModelScope, _state)

    fun openViewer(kind: ViewerKind, file: File) = viewers.openViewer(kind, file)
    fun patchHex(file: File, offset: Long, hex: String) {
        runOp {
            when (val result = HexEditor.patch(file, offset, hex)) {
                is HexEditResult.Ok -> {
                    record(ActivityType.HEX_EDIT, true, result.bytesWritten, file.name)
                    UiMessage(R.string.hex_edit_done, listOf(result.bytesWritten))
                }
                is HexEditResult.Failed -> UiMessage(R.string.hex_edit_failed)
            }
        }
    }
    fun onTextChange(text: String) = viewers.onTextChange(text)
    fun saveText(force: Boolean = false) = viewers.saveText(force)
    fun switchTextToUtf8() = viewers.switchTextToUtf8()
    fun hexPage(delta: Int) = viewers.hexPage(delta)
    fun pdfPage(delta: Int) = viewers.pdfPage(delta)
    fun selectDatabaseTable(tableName: String) = viewers.selectDatabaseTable(tableName)
    fun onDatabaseQueryChange(value: String) = viewers.onDatabaseQueryChange(value)
    fun runDatabaseQuery() = viewers.runDatabaseQuery()
    fun onDexSearchChange(value: String) = viewers.onDexSearchChange(value)
    fun requestCloseViewer() = viewers.requestCloseViewer()
    fun dismissDiscard() = viewers.dismissDiscard()
    fun closeViewer() = viewers.closeViewer()

    fun openBatchRename() = renamer.openBatchRename()
    fun updateRenameSpec(transform: (RenameSpec) -> RenameSpec) = renamer.updateRenameSpec(transform)
    fun closeBatchRename() = renamer.closeBatchRename()
    fun applyBatchRename() = renamer.applyBatchRename()
    fun undoRename(applied: List<AppliedRename>) = renamer.undoRename(applied)

    fun openCloneForSelectedApk() = cloner.openCloneForSelectedApk()
    fun openCloneForInstalled(details: AppDetails) = cloner.openCloneForInstalled(details)
    fun updateClone(transform: (CloneUiState) -> CloneUiState) = cloner.updateClone(transform)
    fun closeClone() = cloner.closeClone()
    fun runClone() = cloner.runClone()

    fun openApkManifestEditor(file: File) = activePane()?.path?.let { apkEditor.open(file, it) }
    fun updateApkManifestEdit(transform: (ApkManifestEditUiState) -> ApkManifestEditUiState) = apkEditor.update(transform)
    fun closeApkManifestEditor() = apkEditor.close()
    fun saveApkManifestEdit() = apkEditor.save()
    fun openApkInfo(file: File) = apkInfoController.open(file)
    fun signSelectedApkSet() {
        val sources = selectedFiles().takeIf { files ->
            files.size > 1 && files.all { it.extension.equals("apk", ignoreCase = true) }
        } ?: return
        val outDir = activePane()?.path ?: return
        runOp {
            try {
                val key = CloneKeyStore(storage.cloneKeyDirectory()).loadOrCreate()
                when (val result = ApkSetSigner.sign(sources, outDir, key)) {
                    is ApkSetSignResult.Ok -> {
                        record(ActivityType.APK_SIGN, true, result.files.size, result.packageName)
                        UiMessage(
                            R.string.apk_set_sign_done,
                            listOf(result.directory.name, result.files.size),
                            installSetDirectory = result.directory.absolutePath,
                        )
                    }
                    is ApkSetSignResult.Failed -> {
                        record(ActivityType.APK_SIGN, false, 0, sources.size.toString())
                        UiMessage(R.string.apk_sign_failed)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                record(ActivityType.APK_SIGN, false, 0, sources.size.toString())
                UiMessage(R.string.apk_sign_failed)
            }
        }
    }

    fun signApk(file: File) {
        val outDir = activePane()?.path ?: return
        runOp {
            try {
                val key = CloneKeyStore(storage.cloneKeyDirectory()).loadOrCreate()
                when (val result = ApkSigner.sign(ApkSignRequest(file, outDir), key)) {
                    is ApkSignResult.Ok -> {
                        record(ActivityType.APK_SIGN, true, 1, file.name)
                        UiMessage(R.string.apk_sign_done, listOf(result.file.name), installPath = result.file.absolutePath)
                    }
                    is ApkSignResult.Failed -> {
                        record(ActivityType.APK_SIGN, false, 0, file.name)
                        UiMessage(R.string.apk_sign_failed)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                record(ActivityType.APK_SIGN, false, 0, file.name)
                UiMessage(R.string.apk_sign_failed)
            }
        }
    }
    fun closeApkInfo() = apkInfoController.close()
    fun openFileHashes(file: File) = fileHashController.open(file)
    fun closeFileHashes() = fileHashController.close()

    // ---- internal ----

    private fun activePane(): PaneState? = _state.value.let { it.panes.getOrNull(it.activePane) }

    private fun selectedFiles(): List<File> {
        val pane = activePane() ?: return emptyList()
        return pane.entries.filter { it.path in pane.selection }.map { it.file }
    }

    private fun runOp(block: () -> UiMessage) {
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) { block() }
            } finally {
                _state.update { it.copy(busy = false) }
            }
            _state.update { it.copy(message = message) }
            reloadAll()
        }
    }

    private fun reportMessage(report: OpReport, type: ActivityType? = null, detail: String = ""): UiMessage {
        if (type != null) record(type, report.failures.isEmpty(), report.succeeded, detail)
        return if (report.failures.isEmpty() && report.skipped == 0) {
            UiMessage(R.string.msg_done, listOf(report.succeeded))
        } else {
            UiMessage(
                R.string.msg_summary,
                listOf(report.succeeded, report.skipped, report.failed),
                report.failures.firstOrNull()?.reason,
            )
        }
    }

    /** Mencatat ke riwayat lokal. Nama hanya ikut tersimpan bila pengguna mengaktifkannya di Privasi. */
    private fun record(type: ActivityType, ok: Boolean, count: Int, detail: String = "") {
        val entry = ActivityEntry(System.currentTimeMillis(), type, ok, count, if (includeNames) detail else "")
        viewModelScope.launch(Dispatchers.IO) { activityLog.record(entry) }
    }

    private fun reloadAll() {
        _state.value.panes.indices.forEach { load(it) }
    }

    private fun load(index: Int) {
        val snapshot = _state.value
        val pane = snapshot.panes.getOrNull(index) ?: return
        updatePane(index) { it.copy(loading = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                FileLister.list(pane.path, snapshot.showHidden, snapshot.sort)
            }
            updatePane(index) { current ->
                if (current.path != pane.path) {
                    current // pengguna sudah pindah folder; abaikan hasil usang
                } else {
                    when (result) {
                        is ListResult.Success -> {
                            val present = result.entries.mapTo(HashSet()) { it.path }
                            current.copy(
                                entries = result.entries,
                                selection = current.selection.filterTo(HashSet()) { it in present },
                                loading = false,
                                error = null,
                            )
                        }
                        is ListResult.Failure -> current.copy(
                            entries = emptyList(),
                            selection = emptySet(),
                            loading = false,
                            error = result.reason,
                        )
                    }
                }
            }
        }
    }

    private companion object {
        val ZIP_EXTENSIONS = setOf("zip", "jar", "apk")
    }

    private fun updatePane(index: Int, transform: (PaneState) -> PaneState) {
        _state.update { s ->
            if (index !in s.panes.indices) {
                s
            } else {
                s.copy(panes = s.panes.mapIndexed { i, p -> if (i == index) transform(p) else p })
            }
        }
    }
}
