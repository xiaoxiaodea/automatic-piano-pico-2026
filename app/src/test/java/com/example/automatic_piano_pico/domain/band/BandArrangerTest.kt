package com.example.automatic_piano_pico.domain.band

import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceJsonWriter
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.domain.TrapsNote
import com.example.automatic_piano_pico.domain.rhythm.MusicPulse
import com.example.automatic_piano_pico.playback.FakeClock
import com.example.automatic_piano_pico.playback.PerformanceScheduler
import com.example.automatic_piano_pico.playback.PlaybackState
import com.example.automatic_piano_pico.importing.BuiltInDemoCatalog
import com.example.automatic_piano_pico.ports.NoteAudioOutput
import com.example.automatic_piano_pico.ports.NoteAudioOutputListener
import com.example.automatic_piano_pico.ports.PianoKeyboardOutput
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BandArrangerTest {
    private fun demo(name: String): Performance {
        val file = File("src/main/assets/demo_$name.performance.json")
        return PerformanceParser().parse(file.name, file.readText())
    }

    @Test
    fun `the entertainer gets traps on the beat and a xylophone on alternate phrases`() {
        val source = demo("the_entertainer")
        val pulse = MusicPulse.from(source)
        val band = BandArranger.arrange(source, pulse)
        assertTrue("traps ${band.trapsNotes}", band.trapsNotes > 100)
        assertTrue("xylophone ${band.xylophoneNotes}", band.xylophoneNotes > 50)
        assertEquals("steady", band.trapsReason)

        val added = band.performance.notes.drop(source.notes.size)
        assertEquals(source.notes, band.performance.notes.take(source.notes.size))
        assertEquals(band.performance.notes.size, band.performance.notes.map { it.id }.toSet().size)
        assertTrue(added.all { it.instrument != Instrument.PIANO })

        // Every bass drum and snare stroke sits on a beat or half beat of the tempo map.
        for (n in added.filter { it.instrument == Instrument.TRAPS && it.midi != TrapsNote.CRASH }) {
            val b = pulse.beat(n.start) * 2.0
            assertTrue("drum off the grid at ${n.start}", abs(b - b.roundToInt()) < 0.01)
        }
        // In 2/4 the bass drum takes the downbeat, the snare or woodblock the second beat.
        val bass = added.filter { it.midi == TrapsNote.BASS_DRUM }.map { pulse.bar(it.start) }
        val onDownbeat = bass.count { abs(it - it.roundToInt()) < 0.01 }
        assertTrue("bass drum mostly on downbeats ($onDownbeat of ${bass.size})", onDownbeat >= bass.size * 0.9)
        // The xylophone doubles real melody notes, inside its range, on odd eight-bar phrases.
        val onsets = source.notes.map { it.start }.toSet()
        for (x in added.filter { it.instrument == Instrument.XYLOPHONE }) {
            assertTrue(x.midi in 65..108)
            assertTrue(x.start in onsets)
            assertTrue(((x.measure - 1) / 8) % 2 == 1)
        }
    }

    @Test
    fun `maple leaf keeps both stages playing from the pickup through the final chord after import`() {
        val json = PerformanceJsonWriter().write(demo("maple_leaf_rag"))
        val source = PerformanceParser().parse("imported.performance.json", json)
        val pulse = MusicPulse.from(source)
        assertEquals(2, pulse.beatsPerBar)
        assertEquals(1.0, pulse.firstDownbeat, 0.001)
        val band = BandArranger.arrange(source, pulse)
        val hits = band.performance.notes.drop(source.notes.size)
        val drums = hits.filter { it.instrument == Instrument.TRAPS }
        val bars = hits.filter { it.instrument == Instrument.XYLOPHONE }
        assertEquals(TrapsNote.ALL.toSet(), drums.map { it.midi }.toSet())
        assertTrue(bars.map { it.midi }.distinct().size >= 24)
        assertTrue(bars.all { it.midi in 65..108 })
        val melody = source.notes.filter { it.hand == Hand.RIGHT }.map { it.start to it.midi % 12 }.toSet()
        assertTrue(bars.all { (it.start to it.midi % 12) in melody })
        assertTrue(drums.size >= 300 && bars.size >= 500)
        for (part in listOf(drums, bars)) {
            val times = part.map { it.start }.sorted()
            assertTrue(times.first() < 1.0)
            assertTrue(times.zipWithNext().all { (a, b) -> b - a < 2.0 })
            assertEquals(source.notes.maxOf { it.start }, times.last(), 1e-5)
            assertEquals(part.size, part.distinctBy { it.start to it.midi }.size)
        }
    }

    @Test
    fun `flight keeps the chromatic runs intact with shorter mallet replies`() {
        val source = demo("flight_of_the_bumblebee")
        val pulse = MusicPulse.from(source)
        val arranged = BandArranger.arrange(source, pulse)
        assertEquals(2, pulse.beatsPerBar)
        assertEquals(144.0, source.tempos.first().bpm, 0.001)
        assertEquals(source.notes, arranged.performance.notes.take(source.notes.size))
        val hits = arranged.performance.notes.drop(source.notes.size)
        val traps = hits.filter { it.instrument == Instrument.TRAPS }
        val wood = hits.filter { it.instrument == Instrument.XYLOPHONE }
        assertTrue(traps.size >= 200)
        assertTrue(wood.size in 400..550)
        assertTrue(wood.all { it.midi in 65..108 })
        assertTrue(wood.zipWithNext().all { (a, b) -> b.start - a.start in 0.10..1.0 })
        assertTrue(traps.all { abs(pulse.beat(it.start) - pulse.beat(it.start).roundToInt()) < 0.001 })
        assertTrue(hits.all { it.end <= source.duration })
        val otherEdition = BandArranger.arrange(source.copy(source = null))
        assertTrue(otherEdition.xylophoneNotes < arranged.xylophoneNotes)
    }

    @Test
    fun popRollsKeepThePianoPartAndEchoOnlyTheMarkedLeadNotes() {
        BuiltInDemoCatalog.popPieces.forEach { roll ->
            val file = File("src/main/assets", roll.assetName)
            val piano = PerformanceParser().parse(file.name, file.readText())
            val source = PerformanceParser().parse(file.name, PerformanceJsonWriter().write(piano))
            val band = BandArranger.arrange(source)
            val notes = band.performance.notes
            assertEquals(source.notes, notes.take(source.notes.size))
            assertEquals(notes.size, notes.map { it.id }.toSet().size)
            val mallets = notes.filter { it.instrument == Instrument.XYLOPHONE }
            val drums = notes.filter { it.instrument == Instrument.TRAPS }
            val cues = source.notes.filter { it.channel == 3 }.map { it.start to it.midi + 12 }
            assertTrue(roll.title, cues.size >= 40)
            assertEquals(roll.title, cues, mallets.map { it.start to it.midi })
            assertTrue(roll.title, drums.size >= 50)
            assertTrue(notes.all { it.end <= source.duration + 0.0001 })
            val firstBar = if (roll.assetName == "demo_songbie.performance.json") 36 else 4
            val pulse = MusicPulse.from(source)
            assertTrue(drums.all { pulse.beat(it.start) >= firstBar * 4 - 0.001 })
            assertTrue(drums.all { it.end < source.duration - 6.0 })
        }
    }

    @Test
    fun longProgramPlaysEveryPianoAttackToTheEnd() {
        val program = BuiltInDemoCatalog.publicDomainPieces.slice(12..15)
        assertTrue(program.sumOf { it.durationSeconds } > 45 * 60)
        for (roll in program) {
            val file = File("src/main/assets", roll.assetName)
            val piano = PerformanceParser().parse(file.name, file.readText())
            assertTrue(roll.title, piano.duration > 7 * 60)
            assertEquals(piano.duration, piano.notes.maxOf { it.end }, 0.001)
            assertEquals(piano.notes.size, piano.notes.distinctBy { it.start to it.midi }.size)
            val arrangement = BandArranger.arrange(piano)
            assertTrue(roll.title, arrangement.xylophoneNotes > 100)
            val clock = FakeClock()
            val keys = RecordingKeys()
            val scheduler = PerformanceScheduler(clock, RecordingAudio(), keys)
            scheduler.load(arrangement.performance)
            scheduler.play()
            while (clock.time < piano.duration + 0.1) {
                clock.advance(0.05)
                scheduler.update()
            }
            val end = scheduler.snapshot()
            assertEquals(PlaybackState.COMPLETED, end.state)
            assertTrue(end.activeNoteIds.isEmpty())
            assertEquals(piano.notes.size, keys.downs.size)
            assertEquals(piano.notes.map { it.id }.toSet(), keys.downs.toSet())
        }
    }

    @Test
    fun pathetiqueCrossesBothMovementBreaksAndResumesFromTheFinale() {
        val piano = demo("pathetique")
        val arranged = BandArranger.arrange(piano)
        val adagio = piano.tempos.first { it.bpm == 72.0 }.time
        val rondo = piano.tempos.first { it.bpm == 108.0 }.time
        val band = arranged.performance.notes.filter { it.instrument != Instrument.PIANO }
        assertTrue(arranged.trapsReason, arranged.trapsNotes > 200)
        assertTrue(band.none { it.start in adagio..<rondo })
        assertTrue(band.any { it.instrument == Instrument.TRAPS && it.start > rondo })
        val clock = FakeClock()
        val scheduler = PerformanceScheduler(clock, RecordingAudio(), RecordingKeys())
        scheduler.load(arranged.performance)
        scheduler.play()
        for (start in listOf(adagio, rondo)) {
            scheduler.seek(start - 0.5)
            assertTrue(scheduler.snapshot().activeNoteIds.isEmpty())
            clock.advance(0.55)
            scheduler.update()
            assertTrue(scheduler.snapshot().activeNoteIds.isNotEmpty())
        }
        scheduler.pause()
        val stopped = scheduler.position()
        clock.advance(7.0)
        assertEquals(stopped, scheduler.position(), 0.0001)
        scheduler.play()
        clock.advance(1.0)
        scheduler.update()
        assertEquals(stopped + 1.0, scheduler.position(), 0.0001)
        scheduler.stop()
        assertEquals(0.0, scheduler.position(), 0.0001)
    }

    @Test
    fun `rubato pieces get no drums`() {
        val band = BandArranger.arrange(demo("clair_de_lune"))
        assertEquals(0, band.trapsNotes)
        assertTrue(band.trapsReason.startsWith("rubato"))
    }

    @Test
    fun `band notes sound but never press piano keys`() {
        val source = demo("ode_to_joy")
        val arranged = BandArranger.arrange(source).performance
        val clock = FakeClock()
        val audio = RecordingAudio()
        val keys = RecordingKeys()
        val scheduler = PerformanceScheduler(clock, audio, keys)
        scheduler.load(arranged)
        scheduler.play()
        while (clock.time < arranged.duration + 0.5) {
            clock.advance(0.05)
            scheduler.update()
        }
        val pianoIds = source.notes.map { it.id }.toSet()
        assertTrue(keys.downs.isNotEmpty())
        assertTrue("a band note pressed a key", keys.downs.all { it in pianoIds })
        assertTrue("no band sound reached the output", audio.instruments.any { it != Instrument.PIANO })
    }

    private class RecordingKeys : PianoKeyboardOutput {
        val downs = mutableListOf<Int>()

        override fun keyDown(
            noteId: Int,
            midi: Int,
            hand: Hand,
            finger: Int,
            velocity: Int,
        ) {
            downs += noteId
        }

        override fun keyUp(
            noteId: Int,
            midi: Int,
        ) = Unit

        override fun releaseAllKeys() = Unit
    }

    private class RecordingAudio : NoteAudioOutput {
        val instruments = mutableListOf<Instrument>()

        override fun setEventListener(listener: NoteAudioOutputListener?) = Unit

        override fun initialize() = Unit

        override fun prepareForPlayback(): Boolean = true

        override fun noteOn(
            noteId: Int,
            midi: Int,
            velocity: Int,
            channel: Int,
        ) {
            instruments += Instrument.PIANO
        }

        override fun noteOn(
            noteId: Int,
            midi: Int,
            velocity: Int,
            channel: Int,
            instrument: Instrument,
        ) {
            instruments += instrument
        }

        override fun resumeNote(
            noteId: Int,
            midi: Int,
            velocity: Int,
            channel: Int,
            elapsedSeconds: Double,
        ) = Unit

        override fun noteOff(
            noteId: Int,
            midi: Int,
            channel: Int,
        ) = Unit

        override fun setSustain(
            channel: Int,
            down: Boolean,
        ) = Unit

        override fun allNotesOff() = Unit

        override fun allSoundOff() = Unit

        override fun dispose() = Unit
    }
}
