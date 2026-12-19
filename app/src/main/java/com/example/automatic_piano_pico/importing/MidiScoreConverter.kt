package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.domain.NoteEndEvent
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceControl
import com.example.automatic_piano_pico.domain.PerformanceControlType
import com.example.automatic_piano_pico.domain.PerformanceGenerator
import com.example.automatic_piano_pico.domain.PerformanceNote
import com.example.automatic_piano_pico.domain.PerformanceSource
import com.example.automatic_piano_pico.domain.PerformanceValidator
import com.example.automatic_piano_pico.domain.TempoPoint
import com.example.automatic_piano_pico.library.ImportLimits
import com.example.automatic_piano_pico.library.ScoreSourceType
import java.io.File
import java.lang.Math.addExact
import java.util.ArrayDeque
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class MidiScoreConverter(
    private val maxEvents: Int = MAX_EVENTS,
    private val maxTracks: Int = MAX_TRACKS,
) : ScoreConverter {
    override val name: String = NAME
    override val version: String = VERSION

    override fun supports(sourceType: ScoreSourceType): Boolean =
        sourceType == ScoreSourceType.MIDI

    override suspend fun convert(
        source: LocalScoreSource,
        outputDirectory: File,
        onProgress: suspend (Int) -> Unit,
    ): ConversionResult {
        onProgress(45)
        val bytes = readCancellable(source.localFile)
        val coroutineContext = currentCoroutineContext()
        coroutineContext.ensureActive()
        onProgress(58)
        val parsed =
            SmfParser(maxEvents, maxTracks) {
                coroutineContext.ensureActive()
            }.parse(source.originalName, bytes)
        coroutineContext.ensureActive()
        onProgress(74)
        val performance =
            parsed.toPerformance(source) {
                coroutineContext.ensureActive()
            }
        onProgress(86)
        val result =
            normalizeAndValidate(performance, outputDirectory, parsed.diagnostics) {
                coroutineContext.ensureActive()
            }
        onProgress(90)
        return result
    }

    private suspend fun readCancellable(file: File): ByteArray {
        if (file.length() > ImportLimits.MAX_INPUT_FILE_BYTES) {
            throw ScoreConversionException("MIDI_FILE_TOO_LARGE", "MIDI exceeds the input size limit")
        }
        val expected = file.length().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val output = java.io.ByteArrayOutputStream(expected)
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size().toLong() + count > ImportLimits.MAX_INPUT_FILE_BYTES) {
                    throw ScoreConversionException(
                        "MIDI_FILE_TOO_LARGE",
                        "MIDI exceeds the input size limit",
                    )
                }
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray()
    }

    companion object {
        const val NAME = "automatic-piano-midi-smf"
        const val VERSION = "2.0.0"
        const val MAX_EVENTS = 1_000_000
        const val MAX_TRACKS = 256
    }
}

private data class MidiTempo(
    val tick: Long,
    val microsecondsPerQuarter: Int,
    val track: Int,
    val order: Int,
)

private data class MidiNoteEvent(
    val tick: Long,
    val track: Int,
    val order: Int,
    val channel: Int,
    val midi: Int,
    val velocity: Int,
    val isOn: Boolean,
)

private data class MidiNoteTicks(
    val startTick: Long,
    val endTick: Long,
    val midi: Int,
    val velocity: Int,
    val channel: Int,
    val track: Int,
    val order: Int,
)

private data class MidiControlEvent(
    val tick: Long,
    val track: Int,
    val order: Int,
    val channel: Int,
    val down: Boolean,
)

