package com.example.automatic_piano_pico.domain.band

import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceNote
import com.example.automatic_piano_pico.domain.TrapsNote
import com.example.automatic_piano_pico.domain.rhythm.MusicPulse
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the arranger added, and why a part was left out. */
data class BandArrangement(
    val performance: Performance,
    val trapsNotes: Int,
    val xylophoneNotes: Int,
    val trapsReason: String,
)

/**
 * Arranges the saloon's band machines around a piano performance, the way a coin-piano arranger
 * of 1910 would cut extra tracks into the roll:
 *
 * - **Traps** follow the beat clock and the bars: bass drum on the strong beats, snare on the weak
 *   ones (woodblock in moderate passages), a cymbal crash at the top of loud eight-bar phrases, a
 *   triangle on the downbeat of quiet bars, nothing in very soft passages. Pieces whose notes do
 *   not sit on a steady grid (rubato, free-tempo recordings) get no traps.
 * - **Xylophone** doubles the melody (the top voice) on every second eight-bar phrase, when the
 *   music is loud enough, so the band breathes in and out instead of playing throughout.
 *
 * The saloon-ragtime rolls opt into a 2/4 stride arrangement with short mallet replies from
 * the first bar. The generator tag survives import and avoids matching a user score by title.
 *
 * Band notes are ordinary [PerformanceNote]s with an [Instrument] other than the piano, appended
 * after the piano's own; the scheduler keeps them off the keyboard and the audio output plays them
 * with the band's sounds.
 */
object BandArranger {
    const val TRAPS_CHANNEL = 9
    // This edition has a 2/4 chromatic run traded between both hands. Other reductions and
    // recordings bearing the same title keep the regular arrangement.
    private const val BUMBLEBEE_MXL = "05e65c9bd597f9e60996066beec6b1a775ed1e0d635e7c811dfb116657ea1a51"
    private const val PHRASE_BARS = 8
    private const val TRAPS_MIN_ENERGY = 0.35f
    private const val TRIANGLE_MIN_ENERGY = 0.18f
    private const val WOODBLOCK_MAX_ENERGY = 0.55f
    private const val CRASH_MIN_ENERGY = 0.6f
    private const val XYLOPHONE_MIN_ENERGY = 0.4f
    private const val XYLOPHONE_MIN_GAP_S = 0.07
    private const val XYLOPHONE_LOW = 65
    private const val XYLOPHONE_HIGH = 108
    private const val HIT_SECONDS = 0.12
    // On the pop rolls the pianist marks only the phrases the mallets should echo.
    private const val POP_ANSWER_CHANNEL = 3

