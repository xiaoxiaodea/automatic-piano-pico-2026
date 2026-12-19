package com.example.automatic_piano_pico.playback

fun interface PerformanceClock {
    fun nowSeconds(): Double
}

class MonotonicPerformanceClock : PerformanceClock {
    override fun nowSeconds(): Double = System.nanoTime() / NANOS_PER_SECOND

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000.0
    }
}

internal class AnchoredPlaybackTime(
    private val clock: PerformanceClock,
) {
    private var anchorPosition = 0.0
    private var anchorHostTime = clock.nowSeconds()
    private var playbackSpeed = 1.0
    private var running = false

    fun position(): Double =
        if (running) {
            anchorPosition + (clock.nowSeconds() - anchorHostTime) * playbackSpeed
        } else {
            anchorPosition
        }

    fun anchor(
        position: Double,
        isRunning: Boolean,
    ) {
        anchorPosition = position
        anchorHostTime = clock.nowSeconds()
        running = isRunning
    }

    fun setSpeed(speed: Double) {
        val currentPosition = position()
        anchorPosition = currentPosition
        anchorHostTime = clock.nowSeconds()
        playbackSpeed = speed
    }
}