private data class ParsedSmf(
    val title: String?,
    val ppq: Int,
    val tempos: List<MidiTempo>,
    val notes: List<MidiNoteTicks>,
    val controls: List<MidiControlEvent>,
    val diagnostics: List<ConversionDiagnostic>,
) {
    fun toPerformance(
        source: LocalScoreSource,
        cancellationCheck: () -> Unit,
    ): Performance {
        val tempoMap = MidiTempoMap(ppq, tempos)
        val sortedNotes =
            notes.sortedWith(
                compareBy<MidiNoteTicks> { it.startTick }
                    .thenBy { it.track }
                    .thenBy { it.order }
                    .thenBy { it.midi }
            )
        if (sortedNotes.size > ImportLimits.MAX_PERFORMANCE_NOTES) {
            throw ScoreConversionException(
                "MIDI_NOTE_LIMIT",
                "MIDI exceeds the ${ImportLimits.MAX_PERFORMANCE_NOTES} note limit",
            )
        }
        val performanceNotes =
            sortedNotes.mapIndexed { id, note ->
                if (id and 0x3ff == 0) cancellationCheck()
                val start = tempoMap.secondsAt(note.startTick)
                val end = tempoMap.secondsAt(note.endTick)
                val hand = if (note.midi < HAND_SPLIT_MIDI) Hand.LEFT else Hand.RIGHT
                PerformanceNote(
                    id = id,
                    start = start,
                    duration = end - start,
                    midi = note.midi,
                    velocity = note.velocity,
                    hand = hand,
                    finger = deterministicFinger(note.midi, hand),
                    measure = 0,
                    staff = if (hand == Hand.LEFT) 2 else 1,
                    cost = 0.0,
                    channel = note.channel,
                )
            }
        val performanceControls =
            controls.map { control ->
                PerformanceControl(
                    time = tempoMap.secondsAt(control.tick),
                    type = PerformanceControlType.SUSTAIN,
                    channel = control.channel,
                    down = control.down,
                )
            }
        if (performanceNotes.isEmpty()) {
            val ignoredReasons =
                diagnostics.map { it.code }.distinct().sorted()
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString(prefix = " Ignored diagnostics: ", postfix = ".")
                    .orEmpty()
            throw ScoreConversionException(
                "MIDI_NO_PIANO_NOTES",
                "MIDI contains no playable piano notes in the 21..108 range.$ignoredReasons",
            )
        }
        val endEvents =
            performanceNotes.map { NoteEndEvent(it.end, it) }
                .sortedWith(compareBy<NoteEndEvent> { it.time }.thenBy { it.note.id })
        val duration =
            maxOf(
                performanceNotes.maxOf { it.end },
                performanceControls.maxOfOrNull { it.time } ?: 0.0,
            )
        return Performance(
            schema = PerformanceValidator.SCHEMA,
            version = PerformanceValidator.VERSION,
            title =
                (
                    title?.takeIf { it.isNotBlank() }
                        ?: source.originalName.titleWithoutExtension()
                    ).take(PerformanceValidator.MAX_TITLE_CHARS),
            duration = duration,
            source =
                PerformanceSource(
                    file = source.originalName,
                    sha256 = source.sourceHash,
                    timeUnit = "seconds",
                    startMeasure = null,
                    measureCount = null,
                ),
            generator =
                PerformanceGenerator(
                    name = MidiScoreConverter.NAME,
                    version = MidiScoreConverter.VERSION,
                    handSize = null,
                    depth = null,
                ),
            tempos = tempoMap.performanceTempos,
            notes = performanceNotes,
            noteEndEvents = endEvents,
            controls = performanceControls,
        )
    }
}

