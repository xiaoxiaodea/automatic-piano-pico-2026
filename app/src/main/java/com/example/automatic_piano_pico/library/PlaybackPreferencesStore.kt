package com.example.automatic_piano_pico.library

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class PlaybackMode {
    SEQUENTIAL,
    REPEAT_ONE,
    REPEAT_ALL,
}

data class PlaybackPreferences(
    val lastPlayedPieceId: String? = null,
    val positionSeconds: Double = 0.0,
    val speed: Double = 1.0,
    val mode: PlaybackMode = PlaybackMode.SEQUENTIAL,
    val audioOffsetSeconds: Double = 0.0,
    val bandEnabled: Boolean = true,
    val spatialAudioEnabled: Boolean = true,
)

interface PlaybackPreferencesStore {
    val preferences: StateFlow<PlaybackPreferences>

    fun update(settings: PlaybackPreferences)
}

class PreferencesPlaybackPreferencesStore internal constructor(
    private val storage: android.content.SharedPreferences,
) : PlaybackPreferencesStore {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    )

    private val mutable =
        MutableStateFlow(
            PlaybackPreferences(
                lastPlayedPieceId = storage.getString(KEY_LAST_PIECE, null),
                positionSeconds =
                    storage.getLong(KEY_POSITION_BITS, 0L).let(Double::fromBits)
                        .takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                speed =
                    storage.getLong(KEY_SPEED_BITS, 1.0.toBits()).let(Double::fromBits)
                        .takeIf { it.isFinite() && it in MIN_SPEED..MAX_SPEED } ?: 1.0,
                mode =
                    storage.getString(KEY_MODE, null)?.let { saved ->
                        PlaybackMode.entries.firstOrNull { it.name == saved }
                    } ?: PlaybackMode.SEQUENTIAL,
                audioOffsetSeconds =
                    storage.getLong(KEY_AUDIO_OFFSET_BITS, 0L).let(Double::fromBits)
                        .takeIf {
                            it.isFinite() &&
                                it in -MAX_ABSOLUTE_AUDIO_OFFSET..MAX_ABSOLUTE_AUDIO_OFFSET
                        } ?: 0.0,
                bandEnabled = storage.getBoolean(KEY_BAND_ENABLED, true),
                spatialAudioEnabled = storage.getBoolean(KEY_SPATIAL_AUDIO_ENABLED, true),
            )
        )

    override val preferences: StateFlow<PlaybackPreferences> = mutable

    override fun update(settings: PlaybackPreferences) {
        val validated = settings.normalized()
        if (validated == mutable.value) return
        storage.edit()
            .putString(KEY_LAST_PIECE, validated.lastPlayedPieceId)
            .putLong(KEY_POSITION_BITS, validated.positionSeconds.toBits())
            .putLong(KEY_SPEED_BITS, validated.speed.toBits())
            .putString(KEY_MODE, validated.mode.name)
            .putLong(KEY_AUDIO_OFFSET_BITS, validated.audioOffsetSeconds.toBits())
            .putBoolean(KEY_BAND_ENABLED, validated.bandEnabled)
            .putBoolean(KEY_SPATIAL_AUDIO_ENABLED, validated.spatialAudioEnabled)
            .apply()
        mutable.value = validated
    }

    companion object {
        const val PREFERENCES_NAME = "playback-preferences"
        const val KEY_LAST_PIECE = "last-played-piece-id"
        const val KEY_POSITION_BITS = "position-seconds-bits"
        const val KEY_SPEED_BITS = "speed-bits"
        const val KEY_MODE = "playback-mode"
        const val KEY_AUDIO_OFFSET_BITS = "audio-offset-seconds-bits"
        const val KEY_BAND_ENABLED = "band-enabled"
        const val KEY_SPATIAL_AUDIO_ENABLED = "spatial-audio-enabled"
        const val MIN_SPEED = 0.5
        const val MAX_SPEED = 2.0
        const val MAX_ABSOLUTE_AUDIO_OFFSET = 0.25
    }
}

class InMemoryPlaybackPreferencesStore(
    initial: PlaybackPreferences = PlaybackPreferences(),
) : PlaybackPreferencesStore {
    private val mutable = MutableStateFlow(initial)
    override val preferences: StateFlow<PlaybackPreferences> = mutable

    override fun update(settings: PlaybackPreferences) {
        mutable.value = settings.normalized()
    }
}

private fun PlaybackPreferences.normalized(): PlaybackPreferences =
    copy(
        positionSeconds = positionSeconds.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
        speed = speed.takeIf(Double::isFinite)?.coerceIn(0.5, 2.0) ?: 1.0,
        audioOffsetSeconds =
            audioOffsetSeconds.takeIf(Double::isFinite)?.coerceIn(-0.25, 0.25) ?: 0.0,
    )
