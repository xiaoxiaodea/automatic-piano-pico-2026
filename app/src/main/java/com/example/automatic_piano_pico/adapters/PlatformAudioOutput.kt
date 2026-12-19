package com.example.automatic_piano_pico.adapters

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.example.automatic_piano_pico.BuildConfig
import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.ports.NoteAudioOutput
import com.example.automatic_piano_pico.ports.NoteAudioOutputListener
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.exp

internal data class PianoVoiceStartParameters(
    val sourcePosition: Double,
    val initialGain: Double,
)

internal fun pianoVoiceStartParameters(
    sample: PianoSample,
    elapsedSeconds: Double,
    targetGain: Double,
    replayAttack: Boolean,
): PianoVoiceStartParameters? {
    require(elapsedSeconds.isFinite() && elapsedSeconds >= 0.0) {
        "Voice elapsed time must be finite and nonnegative"
    }
    val sourcePosition = elapsedSeconds * sample.sampleRate
    if (sourcePosition >= sample.pcm.lastIndex) return null
    return PianoVoiceStartParameters(
        sourcePosition = sourcePosition,
        initialGain = if (replayAttack) 0.0 else targetGain,
    )
}

/**
 * An 88-key sampled piano backed by FluidR3_GM Acoustic Grand Piano recordings.
 *
 * Compressed assets are decoded once on a loader thread. The real-time render thread performs only
 * lock-bounded voice snapshots, sample interpolation, envelope updates, mixing, and AudioTrack I/O.
 */
