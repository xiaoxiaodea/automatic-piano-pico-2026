package com.example.automatic_piano_pico.presentation.fullspace.roll

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PianoRollTimelineTest {
    private val spec = PianoRollWindowSpec(pastSeconds = 0.5, futureSeconds = 2.0)

    @Test
    fun `visible notes intersect the window around the tracker bar in start order`() {
        val timeline =
            PianoRollTimeline(
                listOf(
                    RollNote(start = 5.0, end = 5.5, midi = 60),
                    RollNote(start = 0.0, end = 0.4, midi = 48),
                    RollNote(start = 1.9, end = 2.1, midi = 72),
                    RollNote(start = 3.6, end = 3.9, midi = 64),
                    RollNote(start = 0.2, end = 4.0, midi = 36),
                )
            )

        assertEquals(listOf(36, 72, 64), visibleMidis(timeline, position = 2.0))
        assertEquals(listOf(48, 36, 72), visibleMidis(timeline, position = 0.0))
        assertEquals(listOf(60), visibleMidis(timeline, position = 5.9))
        assertEquals(emptyList<Int>(), visibleMidis(timeline, position = 6.0))
    }

    @Test
    fun `long sustained notes stay visible after their start leaves the window`() {
        val timeline = PianoRollTimeline(listOf(RollNote(start = 0.0, end = 30.0, midi = 40)))

        assertEquals(listOf(40), visibleMidis(timeline, position = 20.0))
        assertEquals(emptyList<Int>(), visibleMidis(timeline, position = 31.0))
    }

    @Test
    fun `dense passages keep the perforations nearest the tracker bar`() {
        val notes = (0 until 50).map { RollNote(start = it * 0.04, end = it * 0.04 + 0.03, midi = 60) }
        val timeline = PianoRollTimeline(notes)
        val visible = mutableListOf<Int>()

        timeline.forEachVisible(position = 0.0, spec = spec, limit = 10) { visible += it }

        assertEquals((0 until 10).toList(), visible)
    }

    @Test
    fun `reading lanes are the notes sounding at the tracker bar`() {
        val timeline =
            PianoRollTimeline(
                listOf(
                    RollNote(start = 1.0, end = 2.0, midi = 21),
                    RollNote(start = 1.5, end = 1.6, midi = 108),
                    RollNote(start = 1.6, end = 1.8, midi = 60),
                )
            )
        val lanes = BooleanArray(88)

        timeline.markReadingLanes(1.55, lanes)
        assertTrue(lanes[0])
        assertTrue(lanes[87])
        assertFalse(lanes[60 - 21])

        timeline.markReadingLanes(1.6, lanes)
        assertTrue(lanes[0])
        assertFalse("note end is exclusive", lanes[87])
        assertTrue("note start is inclusive", lanes[60 - 21])
        assertEquals(2, lanes.count { it })
    }

    @Test
    fun `clip trims perforations to the window edges`() {
        val out = DoubleArray(2)

        assertTrue(spec.clip(RollNote(0.0, 10.0, 60), position = 5.0, out = out))
        assertEquals(4.5, out[0], 1e-9)
        assertEquals(7.0, out[1], 1e-9)

        assertTrue(spec.clip(RollNote(5.2, 5.4, 60), position = 5.0, out = out))
        assertEquals(5.2, out[0], 1e-9)
        assertEquals(5.4, out[1], 1e-9)

        assertFalse(spec.clip(RollNote(8.0, 9.0, 60), position = 5.0, out = out))
    }

    @Test
    fun `out-of-range and empty notes never become perforations`() {
        val timeline =
            PianoRollTimeline(
                listOf(
                    RollNote(0.0, 1.0, 20),
                    RollNote(0.0, 1.0, 109),
                    RollNote(0.5, 0.5, 60),
                    RollNote(0.0, 1.0, 61),
                )
            )

        assertEquals(1, timeline.size)
        assertEquals(61, timeline.notes.single().midi)
    }

    @Test
    fun `lanes run from bass on the left to treble on the right`() {
        assertTrue(rollLaneOffset(21) < 0f)
        assertTrue(rollLaneOffset(108) > 0f)
        assertEquals(-rollLaneOffset(21), rollLaneOffset(108), 1e-6f)
        assertTrue(rollLaneOffset(60) < rollLaneOffset(61))
    }

    private fun visibleMidis(
        timeline: PianoRollTimeline,
        position: Double,
    ): List<Int> {
        val result = mutableListOf<Int>()
        timeline.forEachVisible(position, spec, limit = 100) { result += timeline.notes[it].midi }
        return result
    }
}
