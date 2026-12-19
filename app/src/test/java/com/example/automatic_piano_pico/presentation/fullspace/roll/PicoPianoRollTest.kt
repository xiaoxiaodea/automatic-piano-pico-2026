package com.example.automatic_piano_pico.presentation.fullspace.roll

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PicoPianoRollTest {
    private val window = PianoRollWindowSpec()
    private val timeline = PianoRollTimeline(
        List(480) { i ->
            val start = (i / 12) / 4.0
            RollNote(start, start + 0.25 + (i % 13) * 0.1875, 21 + i % 88)
        } + listOf(RollNote(0.0, 10.0, 21), RollNote(1.0, 2.0, 21))
    )

    @Test
    fun `tracker cache matches the full query through overlaps seeks and score changes`() {
        val tracker = RollReadingLanes()
        val expected = BooleanArray(PianoKeyboardGeometry.KEY_COUNT)
        for (score in listOf(timeline, PianoRollTimeline.EMPTY, timeline)) {
            for (tick in (0..900) + (700 downTo 0 step 7)) {
                val t = tick / 64.0
                score.markReadingLanes(t, expected)
                tracker.refresh(score, t)
                assertArrayEquals("tick $tick", expected, tracker.lanes)
            }
        }
        val score = PianoRollTimeline(listOf(RollNote(1.0, 2.0, 60)))
        assertTrue(tracker.refresh(score, 0.0))
        assertFalse(tracker.refresh(score, 0.999))
        assertTrue(tracker.refresh(score, 1.0))
        assertFalse(tracker.refresh(score, 1.999))
        assertTrue(tracker.refresh(score, 2.0))
    }

    @Test
    fun `pool preserves visible note selection and clipped endpoints including full window seeks`() {
        for (capacity in listOf(0, 1, 17, 160)) {
            val pool = RollHolePool(capacity)
            val displayed = arrayOfNulls<RollNote>(capacity)
            val clip = DoubleArray(2)
            pool.reset(timeline.size) { error("empty pool") }
            for (tick in (0..256) + listOf(0, 1, 144, 145, 210, 215, 22, 10, 260, 0)) {
                val position = tick / 16.0
                val expected = mutableListOf<Int>()
                timeline.forEachVisible(position, window, capacity) { expected += it }
                pool.update(timeline, position, window,
                    layout = { slot, midi, start, end, added ->
                        assertEquals(added, displayed[slot] == null)
                        displayed[slot] = RollNote(start, end, midi)
                    },
                    hide = { slot ->
                        assertTrue(displayed[slot] != null)
                        displayed[slot] = null
                    },
                )
                val want = expected.map { index ->
                    val note = timeline.notes[index]
                    assertTrue(window.clip(note, position, clip))
                    RollNote(clip[0], clip[1], note.midi)
                }
                assertEquals("pool $capacity tick $tick", want.groupingBy { it }.eachCount(),
                    displayed.filterNotNull().groupingBy { it }.eachCount())
            }
            pool.reset(0) { displayed[it] = null }
            assertTrue(displayed.all { it == null })
        }
    }

    @Test
    fun `one parent scroll handles every fully visible hole without relayout`() {
        val score = PianoRollTimeline(List(88) { RollNote(1.0, 1.5, 21 + it) })
        val pool = RollHolePool(160)
        pool.reset(score.size) {}
        var writes = 0
        repeat(100) { index ->
            pool.update(score, index / 100.0, window, { _, _, _, _, _ -> writes++ }, { error("still visible") })
        }
        assertEquals(88, writes)
    }
}
