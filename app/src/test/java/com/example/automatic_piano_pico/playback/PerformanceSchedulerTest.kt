package com.example.automatic_piano_pico.playback

import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceSchedulerTest {
    @Test
    fun simultaneousChordStartsEveryNote() {
        val fixture = fixture("smoke.performance.json")

        fixture.scheduler.play()

        assertEquals(listOf(0, 1, 2, 3), fixture.audio.noteOnIds())
        assertEquals(setOf(0, 1, 2, 3), fixture.audio.activeNotes.keys)
        assertEquals(setOf(0, 1, 2, 3), fixture.keyboard.activeNotes.keys)
    }

    @Test
    fun largeClockAdvanceProcessesEveryDueStartAndEnd() {
        val fixture = fixture("smoke.performance.json")
        fixture.scheduler.play()

        fixture.clock.advance(2.6)
        fixture.scheduler.update()

        assertEquals((0..7).toList(), fixture.audio.noteOnIds())
        assertEquals(setOf(7), fixture.audio.activeNotes.keys)
        assertEquals(setOf(7), fixture.keyboard.activeNotes.keys)
    }

    @Test
    fun overlappingSameMidiDoesNotReleaseRemainingNote() {
        val fixture = fixture("overlap.performance.json")
        fixture.scheduler.play()

        fixture.clock.advance(0.5)
        fixture.scheduler.update()
        assertEquals(2, fixture.keyboard.activeCount(60))

        fixture.clock.advance(1.0)
        fixture.scheduler.update()

        assertEquals(1, fixture.keyboard.activeCount(60))
        assertEquals(setOf(1), fixture.audio.activeNotes.keys)
    }

    @Test
    fun pauseAndResumePreserveAnchoredPosition() {
        val fixture = fixture("smoke.performance.json")
        fixture.scheduler.play()
        fixture.clock.advance(0.4)
        fixture.scheduler.update()

        fixture.scheduler.pause()
        val pausedPosition = fixture.scheduler.snapshot().position
        fixture.clock.advance(10.0)
        assertEquals(pausedPosition, fixture.scheduler.snapshot().position, 0.000_001)

        fixture.scheduler.play()
        val resumed = fixture.audio.resumeEvents().takeLast(4)
        fixture.clock.advance(0.1)
        fixture.scheduler.update()

        assertEquals(pausedPosition + 0.1, fixture.scheduler.snapshot().position, 0.000_001)
        assertEquals(PlaybackState.PLAYING, fixture.scheduler.snapshot().state)
        assertEquals(listOf(0, 1, 2, 3), resumed.map { it.noteId })
        resumed.forEach { event ->
            assertEquals(pausedPosition, event.elapsedSeconds, 0.000_001)
        }
    }

    @Test
    fun stopReleasesEverythingAndReturnsToZero() {
        val fixture = fixture("smoke.performance.json")
        fixture.scheduler.play()
        fixture.clock.advance(0.2)
        fixture.scheduler.update()
        val allOffBefore = fixture.audio.allOffCount()

        fixture.scheduler.stop()

        val snapshot = fixture.scheduler.snapshot()
        assertEquals(PlaybackState.STOPPED, snapshot.state)
        assertEquals(0.0, snapshot.position, 0.000_001)
        assertTrue(fixture.audio.allOffCount() > allOffBefore)
        assertTrue(fixture.audio.activeNotes.isEmpty())
        assertTrue(fixture.keyboard.activeNotes.isEmpty())
    }

    @Test
    fun seekClearsOldStateAndRebuildsTargetState() {
        val fixture = fixture("smoke.performance.json")
        fixture.scheduler.play()
        val allOffBefore = fixture.audio.allOffCount()

        fixture.scheduler.seek(1.6)

        assertTrue(fixture.audio.allOffCount() > allOffBefore)
        assertEquals(setOf(5), fixture.audio.activeNotes.keys)
        assertEquals(setOf(5), fixture.keyboard.activeNotes.keys)
        assertEquals(1.6, fixture.scheduler.snapshot().position, 0.000_001)
        assertEquals(5, fixture.audio.resumeEvents().single().noteId)
        assertEquals(0.1, fixture.audio.resumeEvents().single().elapsedSeconds, 0.000_001)
    }

    @Test
    fun loopClearsPreviousRoundBeforeRestarting() {
        val performance =
            PerformanceParser().parse(
                "loop.json",
                """
                {
                  "schema": "automatic-piano-performance",
                  "version": 1,
                  "title": "Loop",
                  "duration": 1.0,
                  "notes": [
                    {
                      "id": 0,
                      "start": 0.0,
                      "duration": 0.5,
                      "midi": 60,
                      "velocity": 96,
                      "hand": "right",
                      "finger": 1
                    }
                  ]
                }
                """.trimIndent(),
            )
        val fixture = fixture(performance)
        fixture.scheduler.setLooping(true)
        fixture.scheduler.play()
        val allOffBefore = fixture.audio.allOffCount()

        fixture.clock.advance(1.1)
        fixture.scheduler.update()

        val snapshot = fixture.scheduler.snapshot()
        assertEquals(PlaybackState.PLAYING, snapshot.state)
        assertEquals(0.1, snapshot.position, 0.000_001)
        assertTrue(fixture.audio.allOffCount() > allOffBefore)
        assertEquals(setOf(0), fixture.audio.activeNotes.keys)
    }

    @Test
    fun completedPlaybackLeavesNoStuckNotesOrKeys() {
        val fixture = fixture("smoke.performance.json")
        fixture.scheduler.play()

        fixture.clock.advance(4.0)
        fixture.scheduler.update()

        assertEquals(PlaybackState.COMPLETED, fixture.scheduler.snapshot().state)
        assertTrue(fixture.audio.activeNotes.isEmpty())
        assertTrue(fixture.keyboard.activeNotes.isEmpty())
    }

    @Test
    fun completedPlaybackCanStartAgainFromTheBeginning() {
        val fixture = fixture("smoke.performance.json")
        fixture.scheduler.play()
        fixture.clock.advance(4.0)
        fixture.scheduler.update()
        val noteStartsAfterFirstRun = fixture.audio.noteOnIds().size

        fixture.scheduler.play()

        assertEquals(PlaybackState.PLAYING, fixture.scheduler.snapshot().state)
        assertEquals(0.0, fixture.scheduler.snapshot().position, 0.000_001)
        assertEquals(noteStartsAfterFirstRun + 4, fixture.audio.noteOnIds().size)
    }

    @Test
    fun changingSpeedReanchorsTimeWithoutChangingMidi() {
        val fixture = fixture("smoke.performance.json")
        fixture.scheduler.play()
        fixture.clock.advance(0.2)
        fixture.scheduler.update()

        fixture.scheduler.setSpeed(2.0)
        fixture.clock.advance(0.2)
        fixture.scheduler.update()

        assertEquals(0.6, fixture.scheduler.snapshot().position, 0.000_001)
        val firstChordMidi =
            fixture.audio.events.filterIsInstance<FakeAudioOutput.Event.On>().take(4).map { it.midi }
        assertEquals(listOf(48, 60, 64, 67), firstChordMidi)
    }

    @Test
    fun hostSuspensionAlwaysReleasesOutputs() {
        val fixture = fixture("smoke.performance.json")
        fixture.scheduler.play()
        val allOffBefore = fixture.audio.allOffCount()
        val releaseBefore = fixture.keyboard.releaseAllCount()

        fixture.scheduler.onHostSuspended()

        assertTrue(fixture.audio.allOffCount() > allOffBefore)
        assertTrue(fixture.keyboard.releaseAllCount() > releaseBefore)
        assertEquals(PlaybackState.PAUSED, fixture.scheduler.snapshot().state)
    }

    @Test
    fun sustainKeepsAudioVoiceButReleasesVisualKeyAtNoteOff() {
        val fixture = fixture(pedalPerformance())
        fixture.scheduler.play()
        fixture.clock.advance(0.6)
        fixture.scheduler.update()

        assertTrue(fixture.keyboard.activeNotes.isEmpty())
        assertEquals(setOf(10), fixture.audio.activeNotes.keys)
        assertEquals(setOf(2), fixture.scheduler.snapshot().sustainChannels)

        fixture.clock.advance(0.4)
        fixture.scheduler.update()

        assertEquals(setOf(11), fixture.audio.activeNotes.keys)
        assertEquals(setOf(11), fixture.keyboard.activeNotes.keys)
        assertTrue(fixture.scheduler.snapshot().sustainChannels.isEmpty())
    }

    @Test
    fun equalTimeEventsDispatchNoteOffThenPedalThenNoteOn() {
        val fixture = fixture(pedalPerformance())
        fixture.scheduler.play()
        fixture.clock.advance(1.0)
        fixture.scheduler.update()

        val atBoundary =
            fixture.audio.events.dropWhile {
                it !is FakeAudioOutput.Event.Off || it.noteId != 10
            }.take(3)
        assertEquals(
            listOf(
                FakeAudioOutput.Event.Off(10, 60, 2),
                FakeAudioOutput.Event.Sustain(2, false),
                FakeAudioOutput.Event.On(11, 64, 90, 2),
            ),
            atBoundary,
        )
    }

    @Test
    fun seekRebuildsPedalHeldAudioWithoutLeavingTheKeyDown() {
        val fixture = fixture(pedalPerformance())

        fixture.scheduler.seek(0.75)

        assertEquals(setOf(10), fixture.audio.activeNotes.keys)
        assertTrue(fixture.keyboard.activeNotes.isEmpty())
        assertEquals(setOf(2), fixture.scheduler.snapshot().sustainChannels)
        val resume = fixture.audio.resumeEvents().single()
        assertEquals(10, resume.noteId)
        assertEquals(0.75, resume.elapsedSeconds, 0.000_001)
        assertTrue(fixture.audio.events.none { it is FakeAudioOutput.Event.On })
    }

    @Test
    fun positiveAudioOffsetLeadsVisualKeyFromTheSameEventStream() {
        val performance =
            PerformanceParser().parse(
                "offset-v2.json",
                """
                {
                  "schema": "automatic-piano-performance",
                  "version": 2,
                  "title": "Offset",
                  "duration": 1.0,
                  "notes": [
                    {
                      "id": 1,
                      "start": 0.2,
                      "duration": 0.3,
                      "midi": 60,
                      "velocity": 100,
                      "channel": 0,
                      "hand": "right",
                      "finger": 1
                    }
                  ],
                  "controls": []
                }
                """.trimIndent(),
            )
        val fixture = fixture(performance)
        fixture.scheduler.setAudioOffsetSeconds(0.1)
        fixture.scheduler.play()

        fixture.clock.advance(0.1)
        fixture.scheduler.update()

        assertEquals(setOf(1), fixture.audio.activeNotes.keys)
        assertTrue(fixture.keyboard.activeNotes.isEmpty())

        fixture.clock.advance(0.1)
        fixture.scheduler.update()

        assertEquals(setOf(1), fixture.keyboard.activeNotes.keys)
        assertEquals(0.1, fixture.scheduler.snapshot().audioOffsetSeconds, 0.0)
    }

    @Test
    fun negativeAudioOffsetDelaysANoteAtPerformanceStart() {
        val performance =
            PerformanceParser().parse(
                "negative-offset-v2.json",
                """
                {
                  "schema": "automatic-piano-performance",
                  "version": 2,
                  "title": "Negative Offset",
                  "duration": 1.0,
                  "notes": [
                    {
                      "id": 1,
                      "start": 0.0,
                      "duration": 0.5,
                      "midi": 60,
                      "velocity": 100,
                      "channel": 0,
                      "hand": "right",
                      "finger": 1
                    }
                  ],
                  "controls": []
                }
                """.trimIndent(),
            )
        val fixture = fixture(performance)
        fixture.scheduler.setAudioOffsetSeconds(-0.1)

        fixture.scheduler.play()

        assertTrue(fixture.audio.activeNotes.isEmpty())
        assertEquals(setOf(1), fixture.keyboard.activeNotes.keys)

        fixture.clock.advance(0.099)
        fixture.scheduler.update()
        assertTrue(fixture.audio.activeNotes.isEmpty())

        fixture.clock.advance(0.001)
        fixture.scheduler.update()
        assertEquals(setOf(1), fixture.audio.activeNotes.keys)
        assertEquals(listOf(1), fixture.audio.noteOnIds())
    }

    @Test(expected = IllegalArgumentException::class)
    fun audioOffsetRejectsOutOfRangeCalibration() {
        fixture("smoke.performance.json").scheduler.setAudioOffsetSeconds(0.251)
    }

    @Test
    fun simulatedTenMinuteLoopSoakEndsWithoutNotesKeysOrPedalState() {
        val performance =
            PerformanceParser().parse(
                "soak-v2.json",
                """
                {
                  "schema": "automatic-piano-performance",
                  "version": 2,
                  "title": "Ten Minute Soak",
                  "duration": 0.1,
                  "notes": [
                    {
                      "id": 1,
                      "start": 0.0,
                      "duration": 0.04,
                      "midi": 60,
                      "velocity": 96,
                      "channel": 0,
                      "hand": "right",
                      "finger": 1
                    }
                  ],
                  "controls": [
                    {"time": 0.01, "type": "sustain", "channel": 0, "down": true},
                    {"time": 0.08, "type": "sustain", "channel": 0, "down": false}
                  ]
                }
                """.trimIndent(),
            )
        val fixture = fixture(performance)
        fixture.scheduler.setLooping(true)
        fixture.scheduler.play()

        repeat(12_000) {
            fixture.clock.advance(0.05)
            fixture.scheduler.update()
        }
        fixture.scheduler.stop()

        assertEquals(PlaybackState.STOPPED, fixture.scheduler.snapshot().state)
        assertTrue(fixture.scheduler.snapshot().sustainChannels.isEmpty())
        assertTrue(fixture.audio.activeNotes.isEmpty())
        assertTrue(fixture.keyboard.activeNotes.isEmpty())
        assertTrue(fixture.audio.voiceStartCount() > 5_000)
        assertTrue(fixture.audio.allOffCount() > 5_000)
    }

    private fun fixture(resourceName: String): Fixture =
        fixture(PerformanceParser().parse(resourceName, resource(resourceName)))

    private fun fixture(performance: Performance): Fixture {
        val clock = FakeClock()
        val audio = FakeAudioOutput()
        val keyboard = FakeKeyboardOutput()
        val scheduler = PerformanceScheduler(clock, audio, keyboard)
        scheduler.load(performance)
        return Fixture(clock, audio, keyboard, scheduler)
    }

    private fun pedalPerformance(): Performance =
        PerformanceParser().parse(
            "pedal-v2.json",
            """
            {
              "schema": "automatic-piano-performance",
              "version": 2,
              "title": "Pedal",
              "duration": 1.5,
              "notes": [
                {
                  "id": 10,
                  "start": 0.0,
                  "duration": 0.5,
                  "midi": 60,
                  "velocity": 100,
                  "channel": 2,
                  "hand": "right",
                  "finger": 1
                },
                {
                  "id": 11,
                  "start": 1.0,
                  "duration": 0.25,
                  "midi": 64,
                  "velocity": 90,
                  "channel": 2,
                  "hand": "right",
                  "finger": 3
                }
              ],
              "controls": [
                {"time": 0.25, "type": "sustain", "channel": 2, "down": true},
                {"time": 1.0, "type": "sustain", "channel": 2, "down": false}
              ]
            }
            """.trimIndent(),
        )

    private fun resource(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource(name)) { "Missing test resource $name" }
            .readText()

    private data class Fixture(
        val clock: FakeClock,
        val audio: FakeAudioOutput,
        val keyboard: FakeKeyboardOutput,
        val scheduler: PerformanceScheduler,
    )
}
