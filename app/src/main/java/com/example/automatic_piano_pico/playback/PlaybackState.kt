package com.example.automatic_piano_pico.playback

enum class PlaybackState {
    UNLOADED,
    READY,
    PLAYING,
    PAUSED,
    STOPPED,
    COMPLETED,
    ERROR,
}

data class PlaybackSnapshot(
    val state: PlaybackState,
    val position: Double,
    val duration: Double,
    val speed: Double,
    val looping: Boolean,
    val activeNoteIds: Set<Int>,
    val sustainChannels: Set<Int> = emptySet(),
    val audioOffsetSeconds: Double = 0.0,
)