class PlatformAudioOutput(
    context: Context,
    private val trackRouting: AudioTrackRouting? = null,
) : NoteAudioOutput {
    private val applicationContext = context.applicationContext
    private val audioManager =
        applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val audioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    private val focusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(audioAttributes)
            .setOnAudioFocusChangeListener(::handleAudioFocusChange)
            .build()

    private val voiceLock = Any()
    private val voices = linkedMapOf<Int, Voice>()
    private val renderVoices = arrayOfNulls<Voice>(MAX_VOICES)
    private val voiceState = PianoVoiceStateMachine(MAX_VOICES)
    private val initialized = AtomicBoolean(false)
    private val active = AtomicBoolean(false)
    private val disposed = AtomicBoolean(false)
    private val failureReported = AtomicBoolean(false)
    private val focusGranted = AtomicBoolean(false)

    @Volatile private var listener: NoteAudioOutputListener? = null
    @Volatile private var sampleBank: PianoSampleBank? = null
    @Volatile private var bandBank: BandSampleBank? = null
    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var renderThread: Thread? = null
    @Volatile private var loaderThread: Thread? = null
    private val busCompressor = PianoBusCompressor(SAMPLE_RATE)
    private val duckGainSmoother = AudioDuckGainSmoother(SAMPLE_RATE)
    private val levelMeter = PianoLevelMeter()
    private var maxObservedPolyphony = 0
    private var sampleLoadMillis = 0L
    private var sustainTransitionCount = 0L
    private var sustainChannelMask = 0

    override fun setEventListener(listener: NoteAudioOutputListener?) {
        this.listener = listener
    }

    override fun initialize() {
        check(!disposed.get()) { "Audio output has already been disposed" }
        if (!initialized.compareAndSet(false, true)) {
            return
        }

        var track: AudioTrack? = null
        try {
            track = createAudioTrack()
            audioTrack = track
            active.set(true)
            Log.i(LOG_TAG, "sampled_audio_created")

            loaderThread =
                thread(
                    start = true,
                    isDaemon = true,
                    name = "automatic-piano-sample-loader",
                ) {
                    loadSamples()
                }
        } catch (error: RuntimeException) {
            initialized.set(false)
            active.set(false)
            runCatching { track?.release() }
            audioTrack = null
            throw error
        }
    }

    override fun prepareForPlayback(): Boolean {
        if (!active.get() || sampleBank == null) {
            Log.i(
                LOG_TAG,
                "sampled_audio_prepare unavailable active=${active.get()} samples_ready=${sampleBank != null}",
            )
            return false
        }
        if (!focusGranted.get()) {
            val result = audioManager.requestAudioFocus(focusRequest)
            val granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            focusGranted.set(granted)
            Log.i(LOG_TAG, "sampled_audio_focus result=$result granted=$granted")
            if (!granted) {
                listener?.onInterrupted("暂时无法获得音频焦点，请暂停其他音频后重试。")
                return false
            }
            duckGainSmoother.setDucked(false)
        }
        val started = startRenderThreadIfNeeded()
        Log.i(LOG_TAG, "sampled_audio_prepare ready=$started")
        return started
    }

    @Synchronized
    private fun startRenderThreadIfNeeded(): Boolean {
        if (renderThread?.isAlive == true) {
            return true
        }
        val track = audioTrack ?: return false
        return try {
            track.play()
            Log.i(LOG_TAG, "sampled_audio_track_playing")
            renderThread =
                thread(
                    start = true,
                    isDaemon = true,
                    name = "automatic-piano-audio",
                ) {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                    renderLoop(track)
                }
            true
        } catch (error: RuntimeException) {
            reportFailure("音频输出无法启动", error)
            false
        }
    }

    override fun noteOn(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
    ) = noteOn(noteId, midi, velocity, channel, Instrument.PIANO)

    override fun noteOn(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
        instrument: Instrument,
    ) {
        startVoice(
            noteId = noteId,
            midi = midi,
            velocity = velocity,
            channel = channel,
            elapsedSeconds = 0.0,
            replayAttack = true,
            instrument = instrument,
        )
    }

    override fun resumeNote(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
        elapsedSeconds: Double,
        instrument: Instrument,
    ) {
        if (!elapsedSeconds.isFinite() || elapsedSeconds < 0.0) return
        startVoice(
            noteId = noteId,
            midi = midi,
            velocity = velocity,
            channel = channel,
            elapsedSeconds = elapsedSeconds,
            replayAttack = false,
            instrument = instrument,
        )
    }

    override fun resumeNote(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
        elapsedSeconds: Double,
    ) {
        if (!elapsedSeconds.isFinite() || elapsedSeconds < 0.0) return
        startVoice(
            noteId = noteId,
            midi = midi,
            velocity = velocity,
            channel = channel,
            elapsedSeconds = elapsedSeconds,
            replayAttack = false,
        )
    }

    private fun startVoice(
        noteId: Int,
        midi: Int,
        velocity: Int,
        channel: Int,
        elapsedSeconds: Double,
        replayAttack: Boolean,
        instrument: Instrument = Instrument.PIANO,
    ) {
        val sample =
            (if (instrument == Instrument.PIANO) sampleBank?.sampleFor(midi, velocity) else bandBank?.sampleFor(instrument, midi))
                ?: return
        if (channel !in 0 until MIDI_CHANNEL_COUNT) return
        val targetGain = pianoVelocityGain(velocity) * PIANO_MASTER_GAIN * BandSampleBank.gain(instrument, midi)
        val start =
            pianoVoiceStartParameters(
                sample = sample,
                elapsedSeconds = elapsedSeconds,
                targetGain = targetGain,
                replayAttack = replayAttack,
            ) ?: return
        synchronized(voiceLock) {
            val allocation = voiceState.noteOn(noteId, channel)
            allocation.stolenNoteId?.let(voices::remove)
            voices[noteId] =
                Voice(
                    noteId = noteId,
                    channel = channel,
                    sample = sample,
                    sourceStep = sample.sampleRate.toDouble() / SAMPLE_RATE,
                    targetGain = targetGain,
                    sourcePosition = start.sourcePosition,
                    gain = start.initialGain,
                    oneShot = instrument != Instrument.PIANO,
                )
            maxObservedPolyphony = maxOf(maxObservedPolyphony, voices.size)
        }
    }

    override fun noteOff(
        noteId: Int,
        midi: Int,
        channel: Int,
    ) {
        synchronized(voiceLock) {
            if (voiceState.noteOff(noteId, channel)) {
                // Struck band instruments ring out on their own; only the piano is damped.
                voices[noteId]?.takeUnless { it.oneShot }?.releasing = true
            }
        }
    }

    override fun setSustain(
        channel: Int,
        down: Boolean,
    ) {
        if (channel !in 0 until MIDI_CHANNEL_COUNT) return
        synchronized(voiceLock) {
            if (voiceState.isSustainDown(channel) != down) {
                sustainTransitionCount += 1
                sustainChannelMask = sustainChannelMask or (1 shl channel)
            }
            voiceState.setSustain(channel, down).forEach { noteId ->
                voices[noteId]?.takeUnless { it.oneShot }?.releasing = true
            }
        }
    }

    override fun allNotesOff() {
        synchronized(voiceLock) {
            voiceState.allNotesOff().forEach { noteId ->
                voices[noteId]?.releasing = true
            }
        }
    }

    override fun allSoundOff() {
        synchronized(voiceLock) {
            voiceState.allSoundOff()
            voices.clear()
        }
    }

    override fun dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return
        }
        active.set(false)
        allSoundOff()
        renderThread?.interrupt()
        loaderThread?.interrupt()
        runCatching { renderThread?.join(THREAD_JOIN_MILLIS) }
        runCatching { loaderThread?.join(THREAD_JOIN_MILLIS) }
        renderThread = null
        loaderThread = null
        sampleBank = null
        bandBank = null
        audioTrack?.let { track ->
            trackRouting?.let { routing -> runCatching { routing.onTrackReleasing(track) } }
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            track.release()
        }
        audioTrack = null
        abandonAudioFocus()
        listener = null
        Log.i(
            LOG_TAG,
            "sampled_audio_released sample_load_ms=$sampleLoadMillis " +
                "max_polyphony=$maxObservedPolyphony voice_steals=${voiceState.voiceStealCount} " +
                "sustain_transitions=$sustainTransitionCount " +
                "sustain_channel_mask=0x${sustainChannelMask.toString(16)}",
        )
    }

    private fun createAudioTrack(): AudioTrack {
        val minBufferBytes =
            AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_FLOAT,
            )
        check(minBufferBytes > 0) { "AudioTrack does not support float stereo output" }
        val bufferBytes = maxOf(minBufferBytes, FRAMES_PER_BUFFER * CHANNEL_COUNT * Float.SIZE_BYTES)
        trackRouting?.let { routing ->
            val routedTrack =
                runCatching {
                    val builder = newTrackBuilder(bufferBytes)
                    if (!routing.configure(builder)) return@runCatching null
                    builder.build().also { track ->
                        check(track.state == AudioTrack.STATE_INITIALIZED) {
                            track.release()
                            "Routed AudioTrack failed to initialize"
                        }
                    }
                }.onFailure { error ->
                    runCatching { routing.onConfigurationAbandoned() }
                    Log.w(LOG_TAG, "sampled_audio_routing_unavailable fallback=stereo", error)
                }.getOrNull()
            if (routedTrack != null) {
                routing.onTrackCreated(routedTrack)
                Log.i(LOG_TAG, "sampled_audio_routing_configured")
                return routedTrack
            }
        }
        val track = newTrackBuilder(bufferBytes).build()
        check(track.state == AudioTrack.STATE_INITIALIZED) {
            track.release()
            "AudioTrack failed to initialize"
        }
        return track
    }

    private fun newTrackBuilder(bufferBytes: Int): AudioTrack.Builder =
        AudioTrack.Builder()
            .setAudioAttributes(audioAttributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)

    private fun abandonAudioFocus() {
        if (focusGranted.compareAndSet(true, false)) {
            audioManager.abandonAudioFocusRequest(focusRequest)
        }
    }

    private fun handleAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                val wasDucked = duckGainSmoother.targetGain < AudioDuckGainSmoother.NORMAL_GAIN
                duckGainSmoother.setDucked(false)
                focusGranted.set(true)
                if (wasDucked) {
                    Log.i(LOG_TAG, "sampled_audio_focus_unducked gain=${AudioDuckGainSmoother.NORMAL_GAIN}")
                }
                if (active.get() && sampleBank != null) {
                    listener?.onReady()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duckGainSmoother.setDucked(true)
                Log.i(LOG_TAG, "sampled_audio_focus_ducked gain=${AudioDuckGainSmoother.DUCKED_GAIN}")
            }

            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            -> {
                duckGainSmoother.setDucked(false)
                focusGranted.set(false)
                allSoundOff()
                listener?.onInterrupted("其他应用占用了音频焦点，播放已暂停。")
            }
        }
    }

    private fun loadSamples() {
        try {
            val loadStartedAt = SystemClock.elapsedRealtime()
            // Release the shared decode scratch buffers when the startup loader exits.
            val sampleLoader = AndroidPianoSampleLoader(applicationContext.assets)
            val loadedSamples = sampleLoader.load()
            sampleLoadMillis = SystemClock.elapsedRealtime() - loadStartedAt
            if (active.get() && !Thread.currentThread().isInterrupted) {
                sampleBank = loadedSamples
                bandBank =
                    runCatching { AndroidBandSampleLoader(sampleLoader).load() }
                        .onSuccess { Log.i(LOG_TAG, "band_audio_ready samples=${it.sampleCount}") }
                        .onFailure { Log.w(LOG_TAG, "band_audio_unavailable", it) }
                        .getOrNull()
                Log.i(
                    LOG_TAG,
                    "sampled_audio_ready sample_count=${loadedSamples.sampleCount} " +
                        "velocity_layers=${loadedSamples.layers.size} " +
                        "load_ms=$sampleLoadMillis max_polyphony=$MAX_VOICES " +
                        "total_load_ms=${SystemClock.elapsedRealtime() - loadStartedAt}",
                )
                listener?.onReady()
            }
        } catch (error: Throwable) {
            if (active.get()) {
                reportFailure("钢琴采样加载失败", error)
            }
        }
    }

    private fun renderLoop(track: AudioTrack) {
        val samples = FloatArray(FRAMES_PER_BUFFER * CHANNEL_COUNT)
        try {
            while (active.get() && !Thread.currentThread().isInterrupted) {
                renderBuffer(samples)
                writeFully(track, samples)
                if (BuildConfig.DEBUG && levelMeter.frames >= SAMPLE_RATE * LEVEL_REPORT_SECONDS) {
                    Log.i(
                        LOG_TAG,
                        String.format(
                            java.util.Locale.US,
                            "audio_level peak_dbfs=%.1f rms_dbfs=%.1f max_gain_reduction_db=%.1f track_volume=%.2f",
                            levelMeter.peakDbfs(),
                            levelMeter.rmsDbfs(),
                            levelMeter.maxGainReductionDb,
                            duckGainSmoother.currentGain,
                        ),
                    )
                    levelMeter.reset()
                }
            }
        } catch (error: Throwable) {
            if (active.get()) {
                reportFailure("音频输出意外停止", error)
            }
        }
    }

    private fun writeFully(
        track: AudioTrack,
        samples: FloatArray,
    ) {
        var offset = 0
        var zeroWriteCount = 0
        while (offset < samples.size && active.get()) {
            val written =
                track.write(
                    samples,
                    offset,
                    samples.size - offset,
                    AudioTrack.WRITE_BLOCKING,
                )
            check(written >= 0) { "AudioTrack.write() failed with code $written" }
            if (written == 0) {
                zeroWriteCount += 1
                check(zeroWriteCount < MAX_ZERO_WRITES) {
                    "AudioTrack.write() repeatedly wrote zero samples"
                }
            } else {
                zeroWriteCount = 0
                offset += written
            }
        }
    }

    private fun reportFailure(
        message: String,
        cause: Throwable,
    ) {
        if (!failureReported.compareAndSet(false, true)) {
            return
        }
        active.set(false)
        allSoundOff()
        listener?.onFailure(
            "$message: ${cause.message ?: cause.javaClass.simpleName}",
            cause,
        )
    }

    private fun renderBuffer(samples: FloatArray) {
        samples.fill(0f)
        val voiceCount =
            synchronized(voiceLock) {
                var index = 0
                voices.values.forEach { voice ->
                    renderVoices[index] = voice
                    index += 1
                }
                index
            }

        repeat(FRAMES_PER_BUFFER) { frame ->
            var mixedSample = 0.0
            for (voiceIndex in 0 until voiceCount) {
                val voice = requireNotNull(renderVoices[voiceIndex])
                updateEnvelope(voice)
                if (!voice.finished && !(voice.releasing && voice.gain < SILENCE_THRESHOLD)) {
                    mixedSample += voice.nextSample()
                }
            }
            val output = PianoMixProcessor.limit(busCompressor.process(mixedSample)) * duckGainSmoother.nextGain()
            if (BuildConfig.DEBUG && (voiceCount > 0 || levelMeter.frames > 0)) {
                levelMeter.add(output, busCompressor.gainReductionDb)
            }
            val sampleIndex = frame * CHANNEL_COUNT
            samples[sampleIndex] = output
            samples[sampleIndex + 1] = output
        }

        synchronized(voiceLock) {
            for (voiceIndex in 0 until voiceCount) {
                val voice = requireNotNull(renderVoices[voiceIndex])
                if (
                    (voice.finished || voice.releasing && voice.gain < SILENCE_THRESHOLD) &&
                        voices[voice.noteId] === voice
                ) {
                    voices.remove(voice.noteId)
                    voiceState.remove(voice.noteId)
                }
                renderVoices[voiceIndex] = null
            }
        }
    }

    private fun updateEnvelope(voice: Voice) {
        voice.gain =
            if (voice.releasing) {
                voice.gain * RELEASE_MULTIPLIER
            } else {
                voice.gain + (voice.targetGain - voice.gain) * ATTACK_COEFFICIENT
            }
    }

    private data class Voice(
        val noteId: Int,
        val channel: Int,
        val sample: PianoSample,
        val sourceStep: Double,
        val targetGain: Double,
        var sourcePosition: Double = 0.0,
        var gain: Double = 0.0,
        val oneShot: Boolean = false,
        @Volatile var releasing: Boolean = false,
        var finished: Boolean = false,
    ) {
        fun nextSample(): Double {
            val lowerIndex = sourcePosition.toInt()
            if (lowerIndex >= sample.pcm.lastIndex) {
                finished = true
                return 0.0
            }
            val fraction = sourcePosition - lowerIndex
            val lower = sample.pcm[lowerIndex]
            val upper = sample.pcm[lowerIndex + 1]
            sourcePosition += sourceStep
            return (lower + (upper - lower) * fraction) * gain
        }
    }

    private companion object {
        const val LOG_TAG = "AutomaticPiano"
        const val SAMPLE_RATE = 48_000
        const val CHANNEL_COUNT = 2
        const val MIDI_CHANNEL_COUNT = 16
        const val FRAMES_PER_BUFFER = 480
        const val MAX_VOICES = AudioEngineLimits.MAX_POLYPHONY
        const val MAX_ZERO_WRITES = 3
        private const val LEVEL_REPORT_SECONDS = 5
        const val ATTACK_SECONDS = 0.008
        const val RELEASE_SECONDS = 0.25
        const val SILENCE_THRESHOLD = 0.000_05
        const val THREAD_JOIN_MILLIS = 500L

        val ATTACK_COEFFICIENT = 1.0 - exp(-1.0 / (ATTACK_SECONDS * SAMPLE_RATE))
        val RELEASE_MULTIPLIER = exp(-1.0 / (RELEASE_SECONDS * SAMPLE_RATE))
    }
}

