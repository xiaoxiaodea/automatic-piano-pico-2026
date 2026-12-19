package com.example.automatic_piano_pico.presentation.fullspace

import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.automatic_piano_pico.platform.appServices
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.playback.PlaybackState
import com.example.automatic_piano_pico.presentation.PlayerController
import com.example.automatic_piano_pico.presentation.PlayerViewModel
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollSource
import com.example.automatic_piano_pico.presentation.fullspace.saloon.PicoSaloonPianoModel
import kotlinx.coroutines.launch

@Composable
fun FullSpacePlayerScreen(
    onExitFullSpace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val services = context.appServices
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    // The code-built saloon owns the room, lighting and the player piano.
    val sceneEnvironment = NoOpSceneEnvironment
    val rollSource = remember { ControllerPianoRollSource() }
    val spatialAudioBinder =
        remember {
            PianoSpatialAudioBinder().apply {
                setSpatialEnabled(services.playbackPreferencesStore.preferences.value.spatialAudioEnabled)
            }
        }
    val pianoModel =
        remember {
            PicoSaloonPianoModel(
                cacheDir = context.cacheDir,
                assets = context.assets,
                rollSource = rollSource,
                spatialAudioBinder = spatialAudioBinder,
            )
        }
    var lecternCollapsed by remember { mutableStateOf(false) }
    var showSpatialContent by remember { mutableStateOf(true) }
    var exitRequested by remember { mutableStateOf(false) }
    val viewModel =
        remember {
            FullSpacePlayerViewModel(
                repository = services.libraryRepository,
                selectedPieceStore = services.selectedPieceStore,
                playbackPreferencesStore = services.playbackPreferencesStore,
                playbackSession = services.fullSpacePlaybackSession,
                playerFactory =
                    FullSpacePlayerFactory {
                        PlayerViewModel.create(
                            context = context,
                            additionalKeyboardOutput = pianoModel,
                            audioTrackRouting = spatialAudioBinder,
                            arrangeBand = services.playbackPreferencesStore.preferences.value.bandEnabled,
                        )
                    },
                sceneEnvironment = sceneEnvironment,
                pianoModel = pianoModel,
                onDisposed = { Log.i(LOG_TAG, "full_space_player_released") },
            )
    }
    rollSource.controller = { viewModel.playerController }
    val state = viewModel.uiState
    val requestFullSpaceExit = {
        if (!exitRequested) {
            exitRequested = true
            viewModel.dispose()
            showSpatialContent = false
            coroutineScope.launch {
                // AttachmentPanel owns an Android DecorView. Give SpatialView two frames to
                // detach it before the PICO stage stub activity is destroyed.
                withFrameNanos { }
                withFrameNanos { }
                Log.i(LOG_TAG, "full_space_content_disposed_before_stage_close")
                onExitFullSpace()
            }
        }
    }

    val latestRequestFullSpaceExit by rememberUpdatedState(requestFullSpaceExit)
    DisposableEffect(context, lifecycleOwner) {
        val backDispatcher = context.findOnBackPressedDispatcher()
        val callback =
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    Log.i(LOG_TAG, "full_space_back_pressed")
                    latestRequestFullSpaceExit()
                }
            }
        backDispatcher?.addCallback(lifecycleOwner, callback)
        onDispose {
            callback.remove()
        }
    }

    DisposableEffect(viewModel, lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        viewModel.onHostBackgrounded()
                        Log.i(LOG_TAG, "full_space_backgrounded")
                    }
                    Lifecycle.Event.ON_START -> {
                        viewModel.onHostForegrounded()
                    }
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.dispose()
            spatialAudioBinder.release()
        }
    }

    val hasPlayablePieces = showSpatialContent && state.pieces.isNotEmpty()
    if (!hasPlayablePieces) {
        DisposableEffect(Unit) {
            Log.i(LOG_TAG, "full_space_empty pieces=0")
            onDispose {}
        }
    }

    if (showSpatialContent) {
        key(hasPlayablePieces) {
            PianoSpatialView(
                sceneEnvironment =
                    if (hasPlayablePieces) sceneEnvironment else NoOpSceneEnvironment,
                pianoModel = if (hasPlayablePieces) pianoModel else NoOpPianoModel,
                modifier = modifier.fillMaxSize(),
                onReturn = requestFullSpaceExit,
                whenReady = {
                    if (hasPlayablePieces) {
                        BuildVariantPlaybackAutomation(viewModel, onComplete = requestFullSpaceExit)
                    }
                },
            ) {
                FullSpacePlaybackControls(
                    pieces = state.pieces,
                    selectedPieceId = state.selectedPieceId,
                    loadingPieceId = state.loadingPieceId,
                    playerController = viewModel.playerController,
                    playbackMode = state.playbackMode,
                    errorMessage = state.errorMessage,
                    collapsed = lecternCollapsed,
                    spatialAudioEnabled = state.spatialAudioEnabled,
                    bandEnabled = state.bandEnabled,
                    onToggleCollapsed = { lecternCollapsed = !lecternCollapsed },
                    onSetSpatialAudioEnabled = { enabled ->
                        viewModel.setSpatialAudioEnabled(enabled)
                        spatialAudioBinder.setSpatialEnabled(enabled)
                    },
                    onSetBandEnabled = viewModel::setBandEnabled,
                    onSelectPiece = { pieceId -> viewModel.selectPiece(pieceId, autoPlay = true) },
                    onPreviousPiece = { viewModel.selectPreviousPiece(autoPlay = true) },
                    onNextPiece = { viewModel.selectNextPiece(autoPlay = true) },
                    onPlaybackSnapshot = viewModel::onPlaybackSnapshot,
                    onSetPlaybackMode = viewModel::setPlaybackMode,
                    onSetSpeed = viewModel::setSpeed,
                    onSetAudioOffsetSeconds = viewModel::setAudioOffsetSeconds,
                    onSeekTo = viewModel::seekTo,
                    onSeekBy = viewModel::seekBy,
                    onExitFullSpace = requestFullSpaceExit,
                )
            }
        }
    }
}

private tailrec fun Context.findOnBackPressedDispatcher(): OnBackPressedDispatcher? =
    when (this) {
        is OnBackPressedDispatcherOwner -> onBackPressedDispatcher
        is ContextWrapper -> baseContext?.findOnBackPressedDispatcher()
        else -> null
    }

/** Reads the roll's performance and position from whichever player is currently active. */
private class ControllerPianoRollSource : PianoRollSource {
    var controller: () -> PlayerController? = { null }

    override fun rollPerformance(): Performance? = controller()?.loadedPerformance()

    override fun rollPositionSeconds(): Double = controller()?.visualPositionSeconds() ?: 0.0

    override fun rollPlaybackRate(): Double {
        val state = controller()?.uiState ?: return 0.0
        return if (state.playbackState == PlaybackState.PLAYING) state.speed else 0.0
    }
}

private const val LOG_TAG = "AutomaticPiano"
