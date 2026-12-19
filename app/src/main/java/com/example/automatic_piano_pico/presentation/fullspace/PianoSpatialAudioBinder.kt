package com.example.automatic_piano_pico.presentation.fullspace

import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.automatic_piano_pico.adapters.AudioTrackRouting
import com.pico.spatial.audio.SpatialAudioTrackExtension
import com.pico.spatial.core.ecs.Entity
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Makes the sampled piano sound come from the 3D piano instead of the user's head.
 *
 * The piano's AudioTrack is configured for OBJECT spatialization before it is built and is bound
 * to the piano's sound-source Entity once both exist, in either order. Object audio is mono, so
 * the stereo mix is folded down by the platform and then positioned, attenuated and rendered with
 * HRTF relative to the listener. Every failure leaves ordinary stereo playback in place.
 */
class PianoSpatialAudioBinder(
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) : AudioTrackRouting {
    private val released = AtomicBoolean(false)
    private val pendingExtension = AtomicReference<SpatialAudioTrackExtension?>(null)
    private val bindings = LinkedHashMap<AudioTrack, Binding>()
    private var sourceEntity: Entity? = null

    @Volatile var spatialEnabled: Boolean = true
        private set

    override fun configure(builder: AudioTrack.Builder): Boolean {
        if (released.get()) return false
        val extension = SpatialAudioTrackExtension()
        extension.spatialAudioTrackExtensionConfig(
            SpatialAudioTrackExtension.SpatialAudioMode.OBJECT,
            false,
            builder,
        )
        pendingExtension.getAndSet(extension)?.let { runCatching { it.release() } }
        return true
    }

    override fun onConfigurationAbandoned() {
        pendingExtension.getAndSet(null)?.let { runCatching { it.release() } }
    }

    override fun onTrackCreated(track: AudioTrack) {
        val extension = pendingExtension.getAndSet(null) ?: return
        runOnMain {
            if (released.get()) {
                runCatching { extension.release() }
                return@runOnMain
            }
            val binding = Binding(extension)
            bindings[track] = binding
            attachIfReady(track, binding)
        }
    }

    override fun onTrackReleasing(track: AudioTrack) {
        runOnMain {
            bindings.remove(track)?.let { binding -> runCatching { binding.extension.release() } }
        }
    }

    /** Binds the piano's sound-source Entity; must run on the main thread. */
    fun bindSource(entity: Entity) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (released.get()) return
        sourceEntity = entity
        bindings.forEach { (track, binding) -> attachIfReady(track, binding) }
    }

    /** Switches between piano-positioned and plain stereo playback at runtime. */
    fun setSpatialEnabled(enabled: Boolean) {
        spatialEnabled = enabled
        runOnMain {
            bindings.forEach { (track, binding) ->
                if (binding.attached) {
                    val applied = runCatching { binding.extension.enableSpatialAudio(enabled, track) }
                    Log.i(
                        LOG_TAG,
                        "piano_spatial_audio_toggle enabled=$enabled result=${applied.getOrNull()}",
                    )
                }
            }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        onConfigurationAbandoned()
        runOnMain {
            bindings.values.forEach { runCatching { it.extension.release() } }
            bindings.clear()
            sourceEntity = null
        }
    }

    private fun attachIfReady(
        track: AudioTrack,
        binding: Binding,
    ) {
        val entity = sourceEntity ?: return
        if (binding.attached) return
        runCatching { binding.extension.attachToEntityWithAudioTrack(entity, track) }
            .onSuccess {
                binding.attached = true
                if (!spatialEnabled) {
                    runCatching { binding.extension.enableSpatialAudio(false, track) }
                }
                Log.i(LOG_TAG, "piano_spatial_audio_bound mode=OBJECT entity=${entity.getName()}")
            }
            .onFailure { Log.w(LOG_TAG, "piano_spatial_audio_bind_failed fallback=stereo", it) }
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post(action)
    }

    private class Binding(val extension: SpatialAudioTrackExtension) {
        var attached = false
    }

    private companion object {
        const val LOG_TAG = "AutomaticPiano"
    }
}