    fun arrange(
        source: Performance,
        pulse: MusicPulse = MusicPulse.from(source),
    ): BandArrangement {
        val piano = source.notes.filter { it.instrument == Instrument.PIANO }
        if (piano.isEmpty()) return BandArrangement(source, 0, 0, "no notes")
        var nextId = (source.notes.maxOf { it.id }) + 1
        val usedChannels = piano.map { it.channel }.toSet()
        val xylophoneChannel = (15 downTo 10).firstOrNull { it !in usedChannels } ?: 15
        val band = ArrayList<PerformanceNote>()

        val steady = pulse.gridFit >= 0.75 && pulse.tempoChanges <= 6 && !(pulse.estimated && pulse.gridFit < 0.85)
        // This roll changes meter between movements. Its tempo map counts half notes
        // in the Allegro and Rondo, eighths in the Grave and Adagio.
        val sonata = source.generator?.name == "saloon-pathetique" &&
            !pulse.estimated && pulse.beatsPerBar == 2 && pulse.gridFit >= 0.75
        val trapsReason =
            when {
                sonata -> "Allegro and Rondo"
                pulse.tempoChanges > 6 -> "rubato tempo map (${pulse.tempoChanges} changes)"
                !steady -> "notes off the beat grid (fit ${"%.2f".format(pulse.gridFit)})"
                else -> "steady"
            }
        val duple = steady && pulse.beatsPerBar == 2
        val ragtime = duple && source.generator?.name == "saloon-ragtime"
        val flight = duple && source.source?.sha256 == BUMBLEBEE_MXL
        val pop = steady && pulse.beatsPerBar == 4 && source.generator?.name == "saloon-pop"
        val ballad = pop && source.source?.file == "songbie.piano"
        val city = pop && source.source?.file == "last_train.piano"
        val lastOnset = piano.maxOf { it.start }
        if (steady || sonata) {
            val bpb = pulse.beatsPerBar
            val firstBeat = ceil(pulse.beat(piano.minOf { it.start }) - 1e-6).toInt()
            val lastBeat = floor(pulse.beat(lastOnset) + 1e-6).toInt()
            for (k in firstBeat..lastBeat) {
                val t = pulse.timeOfBeat(k.toDouble())
                val sinceDownbeat = k - pulse.firstDownbeat
                val inBar = Math.floorMod(sinceDownbeat.roundToInt(), bpb)
                val bar = floor(sinceDownbeat / bpb).toInt()
                val beatSeconds = pulse.timeOfBeat(k + 1.0) - t
                val e = pulse.energy(t + min(0.25, 0.5 * beatSeconds))
                fun hit(
                    drum: Int,
                    velocity: Float,
                    at: Double = t,
                ) {
                    band += note(nextId++, at, drum, velocity, TRAPS_CHANNEL, Instrument.TRAPS, bar)
                }
                if (pop) {
                    // Let the opening breathe. Leave the last four bars to the piano.
                    val firstBar = if (ballad) 36 else 4
                    val endBar = (source.source?.measureCount ?: 0) - 4
                    if (bar !in firstBar until endBar || e < TRIANGLE_MIN_ENERGY) continue
                    val backbeat = inBar == 1 || inBar == 3
                    if (ballad) {
                        if (inBar == 0) hit(TrapsNote.BASS_DRUM, 55f + 26f * e)
                        if (inBar == 2) hit(TrapsNote.WOODBLOCK, 48f + 24f * e)
                        if (bar % 8 == 3 && inBar == 0) hit(TrapsNote.TRIANGLE, 66f)
                    } else if (backbeat) {
                        hit(if (e < WOODBLOCK_MAX_ENERGY) TrapsNote.WOODBLOCK else TrapsNote.SNARE, 60f + 31f * e)
                        if (city && inBar == 1) hit(TrapsNote.BASS_DRUM, 63f + 24f * e, t + beatSeconds / 2)
                        if (inBar == 3 && bar % 8 == 3) hit(TrapsNote.SNARE, 67f, t + beatSeconds / 2)
                    } else {
                        hit(TrapsNote.BASS_DRUM, 70f + 30f * e)
                        if (inBar == 0 && bar % 16 == 4 && e > CRASH_MIN_ENERGY) hit(TrapsNote.CRASH, 85f)
                    }
                } else if (sonata) {
                    if (beatSeconds > 0.65 || e < TRAPS_MIN_ENERGY || t >= lastOnset - 0.03) continue
                    if (inBar == 0) {
                        hit(TrapsNote.BASS_DRUM, 48f + 35f * e)
                        if (bar % 16 == 0 && e >= CRASH_MIN_ENERGY) hit(TrapsNote.CRASH, 74f)
                    } else if (bar % 2 == 1) {
                        hit(if (e < WOODBLOCK_MAX_ENERGY) TrapsNote.WOODBLOCK else TrapsNote.SNARE, 42f + 36f * e)
                    }
                } else if (flight) {
                    // Keep the drums at quarter-note speed under the sixteenths.
                    if (t >= lastOnset - 0.03) continue
                    if (inBar == 0) {
                        hit(TrapsNote.BASS_DRUM, 50f + 36f * e)
                        if (bar % 8 == 0) {
                            if (e < WOODBLOCK_MAX_ENERGY) hit(TrapsNote.TRIANGLE, 74f)
                            else hit(TrapsNote.CRASH, 79f)
                        }
                    } else {
                        hit(if (e < WOODBLOCK_MAX_ENERGY) TrapsNote.WOODBLOCK else TrapsNote.SNARE, 55f + 33f * e)
                    }
                } else if (ragtime) {
                    if (bar < 0 || e < TRIANGLE_MIN_ENERGY) continue
                    val line = bar % 16
                    val light = e < WOODBLOCK_MAX_ENERGY
                    if (inBar == 0) {
                        hit(TrapsNote.BASS_DRUM, 78f + 32f * e)
                        if (line == 0) hit(TrapsNote.CRASH, 90f)
                        if (line == 8 || (light && line % 4 == 2)) hit(TrapsNote.TRIANGLE, 88f)
                    } else if (t < lastOnset - 0.03) {
                        // Leave the last accent to the closing chord below.
                        val drum = if (light || line % 4 == 1) TrapsNote.WOODBLOCK else TrapsNote.SNARE
                        hit(drum, 79f + 27f * e)
                        if (line % 4 == 3 && t + beatSeconds * 0.5 < lastOnset) {
                            hit(TrapsNote.SNARE, 67f, t + beatSeconds * 0.5)
                        }
                    }
                } else if (e >= TRAPS_MIN_ENERGY) {
                    val strong = isStrong(inBar, bpb)
                    if (strong) {
                        hit(TrapsNote.BASS_DRUM, 70f + 45f * e + if (inBar == 0) 8f else 0f)
                    } else {
                        val weak = if (e < WOODBLOCK_MAX_ENERGY) TrapsNote.WOODBLOCK else TrapsNote.SNARE
                        hit(weak, 55f + 45f * e)
                        if (bpb == 2 && e > 0.7f) hit(TrapsNote.SNARE, 45f + 30f * e, t + beatSeconds / 2.0)
                    }
                    if (inBar == 0 && Math.floorMod(bar, PHRASE_BARS) == 0 && e >= CRASH_MIN_ENERGY) {
                        hit(TrapsNote.CRASH, 80f + 30f * e)
                    }
                } else if (e >= TRIANGLE_MIN_ENERGY && inBar == 0) {
                    hit(TrapsNote.TRIANGLE, 50f + 40f * e)
                }
            }
            // A closing crash with the last chord, when it is a loud one.
            val finalChord = piano.filter { it.start >= lastOnset - 0.03 }
            if (!pop && finalChord.size >= 2 && (ragtime || flight || pulse.energy(lastOnset + 0.05) >= CRASH_MIN_ENERGY)) {
                val lastBar = finalChord.maxOf { it.measure } - 1
                band += note(nextId++, lastOnset, TrapsNote.CRASH, 105f, TRAPS_CHANNEL, Instrument.TRAPS, lastBar)
                band += note(nextId++, lastOnset, TrapsNote.BASS_DRUM, 110f, TRAPS_CHANNEL, Instrument.TRAPS, lastBar)
            }
        }
        val trapsCount = band.size

        // Pick one voice per onset, leaving space for the piano between answers.
        var lastXylophone = Double.NEGATIVE_INFINITY
        val treble = when {
            pop -> piano.filter { it.channel == POP_ANSWER_CHANNEL }
            ragtime -> piano.filter { it.hand == Hand.RIGHT }
            else -> piano
        }
        for (melody in melodyLine(treble, if (flight || pop) 50 else 67)) {
            val bar = max(0, melody.measure - 1)
            if (sonata && pulse.pulseSeconds(melody.start) > 0.65) continue
            if (flight) {
                // Follow the eighths, then catch all four sixteenths at phrase turns.
                val step = (pulse.beat(melody.start) * 4).roundToInt()
                if (bar % 4 != 3 && step % 2 != 0) continue
            } else if (ragtime) {
                // Echo the syncopations in the call, then take the full tune in the reply.
                val step = (pulse.beat(melody.start) * 4).roundToInt()
                if (bar % 4 < 2 && step % 4 == 0) continue
            } else if (!pop) {
                if (bar / PHRASE_BARS % 2 == 0) continue
                if (pulse.energy(melody.start + 0.05) < XYLOPHONE_MIN_ENERGY) continue
            }
            if (melody.start - lastXylophone < XYLOPHONE_MIN_GAP_S) continue
            // Answer above the keys so the short mallet attacks carry over the piano.
            val lift = pop || (ragtime && (bar % 4 < 2 || bar % 16 >= 8))
            var midi = melody.midi + if (lift) 12 else 0
            val low = if (flight) 72 else XYLOPHONE_LOW
            while (midi < low) midi += 12
            while (midi > XYLOPHONE_HIGH) midi -= 12
            band +=
                PerformanceNote(
                    id = nextId++,
                    start = melody.start,
                    duration = min(melody.duration, 0.6).coerceAtLeast(0.05),
                    midi = midi,
                    velocity =
                        when {
                            pop -> (melody.velocity + if (ballad) 0 else 16).coerceAtMost(127)
                            ragtime -> (melody.velocity + 50).coerceAtMost(127)
                            flight -> (melody.velocity + 23).coerceAtMost(127)
                            else -> (melody.velocity * 0.85).roundToInt().coerceIn(1, 127)
                        },
                    hand = Hand.RIGHT,
                    finger = 1,
                    measure = melody.measure,
                    staff = 0,
                    cost = 0.0,
                    channel = xylophoneChannel,
                    instrument = Instrument.XYLOPHONE,
                )
            lastXylophone = melody.start
        }

        val arranged = source.copy(notes = source.notes + band)
        return BandArrangement(arranged, trapsCount, band.size - trapsCount, trapsReason)
    }