/**
 * Perceptual velocity curve: soft notes stay audible in a large room while fortissimo still
 * reaches full gain. Linear velocity made pianissimo passages nearly inaudible on the headset.
 */
/**
 * Samples are peak-normalised to 0.9 at load, so a forte single note peaks around -6 dBFS before the
 * bus compressor; dense chords are compressed, then soft-limited. The Full Space track is an object
 * source a metre or two away, so distance attenuation sits on top.
 */
internal const val PIANO_MASTER_GAIN = 0.62

internal fun pianoVelocityGain(velocity: Int): Double =
    Math.pow(velocity.coerceIn(1, 127) / 127.0, VELOCITY_CURVE_EXPONENT)

/**
 * Exponential per-sample gain smoother for transient audio focus ducking, avoiding clicks when
 * ducking to [DUCKED_GAIN] and restoring to [NORMAL_GAIN].
 */
internal class AudioDuckGainSmoother(
    sampleRate: Int,
    rampSeconds: Double = DUCK_RAMP_SECONDS,
) {
    @Volatile var targetGain: Double = NORMAL_GAIN
        private set
    var currentGain: Double = NORMAL_GAIN
        private set
    private val coefficient = 1.0 - exp(-1.0 / (rampSeconds * sampleRate))

    fun setDucked(ducked: Boolean) {
        targetGain = if (ducked) DUCKED_GAIN else NORMAL_GAIN
    }

    fun nextGain(): Float {
        val target = targetGain
        if (currentGain != target) {
            currentGain += (target - currentGain) * coefficient
            if (kotlin.math.abs(target - currentGain) < 1e-4) {
                currentGain = target
            }
        }
        return currentGain.toFloat()
    }

    companion object {
        const val NORMAL_GAIN = 1.0
        const val DUCKED_GAIN = 0.25
        const val DUCK_RAMP_SECONDS = 0.05
    }
}

private const val VELOCITY_CURVE_EXPONENT = 0.6
