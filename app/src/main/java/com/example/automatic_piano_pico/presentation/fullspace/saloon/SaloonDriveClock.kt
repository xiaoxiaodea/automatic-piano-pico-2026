package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs

/**
 * Integrates shaft speeds, never absolute song positions. A seek, loop or replacement score
 * can change the requested tempo without winding the mechanism backwards. Each ramp starts
 * at the instantaneous speed, including when play is pressed halfway through a coast.
 */
internal class SaloonDriveClock {
    private val drive = Shaft()
    private val beats = Shaft()
    private val measures = Shaft()
    private val clutch = Shaft()

    val seconds get() = drive.phase
    val pulse get() = beats.phase
    val bar get() = measures.phase
    val rate get() = drive.speed.toFloat()
    val barsPerSecond get() = measures.speed.toFloat()
    val activity get() = clutch.speed.toFloat()

    /** [playbackRate] is zero when the player is paused, stopped or not ready. */
    fun update(
        nowNanos: Long,
        playbackRate: Double,
        pulseSeconds: Double,
        pulsesPerBar: Double,
    ) {
        val speed = if (playbackRate.isFinite() && playbackRate > 0.0) playbackRate else 0.0
        val pulses = speed / pulseSeconds
        drive.update(nowNanos, speed)
        beats.update(nowNanos, pulses)
        measures.update(nowNanos, pulses / pulsesPerBar)
        clutch.update(nowNanos, if (speed > 0.0) 1.0 else 0.0)
    }

    private class Shaft {
        var phase = 0.0
            private set
        var speed = 0.0
            private set
        private var initialPhase = 0.0
        private var initialSpeed = 0.0
        private var target = 0.0
        private var startNanos = 0L

        fun update(nowNanos: Long, demand: Double) {
            if (target != 0.0 || speed != 0.0) {
                val duration = if (target == 0.0) COAST_NANOS else ENGAGE_NANOS
                val elapsed = (nowNanos - startNanos).coerceAtLeast(0L)
                if (elapsed >= duration) {
                    // The area of the whole ramp is exactly mean speed × duration.
                    speed = target
                    phase = initialPhase + (initialSpeed + target) * 0.5 * (duration / 1e9) +
                        target * ((elapsed - duration) / 1e9)
                } else {
                    // Cubic smoothstep and its analytic integral. No frame-rate-dependent tail.
                    val u = elapsed.toDouble() / duration
                    val change = target - initialSpeed
                    speed = initialSpeed + change * u * u * (3.0 - 2.0 * u)
                    phase = initialPhase + (elapsed / 1e9) * (initialSpeed + change * u * u * (1.0 - 0.5 * u))
                }
            }
            // Tempo-map differentiation introduces tiny round-off even at a constant tempo.
            if (demand == target || (demand > 0.0 && target > 0.0 && abs(demand - target) < 1e-7)) return
            initialPhase = phase
            initialSpeed = speed
            startNanos = nowNanos
            target = demand
        }
    }

    private companion object {
        const val COAST_NANOS = 1_300_000_000L
        const val ENGAGE_NANOS = 400_000_000L
    }
}
