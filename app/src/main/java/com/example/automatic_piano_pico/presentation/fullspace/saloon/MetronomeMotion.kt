package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.floor
import kotlin.math.round

/**
 * The score sets the pendulum phase and meters the cabinet gears. The inertial shaft
 * takes over on engagement, coasting and seeks, without winding the wheels backwards.
 */
internal class MetronomeMotion {
    var swing = 0.0
        private set
    var wheelSeconds = 0.0
        private set

    private var previousShaft = 0.0
    private var lastScore = Double.NaN
    private var lockStart = 0.0
    private var wholePulses = 0.0
    private var error = 0.0
    private var wheelGain = 1.0

    fun update(
        drive: SaloonDriveClock,
        scorePulse: Double,
        playing: Boolean,
        seek: Boolean,
    ) {
        var travel = drive.pulse - previousShaft
        previousShaft = drive.pulse
        if (!playing) {
            // Hold the last transmission ratio through braking. No new ticks after pause.
            swing += travel
            lastScore = Double.NaN
        } else if (lastScore.isNaN() || seek || scorePulse < lastScore) {
            // At rest the bob is centred and both treadles are raised, so we can start
            // on the correct side immediately. Mid-stroke, keep the current pose instead.
            swing = if (drive.activity == 0f) scorePulse else swing + travel
            lockStart = scorePulse
            wholePulses = round(swing - scorePulse)
            error = swing - scorePulse - wholePulses
            lastScore = scorePulse
        } else {
            // Match the nearest end over one pulse. The error is at most half a pulse,
            // so even the steepest part of smoothstep still advances the mechanism.
            val u = (scorePulse - lockStart).coerceIn(0.0, 1.0)
            swing = scorePulse + wholePulses + error * (1.0 - smooth(u))
            val delta = scorePulse - lastScore
            // An engaged wheel follows the actual score delta even through tempo changes.
            // Integrate the stroke so a dropped frame crossing a beat still gets its push.
            if (drive.activity == 1f) travel = delta
            if (delta > 1e-9) wheelGain = (advance(scorePulse) - advance(lastScore)) / delta
            lastScore = scorePulse
        }
        wheelSeconds += travel * SECONDS_PER_PULSE * wheelGain
    }

    private fun smooth(u: Double) = u * u * (3.0 - 2.0 * u)

    /** Carry 40% evenly. Release the remaining 60% in a short stroke centred on the beat. */
    private fun advance(pulse: Double): Double {
        val beat = floor(pulse + 0.5)
        val u = ((pulse - beat) / 0.48 + 0.5).coerceIn(0.0, 1.0)
        return 0.4 * pulse + 0.6 * (beat + smooth(u))
    }

    private companion object {
        // Keep the cabinet gear ratios and their original mean speed at 100 BPM.
        const val SECONDS_PER_PULSE = 0.6
    }
}
