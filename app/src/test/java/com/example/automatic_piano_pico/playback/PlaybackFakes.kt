package com.example.automatic_piano_pico.playback

import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.ports.NoteAudioOutput
import com.example.automatic_piano_pico.ports.NoteAudioOutputListener
import com.example.automatic_piano_pico.ports.PianoKeyboardOutput

class FakeClock(
    var time: Double = 0.0,
) : PerformanceClock {
    override fun nowSeconds(): Double = time

    fun advance(seconds: Double) {
        time += seconds
    }
}

class FakeAudioOutput(
    private val initializeError: RuntimeException? = null,
    var prepareResult: Boolean = true,
    private val readyOnInitialize: Boolean = true,
) : NoteAudioOutput {
    sealed interface Event {
        data class On(
            val noteId: Int,
            val midi: Int,
            val velocity: Int,
            val channel: Int,
        ) : Event

        data class Resume(
            val noteId: Int,
            val midi: Int,
            val velocity: Int,
            val channel: Int,
            val elapsedSeconds: Double,
        ) : Event

        data class Off(val noteId: Int, val midi: Int, val channel: Int) : Event

        data class Sustain(val channel: Int, val down: Boolean) : Event

        data object AllOff : Event

        data object AllSoundOff : Event
    }

    val events = mutableListOf<Event>()
    val activeNotes = linkedMapOf<Int, Int>()
    private val noteChannels = mutableMapOf<Int, Int>()
    private val keyReleased = mutableSetOf<Int>()
    private val sustainByChannel = BooleanArray(16)
    var initialized = false
    var disposed = false
    var prepareAttempts = 0
        private set
    private var listener: NoteAudioOutputListener? = null

    override fun setEventListener(listener: NoteAudioOutputListener?) {
        this.listener = listener
    }

    override fun initialize() {
        initializeError?.let { throw it }
        initialized = true
        if (readyOnInitialize) {
            listener?.onReady()
        }
    }

    override fun prepareForPlayback(): Boolean {
        prepareAttempts += 1
        return prepareResult
    }

    override fun noteOn(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
    ) {
        events += Event.On(noteId, midi, velocity, channel)
        activeNotes[noteId] = midi
        noteChannels[noteId] = channel
        keyReleased -= noteId
    }

    override fun resumeNote(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
        elapsedSeconds: Double,
    ) {
        events += Event.Resume(noteId, midi, velocity, channel, elapsedSeconds)
        activeNotes[noteId] = midi
        noteChannels[noteId] = channel
        keyReleased -= noteId
    }

    override fun noteOff(
        noteId: Int,
        midi: Int,
        channel: Int,
    ) {
        events += Event.Off(noteId, midi, channel)
        keyReleased += noteId
        if (!sustainByChannel[channel]) {
            activeNotes.remove(noteId)
            noteChannels.remove(noteId)
            keyReleased -= noteId
        }
    }

    override fun setSustain(
        channel: Int,
        down: Boolean,
    ) {
        events += Event.Sustain(channel, down)
        sustainByChannel[channel] = down
        if (!down) {
            keyReleased.filter { noteChannels[it] == channel }.toList().forEach { noteId ->
                activeNotes.remove(noteId)
                noteChannels.remove(noteId)
                keyReleased -= noteId
            }
        }
    }

    override fun allNotesOff() {
        events += Event.AllOff
        activeNotes.clear()
        noteChannels.clear()
        keyReleased.clear()
        sustainByChannel.fill(false)
    }

    override fun allSoundOff() {
        events += Event.AllSoundOff
        activeNotes.clear()
        noteChannels.clear()
        keyReleased.clear()
        sustainByChannel.fill(false)
    }

    override fun dispose() {
        disposed = true
        activeNotes.clear()
        noteChannels.clear()
        keyReleased.clear()
        sustainByChannel.fill(false)
    }

    fun noteOnIds(): List<Int> = events.filterIsInstance<Event.On>().map { it.noteId }

    fun resumeEvents(): List<Event.Resume> = events.filterIsInstance<Event.Resume>()

    fun voiceStartCount(): Int =
        events.count { it is Event.On || it is Event.Resume }

    fun allOffCount(): Int =
        events.count { it == Event.AllOff || it == Event.AllSoundOff }

    fun interrupt(message: String = "Audio focus lost") {
        listener?.onInterrupted(message)
    }

    fun fail(message: String = "AudioTrack.write() failed") {
        listener?.onFailure(message)
    }

    fun ready() {
        listener?.onReady()
    }
}

class FakeKeyboardOutput : PianoKeyboardOutput {
    sealed interface Event {
        data class Down(
            val noteId: Int,
            val midi: Int,
            val hand: Hand,
            val finger: Int,
            val velocity: Int,
        ) : Event

        data class Up(val noteId: Int, val midi: Int) : Event

        data object ReleaseAll : Event
    }

    val events = mutableListOf<Event>()
    val activeNotes = linkedMapOf<Int, Int>()

    override fun keyDown(
        noteId: Int,
        midi: Int,
        hand: Hand,
        finger: Int,
        velocity: Int,
    ) {
        events += Event.Down(noteId, midi, hand, finger, velocity)
        activeNotes[noteId] = midi
    }

    override fun keyUp(
        noteId: Int,
        midi: Int,
    ) {
        events += Event.Up(noteId, midi)
        activeNotes.remove(noteId)
    }

    override fun releaseAllKeys() {
        events += Event.ReleaseAll
        activeNotes.clear()
    }

    fun activeCount(midi: Int): Int = activeNotes.values.count { it == midi }

    fun releaseAllCount(): Int = events.count { it == Event.ReleaseAll }
}
