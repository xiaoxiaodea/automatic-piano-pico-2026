package com.example.automatic_piano_pico.presentation.fullspace

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.automatic_piano_pico.library.LibraryPiece
import com.example.automatic_piano_pico.library.LibraryRepository
import com.example.automatic_piano_pico.library.InMemoryPlaybackPreferencesStore
import com.example.automatic_piano_pico.library.PlaybackMode
import com.example.automatic_piano_pico.library.PlaybackPreferencesStore
import com.example.automatic_piano_pico.library.SelectedPieceStore
import com.example.automatic_piano_pico.playback.PlaybackState
import com.example.automatic_piano_pico.presentation.PlayerController
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

fun interface FullSpacePlayerFactory {
    fun create(): PlayerController
}

data class FullSpacePlayerUiState(
    val pieces: List<LibraryPiece> = emptyList(),
    val selectedPieceId: String? = null,
    val loadingPieceId: String? = null,
    val playbackMode: PlaybackMode = PlaybackMode.SEQUENTIAL,
    val bandEnabled: Boolean = true,
    val spatialAudioEnabled: Boolean = true,
    val errorMessage: String? = null,
)

class FullSpacePlayerViewModel(
    private val repository: LibraryRepository,
    private val selectedPieceStore: SelectedPieceStore,
    private val playbackPreferencesStore: PlaybackPreferencesStore =
        InMemoryPlaybackPreferencesStore(),
    private val playbackSession: FullSpacePlaybackSession,
    private val playerFactory: FullSpacePlayerFactory,
    private val sceneEnvironment: SceneEnvironmentPort = NoOpSceneEnvironment,
    private val pianoModel: PianoModelPort = NoOpPianoModel,
    private val onDisposed: () -> Unit = {},
    private val scope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val disposed = AtomicBoolean(false)
    private var observationJob: Job? = null
    private var selectionGeneration = 0L
    private var loadedPieceId: String? = null
    private var completionHandledForPieceId: String? = null
    private var autoPlayPieceId: String? = null
    private var lastPersistedPieceId: String? = null
    private var lastPersistedWholeSecond = -1L
    private var lastPersistedPlaybackState: PlaybackState? = null

    var uiState by mutableStateOf(FullSpacePlayerUiState())
        private set

    var playerController by mutableStateOf<PlayerController?>(null)
        private set

    init {
        sceneEnvironment.onFullSpaceEntered()
        val initialPreferences = playbackPreferencesStore.preferences.value
        uiState =
            uiState.copy(
                playbackMode = initialPreferences.mode,
                bandEnabled = initialPreferences.bandEnabled,
                spatialAudioEnabled = initialPreferences.spatialAudioEnabled,
            )
        observationJob =
            scope.launch {
                combine(
                    repository.readyPieces,
                    selectedPieceStore.selectedPieceId,
                ) { pieces, selectedId -> pieces to selectedId }
                    .collect { (pieces, storedSelection) ->
                        if (disposed.get()) return@collect
                        val target =
                            storedSelection?.takeIf { id -> pieces.any { it.id == id } }
                                ?: loadedPieceId?.takeIf { id -> pieces.any { it.id == id } }
                                ?: pieces.firstOrNull()?.id
                        uiState =
                            uiState.copy(
                                pieces = pieces,
                                selectedPieceId = target,
                                errorMessage =
                                    if (pieces.isEmpty()) null else uiState.errorMessage,
                            )
                        if (target != storedSelection) {
                            selectedPieceStore.select(target)
                        }
                        if (
                            target != null &&
                                target != loadedPieceId &&
                                target != uiState.loadingPieceId
                        ) {
                            selectPiece(target)
                        }
                        if (target == null) {
                            playerController?.stopAndSilence()
                            playbackSession.clear()
                            loadedPieceId = null
                        }
                    }
            }
    }

    fun selectPiece(
        pieceId: String,
        autoPlay: Boolean = false,
    ) {
        if (disposed.get() || uiState.pieces.none { it.id == pieceId }) return
        autoPlayPieceId = pieceId.takeIf { autoPlay }
        selectionGeneration += 1
        val generation = selectionGeneration
        uiState =
            uiState.copy(
                selectedPieceId = pieceId,
                loadingPieceId = pieceId,
                errorMessage = null,
            )
        selectedPieceStore.select(pieceId)
        playerController?.stopAndSilence()
        playbackSession.clear()
        playbackSession.activate(pieceId)
        scope.launch {
            val documentResult = runCatching { repository.performanceDocument(pieceId) }
            if (disposed.get() || generation != selectionGeneration) return@launch
            documentResult.onFailure { error ->
                loadedPieceId = null
                playbackSession.clear()
                uiState =
                    uiState.copy(
                        loadingPieceId = null,
                        errorMessage =
                            "无法加载此曲目，请选择其他曲谱：" +
                                (error.message ?: "本地曲谱文件不可用"),
                    )
            }
            val document = documentResult.getOrNull() ?: return@launch
            val saved = playbackPreferencesStore.preferences.value
            val controller = playerController ?: playerFactory.create().also {
                playerController = it
            }
            controller.stopAndSilence()
            controller.setBandEnabled(saved.bandEnabled)
            controller.loadPerformance(document.fileName, document.json)
            if (controller.uiState.playbackState == PlaybackState.ERROR) {
                loadedPieceId = null
                playbackSession.clear()
                uiState =
                    uiState.copy(
                        loadingPieceId = null,
                        errorMessage =
                            controller.uiState.errorMessage?.let {
                                "无法加载此曲目：$it"
                            } ?: "此曲目已损坏，请选择其他曲谱。",
                    )
                return@launch
            }
            val currentPreferences = playbackPreferencesStore.preferences.value
            controller.setSpeed(currentPreferences.speed)
            controller.setLooping(currentPreferences.mode == PlaybackMode.REPEAT_ONE)
            controller.setAudioOffsetSeconds(currentPreferences.audioOffsetSeconds)
            val resumedPosition =
                if (
                    currentPreferences.lastPlayedPieceId == pieceId &&
                        currentPreferences.positionSeconds > 0.0 &&
                        currentPreferences.positionSeconds <
                            controller.uiState.duration - RESUME_END_GUARD_SECONDS
                ) {
                    controller.seek(currentPreferences.positionSeconds)
                    currentPreferences.positionSeconds
                } else {
                    0.0
                }
            loadedPieceId = pieceId
            completionHandledForPieceId = null
            lastPersistedPieceId = pieceId
            lastPersistedWholeSecond = controller.uiState.position.toLong()
            lastPersistedPlaybackState = controller.uiState.playbackState
            playbackSession.activate(pieceId)
            pianoModel.onPerformanceSelected(pieceId)
            playbackPreferencesStore.update(
                currentPreferences.copy(
                    lastPlayedPieceId = pieceId,
                    positionSeconds = resumedPosition,
                )
            )
            uiState =
                uiState.copy(
                    selectedPieceId = pieceId,
                    loadingPieceId = null,
                    errorMessage = null,
                )
            if (autoPlayPieceId == pieceId) {
                autoPlayPieceId = null
                controller.togglePlayPause()
            }
        }
    }

    fun selectPreviousPiece(autoPlay: Boolean = true) {
        selectAdjacentPiece(delta = -1, autoPlay = autoPlay)
    }

    fun selectNextPiece(autoPlay: Boolean = true) {
        selectAdjacentPiece(delta = 1, autoPlay = autoPlay)
    }

    private fun selectAdjacentPiece(
        delta: Int,
        autoPlay: Boolean,
    ) {
        if (disposed.get()) return
        val pieces = uiState.pieces
        if (pieces.size <= 1) return
        val currentIndex = pieces.indexOfFirst { it.id == uiState.selectedPieceId }
        val baseIndex = if (currentIndex >= 0) currentIndex else 0
        val targetIndex = Math.floorMod(baseIndex + delta, pieces.size)
        selectPiece(pieces[targetIndex].id, autoPlay = autoPlay)
    }

    fun setBandEnabled(enabled: Boolean) {
        val settings = playbackPreferencesStore.preferences.value
        playbackPreferencesStore.update(settings.copy(bandEnabled = enabled))
        playerController?.setBandEnabled(enabled)
        uiState = uiState.copy(bandEnabled = enabled)
    }

    fun setSpatialAudioEnabled(enabled: Boolean) {
        val settings = playbackPreferencesStore.preferences.value
        playbackPreferencesStore.update(settings.copy(spatialAudioEnabled = enabled))
        uiState = uiState.copy(spatialAudioEnabled = enabled)
    }

    fun setPlaybackMode(mode: PlaybackMode) {
        val settings = playbackPreferencesStore.preferences.value
        playbackPreferencesStore.update(settings.copy(mode = mode))
        playerController?.setLooping(mode == PlaybackMode.REPEAT_ONE)
        completionHandledForPieceId = null
        uiState = uiState.copy(playbackMode = mode)
    }

    fun setSpeed(speed: Double) {
        val safe = speed.takeIf(Double::isFinite)?.coerceIn(MIN_SPEED, MAX_SPEED) ?: 1.0
        playerController?.setSpeed(safe)
        playbackPreferencesStore.update(
            playbackPreferencesStore.preferences.value.copy(speed = safe)
        )
    }

    fun setAudioOffsetSeconds(offsetSeconds: Double) {
        val safe =
            offsetSeconds.takeIf(Double::isFinite)
                ?.coerceIn(-MAX_ABSOLUTE_AUDIO_OFFSET_SECONDS, MAX_ABSOLUTE_AUDIO_OFFSET_SECONDS)
                ?: 0.0
        playerController?.setAudioOffsetSeconds(safe)
        playbackPreferencesStore.update(
            playbackPreferencesStore.preferences.value.copy(audioOffsetSeconds = safe)
        )
    }

    fun seekBy(deltaSeconds: Double) {
        val controller = playerController ?: return
        seekTo(controller.uiState.position + deltaSeconds)
    }

    fun seekTo(positionSeconds: Double) {
        val controller = playerController ?: return
        controller.seek(positionSeconds.coerceIn(0.0, controller.uiState.duration))
        persistPlaybackState(controller, force = true)
    }

    fun onPlaybackSnapshot() {
        val controller = playerController ?: return
        persistPlaybackState(controller)
        val pieceId = loadedPieceId ?: return
        if (controller.uiState.playbackState != PlaybackState.COMPLETED) {
            completionHandledForPieceId = null
            return
        }
        if (completionHandledForPieceId == pieceId) return
        completionHandledForPieceId = pieceId
        val pieces = uiState.pieces
        val currentIndex = pieces.indexOfFirst { it.id == pieceId }
        if (currentIndex < 0) return
        val next =
            when (uiState.playbackMode) {
                PlaybackMode.REPEAT_ONE -> null
                PlaybackMode.SEQUENTIAL -> pieces.getOrNull(currentIndex + 1)
                PlaybackMode.REPEAT_ALL -> pieces.getOrNull(currentIndex + 1) ?: pieces.firstOrNull()
            }
        next?.let { selectPiece(it.id, autoPlay = true) }
    }

    private fun persistPlaybackState(
        controller: PlayerController,
        force: Boolean = false,
    ) {
        val pieceId = loadedPieceId ?: return
        val state = controller.uiState
        if (
            state.playbackState == PlaybackState.UNLOADED ||
                state.playbackState == PlaybackState.ERROR
        ) {
            return
        }
        val wholeSecond = state.position.toLong()
        if (
            !force &&
                pieceId == lastPersistedPieceId &&
                wholeSecond == lastPersistedWholeSecond &&
                state.playbackState == lastPersistedPlaybackState
        ) {
            return
        }
        lastPersistedPieceId = pieceId
        lastPersistedWholeSecond = wholeSecond
        lastPersistedPlaybackState = state.playbackState
        val settings = playbackPreferencesStore.preferences.value
        playbackPreferencesStore.update(
            settings.copy(
                lastPlayedPieceId = pieceId,
                positionSeconds =
                    if (state.playbackState == PlaybackState.COMPLETED) 0.0 else state.position,
                speed = state.speed,
                mode = uiState.playbackMode,
            )
        )
    }

    fun onHostBackgrounded() {
        playerController?.let { controller ->
            controller.onAppBackgrounded()
            persistPlaybackState(controller)
        }
        pianoModel.onHostBackgrounded()
    }

    fun onHostForegrounded() {
        if (disposed.get()) return
        pianoModel.onHostForegrounded()
    }

    fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        selectionGeneration += 1
        observationJob?.cancel()
        playerController?.stopAndSilence()
        playerController?.dispose()
        playerController = null
        playbackSession.clear()
        pianoModel.release()
        sceneEnvironment.onFullSpaceExited()
        scope.cancel()
        onDisposed()
    }

    private companion object {
        const val RESUME_END_GUARD_SECONDS = 0.25
        const val MIN_SPEED = 0.5
        const val MAX_SPEED = 2.0
        const val MAX_ABSOLUTE_AUDIO_OFFSET_SECONDS = 0.25
    }
}
