package com.example.automatic_piano_pico.presentation

import com.example.automatic_piano_pico.domain.Performance

interface PlayerController {
    val uiState: PlayerUiState

    fun loadPerformance(
        fileName: String,
        json: String,
    )

    fun togglePlayPause()

    fun stop()

    fun stopAndSilence()

    fun seek(position: Double)

    fun setLooping(looping: Boolean)

    fun setSpeed(speed: Double)

    fun setAudioOffsetSeconds(offsetSeconds: Double)

    fun refreshUi(errorMessage: String? = uiState.errorMessage)

    fun onAppBackgrounded()

    fun dispose()

    /** The currently loaded performance, used by visual-only consumers such as the piano roll. */
    fun loadedPerformance(): Performance? = null

    /** Scheduler-owned visual playback position in performance seconds. */
    fun visualPositionSeconds(): Double = uiState.position

    /** Whether the band machines (xylophone and drums) plays along with the piano. */
    val bandEnabled: Boolean
        get() = uiState.bandEnabled

    fun setBandEnabled(enabled: Boolean) = Unit
}
