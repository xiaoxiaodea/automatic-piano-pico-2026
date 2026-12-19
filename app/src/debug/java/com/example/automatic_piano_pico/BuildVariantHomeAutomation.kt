package com.example.automatic_piano_pico

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.example.automatic_piano_pico.importing.BuiltInDemoCatalog
import com.example.automatic_piano_pico.library.ImportStatus
import com.example.automatic_piano_pico.platform.Phase4AcceptanceAutomation
import com.example.automatic_piano_pico.platform.appServices
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout

@Composable
internal fun BuildVariantHomeAutomation(
    homeWindowId: String,
    exclusiveStageId: String,
) {
    val context = LocalContext.current
    val spatialNavigator = LocalSpatialNavigator.current

    LaunchedEffect(Unit) {
        if (Phase4AcceptanceAutomation.tryStartShowcaseHome()) {
            runCatching {
                val services = context.appServices
                val wanted = Phase4AcceptanceAutomation.showcasePiece
                val piece =
                    withTimeout(120_000L) {
                        services.libraryRepository.readyPieces.first { pieces ->
                            pieces.any { it.title.contains(wanted, ignoreCase = true) }
                        }
                    }.first { it.title.contains(wanted, ignoreCase = true) }
                services.selectedPieceStore.select(piece.id)
                val result =
                    spatialNavigator.openStage(id = exclusiveStageId, style = StageStyle.Full)
                if (result is OpenStageResult.Allowed) {
                    spatialNavigator.closeWindowContainer()
                }
                Log.i(
                    AUTOMATION_LOG_TAG,
                    "showcase_full_space_open piece=${piece.title} result=$result",
                )
            }.onFailure { error ->
                Log.e(AUTOMATION_LOG_TAG, "showcase_failed stage=open", error)
            }
            return@LaunchedEffect
        }
        if (!Phase4AcceptanceAutomation.tryStartHome()) return@LaunchedEffect
        runCatching {
            val services = context.appServices
            val assets =
                listOf(
                    Phase4AcceptanceAutomation.PEDAL_ASSET,
                    "smoke.performance.json",
                ) + BuiltInDemoCatalog.pieces.map { it.assetName }
            val jobIds =
                assets.associateWith { asset ->
                    services.importCoordinator.enqueueBuiltInExample(asset)
                }
            val completed =
                withTimeout(120_000L) {
                    services.libraryRepository.tasks.first { tasks ->
                        jobIds.values.all { jobId ->
                            tasks.firstOrNull { it.id == jobId }?.status?.isTerminal == true
                        }
                    }
                }
            val failed =
                completed.filter { task ->
                    task.id in jobIds.values && task.status != ImportStatus.READY
                }
            check(failed.isEmpty()) {
                "Acceptance imports failed: " +
                    failed.joinToString { "${it.originalName}:${it.errorCode}" }
            }
            val pedalJobId = requireNotNull(jobIds[Phase4AcceptanceAutomation.PEDAL_ASSET])
            val pedalPieceId =
                requireNotNull(completed.first { it.id == pedalJobId }.resultPieceId)
            services.selectedPieceStore.select(pedalPieceId)
            Log.i(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_import_ready run_id=${Phase4AcceptanceAutomation.runId} " +
                    "pieces=${jobIds.size} pedal_piece=$pedalPieceId",
            )
            when (
                spatialNavigator.openStage(
                    id = exclusiveStageId,
                    style = StageStyle.Full,
                )
            ) {
                is OpenStageResult.Allowed -> {
                    spatialNavigator.closeWindowContainer()
                    Log.i(
                        AUTOMATION_LOG_TAG,
                        "home_window_closed_after_stage_open id=$homeWindowId",
                    )
                    Log.i(
                        AUTOMATION_LOG_TAG,
                        "phase4_acceptance_full_space_open " +
                            "run_id=${Phase4AcceptanceAutomation.runId}",
                    )
                }
                is OpenStageResult.NotAllowed ->
                    error("Acceptance Stage open was not allowed")
                is OpenStageResult.Error ->
                    error("Acceptance Stage open failed")
            }
        }.onFailure { error ->
            Log.e(
                AUTOMATION_LOG_TAG,
                "phase4_acceptance_failed run_id=${Phase4AcceptanceAutomation.runId} " +
                    "stage=import_or_open message=${error.message}",
                error,
            )
        }
    }
}

private const val AUTOMATION_LOG_TAG = "AutomaticPiano"
