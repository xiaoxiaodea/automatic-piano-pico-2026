package com.example.automatic_piano_pico.presentation.fullspace

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.example.automatic_piano_pico.library.PlaybackMode
import com.example.automatic_piano_pico.platform.Phase4AcceptanceAutomation
import com.example.automatic_piano_pico.playback.PlaybackState
import com.example.automatic_piano_pico.presentation.fullspace.saloon.DrumMachineDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MachinePlacement
import com.example.automatic_piano_pico.presentation.fullspace.saloon.Rot3
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonRoomDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3
import com.example.automatic_piano_pico.presentation.fullspace.saloon.XylophoneAutomatonDesign
import com.example.automatic_piano_pico.presentation.fullspace.components.LecternPage
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

@Composable
internal fun BuildVariantPlaybackAutomation(
    viewModel: FullSpacePlayerViewModel,
    onComplete: () -> Unit,
) {
    LaunchedEffect(viewModel) {
        // The metronome view plays the score. The other instrument studies are static.
        val study = Phase4AcceptanceAutomation.instrumentStudy
        if (study != null && study != "metronome") return@LaunchedEffect
        if (Phase4AcceptanceAutomation.showcase) {
            runCatching {
                withTimeout(120_000L) {
                    while (
                        viewModel.playerController?.uiState?.audioReady != true ||
                            viewModel.uiState.loadingPieceId != null
                    ) {
                        delay(100L)
                    }
                }
                if (!Phase4AcceptanceAutomation.tryStartShowcasePlayback()) return@runCatching
                viewModel.setPlaybackMode(PlaybackMode.REPEAT_ONE)
                requireNotNull(viewModel.playerController).togglePlayPause()
                Log.i(
                    AUTOMATION_LOG_TAG,
                    "showcase_autoplay_started piece=${viewModel.uiState.selectedPieceId}",
                )
                if (Phase4AcceptanceAutomation.driveStudy) {
                    val player = requireNotNull(viewModel.playerController)
                    // Both interrupted and complete stops go through the normal player.
                    for ((event, wait) in listOf(
                        "pause" to 3600L, "resume" to 3700L, "pause" to 1600L,
                        "resume" to 530L, "pause" to 1400L, "resume" to 3300L,
                    )) {
                        delay(wait)
                        player.togglePlayPause()
                        Log.i(AUTOMATION_LOG_TAG, "drive_study event=$event")
                    }
                }
            }.onFailure { Log.e(AUTOMATION_LOG_TAG, "showcase_failed stage=playback", it) }
            return@LaunchedEffect
        }
        if (!Phase4AcceptanceAutomation.enabled) return@LaunchedEffect
        withTimeout(120_000L) {
            while (
                viewModel.playerController == null ||
                    viewModel.uiState.loadingPieceId != null ||
                    viewModel.uiState.selectedPieceId == null ||
                    viewModel.uiState.pieces.size < 2
            ) {
                delay(100L)
            }
        }
        if (!Phase4AcceptanceAutomation.tryStartPlayback()) return@LaunchedEffect
        val acceptanceState = viewModel.uiState
        val acceptanceController = requireNotNull(viewModel.playerController)
        runCatching {
            viewModel.setPlaybackMode(PlaybackMode.REPEAT_ALL)
            acceptanceController.togglePlayPause()
            withTimeout(60_000L) {
                while (acceptanceController.uiState.playbackState != PlaybackState.PLAYING) {
                    delay(100L)
                }
            }
            Log.i(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_autoplay_started run_id=${Phase4AcceptanceAutomation.runId} " +
                    "mode=REPEAT_ALL piece=${acceptanceState.selectedPieceId}",
            )

            delay(4_000L)
            acceptanceController.togglePlayPause()
            check(acceptanceController.uiState.playbackState == PlaybackState.PAUSED)
            Log.i(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_pause_verified run_id=${Phase4AcceptanceAutomation.runId}",
            )
            delay(1_000L)
            acceptanceController.togglePlayPause()
            withTimeout(10_000L) {
                while (acceptanceController.uiState.playbackState != PlaybackState.PLAYING) {
                    delay(50L)
                }
            }
            Log.i(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_resume_verified run_id=${Phase4AcceptanceAutomation.runId}",
            )

            delay(1_000L)
            viewModel.seekTo(1.5)
            viewModel.setSpeed(1.25)
            viewModel.setAudioOffsetSeconds(0.02)
            Log.i(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_seek_speed_offset_verified " +
                    "run_id=${Phase4AcceptanceAutomation.runId} position=1.5 speed=1.25 offset=0.02",
            )
            delay(2_000L)

            val nextPiece =
                requireNotNull(
                    acceptanceState.pieces.firstOrNull {
                        it.id != acceptanceState.selectedPieceId
                    }
                )
            viewModel.selectPiece(nextPiece.id)
            withTimeout(30_000L) {
                while (
                    viewModel.uiState.loadingPieceId != null ||
                        viewModel.uiState.selectedPieceId != nextPiece.id
                ) {
                    delay(100L)
                }
            }
            val switchedController = requireNotNull(viewModel.playerController)
            viewModel.setPlaybackMode(PlaybackMode.REPEAT_ONE)
            viewModel.setSpeed(1.0)
            viewModel.setAudioOffsetSeconds(0.0)
            switchedController.togglePlayPause()
            withTimeout(60_000L) {
                while (switchedController.uiState.playbackState != PlaybackState.PLAYING) {
                    delay(100L)
                }
            }
            Log.i(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_piece_switch_verified run_id=${Phase4AcceptanceAutomation.runId} " +
                    "piece=${nextPiece.id}",
            )
            Log.i(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_soak_started run_id=${Phase4AcceptanceAutomation.runId} " +
                    "duration_ms=${Phase4AcceptanceAutomation.SOAK_MILLIS} mode=REPEAT_ONE",
            )
            delay(Phase4AcceptanceAutomation.SOAK_MILLIS)
            check(switchedController.uiState.playbackState == PlaybackState.PLAYING) {
                "Playback was not active at the end of the soak"
            }
            Log.i(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_soak_completed run_id=${Phase4AcceptanceAutomation.runId} " +
                    "state=${switchedController.uiState.playbackState}",
            )
            onComplete()
        }.onFailure { error ->
            Log.e(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_failed run_id=${Phase4AcceptanceAutomation.runId} " +
                    "stage=playback message=${error.message}",
                error,
            )
            onComplete()
        }
    }
}

