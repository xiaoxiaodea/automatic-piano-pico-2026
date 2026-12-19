package com.example.automatic_piano_pico.playback

import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceControl
import com.example.automatic_piano_pico.domain.PerformanceEvent
import com.example.automatic_piano_pico.domain.PerformanceNote
import com.example.automatic_piano_pico.ports.NoteAudioOutput
import com.example.automatic_piano_pico.ports.PianoKeyboardOutput

class PerformanceScheduler(
    private val clock: PerformanceClock,
    private val audioOutput: NoteAudioOutput,
    private val keyboardOutput: PianoKeyboardOutput,
) {
    private val playbackTime = AnchoredPlaybackTime(clock)
    private val activeNotes = linkedMapOf<Int, PerformanceNote>()
    private val activeAudioNotes = linkedMapOf<Int, PerformanceNote>()
    private val sustainByChannel = BooleanArray(MIDI_CHANNEL_COUNT)

    private var performance: Performance? = null
    private var eventCursor = 0
    private var audioEventCursor = 0
    private var state = PlaybackState.UNLOADED
    private var speed = 1.0
    private var looping = false
    private var audioOffsetSeconds = 0.0

    @Synchronized
    fun load(performance: Performance) {
        releaseAllOutputs()
        this.performance = performance
        resetCursors()
        playbackTime.anchor(position = 0.0, isRunning = false)
        state = PlaybackState.READY
    }

    @Synchronized
    fun setError() {
        releaseAllOutputs()
        performance = null
        resetCursors()
        playbackTime.anchor(position = 0.0, isRunning = false)
        state = PlaybackState.ERROR
    }

    @Synchronized
    fun play() {
        val loadedPerformance = performance ?: return
        if (state == PlaybackState.ERROR || state == PlaybackState.UNLOADED) {
            return
        }

        var position = currentPosition(loadedPerformance)
        if (state == PlaybackState.COMPLETED || position >= loadedPerformance.duration) {
            position = 0.0
        }
        rebuildAt(loadedPerformance, position)
        playbackTime.anchor(position = position, isRunning = true)
        state = PlaybackState.PLAYING
    }

    @Synchronized
    fun pause() {
        val loadedPerformance = performance ?: return
        if (state != PlaybackState.PLAYING) {
            return
        }
        val position = currentPosition(loadedPerformance)
        dispatchUntil(loadedPerformance, position)
        playbackTime.anchor(position = position, isRunning = false)
        releaseAllOutputs()
        state = PlaybackState.PAUSED
    }

    @Synchronized
    fun stop() {
        if (performance == null) {
            return
        }
        releaseAllOutputs()
        resetCursors()
        playbackTime.anchor(position = 0.0, isRunning = false)
        state = PlaybackState.STOPPED
    }

    @Synchronized
    fun seek(position: Double) {
        val loadedPerformance = performance ?: return
        val target = position.coerceIn(0.0, loadedPerformance.duration)
        val wasPlaying = state == PlaybackState.PLAYING
        rebuildAt(loadedPerformance, target)
        playbackTime.anchor(position = target, isRunning = wasPlaying)
        state =
            when {
                target >= loadedPerformance.duration -> PlaybackState.COMPLETED
                wasPlaying -> PlaybackState.PLAYING
                state == PlaybackState.PAUSED -> PlaybackState.PAUSED
                else -> PlaybackState.READY
            }
        if (state == PlaybackState.COMPLETED) {
            releaseAllOutputs()
        }
    }

    @Synchronized
    fun setLooping(looping: Boolean) {
        this.looping = looping
    }

    @Synchronized
    fun setSpeed(speed: Double) {
        require(speed > 0.0 && speed.isFinite()) { "Playback speed must be finite and greater than 0" }
        if (state == PlaybackState.PLAYING) {
            update()
        }
        playbackTime.setSpeed(speed)
        this.speed = speed
    }

    @Synchronized
    fun setAudioOffsetSeconds(offsetSeconds: Double) {
        require(
            offsetSeconds.isFinite() &&
                offsetSeconds in -MAX_ABSOLUTE_AUDIO_OFFSET_SECONDS..MAX_ABSOLUTE_AUDIO_OFFSET_SECONDS
        ) {
            "Audio offset must be finite and in " +
                "-$MAX_ABSOLUTE_AUDIO_OFFSET_SECONDS..$MAX_ABSOLUTE_AUDIO_OFFSET_SECONDS seconds"
        }
        val loadedPerformance = performance
        if (loadedPerformance == null) {
            audioOffsetSeconds = offsetSeconds
            return
        }
        val wasPlaying = state == PlaybackState.PLAYING
        if (!wasPlaying) {
            audioOffsetSeconds = offsetSeconds
            return
        }
        val position = currentPosition(loadedPerformance)
        dispatchUntil(loadedPerformance, position)
        audioOffsetSeconds = offsetSeconds
        rebuildAt(loadedPerformance, position)
        playbackTime.anchor(position, isRunning = true)
    }

    @Synchronized
    fun update() {
        val loadedPerformance = performance ?: return
        if (state != PlaybackState.PLAYING) {
            return
        }

        val rawPosition = playbackTime.position()
        if (rawPosition < loadedPerformance.duration) {
            dispatchUntil(loadedPerformance, rawPosition)
            return
        }

        dispatchUntil(loadedPerformance, loadedPerformance.duration)
        if (looping) {
            releaseAllOutputs()
            resetCursors()
            val wrappedPosition = rawPosition % loadedPerformance.duration
            rebuildAt(loadedPerformance, wrappedPosition)
            playbackTime.anchor(position = wrappedPosition, isRunning = true)
        } else {
            playbackTime.anchor(position = loadedPerformance.duration, isRunning = false)
            releaseAllOutputs()
            state = PlaybackState.COMPLETED
        }
    }

    @Synchronized
    fun onHostSuspended() {
        if (state == PlaybackState.PLAYING) {
            pause()
        } else {
            releaseAllOutputs()
        }
    }

    /** Allocation-free visual position for per-frame consumers. */
    @Synchronized
    fun position(): Double = performance?.let(::currentPosition) ?: 0.0

    @Synchronized
    fun snapshot(): PlaybackSnapshot {
        val loadedPerformance = performance
        val duration = loadedPerformance?.duration ?: 0.0
        return PlaybackSnapshot(
            state = state,
            position = loadedPerformance?.let(::currentPosition) ?: 0.0,
            duration = duration,
            speed = speed,
            looping = looping,
            activeNoteIds = activeNotes.keys.toSet(),
            sustainChannels =
                sustainByChannel.indices.filterTo(mutableSetOf()) { sustainByChannel[it] },
            audioOffsetSeconds = audioOffsetSeconds,
        )
    }

    @Synchronized
    fun dispose() {
        releaseAllOutputs()
        playbackTime.anchor(position = 0.0, isRunning = false)
        audioOutput.dispose()
        state = PlaybackState.STOPPED
    }

    private fun currentPosition(loadedPerformance: Performance): Double {
        val position = playbackTime.position()
        if (looping && loadedPerformance.duration > 0.0) {
            return position.coerceAtLeast(0.0) % loadedPerformance.duration
        }
        return position.coerceIn(0.0, loadedPerformance.duration)
    }

    private fun dispatchUntil(
        loadedPerformance: Performance,
        targetPosition: Double,
    ) {
        dispatchAudioUntil(
            loadedPerformance,
            targetPosition + audioOffsetSeconds,
        )
        while (eventCursor < loadedPerformance.events.size) {
            val event = loadedPerformance.events[eventCursor]
            if (event.time > targetPosition) break
            dispatchVisual(event)
            eventCursor += 1
        }
    }

    private fun dispatchAudioUntil(
        loadedPerformance: Performance,
        sourcePosition: Double,
    ) {
        while (audioEventCursor < loadedPerformance.events.size) {
            val event = loadedPerformance.events[audioEventCursor]
            if (event.time > sourcePosition) break
            dispatchAudio(event)
            audioEventCursor += 1
        }
    }

    private fun dispatchAudio(event: PerformanceEvent) {
        when (event) {
            is PerformanceEvent.NoteOff -> dispatchAudioNoteOff(event.note)
            is PerformanceEvent.Control -> dispatchControl(event.control)
            is PerformanceEvent.NoteOn -> dispatchAudioNoteOn(event.note)
        }
    }

    private fun dispatchVisual(event: PerformanceEvent) {
        when (event) {
            is PerformanceEvent.NoteOff -> dispatchVisualNoteOff(event.note)
            is PerformanceEvent.Control -> Unit
            is PerformanceEvent.NoteOn -> dispatchVisualNoteOn(event.note)
        }
    }

    private fun dispatchAudioNoteOn(note: PerformanceNote) {
        if (activeAudioNotes.put(note.id, note) != null) return
        audioOutput.noteOn(note.id, note.midi, note.velocity, note.channel, note.instrument)
    }

    private fun dispatchAudioNoteOff(eventNote: PerformanceNote) {
        val note = activeAudioNotes.remove(eventNote.id) ?: return
        audioOutput.noteOff(note.id, note.midi, note.channel)
    }

    private fun dispatchVisualNoteOn(note: PerformanceNote) {
        // Band notes sound, but they are not piano keys: the band draws itself from the timeline.
        if (note.instrument != Instrument.PIANO) return
        if (activeNotes.put(note.id, note) != null) {
            return
        }
        keyboardOutput.keyDown(note.id, note.midi, note.hand, note.finger, note.velocity)
    }

    private fun dispatchVisualNoteOff(eventNote: PerformanceNote) {
        val note = activeNotes.remove(eventNote.id) ?: return
        keyboardOutput.keyUp(note.id, note.midi)
    }

    private fun dispatchControl(control: PerformanceControl) {
        sustainByChannel[control.channel] = control.down
        audioOutput.setSustain(control.channel, control.down)
    }

    private fun rebuildAt(
        loadedPerformance: Performance,
        position: Double,
    ) {
        releaseAllOutputs()
        eventCursor =
            loadedPerformance.events.indexOfFirst { it.time > position }
                .takeUnless { it < 0 } ?: loadedPerformance.events.size
        val audioPosition = position + audioOffsetSeconds
        audioEventCursor =
            loadedPerformance.events.indexOfFirst { it.time > audioPosition }
                .takeUnless { it < 0 } ?: loadedPerformance.events.size

        val held = linkedMapOf<Int, PerformanceNote>()
        val sustained = linkedMapOf<Int, PerformanceNote>()
        val pedal = BooleanArray(MIDI_CHANNEL_COUNT)
        loadedPerformance.events
            .asSequence()
            .take(audioEventCursor)
            .forEach { event ->
                when (event) {
                    is PerformanceEvent.NoteOff -> {
                        val note = held.remove(event.note.id) ?: event.note
                        if (pedal[note.channel]) {
                            sustained[note.id] = note
                        } else {
                            sustained.remove(note.id)
                        }
                    }
                    is PerformanceEvent.Control -> {
                        val control = event.control
                        pedal[control.channel] = control.down
                        if (!control.down) {
                            sustained.entries.removeAll { it.value.channel == control.channel }
                        }
                    }
                    is PerformanceEvent.NoteOn -> {
                        sustained.remove(event.note.id)
                        held[event.note.id] = event.note
                    }
                }
            }

        pedal.indices.filter { pedal[it] }.forEach { channel ->
            sustainByChannel[channel] = true
            audioOutput.setSustain(channel, true)
        }
        sustained.values.forEach { note ->
            restoreAudioNote(note, audioPosition)
            audioOutput.noteOff(note.id, note.midi, note.channel)
        }
        held.values.forEach { note ->
            activeAudioNotes[note.id] = note
            restoreAudioNote(note, audioPosition)
        }
        loadedPerformance.notes
            .asSequence()
            .filter { it.start <= position && it.end > position }
            .forEach(::dispatchVisualNoteOn)
    }

    private fun restoreAudioNote(
        note: PerformanceNote,
        audioPosition: Double,
    ) {
        val elapsedSeconds = (audioPosition - note.start).coerceAtLeast(0.0)
        if (elapsedSeconds <= EVENT_TIME_EPSILON_SECONDS) {
            audioOutput.noteOn(note.id, note.midi, note.velocity, note.channel, note.instrument)
        } else {
            audioOutput.resumeNote(
                noteId = note.id,
                midi = note.midi,
                velocity = note.velocity,
                channel = note.channel,
                elapsedSeconds = elapsedSeconds,
                instrument = note.instrument,
            )
        }
    }

    private fun resetCursors() {
        eventCursor = 0
        audioEventCursor = 0
        activeNotes.clear()
        activeAudioNotes.clear()
        sustainByChannel.fill(false)
    }

    private fun releaseAllOutputs() {
        audioOutput.allSoundOff()
        keyboardOutput.releaseAllKeys()
        activeNotes.clear()
        activeAudioNotes.clear()
        sustainByChannel.fill(false)
    }

    private companion object {
        const val MIDI_CHANNEL_COUNT = 16
        const val MAX_ABSOLUTE_AUDIO_OFFSET_SECONDS = 0.25
        const val EVENT_TIME_EPSILON_SECONDS = 1e-9
    }
}
