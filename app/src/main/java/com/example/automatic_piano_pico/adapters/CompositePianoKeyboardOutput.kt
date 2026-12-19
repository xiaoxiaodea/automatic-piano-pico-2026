package com.example.automatic_piano_pico.adapters

import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.ports.PianoKeyboardOutput

class CompositePianoKeyboardOutput(
    private val outputs: List<PianoKeyboardOutput>,
) : PianoKeyboardOutput {
    init {
        require(outputs.isNotEmpty()) { "At least one keyboard output is required" }
    }

    override fun keyDown(
        noteId: Int,
        midi: Int,
        hand: Hand,
        finger: Int,
        velocity: Int,
    ) {
        outputs.forEach { it.keyDown(noteId, midi, hand, finger, velocity) }
    }

    override fun keyUp(
        noteId: Int,
        midi: Int,
    ) {
        outputs.forEach { it.keyUp(noteId, midi) }
    }

    override fun releaseAllKeys() {
        outputs.forEach(PianoKeyboardOutput::releaseAllKeys)
    }
}
