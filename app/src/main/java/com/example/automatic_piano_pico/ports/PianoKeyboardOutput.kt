package com.example.automatic_piano_pico.ports

import com.example.automatic_piano_pico.domain.Hand

interface PianoKeyboardOutput {
    fun keyDown(
        noteId: Int,
        midi: Int,
        hand: Hand,
        finger: Int,
        velocity: Int,
    )

    fun keyUp(
        noteId: Int,
        midi: Int,
    )

    fun releaseAllKeys()
}
