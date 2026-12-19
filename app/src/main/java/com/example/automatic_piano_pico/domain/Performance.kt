package com.example.automatic_piano_pico.domain

enum class Hand(val wireValue: String) {
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromWireValue(value: String): Hand? = entries.firstOrNull { it.wireValue == value }
    }
}

data class PerformanceNote(
    val id: Int,
    val start: Double,
    val duration: Double,
    val midi: Int,
    val velocity: Int,
    val hand: Hand,
    val finger: Int,
    val measure: Int,
    val staff: Int,
    val cost: Double,
    val channel: Int = 0,
    /** Which instrument plays the note. Only runtime band arrangements use anything but the piano. */
    val instrument: Instrument = Instrument.PIANO,
) {
    val end: Double
        get() = start + duration
}

/**
 * The instruments of the saloon's mechanical band. The piano plays the performance; the others are
 * arranged from it at runtime (see `domain.band.BandArranger`) and are never written to files.
 */
enum class Instrument {
    PIANO,

    /** The xylophone automaton: rosewood bars struck by pneumatic mallets. */
    XYLOPHONE,

    /** The drum machine's traps: bass drum, snare, cymbal, triangle and woodblock (GM drum numbers). */
    TRAPS,
}

/** General MIDI drum numbers used by the traps. */
object TrapsNote {
    const val BASS_DRUM = 36
    const val SNARE = 38
    const val CRASH = 49
    const val WOODBLOCK = 76
    const val TRIANGLE = 81
    val ALL = intArrayOf(BASS_DRUM, SNARE, CRASH, WOODBLOCK, TRIANGLE)
}

enum class PerformanceControlType(val wireValue: String) {
    SUSTAIN("sustain");

    companion object {
        fun fromWireValue(value: String): PerformanceControlType? =
            entries.firstOrNull { it.wireValue == value }
    }
}

data class PerformanceControl(
    val time: Double,
    val type: PerformanceControlType,
    val channel: Int,
    val down: Boolean,
)

data class TempoPoint(
    val beat: Double,
    val bpm: Double,
    val time: Double,
)

data class PerformanceSource(
    val file: String?,
    val sha256: String?,
    val timeUnit: String?,
    val startMeasure: Int?,
    val measureCount: Int?,
)

data class PerformanceGenerator(
    val name: String?,
    val version: String?,
    val handSize: String?,
    val depth: Int?,
)

data class NoteEndEvent(
    val time: Double,
    val note: PerformanceNote,
)

sealed interface PerformanceEvent {
    val time: Double

    data class NoteOff(
        val note: PerformanceNote,
    ) : PerformanceEvent {
        override val time: Double = note.end
    }

    data class Control(
        val control: PerformanceControl,
    ) : PerformanceEvent {
        override val time: Double = control.time
    }

    data class NoteOn(
        val note: PerformanceNote,
    ) : PerformanceEvent {
        override val time: Double = note.start
    }
}

data class Performance(
    val schema: String,
    val version: Int,
    val title: String,
    val duration: Double,
    val source: PerformanceSource?,
    val generator: PerformanceGenerator?,
    val tempos: List<TempoPoint>,
    val notes: List<PerformanceNote>,
    val noteEndEvents: List<NoteEndEvent>,
    val controls: List<PerformanceControl> = emptyList(),
) {
    /**
     * The scheduler's single canonical stream. Equal timestamps always dispatch Note Off first,
     * then sustain changes, then Note On. This deliberately releases the visual key at Note Off
     * while allowing the audio output to retain the voice according to its channel pedal state.
     */
    val events: List<PerformanceEvent> =
        buildList(notes.size * 2 + controls.size) {
            notes.forEach { note ->
                add(PerformanceEvent.NoteOff(note))
                add(PerformanceEvent.NoteOn(note))
            }
            controls.forEach { control -> add(PerformanceEvent.Control(control)) }
        }.sortedWith(PERFORMANCE_EVENT_COMPARATOR)
}

private val PERFORMANCE_EVENT_COMPARATOR =
    Comparator<PerformanceEvent> { left, right ->
        val timeComparison = left.time.compareTo(right.time)
        if (timeComparison != 0) {
            return@Comparator timeComparison
        }
        val priorityComparison = left.priority().compareTo(right.priority())
        if (priorityComparison != 0) {
            return@Comparator priorityComparison
        }
        val channelComparison = left.channel().compareTo(right.channel())
        if (channelComparison != 0) {
            return@Comparator channelComparison
        }
        val midiComparison = left.midi().compareTo(right.midi())
        if (midiComparison != 0) {
            return@Comparator midiComparison
        }
        left.stableId().compareTo(right.stableId())
    }

private fun PerformanceEvent.priority(): Int =
    when (this) {
        is PerformanceEvent.NoteOff -> 0
        is PerformanceEvent.Control -> 1
        is PerformanceEvent.NoteOn -> 2
    }

private fun PerformanceEvent.channel(): Int =
    when (this) {
        is PerformanceEvent.NoteOff -> note.channel
        is PerformanceEvent.Control -> control.channel
        is PerformanceEvent.NoteOn -> note.channel
    }

private fun PerformanceEvent.midi(): Int =
    when (this) {
        is PerformanceEvent.NoteOff -> note.midi
        is PerformanceEvent.Control -> -1
        is PerformanceEvent.NoteOn -> note.midi
    }

private fun PerformanceEvent.stableId(): Int =
    when (this) {
        is PerformanceEvent.NoteOff -> note.id
        is PerformanceEvent.Control -> if (control.down) 1 else 0
        is PerformanceEvent.NoteOn -> note.id
    }
