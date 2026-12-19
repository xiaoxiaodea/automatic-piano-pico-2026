package com.example.automatic_piano_pico.domain.rhythm

import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceControlType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The rhythm of one piece, prepared once so the room's machines can move with it: a beat clock,
 * bars, a felt pulse, the sustain pedal, and envelopes for overall energy, bass hits and melody
 * notes. Everything is a pure function of the playback position in seconds, so pause, seek and
 * tempo changes keep the room in step with the keys and the roll.
 *
 * The beat clock comes from the performance's tempo map. When the notes do not sit on that grid
 * (a free-tempo MIDI recording keeps the default 120 BPM map), a periodicity search over the
 * onsets picks the steady pulse that fits best instead.
 */
class MusicPulse private constructor(
    private val anchors: List<Anchor>,
    /** Beats per felt pulse: 0.5, 1 or 2, so a pulse lasts between about 0.4 and 1.2 s. */
    val beatsPerPulse: Double,
    val beatsPerBar: Int,
    private val barOffsetBeats: Double,
    private val energy: FloatArray,
    private val bass: FloatArray,
    private val melody: FloatArray,
    private val sustain: List<ClosedFloatingPointRange<Double>>,
    /** Velocity-weighted share of onsets that sit on the beat grid (0..1). */
    val gridFit: Double,
    val estimated: Boolean,
) {
    private class Anchor(
        val time: Double,
        val beat: Double,
        val beatsPerSecond: Double,
    )

    /** Continuous beat count at [seconds]. */
    fun beat(seconds: Double): Double {
        if (anchors.isEmpty()) return seconds * 2.0
        var lo = 0
        var hi = anchors.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (anchors[mid].time <= seconds) lo = mid else hi = mid - 1
        }
        val a = anchors[lo]
        return a.beat + (seconds - a.time) * a.beatsPerSecond
    }

    /** Time in seconds at which the beat count reaches [beat] (the inverse of [beat]). */
    fun timeOfBeat(beat: Double): Double {
        if (anchors.isEmpty()) return beat / 2.0
        var lo = 0
        var hi = anchors.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (anchors[mid].beat <= beat) lo = mid else hi = mid - 1
        }
        val a = anchors[lo]
        return a.time + (beat - a.beat) / a.beatsPerSecond
    }

    /** Number of tempo changes in the map: many changes mean rubato, where a band would clash. */
    val tempoChanges: Int
        get() = anchors.zipWithNext().count { (a, b) -> abs(a.beatsPerSecond - b.beatsPerSecond) > 1e-6 }

    /** Beat count of the first downbeat (bar line). */
    val firstDownbeat: Double
        get() = barOffsetBeats

    /** Continuous felt-pulse count; integer values fall on pulses. */
    fun pulse(seconds: Double): Double = beat(seconds) / beatsPerPulse

    /** Continuous bar count; integer values fall on downbeats. */
    fun bar(seconds: Double): Double = (beat(seconds) - barOffsetBeats) / beatsPerBar

    /** Seconds per felt pulse at [seconds]. */
    fun pulseSeconds(seconds: Double): Double {
        val b0 = beat(seconds)
        val b1 = beat(seconds + 0.05)
        val beatsPerSecond = ((b1 - b0) / 0.05).coerceAtLeast(1e-3)
        return beatsPerPulse / beatsPerSecond
    }

    /** How busy and loud the music is right now (0 silent .. 1 full). */
    fun energy(seconds: Double): Float = sample(energy, seconds)

    /** A decaying spike after each heavy bass note (0..1). */
    fun bass(seconds: Double): Float = sample(bass, seconds)

    /** A decaying spike after each melody (top-voice) note (0..1). */
    fun melody(seconds: Double): Float = sample(melody, seconds)

    fun sustainDown(seconds: Double): Boolean = sustain.any { seconds in it }

    private fun sample(
        series: FloatArray,
        seconds: Double,
    ): Float {
        if (series.isEmpty() || seconds < 0.0) return 0f
        val x = seconds * RATE
        val i = floor(x).toInt()
        if (i >= series.size - 1) return series.last()
        val f = (x - i).toFloat()
        return series[i] * (1f - f) + series[i + 1] * f
    }

    companion object {
        const val RATE = 50.0
        private const val ENERGY_DECAY_S = 0.45
        private const val BASS_DECAY_S = 0.14
        private const val MELODY_DECAY_S = 0.11
        private const val BASS_TOP_MIDI = 48
        private const val GRID_TOLERANCE_BEATS = 0.035
        private const val MIN_GRID_FIT = 0.7

        val EMPTY =
            MusicPulse(emptyList(), 1.0, 4, 0.0, FloatArray(0), FloatArray(0), FloatArray(0), emptyList(), 0.0, false)

        fun from(performance: Performance): MusicPulse {
            // The piano carries the music; band notes arranged from it would only echo it.
            val notes = performance.notes.filter { it.instrument == Instrument.PIANO }
            if (notes.isEmpty()) return EMPTY
            val onsets = notes.map { it.start to weight(it.velocity) }

            var anchors =
                performance.tempos.sortedBy { it.time }.map { Anchor(it.time, it.beat, it.bpm / 60.0) }
            if (anchors.isEmpty()) anchors = listOf(Anchor(0.0, 0.0, 2.0))
            var fit = gridFit(anchors, onsets)
            var estimated = false
            if (fit < MIN_GRID_FIT) {
                val (period, phase) = estimatePulse(onsets)
                val candidate = listOf(Anchor(phase, 0.0, 1.0 / period))
                val candidateFit = gridFit(candidate, onsets)
                if (candidateFit > fit) {
                    anchors = candidate
                    fit = candidateFit
                    estimated = true
                }
            }
            val probe = MusicPulse(anchors, 1.0, 4, 0.0, FloatArray(0), FloatArray(0), FloatArray(0), emptyList(), fit, estimated)

            // Felt pulse: halve or double the notated beat so a pulse lasts about 0.4–1.2 s.
            val beatSeconds = 1.0 / anchors.map { it.beatsPerSecond }.median()
            val beatsPerPulse =
                when {
                    beatSeconds < 0.4 -> 2.0
                    beatSeconds > 1.2 -> 0.5
                    else -> 1.0
                }

            val (beatsPerBar, barOffset) = if (estimated) 4 to 0.0 else bars(performance, probe)

            val frames = (performance.duration * RATE).toInt() + 2
            val energy = FloatArray(frames)
            val bass = FloatArray(frames)
            val melody = FloatArray(frames)
            for (note in notes) {
                val i = (note.start * RATE).roundToInt().coerceIn(0, frames - 1)
                val w = weight(note.velocity).toFloat()
                energy[i] += w
                if (note.midi < BASS_TOP_MIDI) bass[i] += w * (1f + (BASS_TOP_MIDI - note.midi) / 24f)
            }
            for (i in melodyFrames(performance, frames)) melody[i.first] = max(melody[i.first], i.second)
            decay(energy, ENERGY_DECAY_S)
            decay(bass, BASS_DECAY_S)
            decay(melody, MELODY_DECAY_S)
            normalize(energy, 0.95)
            normalize(bass, 0.97)
            normalize(melody, 0.97)

            return MusicPulse(
                anchors = anchors,
                beatsPerPulse = beatsPerPulse,
                beatsPerBar = beatsPerBar,
                barOffsetBeats = barOffset,
                energy = energy,
                bass = bass,
                melody = melody,
                sustain = sustainSpans(performance),
                gridFit = fit,
                estimated = estimated,
            )
        }

        private fun weight(velocity: Int): Double {
            val v = velocity.coerceIn(1, 127) / 127.0
            return v * sqrt(v)
        }

        /** Share of onset weight within a hair of a quarter- or triplet-beat grid line. */
        private fun gridFit(
            anchors: List<Anchor>,
            onsets: List<Pair<Double, Double>>,
        ): Double {
            val probe = MusicPulse(anchors, 1.0, 4, 0.0, FloatArray(0), FloatArray(0), FloatArray(0), emptyList(), 0.0, false)
            var hit = 0.0
            var total = 0.0
            for ((t, w) in onsets) {
                val b = probe.beat(t)
                val frac = b - floor(b)
                val onGrid =
                    nearGrid(frac, 4) || nearGrid(frac, 3)
                if (onGrid) hit += w
                total += w
            }
            return if (total > 0.0) hit / total else 0.0
        }

        private fun nearGrid(
            frac: Double,
            divisions: Int,
        ): Boolean {
            val x = frac * divisions
            return abs(x - x.roundToInt()) / divisions < GRID_TOLERANCE_BEATS
        }

        /**
         * Steady pulse that best explains the onsets. A coarse pass scores the vector strength of
         * the onsets at each candidate period (50–180 BPM) within 20 s windows, so slight drift
         * does not decorrelate a long piece, weighted toward a moderate ~100 BPM so a period and
         * its subdivisions do not tie. A fine pass then locks the period over the whole piece.
         * Returns the period and the time of one pulse, in seconds.
         */
        internal fun estimatePulse(onsets: List<Pair<Double, Double>>): Pair<Double, Double> {
            val windowSeconds = 20.0
            var bestScore = -1.0
            var bestBpm = 100.0
            var bpm = 50.0
            while (bpm <= 180.0) {
                val period = 60.0 / bpm
                val re = HashMap<Int, Double>()
                val im = HashMap<Int, Double>()
                val total = HashMap<Int, Double>()
                for ((t, w) in onsets) {
                    val window = (t / windowSeconds).toInt()
                    val a = 2.0 * PI * t / period
                    re[window] = (re[window] ?: 0.0) + w * cos(a)
                    im[window] = (im[window] ?: 0.0) + w * sin(a)
                    total[window] = (total[window] ?: 0.0) + w
                }
                var strength = 0.0
                var weight = 0.0
                for ((window, w) in total) {
                    val r = re.getValue(window)
                    val i = im.getValue(window)
                    strength += sqrt(r * r + i * i)
                    weight += w
                }
                strength /= weight.coerceAtLeast(1e-9)
                val octaves = ln(period / 0.6) / ln(2.0)
                val score = strength * exp(-0.5 * (octaves / 0.9) * (octaves / 0.9))
                if (score > bestScore) {
                    bestScore = score
                    bestBpm = bpm
                }
                bpm += 0.5
            }
            var bestStrength = -1.0
            var bestPeriod = 60.0 / bestBpm
            var bestPhase = 0.0
            var fine = bestBpm - 0.5
            while (fine <= bestBpm + 0.5) {
                val period = 60.0 / fine
                var re = 0.0
                var im = 0.0
                for ((t, w) in onsets) {
                    val a = 2.0 * PI * t / period
                    re += w * cos(a)
                    im += w * sin(a)
                }
                val strength = sqrt(re * re + im * im)
                if (strength > bestStrength) {
                    bestStrength = strength
                    bestPeriod = period
                    val angle = atan2(im, re)
                    bestPhase = ((angle / (2.0 * PI)) * period).let { if (it < 0) it + period else it }
                }
                fine += 0.005
            }
            return bestPeriod to bestPhase
        }

        /** Beats per bar and the beat of the first downbeat, from the notes' measure numbers. */
        private fun bars(
            performance: Performance,
            clock: MusicPulse,
        ): Pair<Int, Double> {
            val firstOnset = HashMap<Int, Double>()
            for (note in performance.notes) {
                if (note.instrument != Instrument.PIANO) continue
                val b = clock.beat(note.start)
                firstOnset[note.measure] = min(firstOnset[note.measure] ?: Double.MAX_VALUE, b)
            }
            val measures = firstOnset.keys.sorted()
            val gaps =
                measures.zipWithNext().filter { (a, b) -> b == a + 1 }.map { (a, b) -> firstOnset.getValue(b) - firstOnset.getValue(a) }
            if (gaps.isEmpty()) return 4 to 0.0
            val perBar = gaps.median().roundToInt().coerceIn(2, 6)
            // Most measures start with a note on their downbeat: take the commonest offset.
            val offsets = measures.map { m -> Math.floorMod(firstOnset.getValue(m).roundToInt(), perBar) }
            val offset = offsets.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
            return perBar to offset.toDouble()
        }

        /** (frame, strength) of each top-voice onset: the highest note of a chord at or above C4. */
        private fun melodyFrames(
            performance: Performance,
            frames: Int,
        ): List<Pair<Int, Float>> {
            val out = ArrayList<Pair<Int, Float>>()
            val byOnset = performance.notes.filter { it.instrument == Instrument.PIANO }.sortedBy { it.start }
            var i = 0
            while (i < byOnset.size) {
                var j = i
                var top = byOnset[i]
                while (j < byOnset.size && byOnset[j].start - byOnset[i].start < 0.03) {
                    if (byOnset[j].midi > top.midi) top = byOnset[j]
                    j += 1
                }
                if (top.midi >= 60) {
                    val frame = (top.start * RATE).roundToInt().coerceIn(0, frames - 1)
                    out += frame to (0.4f + 0.6f * top.velocity / 127f)
                }
                i = j
            }
            return out
        }

        private fun sustainSpans(performance: Performance): List<ClosedFloatingPointRange<Double>> {
            val spans = ArrayList<ClosedFloatingPointRange<Double>>()
            val downAt = HashMap<Int, Double>()
            for (c in performance.controls.sortedBy { it.time }) {
                if (c.type != PerformanceControlType.SUSTAIN) continue
                if (c.down) {
                    downAt.putIfAbsent(c.channel, c.time)
                } else {
                    downAt.remove(c.channel)?.let { spans += it..c.time }
                }
            }
            downAt.values.forEach { spans += it..performance.duration }
            return spans
        }

        private fun decay(
            series: FloatArray,
            seconds: Double,
        ) {
            val k = exp(-1.0 / (seconds * RATE)).toFloat()
            for (i in 1 until series.size) series[i] += series[i - 1] * k
        }

        /**
         * Scales a series to 0..1 by its [percentile] value, but never by less than a third of
         * its peak: sparse spikes (a few bass notes) would otherwise all saturate.
         */
        private fun normalize(
            series: FloatArray,
            percentile: Double,
        ) {
            if (series.isEmpty()) return
            val sorted = series.sorted()
            val ref = max(sorted[((sorted.size - 1) * percentile).toInt()], sorted.last() / 3f).coerceAtLeast(1e-4f)
            for (i in series.indices) series[i] = (series[i] / ref).coerceIn(0f, 1f)
        }

        private fun List<Double>.median(): Double {
            val s = sorted()
            return if (s.isEmpty()) 1.0 else s[s.size / 2]
        }
    }
}
