package com.example.automatic_piano_pico.adapters

/**
 * Allocation and sustain policy for the sampled piano. It contains no Android or audio-buffer
 * dependencies, so pedal behavior and deterministic stealing can be exhaustively unit tested.
 */
internal class PianoVoiceStateMachine(
    private val maxVoices: Int = AudioEngineLimits.MAX_POLYPHONY,
) {
    data class NoteOnResult(
        val stolenNoteId: Int?,
        val replacedNoteId: Int?,
    )

    private data class VoiceState(
        val noteId: Int,
        val channel: Int,
        val sequence: Long,
        var keyReleased: Boolean = false,
        var releasing: Boolean = false,
    )

    private val voices = linkedMapOf<Int, VoiceState>()
    private val sustainByChannel = BooleanArray(MIDI_CHANNEL_COUNT)
    private var nextSequence = 0L

    var voiceStealCount: Long = 0
        private set

    val voiceCount: Int
        get() = voices.size

    init {
        require(maxVoices > 0) { "maxVoices must be greater than zero" }
    }

    fun noteOn(
        noteId: Int,
        channel: Int,
    ): NoteOnResult {
        require(channel in sustainByChannel.indices) { "MIDI channel must be in 0..15" }
        val replaced = voices.remove(noteId)?.noteId
        val stolen =
            if (voices.size >= maxVoices) {
                val victim =
                    requireNotNull(
                        voices.values.minWithOrNull(
                            compareBy<VoiceState> { stealPriority(it) }
                                .thenBy { it.sequence }
                                .thenBy { it.noteId },
                        )
                    )
                voices.remove(victim.noteId)
                voiceStealCount += 1
                victim.noteId
            } else {
                null
            }
        voices[noteId] = VoiceState(noteId, channel, nextSequence++)
        return NoteOnResult(stolenNoteId = stolen, replacedNoteId = replaced)
    }

    /**
     * Returns true when the render voice should enter its release envelope immediately. A key
     * released under an active pedal remains allocated until that channel's pedal comes up.
     */
    fun noteOff(
        noteId: Int,
        channel: Int,
    ): Boolean {
        val voice = voices[noteId] ?: return false
        if (voice.channel != channel) return false
        voice.keyReleased = true
        if (!sustainByChannel[channel]) {
            voice.releasing = true
        }
        return voice.releasing
    }

    /** Returns note IDs that must begin their release envelope for this pedal transition. */
    fun setSustain(
        channel: Int,
        down: Boolean,
    ): List<Int> {
        require(channel in sustainByChannel.indices) { "MIDI channel must be in 0..15" }
        sustainByChannel[channel] = down
        if (down) return emptyList()
        return voices.values.mapNotNull { voice ->
            if (voice.channel == channel && voice.keyReleased && !voice.releasing) {
                voice.releasing = true
                voice.noteId
            } else {
                null
            }
        }
    }

    fun allNotesOff(): List<Int> {
        sustainByChannel.fill(false)
        return voices.values.map { voice ->
            voice.keyReleased = true
            voice.releasing = true
            voice.noteId
        }
    }

    fun allSoundOff() {
        sustainByChannel.fill(false)
        voices.clear()
    }

    fun remove(noteId: Int) {
        voices.remove(noteId)
    }

    fun isSustainDown(channel: Int): Boolean = sustainByChannel[channel]

    private fun stealPriority(voice: VoiceState): Int =
        when {
            voice.releasing -> 0
            voice.keyReleased -> 1
            else -> 2
        }

    private companion object {
        const val MIDI_CHANNEL_COUNT = 16
    }
}

internal object AudioEngineLimits {
    const val MAX_POLYPHONY = 128
}