private class MidiTempoMap(
    private val ppq: Int,
    events: List<MidiTempo>,
) {
    private data class Segment(
        val tick: Long,
        val microsecondsPerQuarter: Int,
        val seconds: Double,
    )

    private val segments: List<Segment>
    val performanceTempos: List<TempoPoint>

    init {
        val chosenByTick = linkedMapOf<Long, MidiTempo>()
        chosenByTick[0L] = MidiTempo(0L, DEFAULT_TEMPO_US, -1, -1)
        events.sortedWith(
            compareBy<MidiTempo> { it.tick }.thenBy { it.track }.thenBy { it.order }
        ).forEach { chosenByTick[it.tick] = it }

        val built = mutableListOf<Segment>()
        var previousTick = 0L
        var previousTempo = DEFAULT_TEMPO_US
        var seconds = 0.0
        chosenByTick.toSortedMap().forEach { (tick, event) ->
            seconds +=
                (tick - previousTick).toDouble() * previousTempo.toDouble() /
                    ppq.toDouble() / MICROSECONDS_PER_SECOND
            built += Segment(tick, event.microsecondsPerQuarter, seconds)
            previousTick = tick
            previousTempo = event.microsecondsPerQuarter
        }
        segments = built
        performanceTempos =
            segments.map { segment ->
                TempoPoint(
                    beat = segment.tick.toDouble() / ppq,
                    bpm = 60_000_000.0 / segment.microsecondsPerQuarter,
                    time = segment.seconds,
                )
            }
    }

    fun secondsAt(tick: Long): Double {
        val segment = segments.last { it.tick <= tick }
        return segment.seconds +
            (tick - segment.tick).toDouble() * segment.microsecondsPerQuarter.toDouble() /
                ppq.toDouble() / MICROSECONDS_PER_SECOND
    }

    private companion object {
        const val DEFAULT_TEMPO_US = 500_000
        const val MICROSECONDS_PER_SECOND = 1_000_000.0
    }
}

