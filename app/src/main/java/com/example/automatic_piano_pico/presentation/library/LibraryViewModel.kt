package com.example.automatic_piano_pico.presentation.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.automatic_piano_pico.importing.BuiltInDemoCatalog
import com.example.automatic_piano_pico.importing.FolderAccessManager
import com.example.automatic_piano_pico.importing.FolderPickResult
import com.example.automatic_piano_pico.importing.FolderPicker
import com.example.automatic_piano_pico.importing.ImportOperations
import com.example.automatic_piano_pico.library.AuthorizedFolder
import com.example.automatic_piano_pico.library.ImportStatus
import com.example.automatic_piano_pico.library.LibraryPiece
import com.example.automatic_piano_pico.library.LibraryRepository
import com.example.automatic_piano_pico.library.LibraryTask
import com.example.automatic_piano_pico.library.InMemoryPlaybackPreferencesStore
import com.example.automatic_piano_pico.library.PlaybackPreferencesStore
import com.example.automatic_piano_pico.library.SelectedPieceStore
import com.example.automatic_piano_pico.presentation.fullspace.FullSpacePlaybackSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

enum class LibrarySortMode {
    RECENT_IMPORT,
    TITLE,
    DURATION,
    RECENT_PLAYED,
}

data class LibraryUiState(
    val loading: Boolean = true,
    val folder: AuthorizedFolder? = null,
    val tasks: List<LibraryTask> = emptyList(),
    val pieces: List<LibraryPiece> = emptyList(),
    val totalPieceCount: Int = 0,
    val selectedPieceId: String? = null,
    val searchQuery: String = "",
    val sortMode: LibrarySortMode = LibrarySortMode.RECENT_IMPORT,
    val actionInProgress: Boolean = false,
    val message: String? = null,
    val collectionNotice: Boolean = false,
) {
    /** The selection may be outside the current search results. Do not overwrite it just by typing. */
    val featuredPiece: LibraryPiece?
        get() = pieces.firstOrNull { it.id == selectedPieceId } ?: pieces.firstOrNull()
}

