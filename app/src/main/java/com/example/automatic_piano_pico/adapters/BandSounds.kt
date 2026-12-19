package com.example.automatic_piano_pico.adapters

import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.domain.TrapsNote
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sign
import kotlin.math.sin

/** Sounds of the saloon's band machines: sampled xylophone, synthesised traps. */
internal class BandSampleBank(
    val xylophone: Map<Int, PianoSample>,
    val traps: Map<Int, PianoSample>,
) {
    fun sampleFor(
        instrument: Instrument,
        midi: Int,
    ): PianoSample? =
        when (instrument) {
            Instrument.PIANO -> null
            Instrument.XYLOPHONE -> xylophone[midi]
            Instrument.TRAPS -> traps[midi]
        }

    val sampleCount: Int
        get() = xylophone.size + traps.size

    companion object {
        const val XYLOPHONE_LOW = 65
        const val XYLOPHONE_HIGH = 108

        /** Level of each band voice relative to a piano note of the same velocity. */
        fun gain(
            instrument: Instrument,
            midi: Int,
        ): Double =
            when (instrument) {
                Instrument.PIANO -> 1.0
                Instrument.XYLOPHONE -> 0.5
                Instrument.TRAPS ->
                    when (midi) {
                        TrapsNote.BASS_DRUM -> 0.8
                        TrapsNote.SNARE -> 0.45
                        TrapsNote.CRASH -> 0.32
                        TrapsNote.TRIANGLE -> 0.3
                        TrapsNote.WOODBLOCK -> 0.42
                        else -> 0.4
                    }
            }
    }
}

/** Loads the xylophone samples (FluidR3_GM, CC BY 3.0) and synthesises the traps. */
internal class AndroidBandSampleLoader(
    private val pianoLoader: AndroidPianoSampleLoader,
) {
    fun load(): BandSampleBank =
        BandSampleBank(
            xylophone =
                (BandSampleBank.XYLOPHONE_LOW..BandSampleBank.XYLOPHONE_HIGH).associateWith { midi ->
                    pianoLoader.decode("band/xylophone/x$midi.mp3")
                },
            traps =
                TrapsNote.ALL.associate { drum ->
                    drum to PianoSample(normalizePeak(TrapsSynth.render(drum, SAMPLE_RATE)), SAMPLE_RATE)
                },
        )

    private companion object {
        const val SAMPLE_RATE = 48_000
    }
}

/**
 * Synthesised traps for the drum machine. Coin-piano drums were plain military-band instruments struck by
 * pneumatic beaters, so simple physical recipes suit them: a pitch-dropping membrane for the bass
 * drum, a tuned head plus filtered noise for the snare, inharmonic metal partials for the cymbal
 * and triangle, two short wooden modes for the woodblock. Generated at load time, so no recorded
 * drum samples (and no extra licence) are needed. Deterministic for a given drum.
 */
internal object TrapsSynth {
    fun render(
        drum: Int,
        sampleRate: Int,
    ): FloatArray =
        when (drum) {
            TrapsNote.BASS_DRUM -> bassDrum(sampleRate)
            TrapsNote.SNARE -> snare(sampleRate)
            TrapsNote.CRASH -> crash(sampleRate)
            TrapsNote.TRIANGLE -> triangle(sampleRate)
            TrapsNote.WOODBLOCK -> woodblock(sampleRate)
            else -> FloatArray(0)
        }

    private fun bassDrum(sr: Int): FloatArray {
        val n = (0.75 * sr).toInt()
        val out = FloatArray(n)
        val noise = Random(36)
        var phase = 0.0
        var lp = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            val f = 50.0 + 75.0 * exp(-t / 0.035)
            phase += 2.0 * PI * f / sr
            val body = sin(phase) * exp(-t / 0.3) + 0.25 * sin(1.59 * phase) * exp(-t / 0.11)
            lp += (noise.nextGaussian() - lp) * 0.12
            val beater = lp * exp(-t / 0.006) * 0.6
            out[i] = (body + beater).toFloat()
        }
        return fadeOut(out, sr)
    }

    private fun snare(sr: Int): FloatArray {
        val n = (0.38 * sr).toInt()
        val out = FloatArray(n)
        val noise = Random(38)
        var prev = 0.0
        var hp = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            val head = 0.6 * sin(2.0 * PI * 190.0 * t) * exp(-t / 0.06) + 0.3 * sin(2.0 * PI * 335.0 * t) * exp(-t / 0.04)
            val x = noise.nextGaussian()
            hp = 0.86 * (hp + x - prev)
            prev = x
            val snares = 0.55 * hp * exp(-t / 0.12)
            out[i] = (head + snares).toFloat()
        }
        return fadeOut(out, sr)
    }

    private fun crash(sr: Int): FloatArray {
        val n = (2.2 * sr).toInt()
        val out = FloatArray(n)
        val noise = Random(49)
        val partials = doubleArrayOf(452.0, 669.7, 813.1, 1150.0, 1188.0, 1760.0, 2431.0, 3307.0)
        var prev = 0.0
        var hp = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            var metal = 0.0
            for ((k, f) in partials.withIndex()) metal += sign(sin(2.0 * PI * f * t + k)) / (k + 2)
            val x = metal * 0.35 + noise.nextGaussian() * 0.5
            hp = 0.8 * (hp + x - prev)
            prev = x
            val env = 0.55 * exp(-t / 0.7) + 0.45 * exp(-t / 0.06)
            out[i] = (hp * env).toFloat()
        }
        return fadeOut(out, sr)
    }

    private fun triangle(sr: Int): FloatArray {
        val n = (2.4 * sr).toInt()
        val out = FloatArray(n)
        val base = 1260.0
        val ratios = doubleArrayOf(1.0, 2.76, 5.40, 8.93)
        val amps = doubleArrayOf(1.0, 0.6, 0.35, 0.2)
        val decays = doubleArrayOf(1.9, 1.2, 0.8, 0.5)
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            var v = 0.0
            for (k in ratios.indices) {
                val f = base * ratios[k]
                v += amps[k] * exp(-t / decays[k]) * (sin(2.0 * PI * f * t) + 0.5 * sin(2.0 * PI * (f + 1.7) * t))
            }
            out[i] = (v * (1.0 - exp(-t / 0.0005))).toFloat()
        }
        return fadeOut(out, sr)
    }

    private fun woodblock(sr: Int): FloatArray {
        val n = (0.25 * sr).toInt()
        val out = FloatArray(n)
        val noise = Random(76)
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            val body = sin(2.0 * PI * 880.0 * t) * exp(-t / 0.045) + 0.5 * sin(2.0 * PI * 1975.0 * t) * exp(-t / 0.02)
            val click = noise.nextGaussian() * exp(-t / 0.0015) * 0.4
            out[i] = (body + click).toFloat()
        }
        return fadeOut(out, sr)
    }

    /** A 20 ms fade at the end so a one-shot never stops with a click. */
    private fun fadeOut(
        pcm: FloatArray,
        sr: Int,
    ): FloatArray {
        val fade = (0.02 * sr).toInt().coerceAtMost(pcm.size)
        for (k in 0 until fade) pcm[pcm.size - 1 - k] *= k.toFloat() / fade
        return pcm
    }
}