private class SmfParser(
    private val maxEvents: Int,
    private val maxTracks: Int,
    private val cancellationCheck: () -> Unit,
) {
    private lateinit var fileName: String
    private lateinit var bytes: ByteArray
    private var position = 0
    private var eventCount = 0
    private val noteEvents = mutableListOf<MidiNoteEvent>()
    private val controlEvents = mutableListOf<MidiControlEvent>()
    private val tempoEvents = mutableListOf<MidiTempo>()
    private val diagnostics = linkedMapOf<String, ConversionDiagnostic>()
    private var title: String? = null

    fun parse(
        fileName: String,
        bytes: ByteArray,
    ): ParsedSmf {
        this.fileName = fileName
        this.bytes = bytes
        position = 0
        requireChunkId("MThd", bytes.size)
        val headerLength = readU32(bytes.size)
        if (headerLength != 6L) {
            fail("MIDI_INVALID_HEADER", "MThd length must be exactly 6 bytes")
        }
        val headerEnd = checkedEnd(position, headerLength, bytes.size)
        val format = readU16(headerEnd)
        val trackCount = readU16(headerEnd)
        val division = readU16(headerEnd)
        position = headerEnd

        if (format !in 0..1) {
            fail("MIDI_UNSUPPORTED_FORMAT", "Only SMF format 0 and 1 are supported; found $format")
        }
        if (trackCount !in 1..maxTracks) {
            fail("MIDI_TRACK_LIMIT", "Track count $trackCount is outside 1..$maxTracks")
        }
        if (format == 0 && trackCount != 1) {
            fail("MIDI_INVALID_HEADER", "SMF format 0 must contain exactly one track")
        }
        if (division and 0x8000 != 0) {
            fail("MIDI_UNSUPPORTED_SMPTE", "SMPTE time division is not supported")
        }
        val ppq = division and 0x7fff
        if (ppq == 0) {
            fail("MIDI_INVALID_DIVISION", "PPQ division must be greater than zero")
        }

        repeat(trackCount) { track -> parseTrack(track) }
        if (position != bytes.size) {
            fail("MIDI_TRAILING_DATA", "Unexpected data follows the declared track chunks")
        }

        val notes = pairNotes()
        val controls = normalizeControls()
        return ParsedSmf(
            title,
            ppq,
            tempoEvents,
            notes,
            controls,
            diagnostics.values.toList(),
        )
    }

    private fun parseTrack(track: Int) {
        requireChunkId("MTrk", bytes.size)
        val length = readU32(bytes.size)
        if (length > ImportLimits.MAX_INPUT_FILE_BYTES) {
            fail("MIDI_TRACK_TOO_LARGE", "Track $track exceeds the input size limit")
        }
        val end = checkedEnd(position, length, bytes.size)
        var tick = 0L
        var runningStatus: Int? = null
        var order = 0
        var endOfTrack = false
        while (position < end) {
            val delta = readVlq(end)
            tick =
                try {
                    addExact(tick, delta.toLong())
                } catch (_: ArithmeticException) {
                    fail("MIDI_TICK_OVERFLOW", "Track $track tick position overflowed")
                }
            countEvent()
            val first = peekU8(end)
            val status: Int
            if (first and 0x80 != 0) {
                status = readU8(end)
                runningStatus = status.takeIf { it in 0x80..0xef }
            } else {
                status =
                    runningStatus
                        ?: fail(
                            "MIDI_RUNNING_STATUS",
                            "Track $track uses running status before a channel status",
                        )
            }
            when {
                status in 0x80..0xef -> {
                    val kind = status and 0xf0
                    val channel = status and 0x0f
                    val firstData = readDataByte(end, track)
                    val secondData =
                        if (kind == 0xc0 || kind == 0xd0) null else readDataByte(end, track)
                    when (kind) {
                        0x80 -> {
                            val velocity = requireNotNull(secondData)
                            noteEvents +=
                                MidiNoteEvent(
                                    tick,
                                    track,
                                    order,
                                    channel,
                                    firstData,
                                    velocity,
                                    false,
                                )
                        }
                        0x90 -> {
                            val velocity = requireNotNull(secondData)
                            noteEvents +=
                                MidiNoteEvent(
                                    tick,
                                    track,
                                    order,
                                    channel,
                                    firstData,
                                    velocity,
                                    velocity != 0,
                                )
                        }
                        0xb0 -> {
                            if (firstData == 64) {
                                val value = requireNotNull(secondData)
                                controlEvents +=
                                    MidiControlEvent(
                                        tick = tick,
                                        track = track,
                                        order = order,
                                        channel = channel,
                                        down = value >= SUSTAIN_DOWN_THRESHOLD,
                                    )
                            } else {
                                warn(
                                    "MIDI_CONTROLLER_IGNORED",
                                    "Unsupported MIDI controllers are ignored without changing playback.",
                                )
                            }
                        }
                        0xa0, 0xc0, 0xd0, 0xe0 ->
                            warn(
                                "MIDI_CHANNEL_EVENT_IGNORED",
                                "Aftertouch, program-change, and pitch-bend events are ignored.",
                            )
                    }
                }
                status == 0xff -> {
                    runningStatus = null
                    val type = readU8(end)
                    if (type and 0x80 != 0) {
                        fail(
                            "MIDI_INVALID_META_TYPE",
                            "Meta-event type must be in 0x00..0x7f",
                        )
                    }
                    val size = readVlq(end)
                    val eventEnd = checkedEnd(position, size.toLong(), end)
                    when (type) {
                        0x2f -> {
                            if (size != 0) {
                                fail("MIDI_INVALID_EOT", "End of Track must have length zero")
                            }
                            endOfTrack = true
                            if (position != end) {
                                fail(
                                    "MIDI_DATA_AFTER_EOT",
                                    "Track $track contains data after End of Track",
                                )
                            }
                        }
                        0x51 -> {
                            if (size != 3) {
                                fail("MIDI_INVALID_TEMPO", "Tempo event must contain 3 bytes")
                            }
                            val tempo =
                                (readU8(eventEnd) shl 16) or
                                    (readU8(eventEnd) shl 8) or
                                    readU8(eventEnd)
                            if (tempo < MIN_TEMPO_MICROSECONDS_PER_QUARTER) {
                                fail(
                                    "MIDI_INVALID_TEMPO",
                                    "Tempo must not exceed ${PerformanceValidator.MAX_BPM} BPM",
                                )
                            }
                            tempoEvents += MidiTempo(tick, tempo, track, order)
                        }
                        0x03 -> {
                            if (title == null && size > 0) {
                                title =
                                    bytes.copyOfRange(position, eventEnd)
                                        .toString(Charsets.UTF_8)
                                        .trim()
                                        .take(MAX_TITLE_CHARS)
                            }
                        }
                    }
                    position = eventEnd
                }
                status == 0xf0 || status == 0xf7 -> {
                    runningStatus = null
                    val size = readVlq(end)
                    position = checkedEnd(position, size.toLong(), end)
                }
                else ->
                    fail(
                        "MIDI_UNSUPPORTED_SYSTEM_EVENT",
                        "Unsupported system status 0x${status.toString(16)} in track $track",
                    )
            }
            order += 1
            if (endOfTrack) break
        }
        if (!endOfTrack) {
            fail("MIDI_MISSING_EOT", "Track $track has no End of Track event")
        }
        position = end
    }

    private fun pairNotes(): List<MidiNoteTicks> {
        data class Key(val channel: Int, val midi: Int)
        val active = mutableMapOf<Key, ArrayDeque<MidiNoteEvent>>()
        val result = mutableListOf<MidiNoteTicks>()
        noteEvents.sortedWith(
            compareBy<MidiNoteEvent> { it.tick }.thenBy { it.track }.thenBy { it.order }
        ).forEach { event ->
            if (event.channel == PERCUSSION_CHANNEL) {
                warn(
                    "MIDI_PERCUSSION_IGNORED",
                    "MIDI channel 10 percussion events are ignored instead of mapped to piano keys.",
                )
                return@forEach
            }
            if (event.midi !in PerformanceValidator.MIN_MIDI..PerformanceValidator.MAX_MIDI) {
                warn(
                    "MIDI_OUT_OF_RANGE_IGNORED",
                    "Notes outside the 88-key MIDI range 21..108 are ignored.",
                )
                return@forEach
            }
            val key = Key(event.channel, event.midi)
            if (event.isOn) {
                active.getOrPut(key) { ArrayDeque() }.addLast(event)
            } else {
                val queue = active[key]
                val start = queue?.pollFirst()
                    ?: fail(
                        "MIDI_UNMATCHED_NOTE_OFF",
                        "Note Off has no matching Note On for channel ${event.channel + 1}, " +
                            "note ${event.midi}, tick ${event.tick}",
                    )
                if (queue.isEmpty()) active.remove(key)
                if (event.tick <= start.tick) {
                    fail(
                        "MIDI_NON_POSITIVE_NOTE",
                        "A note must end after it starts (note ${event.midi}, tick ${event.tick})",
                    )
                }
                result +=
                    MidiNoteTicks(
                        startTick = start.tick,
                        endTick = event.tick,
                        midi = start.midi,
                        velocity = start.velocity,
                        channel = start.channel,
                        track = start.track,
                        order = start.order,
                    )
            }
        }
        if (active.isNotEmpty()) {
            val first = active.entries.first()
            fail(
                "MIDI_UNCLOSED_NOTE",
                "Unclosed Note On for channel ${first.key.channel + 1}, note ${first.key.midi}",
            )
        }
        return result
    }

    private fun normalizeControls(): List<MidiControlEvent> {
        data class Key(
            val tick: Long,
            val channel: Int,
        )
        val chosen = linkedMapOf<Key, MidiControlEvent>()
        controlEvents.sortedWith(
            compareBy<MidiControlEvent> { it.tick }
                .thenBy { it.track }
                .thenBy { it.order },
        ).forEach { event ->
            if (event.channel == PERCUSSION_CHANNEL) {
                warn(
                    "MIDI_PERCUSSION_IGNORED",
                    "MIDI channel 10 percussion controls are ignored.",
                )
                return@forEach
            }
            if (chosen.put(Key(event.tick, event.channel), event) != null) {
                warn(
                    "MIDI_CC64_SAME_TICK_COLLAPSED",
                    "Multiple CC64 events for one channel at the same tick use the last event.",
                )
            }
        }
        return chosen.values.sortedWith(
            compareBy<MidiControlEvent> { it.tick }
                .thenBy { it.channel }
                .thenBy { it.track }
                .thenBy { it.order },
        )
    }

    private fun readVlq(limit: Int): Int {
        var value = 0
        repeat(4) {
            val byte = readU8(limit)
            if (value > (0x0fff_ffff ushr 7)) {
                fail("MIDI_INVALID_VLQ", "Variable-length quantity overflow")
            }
            value = (value shl 7) or (byte and 0x7f)
            if (byte and 0x80 == 0) return value
        }
        fail("MIDI_INVALID_VLQ", "Variable-length quantity exceeds four bytes")
    }

    private fun countEvent() {
        eventCount += 1
        if (eventCount and 0x3ff == 0) cancellationCheck()
        if (eventCount > maxEvents) {
            fail("MIDI_EVENT_LIMIT", "MIDI exceeds the $maxEvents event limit")
        }
    }

    private fun requireChunkId(
        expected: String,
        limit: Int,
    ) {
        if (position + 4 > limit) fail("MIDI_TRUNCATED", "Missing $expected chunk")
        val actual = bytes.copyOfRange(position, position + 4).toString(Charsets.US_ASCII)
        position += 4
        if (actual != expected) {
            fail("MIDI_INVALID_CHUNK", "Expected $expected chunk, found '$actual'")
        }
    }

    private fun checkedEnd(
        start: Int,
        length: Long,
        limit: Int,
    ): Int {
        if (length < 0 || length > Int.MAX_VALUE || start.toLong() + length > limit.toLong()) {
            fail("MIDI_TRUNCATED", "Declared chunk or event length exceeds available data")
        }
        return start + length.toInt()
    }

    private fun readU32(limit: Int): Long {
        if (position + 4 > limit) fail("MIDI_TRUNCATED", "Truncated 32-bit value")
        var value = 0L
        repeat(4) { value = (value shl 8) or readU8(limit).toLong() }
        return value
    }

    private fun readU16(limit: Int): Int =
        (readU8(limit) shl 8) or readU8(limit)

    private fun peekU8(limit: Int): Int {
        if (position >= limit) fail("MIDI_TRUNCATED", "Truncated event")
        return bytes[position].toInt() and 0xff
    }

    private fun readU8(limit: Int): Int {
        val value = peekU8(limit)
        position += 1
        return value
    }

    private fun readDataByte(
        limit: Int,
        track: Int,
    ): Int {
        val value = readU8(limit)
        if (value and 0x80 != 0) {
            fail(
                "MIDI_INVALID_DATA_BYTE",
                "Track $track channel data must be in 0..127; found $value",
            )
        }
        return value
    }

    private fun warn(
        code: String,
        message: String,
    ) {
        diagnostics.putIfAbsent(
            code,
            ConversionDiagnostic(code, DiagnosticSeverity.WARNING, message),
        )
    }

    private fun fail(
        code: String,
        message: String,
    ): Nothing = throw ScoreConversionException(code, "$fileName: $message")

    private companion object {
        const val PERCUSSION_CHANNEL = 9
        const val SUSTAIN_DOWN_THRESHOLD = 64
        const val MAX_TITLE_CHARS = 256
        const val MIN_TEMPO_MICROSECONDS_PER_QUARTER = 60_000
    }
}

private fun deterministicFinger(
    midi: Int,
    hand: Hand,
): Int {
    val anchor = if (hand == Hand.LEFT) PerformanceValidator.MIN_MIDI else HAND_SPLIT_MIDI
    return Math.floorMod(midi - anchor, 5) + 1
}

private fun String.titleWithoutExtension(): String =
    substringBeforeLast('.').ifBlank { this }

private const val HAND_SPLIT_MIDI = 60
