package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.domain.PerformanceEvent
import com.example.automatic_piano_pico.library.ScoreSourceType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MidiScoreConverterTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun formatZeroScalePreservesPitchVelocityAndTiming() = runBlocking {
        val pitches = listOf(60, 62, 64, 65, 67, 69, 71, 72)
        val velocities = pitches.indices.map { 91 + it }
        val noteEvents =
            pitches.flatMapIndexed { index, pitch ->
                listOf(
                    ScoreTestFixtures.event(0, 0x90, pitch, velocities[index]),
                    ScoreTestFixtures.event(240, 0x80, pitch, 20),
                )
            }
        val midi =
            ScoreTestFixtures.midi(
                format = 0,
                tracks =
                    listOf(
                        ScoreTestFixtures.namedTrack(
                            "Generated Scale",
                            ScoreTestFixtures.tempo(0, 500_000),
                            *noteEvents.toTypedArray(),
                        )
                    ),
            )

        val result = convert(midi)

        assertEquals("Generated Scale", result.title)
        assertEquals(8, result.notes.size)
        assertEquals(pitches, result.notes.map { it.midi })
        assertEquals(velocities, result.notes.map { it.velocity })
        assertEquals(0.0, result.notes[0].start, EPSILON)
        assertEquals(0.25, result.notes[0].end, EPSILON)
        assertEquals(1.75, result.notes.last().start, EPSILON)
        assertEquals(2.0, result.duration, EPSILON)
    }

    @Test
    fun formatOneMergesTracksAndAppliesMultipleTempos() = runBlocking {
        val midi =
            ScoreTestFixtures.midi(
                format = 1,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.tempo(0, 500_000),
                            ScoreTestFixtures.tempo(480, 1_000_000),
                        ),
                        ScoreTestFixtures.namedTrack(
                            "Tempo Merge",
                            ScoreTestFixtures.event(0, 0x90, 60, 100),
                            ScoreTestFixtures.event(960, 0x80, 60, 0),
                        ),
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(240, 0x91, 67, 70),
                            ScoreTestFixtures.event(240, 0x81, 67, 0),
                        ),
                    ),
            )

        val result = convert(midi)

        assertEquals(2, result.notes.size)
        assertEquals(1.5, result.notes.first { it.midi == 60 }.duration, EPSILON)
        assertEquals(0.25, result.notes.first { it.midi == 67 }.start, EPSILON)
        assertEquals(0.5, result.notes.first { it.midi == 67 }.end, EPSILON)
        assertEquals(listOf(120.0, 60.0), result.tempos.map { it.bpm })
    }

    @Test
    fun runningStatusAndOverlappingSamePitchUseFifoPairing() = runBlocking {
        val midi =
            ScoreTestFixtures.midi(
                format = 0,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(0, 0x90, 60, 100),
                            ScoreTestFixtures.event(240, 60, 80),
                            ScoreTestFixtures.event(240, 60, 0),
                            ScoreTestFixtures.event(240, 60, 0),
                        )
                    ),
            )

        val result = convert(midi)

        assertEquals(2, result.notes.size)
        assertEquals(0.0, result.notes[0].start, EPSILON)
        assertEquals(0.5, result.notes[0].end, EPSILON)
        assertEquals(0.25, result.notes[1].start, EPSILON)
        assertEquals(0.75, result.notes[1].end, EPSILON)
    }

    @Test
    fun simultaneousChordKeepsDeterministicPitchAndVelocityOrder() = runBlocking {
        val midi =
            ScoreTestFixtures.midi(
                format = 0,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(0, 0x90, 60, 70),
                            ScoreTestFixtures.event(0, 0x90, 64, 80),
                            ScoreTestFixtures.event(0, 0x90, 67, 90),
                            ScoreTestFixtures.event(480, 0x80, 60, 0),
                            ScoreTestFixtures.event(0, 0x80, 64, 0),
                            ScoreTestFixtures.event(0, 0x90, 67, 0),
                        )
                    ),
            )

        val result = convert(midi)

        assertEquals(listOf(60, 64, 67), result.notes.map { it.midi })
        assertEquals(listOf(70, 80, 90), result.notes.map { it.velocity })
        assertTrue(result.notes.all { it.start == 0.0 })
        assertTrue(result.notes.all { kotlin.math.abs(it.end - 0.5) < EPSILON })
    }

    @Test
    fun percussionIsDiagnosticAndCc64BecomesAChannelControl() = runBlocking {
        val midi =
            ScoreTestFixtures.midi(
                format = 0,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(0, 0xb0, 64, 127),
                            ScoreTestFixtures.event(0, 0x99, 36, 100),
                            ScoreTestFixtures.event(120, 0x89, 36, 0),
                            ScoreTestFixtures.event(0, 0x90, 60, 100),
                            ScoreTestFixtures.event(480, 0x80, 60, 0),
                            ScoreTestFixtures.event(0, 0xb0, 64, 0),
                        )
                    ),
            )
        val output = temporaryFolder.newFolder("diagnostics")
        val result = convertReady(midi, output)

        assertEquals(1, result.performance.notes.size)
        assertEquals(2, result.performance.controls.size)
        assertEquals(listOf(true, false), result.performance.controls.map { it.down })
        assertEquals(listOf(0, 0), result.performance.controls.map { it.channel })
        assertEquals(2, result.performance.version)
        assertEquals(0.625, result.performance.duration, EPSILON)
        assertTrue(result.performance.events[0] is PerformanceEvent.Control)
        assertEquals(0.0, result.performance.events[0].time, EPSILON)
        assertTrue(result.performance.events[1] is PerformanceEvent.NoteOn)
        assertEquals(0.125, result.performance.events[1].time, EPSILON)
        assertTrue(result.performance.events[2] is PerformanceEvent.NoteOff)
        assertEquals(0.625, result.performance.events[2].time, EPSILON)
        assertTrue(result.performance.events[3] is PerformanceEvent.Control)
        assertEquals(0.625, result.performance.events[3].time, EPSILON)
        assertTrue(result.diagnostics.any { it.code == "MIDI_PERCUSSION_IGNORED" })
        assertTrue(File(output, "performance/performance.v2.json").isFile)
    }

    @Test
    fun notesAndPedalsRemainIndependentAcrossMidiChannels() = runBlocking {
        val midi =
            ScoreTestFixtures.midi(
                format = 0,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(0, 0xb1, 64, 127),
                            ScoreTestFixtures.event(0, 0x91, 60, 100),
                            ScoreTestFixtures.event(120, 0xb2, 64, 127),
                            ScoreTestFixtures.event(0, 0x92, 64, 90),
                            ScoreTestFixtures.event(120, 0x81, 60, 0),
                            ScoreTestFixtures.event(0, 0x82, 64, 0),
                            ScoreTestFixtures.event(120, 0xb1, 64, 0),
                            ScoreTestFixtures.event(0, 0xb2, 64, 0),
                        )
                    ),
            )

        val result = convert(midi)

        assertEquals(listOf(1, 2), result.notes.map { it.channel })
        assertEquals(listOf(1, 2, 1, 2), result.controls.map { it.channel })
        assertEquals(listOf(true, true, false, false), result.controls.map { it.down })
    }

    @Test
    fun unsupportedControllersAreExplicitAndSameTickCc64UsesLastValue() = runBlocking {
        val midi =
            ScoreTestFixtures.midi(
                format = 0,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(0, 0xb0, 7, 100),
                            ScoreTestFixtures.event(0, 0xc0, 5),
                            ScoreTestFixtures.event(0, 0xb0, 64, 127),
                            ScoreTestFixtures.event(0, 0xb0, 64, 0),
                            ScoreTestFixtures.event(0, 0x90, 60, 100),
                            ScoreTestFixtures.event(480, 0x80, 60, 0),
                        )
                    ),
            )
        val ready = convertReady(midi, temporaryFolder.newFolder("cc-collapse"))

        assertEquals(listOf(false), ready.performance.controls.map { it.down })
        assertTrue(ready.diagnostics.any { it.code == "MIDI_CONTROLLER_IGNORED" })
        assertTrue(ready.diagnostics.any { it.code == "MIDI_CHANNEL_EVENT_IGNORED" })
        assertTrue(ready.diagnostics.any { it.code == "MIDI_CC64_SAME_TICK_COLLAPSED" })
    }

    @Test
    fun onlyIgnoredEventsFailWithTheIgnoredReason() {
        val percussionOnly =
            ScoreTestFixtures.midi(
                format = 0,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(0, 0x99, 36, 100),
                            ScoreTestFixtures.event(120, 0x89, 36, 0),
                        )
                    ),
            )

        val error = assertCode(percussionOnly, "MIDI_NO_PIANO_NOTES")

        assertTrue(error.message.orEmpty().contains("MIDI_PERCUSSION_IGNORED"))
    }

    @Test
    fun truncatedAndUnclosedMidiFailWithStableCodes() {
        val truncated = "MThd\u0000\u0000\u0000\u0006".toByteArray(Charsets.ISO_8859_1)
        assertCode(truncated, "MIDI_TRUNCATED")

        val invalidHeader =
            ScoreTestFixtures.midi(
                0,
                tracks = listOf(ScoreTestFixtures.track()),
            ).copyOf()
        invalidHeader[7] = 7.toByte()
        assertCode(invalidHeader, "MIDI_INVALID_HEADER")

        val unclosed =
            ScoreTestFixtures.midi(
                0,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(0, 0x90, 60, 100),
                        )
                    ),
            )
        assertCode(unclosed, "MIDI_UNCLOSED_NOTE")
    }

    @Test
    fun smpteDivisionAndFiveByteVlqAreRejected() {
        val smpte =
            ScoreTestFixtures.midi(
                format = 0,
                ppq = 0xe728,
                tracks = listOf(ScoreTestFixtures.track()),
            )
        assertCode(smpte, "MIDI_UNSUPPORTED_SMPTE")

        val illegalVlqTrack =
            byteArrayOf(
                0x81.toByte(),
                0x80.toByte(),
                0x80.toByte(),
                0x80.toByte(),
                0x00,
                0xff.toByte(),
                0x2f,
                0x00,
            )
        val illegalVlq = ScoreTestFixtures.midi(format = 0, tracks = listOf(illegalVlqTrack))
        assertCode(illegalVlq, "MIDI_INVALID_VLQ")
    }

    @Test
    fun configuredTrackAndEventLimitsFailWithStableCodes() {
        val twoTracks =
            ScoreTestFixtures.midi(
                format = 1,
                tracks = listOf(ScoreTestFixtures.track(), ScoreTestFixtures.track()),
            )
        assertCode(twoTracks, "MIDI_TRACK_LIMIT", MidiScoreConverter(maxTracks = 1))

        val multipleEvents =
            ScoreTestFixtures.midi(
                format = 0,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(0, 0x90, 60, 100),
                            ScoreTestFixtures.event(480, 0x80, 60, 0),
                        )
                    ),
            )
        assertCode(multipleEvents, "MIDI_EVENT_LIMIT", MidiScoreConverter(maxEvents = 1))
    }

    @Test
    fun sameInputProducesByteIdenticalNormalizedOutput() = runBlocking {
        val midi =
            ScoreTestFixtures.midi(
                0,
                tracks =
                    listOf(
                        ScoreTestFixtures.track(
                            ScoreTestFixtures.event(0, 0x90, 64, 100),
                            ScoreTestFixtures.event(480, 0x80, 64, 0),
                        )
                    ),
            )
        val first = temporaryFolder.newFolder("deterministic-a")
        val second = temporaryFolder.newFolder("deterministic-b")

        convertReady(midi, first)
        convertReady(midi, second)

        assertEquals(
            File(first, "performance/performance.v2.json").readBytes().toList(),
            File(second, "performance/performance.v2.json").readBytes().toList(),
        )
    }

    private suspend fun convert(bytes: ByteArray) =
        convertReady(bytes, temporaryFolder.newFolder("midi-${System.nanoTime()}")).performance

    private suspend fun convertReady(
        bytes: ByteArray,
        output: File,
        converter: MidiScoreConverter = MidiScoreConverter(),
    ): ConversionResult.Ready {
        val sourceFile = temporaryFolder.newFile("score-${System.nanoTime()}.mid")
        sourceFile.writeBytes(bytes)
        return converter.convert(
            LocalScoreSource(
                "source",
                "generated.mid",
                ScoreSourceType.MIDI,
                "0".repeat(64),
                sourceFile,
            ),
            output,
        ) {} as ConversionResult.Ready
    }

    private fun assertCode(
        bytes: ByteArray,
        code: String,
        converter: MidiScoreConverter = MidiScoreConverter(),
    ): ScoreConversionException {
        val error =
            runCatching {
                runBlocking {
                    convertReady(
                        bytes,
                        temporaryFolder.newFolder("failure-${System.nanoTime()}"),
                        converter,
                    )
                }
            }.exceptionOrNull()
        val conversionError =
            error as? ScoreConversionException
                ?: throw AssertionError("Expected ScoreConversionException but was $error")
        assertEquals(code, conversionError.code)
        return conversionError
    }

    private companion object {
        const val EPSILON = 0.000_001
    }
}
