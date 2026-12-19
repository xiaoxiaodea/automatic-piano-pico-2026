package com.example.automatic_piano_pico.adapters

import android.media.AudioTrack

/**
 * Optional hook that lets a container place the sampled piano's [AudioTrack] in space.
 *
 * [PlatformAudioOutput] calls [configure] on the thread that creates the track, immediately before
 * `build()`. When it returns `true`, [onTrackCreated] receives the built track. A routing failure
 * must never silence the piano: the output rebuilds an unrouted track instead.
 */
interface AudioTrackRouting {
    fun configure(builder: AudioTrack.Builder): Boolean

    fun onTrackCreated(track: AudioTrack)

    fun onTrackReleasing(track: AudioTrack)

    /** Discards a configuration whose track could not be built. */
    fun onConfigurationAbandoned() = Unit
}
