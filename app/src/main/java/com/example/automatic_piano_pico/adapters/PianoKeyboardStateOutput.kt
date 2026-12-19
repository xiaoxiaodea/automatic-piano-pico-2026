package com.example.automatic_piano_pico.adapters

import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.ports.PianoKeyboardOutput

data class KeyboardPress(
    val noteId: Int,
    val midi: Int,
    val hand: Hand,
    val finger: Int,
    val velocity: Int,
)

data class PianoKeyState(
    val midi: Int,
    val referenceCount: Int,
    val hand: Hand,
    val finger: Int,
    val velocity: Int,
)

class PianoKeyboardStateOutput : PianoKeyboardOutput {
    private val pressesByNoteId = linkedMapOf<Int, KeyboardPress>()

    @Synchronized
    override fun keyDown(
        noteId: Int,
        midi: Int,
        hand: Hand,
        finger: Int,
        velocity: Int,
    ) {
        pressesByNoteId[noteId] = KeyboardPress(noteId, midi, hand, finger, velocity)
    }

    @Synchronized
    override fun keyUp(
        noteId: Int,
        midi: Int,
    ) {
        pressesByNoteId.remove(noteId)
    }

    @Synchronized
    override fun releaseAllKeys() {
        pressesByNoteId.clear()
    }

    @Synchronized
    fun snapshot(): Map<Int, PianoKeyState> =
        pressesByNoteId.values
            .groupBy { it.midi }
            .mapValues { (midi, presses) ->
                val dominantPress = presses.maxBy { it.velocity }
                PianoKeyState(
                    midi = midi,
                    referenceCount = presses.size,
                    hand = dominantPress.hand,
                    finger = dominantPress.finger,
                    velocity = dominantPress.velocity,
                )
            }
}
