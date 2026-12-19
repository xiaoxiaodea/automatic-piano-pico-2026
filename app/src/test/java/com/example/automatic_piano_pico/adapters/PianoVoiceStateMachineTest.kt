package com.example.automatic_piano_pico.adapters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PianoVoiceStateMachineTest {
    @Test
    fun sustainIsIndependentPerChannelAndReleasesOnlyKeyUpVoices() {
        val state = PianoVoiceStateMachine(maxVoices = 8)
        state.setSustain(channel = 1, down = true)
        state.noteOn(noteId = 10, channel = 1)
        state.noteOn(noteId = 11, channel = 2)

        assertFalse(state.noteOff(noteId = 10, channel = 1))
        assertTrue(state.noteOff(noteId = 11, channel = 2))
        assertEquals(emptyList<Int>(), state.setSustain(channel = 2, down = false))
        assertEquals(listOf(10), state.setSustain(channel = 1, down = false))
    }

    @Test
    fun rapidRepeatedPitchVoicesRemainIndependentByNoteId() {
        val state = PianoVoiceStateMachine(maxVoices = 8)

        state.noteOn(noteId = 1, channel = 0)
        state.noteOn(noteId = 2, channel = 0)
        assertEquals(2, state.voiceCount)

        assertTrue(state.noteOff(noteId = 1, channel = 0))
        assertEquals(2, state.voiceCount)
        state.remove(1)
        assertEquals(1, state.voiceCount)
    }

    @Test
    fun stealingIsDeterministicAndPrefersReleasedPedalVoices() {
        val state = PianoVoiceStateMachine(maxVoices = 2)
        state.setSustain(channel = 0, down = true)
        state.noteOn(noteId = 1, channel = 0)
        state.noteOn(noteId = 2, channel = 0)
        state.noteOff(noteId = 2, channel = 0)

        val allocation = state.noteOn(noteId = 3, channel = 0)

        assertEquals(2, allocation.stolenNoteId)
        assertEquals(1L, state.voiceStealCount)
        assertEquals(2, state.voiceCount)
    }

    @Test
    fun allNotesOffUsesReleaseButAllSoundOffClearsImmediately() {
        val state = PianoVoiceStateMachine(maxVoices = 4)
        state.setSustain(channel = 3, down = true)
        state.noteOn(noteId = 20, channel = 3)
        state.noteOn(noteId = 21, channel = 4)

        assertEquals(listOf(20, 21), state.allNotesOff())
        assertFalse(state.isSustainDown(3))
        assertEquals(2, state.voiceCount)

        state.allSoundOff()
        assertEquals(0, state.voiceCount)
    }
}