    /** Strong beats get the bass drum: 1 in 2/4 and 3/4, 1 and 3 in 4/4, the first of each half otherwise. */
    private fun isStrong(
        inBar: Int,
        beatsPerBar: Int,
    ): Boolean =
        when (beatsPerBar) {
            2, 3 -> inBar == 0
            4 -> inBar == 0 || inBar == 2
            else -> inBar == 0 || inBar == beatsPerBar / 2 + beatsPerBar % 2
        }

    /** The highest note of each onset within the selected register. */
    private fun melodyLine(notes: List<PerformanceNote>, low: Int): List<PerformanceNote> {
        val sorted = notes.sortedBy { it.start }
        val out = ArrayList<PerformanceNote>()
        var i = 0
        while (i < sorted.size) {
            var j = i
            var top = sorted[i]
            while (j < sorted.size && sorted[j].start - sorted[i].start < 0.03) {
                if (sorted[j].midi > top.midi) top = sorted[j]
                j += 1
            }
            if (top.midi >= low) out += top
            i = j
        }
        return out
    }

    private fun note(
        id: Int,
        start: Double,
        midi: Int,
        velocity: Float,
        channel: Int,
        instrument: Instrument,
        bar: Int,
    ) = PerformanceNote(
        id = id,
        start = start,
        duration = HIT_SECONDS,
        midi = midi,
        velocity = velocity.roundToInt().coerceIn(1, 127),
        hand = Hand.RIGHT,
        finger = 1,
        measure = bar + 1,
        staff = 0,
        cost = 0.0,
        channel = channel,
        instrument = instrument,
    )
}
