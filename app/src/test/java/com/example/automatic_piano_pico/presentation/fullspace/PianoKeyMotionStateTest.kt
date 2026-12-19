package com.example.automatic_piano_pico.presentation.fullspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PianoKeyMotionStateTest {
    @Test
    fun geometryMapsEveryMidiFrom21Through108ExactlyOnce() {
        val keys = PianoKeyboardGeometry.keys

        assertEquals(88, keys.size)
        assertEquals((21..108).toList(), keys.map { it.midi })
        assertEquals(52, keys.count { !it.isBlack })
        assertEquals(36, keys.count { it.isBlack })
        assertTrue(keys.first().x < keys.last().x)
        assertFalse(keys.first().isBlack)
        assertFalse(keys.last().isBlack)
        assertEquals("key_021", PianoKeyboardGeometry.entityName(21))
        assertEquals("key_108", PianoKeyboardGeometry.entityName(108))
    }

    @Test
    fun everyRuntimeEntityNameUsesThePicoSafeIdentifierGrammar() {
        val names =
            PianoSceneEntityNames.fixedNames +
                PianoKeyboardGeometry.keys.map { PianoKeyboardGeometry.entityName(it.midi) }

        assertEquals(names.size, names.distinct().size)
        assertTrue(names.all(PianoSceneEntityNames::isPicoSafe))
        assertTrue(names.none { '-' in it || ' ' in it })
    }

    @Test
    fun blackKeysSitBetweenWhitesAndHaveTheCorrectShape() {
        val a0 = PianoKeyboardGeometry.keys.first { it.midi == 21 }
        val aSharp0 = PianoKeyboardGeometry.keys.first { it.midi == 22 }
        val b0 = PianoKeyboardGeometry.keys.first { it.midi == 23 }

        assertTrue(aSharp0.x > a0.x)
        assertTrue(aSharp0.x < b0.x)
        assertTrue(aSharp0.depth < a0.depth)
        assertTrue(aSharp0.width < a0.width)
        assertTrue(aSharp0.baseY > a0.baseY)
        assertEquals(
            setOf(1, 3, 6, 8, 10),
            PianoKeyboardGeometry.keys.filter { it.isBlack }
                .map { Math.floorMod(it.midi, 12) }
                .toSet(),
        )
        PianoKeyboardGeometry.keys.withIndex()
            .filter { it.value.isBlack }
            .forEach { (index, black) ->
                val previousWhite =
                    PianoKeyboardGeometry.keys.subList(0, index).last { !it.isBlack }
                val nextWhite =
                    PianoKeyboardGeometry.keys.subList(index + 1, PianoKeyboardGeometry.keys.size)
                        .first { !it.isBlack }
                assertTrue(black.x > previousWhite.x)
                assertTrue(black.x < nextWhite.x)
            }
    }

    @Test
    fun overlappingSamePitchUsesReferenceCountsAndMovesOnlyDownward() {
        val state = PianoKeyMotionState()
        val layout = PianoKeyboardGeometry.keys.first { it.midi == 60 }
        val base = state.yPosition(layout)

        assertEquals(setOf(60), state.press(1, 60))
        assertTrue(state.press(2, 60).isEmpty())
        assertEquals(2, state.pressCount(60))
        assertEquals(
            base - PianoKeyboardGeometry.KEY_DEPRESSION_METERS,
            state.yPosition(layout),
            0.000_001f,
        )

        assertTrue(state.release(1, 60).isEmpty())
        assertTrue(state.isPressed(60))
        assertEquals(setOf(60), state.release(2, 60))
        assertFalse(state.isPressed(60))
        assertEquals(base, state.yPosition(layout), 0.000_001f)
    }

    @Test
    fun releaseAllRecoversEveryPressedKey() {
        val state = PianoKeyMotionState()
        state.press(1, 21)
        state.press(2, 108)

        assertEquals(setOf(21, 108), state.releaseAll())
        assertFalse(state.isPressed(21))
        assertFalse(state.isPressed(108))
    }

    @Test
    fun velocityChangesPressTimeButNeverKeyTravel() {
        val slow = PianoKeyAnimationTiming.pressDurationMillis(1)
        val fast = PianoKeyAnimationTiming.pressDurationMillis(127)
        val state = PianoKeyMotionState()
        val layout = PianoKeyboardGeometry.keys.first { it.midi == 60 }

        state.press(noteId = 1, midi = layout.midi)

        assertTrue(fast < slow)
        assertTrue(fast >= PianoKeyAnimationTiming.FASTEST_PRESS_DURATION_MILLIS)
        assertTrue(slow <= PianoKeyAnimationTiming.SLOWEST_PRESS_DURATION_MILLIS)
        assertEquals(
            PianoKeyboardGeometry.KEY_DEPRESSION_METERS,
            layout.baseY - state.yPosition(layout),
            0.000_001f,
        )
        assertEquals(90L, PianoKeyAnimationTiming.RELEASE_DURATION_MILLIS)
    }
}
