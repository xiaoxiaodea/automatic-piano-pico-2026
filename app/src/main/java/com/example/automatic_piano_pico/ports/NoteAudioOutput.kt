package com.example.automatic_piano_pico.ports

import com.example.automatic_piano_pico.domain.Instrument

interface NoteAudioOutput {
    fun setEventListener(listener: NoteAudioOutputListener?)

    fun initialize()

    fun prepareForPlayback(): Boolean

    fun noteOn(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
    )

    /**
     * Restores a voice that was already sounding at a playback position.
     *
     * Unlike [noteOn], this starts at [elapsedSeconds] inside the sample and must not replay the
     * note's attack envelope. It is used only when rebuilding scheduler state after seek or resume.
     */
    fun resumeNote(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
        elapsedSeconds: Double,
    )

    /** Starts a note on a band [instrument]; outputs without band sounds play it as piano. */
    fun noteOn(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
        instrument: Instrument,
    ) = if (instrument == Instrument.PIANO) noteOn(noteId, midi, velocity, channel) else Unit

    fun resumeNote(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
        elapsedSeconds: Double,
        instrument: Instrument,
    ) = if (instrument == Instrument.PIANO) resumeNote(noteId, midi, velocity, channel, elapsedSeconds) else Unit

    fun noteOff(
        noteId: Int,
        midi: Int,
        channel: Int,
    )

    fun setSustain(
        channel: Int,
        down: Boolean,
    )

    fun allNotesOff()

    fun allSoundOff()

    fun dispose()
}

interface NoteAudioOutputListener {
    fun onReady()

    fun onInterrupted(message: String)

    fun onFailure(
        message: String,
        cause: Throwable? = null,
    )
}
