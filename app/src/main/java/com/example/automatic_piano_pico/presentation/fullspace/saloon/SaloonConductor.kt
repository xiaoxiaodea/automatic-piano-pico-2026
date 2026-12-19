package com.example.automatic_piano_pico.presentation.fullspace.saloon

import android.os.Handler
import android.util.Log
import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceNote
import com.example.automatic_piano_pico.domain.rhythm.MusicPulse
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollSource
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp

/** One frame of musical state shared by everything in the saloon that moves with the music. */
class PulseFrame {
    /** Visual playback position, seconds (the same clock as the keys and the roll). */
    var position = 0.0
    var duration = 0.0

    /** Roll paper travel, metres. */
    var travel = 0f

    /** Inertial phases for rotating machinery. The score, paper, and strikes stay on [position]. */
    var motionSeconds = 0.0
    var motionBar = 0.0
    /** Alternating strokes follow the score. The ornamental wheels share a forward-only tick. */
    var motionPulse = 0.0
    var wheelSeconds = 0.0
    var motionRate = 0f
    var motionBarsPerSecond = 0f
    var motionActivity = 0f

    /** Measured playback rate (1 = notated tempo), smoothed. */
    var rate = 0f

    /** 1 while the music moves, easing to 0 over about a second when it stops. */
    var activity = 0f
    var pulse = 0.0
    var beat = 0.0
    var bar = 0.0
    var pulseSeconds = 1.0
    var energy = 0f
    var bass = 0f
    var sustain = false

    /** Wall-clock seconds since the previous frame. */
    var dt = 0f

    /** Band notes (xylophone, traps) that started since the previous frame. */
    val bandHits = ArrayList<PerformanceNote>()
}

/**
 * Turns the scheduler's playback position into a [PulseFrame] every display frame. The piece's
 * [MusicPulse] is prepared on a background thread whenever the performance changes. The paper
 * keeps its scheduler position while the analysis is pending. Main thread only, except the analysis.
 */
class SaloonConductor(
    private val source: PianoRollSource,
    private val mainHandler: Handler,
) {
    val frame = PulseFrame()
    private val drive = SaloonDriveClock()
    private val metronome = MetronomeMotion()
    private val executor: ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, "saloon-music-pulse").apply { isDaemon = true } }
    private var pulse = MusicPulse.EMPTY
    private var pulsePerformance: Performance? = null
    private var pendingPerformance: Performance? = null
    private var lastPosition = Double.NaN
    private var bandNotes: List<PerformanceNote> = emptyList()
    private var bandCursor = 0
    private var lastNanos = 0L
    @Volatile private var released = false

    fun update(nowNanos: Long) {
        val performance = source.rollPerformance()
        when {
            performance === pulsePerformance -> pendingPerformance = null
            performance == null || performance !== pendingPerformance -> analyse(performance)
        }
        val playingRate = if (performance == null) 0.0 else source.rollPlaybackRate()
        val ready = performance === pulsePerformance
        val music = if (ready) pulse else MusicPulse.EMPTY
        val f = frame
        f.dt = if (lastNanos == 0L) 0f else ((nowNanos - lastNanos) / 1e9f).coerceIn(0f, 0.1f)
        lastNanos = nowNanos
        val position = if (performance == null) 0.0 else source.rollPositionSeconds()
        val moved = if (lastPosition.isNaN()) 0.0 else position - lastPosition
        lastPosition = position
        val seek = moved < -0.001 || moved > 0.5
        val advancing = playingRate > 0.0 && !seek && moved > 1e-5
        if (f.dt > 0f) {
            if (!seek && (playingRate > 0.0 || moved == 0.0)) {
                val measured = (moved / f.dt).toFloat().coerceIn(0f, 3f)
                f.rate += (measured - f.rate) * (1f - exp(-f.dt / RATE_SECONDS))
            }
            val target = if (advancing) 1f else 0f
            val tau = if (target > f.activity) RISE_SECONDS else FALL_SECONDS
            f.activity += (target - f.activity) * (1f - exp(-f.dt / tau))
            if (abs(f.activity - target) < 0.001f) f.activity = target
        }
        f.bandHits.clear()
        if (ready && advancing && bandNotes.isNotEmpty()) {
            while (bandCursor < bandNotes.size && bandNotes[bandCursor].start <= position) {
                if (bandNotes[bandCursor].start > position - moved - 1e-9) f.bandHits += bandNotes[bandCursor]
                bandCursor += 1
            }
        } else if (ready && (seek || moved < 0.0 || (playingRate == 0.0 && moved > 0.0))) {
            bandCursor = firstBandNoteAfter(position)
        }
        f.position = position
        f.duration = performance?.duration ?: 0.0
        f.travel = (position * PlayerPianoMotion.NOMINAL_PAPER_SPEED).toFloat()
        f.beat = music.beat(position)
        f.pulse = music.pulse(position)
        f.bar = music.bar(position)
        f.pulseSeconds = music.pulseSeconds(position)
        f.energy = music.energy(position)
        f.bass = music.bass(position)
        f.sustain = music.sustainDown(position)
        drive.update(nowNanos, playingRate, f.pulseSeconds, music.beatsPerBar / music.beatsPerPulse)
        f.motionSeconds = drive.seconds
        f.motionBar = drive.bar
        metronome.update(drive, f.pulse, playingRate > 0.0 && ready && music !== MusicPulse.EMPTY, seek)
        f.motionPulse = metronome.swing
        f.wheelSeconds = metronome.wheelSeconds
        f.motionRate = drive.rate
        f.motionBarsPerSecond = drive.barsPerSecond
        f.motionActivity = drive.activity
    }

    private fun firstBandNoteAfter(position: Double): Int {
        var lo = 0
        var hi = bandNotes.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (bandNotes[mid].start <= position) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun release() {
        released = true
        executor.shutdownNow()
    }

    private fun analyse(performance: Performance?) {
        pendingPerformance = performance
        if (performance == null) {
            pulse = MusicPulse.EMPTY
            pulsePerformance = null
            pendingPerformance = null
            bandNotes = emptyList()
            bandCursor = 0
            return
        }
        executor.execute {
            val built = runCatching { MusicPulse.from(performance) }.getOrElse { MusicPulse.EMPTY }
            mainHandler.post {
                if (!released && pendingPerformance === performance) {
                    pulse = built
                    pulsePerformance = performance
                    pendingPerformance = null
                    lastPosition = Double.NaN
                    bandNotes = performance.notes.filter { it.instrument != Instrument.PIANO }.sortedBy { it.start }
                    bandCursor = firstBandNoteAfter(source.rollPositionSeconds())
                    Log.i(
                        LOG_TAG,
                        "music_pulse_ready pulse_s=${"%.3f".format(built.pulseSeconds(0.0))} beats_per_bar=${built.beatsPerBar} " +
                            "grid_fit=${"%.2f".format(built.gridFit)} estimated=${built.estimated}",
                    )
                }
            }
        }
    }

    private companion object {
        const val RATE_SECONDS = 0.4f
        const val RISE_SECONDS = 0.25f
        const val FALL_SECONDS = 0.7f
        const val LOG_TAG = "AutomaticPiano"
    }
}