private const val AUTOMATION_LOG_TAG = "AutomaticPiano"

/** Place the whole room once, before the first frame. Head tracking stays in control. */
internal fun applyBandStudyView(root: Entity) {
    val view = Phase4AcceptanceAutomation.instrumentStudy ?: return
    val (machine, center) = when (view) {
        // Both the regulator and the treble flywheel are visible from the aisle.
        "metronome" -> MachinePlacement(V3.ZERO, 0f) to V3(1.28f, 0f, -0.54f)
        "piano" -> MachinePlacement(SaloonRoomDesign.PIANO_POSITION, 0f) to V3(0f, 0.36f, 0.19f)
        "drums" -> DrumMachineDesign.PLACEMENT to V3(0.10f, 0f, 0.33f)
        "xylophone" -> XylophoneAutomatonDesign.PLACEMENT to V3(0f, 0f, 0.40f)
        else -> return
    }
    // See the treble end from the aisle, clear of the round card table.
    val yaw = -machine.yawDegrees + if (view == "xylophone") 17f else 0f
    val half = Math.toRadians(yaw.toDouble()) / 2
    val position = V3(0f, Phase4AcceptanceAutomation.studyRise, -1.38f) - Rot3.aboutY(yaw).apply(machine.place(center))
    requireNotNull(root.components[TransformComponent::class.java]).apply {
        setPosition(Vector3(position.x, position.y, position.z))
        setQuaternion(Quat(0f, sin(half).toFloat(), 0f, cos(half).toFloat()))
    }
    Log.i(AUTOMATION_LOG_TAG, "instrument_study view=$view autoplay=false")
}

/** Opt-in front elevation of the same live AttachmentPanel for a stationary test headset. */
internal fun applyLecternStudyView(transform: TransformComponent) {
    if (!Phase4AcceptanceAutomation.lecternStudy) return
    transform.setPosition(Vector3(0f, Phase4AcceptanceAutomation.studyRise + 0.62f, -0.84f))
    transform.setQuaternion(Quat(0f, 0f, 0f, 1f))
    Log.i(AUTOMATION_LOG_TAG, "lectern_study position=front")
}

@Composable
internal fun BuildVariantLecternReview(
    playing: Boolean,
    switchPage: (LecternPage) -> Unit,
    toggle: () -> Unit,
) {
    if (!Phase4AcceptanceAutomation.lecternStudy) return
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        for (page in LecternPage.entries) {
            switchPage(page)
            Log.i(AUTOMATION_LOG_TAG, "lectern_review page=$page")
            delay(8_000)
        }
        toggle()
        Log.i(AUTOMATION_LOG_TAG, "lectern_review page=compact")
        delay(8_000)
        toggle()
        switchPage(LecternPage.PERFORM)
        Log.i(AUTOMATION_LOG_TAG, "lectern_review page=restored")
    }
}

internal fun studyingDrive(): Boolean =
    Phase4AcceptanceAutomation.driveStudy || Phase4AcceptanceAutomation.instrumentStudy == "metronome"
