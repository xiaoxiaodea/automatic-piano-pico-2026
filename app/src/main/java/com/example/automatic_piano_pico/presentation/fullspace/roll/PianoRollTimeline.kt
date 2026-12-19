package com.example.automatic_piano_pico.presentation.fullspace.roll

import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry

/** One perforation: a piano note expressed in performance seconds. */
data class RollNote(
    val start: Double,
    val end: Double,
    val midi: Int,
)

/**
 * Time-indexed perforations of a player-piano roll.
 *
 * The roll window shows [PianoRollWindowSpec.pastSeconds] below the tracker bar and
 * [PianoRollWindowSpec.futureSeconds] above it. Queries never allocate per call so the renderer
 * can run them every display frame.
 */
class PianoRollTimeline(notes: List<RollNote>) {
    val notes: List<RollNote> =
        notes
            .filter { it.midi in PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI }
            .filter { it.end > it.start }
            .sortedWith(compareBy<RollNote>({ it.start }, { it.midi }))

    private val starts = DoubleArray(this.notes.size) { this.notes[it].start }
    private val maxDuration = this.notes.maxOfOrNull { it.end - it.start } ?: 0.0

    val size: Int
        get() = notes.size

    /**
     * Calls [action] with the index of every note intersecting `[position - past, position + future)`,
     * ordered by start time, stopping after [limit] notes.
     *
     * Ordering by start time means a dense passage that exceeds [limit] drops the furthest-future
     * perforations first, so the notes at and near the tracker bar always stay visible.
     */
    inline fun forEachVisible(
        position: Double,
        spec: PianoRollWindowSpec,
        limit: Int,
        action: (Int) -> Unit,
    ) {
        if (size == 0 || limit <= 0) return
        val windowStart = position - spec.pastSeconds
        val windowEnd = position + spec.futureSeconds
        var index = firstCandidate(windowStart)
        var emitted = 0
        while (index < size && emitted < limit) {
            val note = notes[index]
            if (note.start >= windowEnd) break
            if (note.end > windowStart) {
                action(index)
                emitted += 1
            }
            index += 1
        }
    }

    /** Marks `lanes[midi - 21]` for every note sounding exactly at [position]. */
    fun markReadingLanes(
        position: Double,
        lanes: BooleanArray,
    ) {
        require(lanes.size == PianoKeyboardGeometry.KEY_COUNT)
        lanes.fill(false)
        if (size == 0) return
        var index = firstCandidate(position)
        while (index < size) {
            val note = notes[index]
            if (note.start > position) break
            if (note.end > position) {
                lanes[note.midi - PianoKeyboardGeometry.FIRST_MIDI] = true
            }
            index += 1
        }
    }

    /** First index whose note can still be sounding at [time]. */
    @PublishedApi
    internal fun firstCandidate(time: Double): Int {
        val earliestStart = time - maxDuration
        var low = 0
        var high = size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (starts[mid] < earliestStart) low = mid + 1 else high = mid
        }
        return low
    }

    companion object {
        val EMPTY = PianoRollTimeline(emptyList())

        fun from(performance: Performance): PianoRollTimeline =
            PianoRollTimeline(
                // Piano lanes only: band notes are not cut into this roll's 88 note tracks.
                performance.notes.filter { it.instrument == Instrument.PIANO }.map { RollNote(it.start, it.end, it.midi) }
            )
    }
}

/**
 * Visible span of the roll around the tracker bar, in performance seconds.
 *
 * Paper travels downward like a real roll: future notes appear at the top and are read when they
 * cross the tracker bar near the bottom of the window.
 */
data class PianoRollWindowSpec(
    val pastSeconds: Double = 0.7,
    val futureSeconds: Double = 3.3,
) {
    init {
        require(pastSeconds >= 0.0 && futureSeconds > 0.0)
    }

    val totalSeconds: Double
        get() = pastSeconds + futureSeconds

    /** Clamps a note to the window around [position]; returns false when nothing is visible. */
    fun clip(
        note: RollNote,
        position: Double,
        out: DoubleArray,
    ): Boolean {
        val start = maxOf(note.start, position - pastSeconds)
        val end = minOf(note.end, position + futureSeconds)
        if (end <= start) return false
        out[0] = start
        out[1] = end
        return true
    }
}

/** Lane centre across the roll width, in `[-0.5, 0.5]`; bass on the left as on a real roll. */
fun rollLaneOffset(midi: Int): Float {
    require(midi in PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI)
    val lane = midi - PianoKeyboardGeometry.FIRST_MIDI
    return (lane + 0.5f) / PianoKeyboardGeometry.KEY_COUNT - 0.5f
}
