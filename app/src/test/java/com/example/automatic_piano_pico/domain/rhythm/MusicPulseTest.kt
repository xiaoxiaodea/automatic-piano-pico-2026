package com.example.automatic_piano_pico.domain.rhythm

import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.domain.TempoPoint
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPulseTest {
    private fun demo(name: String): Performance {
        val file = File("src/main/assets/demo_$name.performance.json")
        return PerformanceParser().parse(file.name, file.readText())
    }

    @Test
    fun `the entertainer beats on its tempo map in two-four time`() {
        val pulse = MusicPulse.from(demo("the_entertainer"))
        assertFalse(pulse.estimated)
        assertTrue("grid fit ${pulse.gridFit}", pulse.gridFit > 0.85)
        assertEquals(2, pulse.beatsPerBar)
        assertEquals(1.0, pulse.pulseSeconds(30.0), 0.01)
        // Beats advance one per second at quarter = 60.
        assertEquals(30.0, pulse.beat(30.0), 1e-6)
    }

    @Test
    fun `every demo piece gets a comfortable pulse`() {
        for (name in listOf("arpeggio", "canon_in_d", "clair_de_lune", "fur_elise", "maple_leaf_rag", "moonlight_sonata_1", "rondo_alla_turca", "swan_lake")) {
            val pulse = MusicPulse.from(demo(name))
            val seconds = pulse.pulseSeconds(10.0)
            assertTrue("$name pulse $seconds s", seconds in 0.35..1.35)
            assertTrue("$name beats per bar ${pulse.beatsPerBar}", pulse.beatsPerBar in 2..6)
        }
    }

    @Test
    fun `a free-tempo recording falls back to the pulse of its notes`() {
        val source = demo("the_entertainer")
        val stretch = 1.37
        val recording =
            source.copy(
                duration = source.duration * stretch,
                tempos = listOf(TempoPoint(beat = 0.0, bpm = 120.0, time = 0.0)),
                notes = source.notes.map { it.copy(start = it.start * stretch, duration = it.duration * stretch) },
            )
        val pulse = MusicPulse.from(recording)
        assertTrue(pulse.estimated)
        // The true beat is 1.37 s; any of its duple subdivisions is a valid beat, and the felt
        // pulse must land on the beat or its eighth note.
        val beat = 1.0 / ((pulse.beat(20.05) - pulse.beat(20.0)) / 0.05)
        val subdivision = stretch / beat
        assertTrue("estimated beat $beat s", listOf(1.0, 2.0, 4.0).any { abs(subdivision - it) / it < 0.03 })
        val felt = pulse.pulseSeconds(20.0)
        assertTrue("felt pulse $felt s", listOf(stretch, stretch / 2.0).any { abs(felt - it) / it < 0.03 })
        assertTrue("grid fit ${pulse.gridFit}", pulse.gridFit > 0.7)
    }

    @Test
    fun `envelopes stay in range and spike right after notes`() {
        val performance = demo("the_entertainer")
        val pulse = MusicPulse.from(performance)
        var t = 0.0
        while (t < performance.duration) {
            for (v in listOf(pulse.energy(t), pulse.bass(t), pulse.melody(t))) assertTrue(v in 0f..1f)
            t += 0.37
        }
        val bassNote = performance.notes.first { it.midi < 48 && it.velocity > 60 }
        assertTrue(pulse.bass(bassNote.start + 0.02) > pulse.bass(bassNote.start + 0.6))
        assertTrue(pulse.energy(60.0) > 0.1f)
    }

    @Test
    fun `sustain spans follow the pedal controls`() {
        val performance = demo("clockwork_frontier")
        val pulse = MusicPulse.from(performance)
        val down = performance.controls.first { it.down }
        val up = performance.controls.first { !it.down && it.time > down.time }
        assertTrue(pulse.sustainDown((down.time + up.time) / 2.0))
        assertFalse(pulse.sustainDown(down.time - 0.01))
    }
}
