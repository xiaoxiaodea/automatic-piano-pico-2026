package com.example.automatic_piano_pico

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.example.automatic_piano_pico.content.ExclusiveSpacePage
import com.example.automatic_piano_pico.presentation.library.LibraryScreen
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.launch

private const val HOME_WINDOW_ID = "AutomaticPianoHome"
private const val EXCLUSIVE_STAGE_ID = "ExclusiveStage"
private const val NAVIGATION_LOG_TAG = "AutomaticPiano"

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                HomeWindowContent()
            }
        }

        Stage(id = EXCLUSIVE_STAGE_ID) {
            PicoTheme {
                ExclusiveStageContent()
            }
        }
    }

@Composable
private fun HomeWindowContent() {
    val spatialNavigator = LocalSpatialNavigator.current
    val coroutineScope = rememberCoroutineScope()
    BuildVariantHomeAutomation(
        homeWindowId = HOME_WINDOW_ID,
        exclusiveStageId = EXCLUSIVE_STAGE_ID,
    )

    LibraryScreen(
        onEnterFullSpace = {
            coroutineScope.launch {
                when (
                    spatialNavigator.openStage(
                        id = EXCLUSIVE_STAGE_ID,
                        style = StageStyle.Full,
                    )
                ) {
                    is OpenStageResult.Allowed -> {
                        spatialNavigator.closeWindowContainer()
                        Log.i(
                            NAVIGATION_LOG_TAG,
                            "home_window_closed_after_stage_open id=$HOME_WINDOW_ID",
                        )
                    }
                    is OpenStageResult.NotAllowed ->
                        Log.w(NAVIGATION_LOG_TAG, "exclusive_stage_open_not_allowed")
                    is OpenStageResult.Error ->
                        Log.e(NAVIGATION_LOG_TAG, "exclusive_stage_open_failed")
                }
            }
        }
    )
}

@Composable
private fun ExclusiveStageContent() {
    val spatialNavigator = LocalSpatialNavigator.current
    val coroutineScope = rememberCoroutineScope()

    ExclusiveSpacePage(
        onExitExclusiveSpace = {
            coroutineScope.launch {
                spatialNavigator.openWindowContainer(id = HOME_WINDOW_ID)
                Log.i(
                    NAVIGATION_LOG_TAG,
                    "home_window_reopened_before_stage_close id=$HOME_WINDOW_ID",
                )
                spatialNavigator.closeStage()
            }
        }
    )
}
