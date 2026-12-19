package com.example.automatic_piano_pico.presentation.fullspace

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollTimeline
import androidx.compose.ui.Modifier
import com.example.automatic_piano_pico.library.LibraryPiece
import com.example.automatic_piano_pico.library.PlaybackMode
import com.example.automatic_piano_pico.playback.PlaybackState
import com.example.automatic_piano_pico.presentation.PlayerController
import com.example.automatic_piano_pico.presentation.PlayerUiState
import com.example.automatic_piano_pico.presentation.fullspace.components.FullSpacePlayerPanel
import kotlinx.coroutines.delay

@Composable
internal fun FullSpacePlaybackControls(
    pieces: List<LibraryPiece>,
    selectedPieceId: String?,
    loadingPieceId: String?,
    playerController: PlayerController?,
    playbackMode: PlaybackMode,
    errorMessage: String?,
    collapsed: Boolean,
    spatialAudioEnabled: Boolean,
    bandEnabled: Boolean,
    onToggleCollapsed: () -> Unit,
    onSetSpatialAudioEnabled: (Boolean) -> Unit,
    onSetBandEnabled: (Boolean) -> Unit,
    onSelectPiece: (String) -> Unit,
    onPreviousPiece: () -> Unit,
    onNextPiece: () -> Unit,
    onPlaybackSnapshot: () -> Unit,
    onSetPlaybackMode: (PlaybackMode) -> Unit,
    onSetSpeed: (Double) -> Unit,
    onSetAudioOffsetSeconds: (Double) -> Unit,
    onSeekTo: (Double) -> Unit,
    onSeekBy: (Double) -> Unit,
    onExitFullSpace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playerState = playerController?.uiState
    val playbackState = playerState?.playbackState
    val latestOnPlaybackSnapshot by rememberUpdatedState(onPlaybackSnapshot)
    LaunchedEffect(playerController, playbackState) {
        val controller = playerController ?: return@LaunchedEffect
        controller.refreshUi()
        latestOnPlaybackSnapshot()
        if (shouldPollPlaybackUi(playbackState)) {
            while (true) {
                delay(PLAYING_UI_POLL_MILLIS)
                controller.refreshUi()
                latestOnPlaybackSnapshot()
            }
        }
    }

    val performance = if (loadingPieceId == null) playerController?.loadedPerformance() else null
    val roll = remember(performance) { performance?.let(PianoRollTimeline::from) ?: PianoRollTimeline.EMPTY }
    FullSpacePlayerPanel(
        pieces = pieces,
        selectedPieceId = selectedPieceId,
        loadingPieceId = loadingPieceId,
        playerState = playerState,
        roll = roll,
        playbackMode = playbackMode,
        errorMessage = errorMessage ?: playerState?.errorMessage,
        collapsed = collapsed,
        spatialAudioEnabled = spatialAudioEnabled,
        bandEnabled = playerState?.bandEnabled ?: bandEnabled,
        onSetBandEnabled = { enabled ->
            Log.i(LOG_TAG, "full_space_band enabled=$enabled")
            onSetBandEnabled(enabled)
        },
        onToggleCollapsed = {
            Log.i(LOG_TAG, "full_space_lectern collapsed=${!collapsed}")
            onToggleCollapsed()
        },
        onSelectPiece = onSelectPiece,
        onPreviousPiece = onPreviousPiece,
        onNextPiece = onNextPiece,
        onTogglePlayback = {
            Log.i(
                LOG_TAG,
                "full_space_playback_action action=${
                    fullSpacePlaybackActionLabel(
                        playerState?.playbackState,
                        playerState?.playbackPending == true,
                    )
                }",
            )
            playerController?.togglePlayPause()
        },
        onStop = {
            Log.i(LOG_TAG, "full_space_playback_action action=Stop")
            playerController?.stop()
        },
        onSetPlaybackMode = { mode ->
            Log.i(LOG_TAG, "full_space_playback_mode mode=${mode.name}")
            onSetPlaybackMode(mode)
        },
        onSetSpeed = onSetSpeed,
        onSetAudioOffsetSeconds = onSetAudioOffsetSeconds,
        onSetSpatialAudioEnabled = { enabled ->
            Log.i(LOG_TAG, "full_space_spatial_audio enabled=$enabled")
            onSetSpatialAudioEnabled(enabled)
        },
        onSeekTo = onSeekTo,
        onSeekBy = onSeekBy,
        onExitFullSpace = onExitFullSpace,
        modifier = modifier,
    )
}

internal fun fullSpacePlaybackActionLabel(
    playbackState: PlaybackState?,
    playbackPending: Boolean = false,
): String =
    when {
        playbackPending -> "Starting…"
        playbackState == PlaybackState.PLAYING -> "Pause"
        playbackState == PlaybackState.PAUSED -> "Resume"
        else -> "Play"
    }

internal fun fullSpacePlaybackActionDisplayLabel(
    playbackState: PlaybackState?,
    playbackPending: Boolean = false,
): String =
    when {
        playbackPending -> "正在开始…"
        playbackState == PlaybackState.PLAYING -> "暂停"
        playbackState == PlaybackState.PAUSED -> "继续"
        else -> "播放"
    }

internal fun isFullSpacePlaybackActionEnabled(
    playerState: PlayerUiState?,
    loadingPieceId: String?,
): Boolean =
    loadingPieceId == null &&
        playerState != null &&
        !playerState.playbackPending &&
        playerState.playbackState in
            setOf(
                PlaybackState.READY,
                PlaybackState.PLAYING,
                PlaybackState.PAUSED,
                PlaybackState.STOPPED,
                PlaybackState.COMPLETED,
            )

internal fun isFullSpaceStopEnabled(
    playerState: PlayerUiState?,
    loadingPieceId: String?,
): Boolean =
    loadingPieceId == null &&
        playerState != null &&
        playerState.playbackState !in setOf(PlaybackState.UNLOADED, PlaybackState.ERROR)

internal fun shouldPollPlaybackUi(playbackState: PlaybackState?): Boolean =
    playbackState == PlaybackState.PLAYING

private const val PLAYING_UI_POLL_MILLIS = 50L
private const val LOG_TAG = "AutomaticPiano"
