package com.example.automatic_piano_pico.content

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.example.automatic_piano_pico.presentation.fullspace.FullSpacePlayerScreen

object ExclusiveSpaceLifecycleMonitor {
    @Volatile var isComposed: Boolean = false
        private set

    internal fun onComposed() {
        isComposed = true
        Log.i(LOG_TAG, "full_space_composed")
    }

    internal fun onDisposed() {
        isComposed = false
        Log.i(LOG_TAG, "full_space_disposed")
    }

    private const val LOG_TAG = "AutomaticPiano"
}

@Composable
fun ExclusiveSpacePage(onExitExclusiveSpace: () -> Unit) {
    DisposableEffect(Unit) {
        ExclusiveSpaceLifecycleMonitor.onComposed()
        onDispose(ExclusiveSpaceLifecycleMonitor::onDisposed)
    }

    FullSpacePlayerScreen(onExitFullSpace = onExitExclusiveSpace)
}