class LibraryViewModel(
    private val repository: LibraryRepository,
    private val folderAccessManager: FolderAccessManager,
    private val folderPicker: FolderPicker,
    private val importCoordinator: ImportOperations,
    private val selectedPieceStore: SelectedPieceStore,
    private val playbackPreferencesStore: PlaybackPreferencesStore =
        InMemoryPlaybackPreferencesStore(),
    private val playbackSession: FullSpacePlaybackSession,
    private val scope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val autoImportProgram: Boolean = true,
) {
    private var collectionJob: Job? = null

    var uiState by mutableStateOf(LibraryUiState())
        private set

    init {
        collectionJob =
            scope.launch {
                combine(
                    repository.authorizedFolder,
                    repository.tasks,
                    repository.readyPieces,
                    selectedPieceStore.selectedPieceId,
                    playbackPreferencesStore.preferences,
                ) { folder, tasks, pieces, selectedId, playback ->
                    CombinedLibraryState(
                        folder,
                        tasks,
                        pieces,
                        selectedId,
                        playback.lastPlayedPieceId,
                    )
                }.collect { combined ->
                    val validSelectedId =
                        combined.selectedId?.takeIf { selected ->
                            combined.pieces.any { it.id == selected }
                        }
                    // A freshly imported selection can arrive before Room publishes the new list.
                    // Ignore it for this frame. Only explicit deletion should clear the stored ID.
                    uiState =
                        applyPieceQueryAndSort(
                            uiState.copy(
                            loading = false,
                            folder = combined.folder,
                            tasks = combined.tasks,
                            pieces = combined.pieces,
                            totalPieceCount = combined.pieces.size,
                            selectedPieceId = validSelectedId,
                            ),
                            combined.pieces,
                            combined.lastPlayedPieceId,
                        )
                }
        }
        scope.launch {
            val folder = repository.currentAuthorizedFolder() ?: return@launch
            val validated =
                try {
                    folderAccessManager.validate(folder)
                } catch (error: Exception) {
                    folder.copy(
                        accessible = false,
                        problem = "曲谱文件夹访问检查失败：${error.message}",
                    )
                }
            if (repository.currentAuthorizedFolder()?.uri == folder.uri) {
                repository.saveAuthorizedFolder(
                    validated,
                )
            }
        }
        if (autoImportProgram) {
            scope.launch {
                val failedTitles = mutableListOf<String>()
                BuiltInDemoCatalog.programPieces.forEach { demo ->
                    runCatching {
                        importCoordinator.enqueueBuiltInExample(demo.assetName)
                    }.onFailure {
                        failedTitles += demo.title
                    }
                }
                setMessage(
                    if (failedTitles.isEmpty()) {
                        "${BuiltInDemoCatalog.programPieces.size} 首内置曲目已可用或正在加入。"
                    } else {
                        "${failedTitles.size} 首内置经典曲目加入失败，请重启应用后重试。"
                    },
                    collectionNotice = failedTitles.isEmpty(),
                )
            }
        }
    }

    fun chooseFolder() {
        folderPicker.launch { result ->
            when (result) {
                FolderPickResult.Cancelled -> Unit
                is FolderPickResult.Failed -> setMessage(result.message)
                is FolderPickResult.Selected ->
                    scope.launch {
                        setBusy(true)
                        runCatching {
                            val folder = folderAccessManager.persistSelection(result.treeUri)
                            repository.saveAuthorizedFolder(folder)
                            importCoordinator.enqueueFolderScan(folder)
                        }.onFailure { error ->
                            setMessage(
                                "曲谱文件夹授权失败：${error.message ?: "访问被拒绝"}"
                            )
                        }
                        setBusy(false)
                    }
            }
        }
    }

    fun rescan() {
        val folder = uiState.folder ?: return
        scope.launch {
            val validated =
                runCatching { folderAccessManager.validate(folder) }
                    .getOrElse { error ->
                        folder.copy(
                            accessible = false,
                            problem = "曲谱文件夹访问检查失败：${error.message}",
                        )
                    }
            if (repository.currentAuthorizedFolder()?.uri != folder.uri) {
                return@launch
            }
            repository.saveAuthorizedFolder(validated)
            if (!validated.accessible) {
                setMessage(validated.problem ?: "请重新选择曲谱文件夹。")
                return@launch
            }
            importCoordinator.enqueueFolderScan(validated)
            setMessage("曲谱文件夹扫描已加入队列。")
        }
    }

    fun importBuiltInExample() {
        scope.launch {
            setBusy(true)
            runCatching {
                importCoordinator.enqueueBuiltInExample(
                    assetName = BUILT_IN_ASSET,
                )
            }.onSuccess {
                setMessage("内置测试曲目已加入队列。")
            }.onFailure { error ->
                setMessage("无法加入内置测试曲目：${error.message}")
            }
            setBusy(false)
        }
    }

    fun importDemoCollection() {
        scope.launch {
            setBusy(true)
            runCatching {
                BuiltInDemoCatalog.pieces.forEach { demo ->
                    importCoordinator.enqueueBuiltInExample(demo.assetName)
                }
            }.onSuccess {
                setMessage(
                    "${BuiltInDemoCatalog.pieces.size} 首演示曲目已可用或已加入队列。"
                )
            }.onFailure { error ->
                setMessage("无法加入演示曲目合集：${error.message}")
            }
            setBusy(false)
        }
    }

    fun retry(jobId: String) {
        scope.launch {
            val queued = runCatching { importCoordinator.retry(jobId) }.getOrDefault(false)
            setMessage(if (queued) "重试任务已加入队列。" else "此任务无法重试。")
        }
    }

    fun reconvert(pieceId: String) {
        scope.launch {
            val queued = runCatching { importCoordinator.reconvert(pieceId) }.getOrDefault(false)
            setMessage(
                if (queued) {
                    "源文件重新转换任务已加入队列；替换成功前会保留当前可播放版本。"
                } else {
                    "其他转换正在进行或源文件不可用，暂时无法重新转换此曲目。"
                }
            )
        }
    }

    fun cancel(jobId: String) {
        scope.launch {
            runCatching { importCoordinator.cancelJob(jobId) }
                .onFailure { setMessage("无法取消任务：${it.message}") }
        }
    }

    fun cancelBatch(batchId: String) {
        scope.launch {
            runCatching { importCoordinator.cancelBatch(batchId) }
                .onSuccess { setMessage("导入批次已取消。") }
                .onFailure { setMessage("无法取消导入批次：${it.message}") }
        }
    }

    fun selectPiece(pieceId: String) {
        if (uiState.pieces.none { it.id == pieceId }) return
        selectedPieceStore.select(pieceId)
        setMessage(null)
    }

    fun setSearchQuery(query: String) {
        uiState =
            applyPieceQueryAndSort(
                uiState.copy(searchQuery = query.take(MAX_SEARCH_CHARS)),
                allPieces,
                playbackPreferencesStore.preferences.value.lastPlayedPieceId,
            )
    }

    fun setSortMode(mode: LibrarySortMode) {
        uiState =
            applyPieceQueryAndSort(
                uiState.copy(sortMode = mode),
                allPieces,
                playbackPreferencesStore.preferences.value.lastPlayedPieceId,
            )
    }

    fun deletePiece(pieceId: String) {
        if (playbackSession.isPieceInUse(pieceId)) {
            setMessage("请先在全空间中停止使用此曲目，再执行删除。")
            return
        }
        scope.launch {
            setBusy(true)
            if (playbackSession.isPieceInUse(pieceId)) {
                setMessage("请先在全空间中停止使用此曲目，再执行删除。")
                setBusy(false)
                return@launch
            }
            runCatching {
                repository.deletePiece(pieceId)
                if (selectedPieceStore.selectedPieceId.value == pieceId) {
                    selectedPieceStore.select(null)
                }
            }.onSuccess {
                setMessage("曲目已从应用曲库删除，原始文件未被修改。")
            }.onFailure { error ->
                setMessage("无法删除曲目：${error.message}")
            }
            setBusy(false)
        }
    }

    fun dismissMessage() {
        setMessage(null)
    }

    fun dispose() {
        collectionJob?.cancel()
        scope.cancel()
    }

    private fun setBusy(busy: Boolean) {
        uiState = uiState.copy(actionInProgress = busy)
    }

    private fun setMessage(message: String?, collectionNotice: Boolean = false) {
        uiState = uiState.copy(message = message, collectionNotice = collectionNotice)
    }

    private data class CombinedLibraryState(
        val folder: AuthorizedFolder?,
        val tasks: List<LibraryTask>,
        val pieces: List<LibraryPiece>,
        val selectedId: String?,
        val lastPlayedPieceId: String?,
    )

    private var allPieces: List<LibraryPiece> = emptyList()

    private fun applyPieceQueryAndSort(
        state: LibraryUiState,
        source: List<LibraryPiece>,
        lastPlayedPieceId: String?,
    ): LibraryUiState {
        allPieces = source
        val query = state.searchQuery.trim()
        val filtered =
            source.filter { piece ->
                val displayTitle = BuiltInDemoCatalog.displayTitle(piece.title)
                query.isEmpty() ||
                    piece.title.contains(query, ignoreCase = true) ||
                    displayTitle.contains(query, ignoreCase = true) ||
                    piece.composer?.contains(query, ignoreCase = true) == true
            }
        val sorted =
            when (state.sortMode) {
                LibrarySortMode.RECENT_IMPORT ->
                    filtered.sortedWith(
                        compareBy<LibraryPiece> { it.programIndex ?: -1 }
                            .thenByDescending { it.createdAt }
                            .thenBy { BuiltInDemoCatalog.displayTitle(it.title) }
                    )
                LibrarySortMode.TITLE ->
                    filtered.sortedWith(
                        compareBy<LibraryPiece> {
                            BuiltInDemoCatalog.displayTitle(it.title).lowercase()
                        }.thenBy { it.createdAt }
                    )
                LibrarySortMode.DURATION ->
                    filtered.sortedWith(
                        compareByDescending<LibraryPiece> { it.duration }
                            .thenBy { BuiltInDemoCatalog.displayTitle(it.title).lowercase() }
                    )
                LibrarySortMode.RECENT_PLAYED ->
                    filtered.sortedWith(
                        compareByDescending<LibraryPiece> { it.id == lastPlayedPieceId }
                            .thenByDescending { it.updatedAt }
                            .thenBy { BuiltInDemoCatalog.displayTitle(it.title).lowercase() }
                    )
            }
        return state.copy(pieces = sorted, totalPieceCount = source.size)
    }

    companion object {
        const val BUILT_IN_ASSET = "smoke.performance.json"
        const val MAX_SEARCH_CHARS = 128
    }
}
