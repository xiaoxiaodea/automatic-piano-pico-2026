package com.example.automatic_piano_pico.adapters

import kotlin.math.abs
import kotlin.math.exp

internal object PianoMixProcessor {
    fun limit(sample: Double): Float {
        if (!sample.isFinite()) return 0f
        val magnitude = abs(sample)
        if (magnitude <= SOFT_KNEE) return sample.toFloat()

        val compressed =
            SOFT_KNEE +
                (OUTPUT_CEILING - SOFT_KNEE) *
                    (1.0 - exp(-(magnitude - SOFT_KNEE) / (OUTPUT_CEILING - SOFT_KNEE)))
        return (if (sample < 0.0) -compressed else compressed).toFloat()
    }

    private const val SOFT_KNEE = 0.70
    private const val OUTPUT_CEILING = 0.94
}

/**
 * Look-ahead feed-forward bus compressor for the piano mix (mono, one instance per render thread).
 *
 * The signal is delayed by [lookAheadSeconds] (2 ms, inaudible against the ±250 ms sync range)
 * while the detector sees the peak of that window, and the gain settles within the delay (a
 * 0.25 ms attack is eight time constants), so the gain is already down when a hammer transient
 * arrives: piano attacks are faster than any
 * plain attack time, and on the emulator an un-delayed 1 ms detector still let chord transients
 * hit the soft limiter at −0.7 dBFS. Above about −9 dBFS the gain falls at 4:1; it recovers with
 * a slow release, and makeup gain lifts the whole mix. The limiter stays as the final safety stage.
 */
internal class PianoBusCompressor(
    sampleRate: Int,
    private val threshold: Double = 0.35,
    private val ratio: Double = 4.0,
    private val makeupGain: Double = 1.5,
    lookAheadSeconds: Double = 0.002,
    attackSeconds: Double = 0.00025,
    releaseSeconds: Double = 0.2,
) {
    private val delay = DoubleArray(maxOf(1, (lookAheadSeconds * sampleRate).toInt()))
    private val levels = DoubleArray(delay.size)
    private var cursor = 0
    private var windowPeak = 0.0
    private var gain = 1.0
    private val attack = exp(-1.0 / (attackSeconds * sampleRate))
    private val release = exp(-1.0 / (releaseSeconds * sampleRate))

    /** Current gain reduction in dB (0 or negative); for diagnostics. */
    var gainReductionDb: Double = 0.0
        private set

    /** Steady-state output peak for a sustained input peak of [level]. */
    fun staticCurve(level: Double): Double {
        val gain = if (level > threshold) Math.pow(level / threshold, 1.0 / ratio - 1.0) else 1.0
        return level * gain * makeupGain
    }

    fun process(sample: Double): Double {
        val input = if (sample.isFinite()) sample else 0.0
        val level = abs(input)
        val delayed = delay[cursor]
        val leaving = levels[cursor]
        delay[cursor] = input
        levels[cursor] = level
        cursor = (cursor + 1) % delay.size
        // Peak of the look-ahead window; rescan only when the old peak leaves it.
        if (level >= windowPeak) {
            windowPeak = level
        } else if (leaving >= windowPeak) {
            windowPeak = levels.max()
        }
        val target = if (windowPeak > threshold) Math.pow(windowPeak / threshold, 1.0 / ratio - 1.0) else 1.0
        val coefficient = if (target < gain) attack else release
        gain = target + (gain - target) * coefficient
        gainReductionDb = 20.0 * kotlin.math.log10(gain)
        return delayed * gain * makeupGain
    }
}

/** Running peak/RMS of the output bus, reported in dBFS for level diagnostics. */
internal class PianoLevelMeter {
    private var peak = 0.0
    private var sumSquares = 0.0
    private var count = 0L
    var maxGainReductionDb = 0.0
        private set

    fun add(
        sample: Float,
        gainReductionDb: Double,
    ) {
        val a = kotlin.math.abs(sample.toDouble())
        if (a > peak) peak = a
        sumSquares += a * a
        count += 1
        if (gainReductionDb < maxGainReductionDb) maxGainReductionDb = gainReductionDb
    }

    val frames: Long
        get() = count

    fun peakDbfs(): Double = toDb(peak)

    fun rmsDbfs(): Double = if (count == 0L) -120.0 else toDb(kotlin.math.sqrt(sumSquares / count))

    fun reset() {
        peak = 0.0
        sumSquares = 0.0
        count = 0
        maxGainReductionDb = 0.0
    }

    private fun toDb(v: Double) = if (v < 1e-6) -120.0 else 20.0 * kotlin.math.log10(v)
}
