package com.example.automatic_piano_pico.adapters

import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject

internal data class PianoSample(
    val pcm: FloatArray,
    val sampleRate: Int,
)

internal data class PianoVelocityLayer(
    val id: String,
    val velocityMin: Int,
    val velocityMax: Int,
    val samples: Map<Int, PianoSample>,
)

internal class PianoSampleBank(
    layers: List<PianoVelocityLayer>,
) {
    val layers: List<PianoVelocityLayer> =
        layers.sortedWith(compareBy<PianoVelocityLayer> { it.velocityMin }.thenBy { it.id })

    val sampleCount: Int
        get() = layers.sumOf { it.samples.size }

    init {
        require(this.layers.isNotEmpty()) { "Piano sample manifest must declare at least one layer" }
        var expectedVelocity = 1
        this.layers.forEach { layer ->
            require(layer.id.isNotBlank()) { "Piano velocity layer ID must not be blank" }
            require(layer.velocityMin == expectedVelocity) {
                "Piano velocity layers must cover 1..127 without gaps or overlaps"
            }
            require(layer.velocityMax in layer.velocityMin..127) {
                "Invalid velocity range for piano layer ${layer.id}"
            }
            require(layer.samples.keys == (LOWEST_MIDI..HIGHEST_MIDI).toSet()) {
                "Piano layer ${layer.id} must contain exactly MIDI 21..108"
            }
            expectedVelocity = layer.velocityMax + 1
        }
        require(expectedVelocity == 128) {
            "Piano velocity layers must cover 1..127 without gaps or overlaps"
        }
    }

    fun sampleFor(
        midi: Int,
        velocity: Int,
    ): PianoSample? =
        layers.firstOrNull { velocity in it.velocityMin..it.velocityMax }?.samples?.get(midi)

    private companion object {
        const val LOWEST_MIDI = 21
        const val HIGHEST_MIDI = 108
    }
}

internal class AndroidPianoSampleLoader(
    private val assets: AssetManager,
) {
    // One loader serves the piano and xylophone serially. Only the final PCM arrays
    // escape into the sample banks, so the scratch space can be reused for all pitches.
    private val pcm = PianoPcmBuffer()

    fun load(): PianoSampleBank {
        val manifest = readManifest()
        return PianoSampleBank(
            manifest.layers.map { layer ->
                PianoVelocityLayer(
                    id = layer.id,
                    velocityMin = layer.velocityMin,
                    velocityMax = layer.velocityMax,
                    samples =
                        (LOWEST_MIDI..HIGHEST_MIDI).associateWith { midi ->
                            checkNotInterrupted()
                            decode(
                                "$ASSET_DIRECTORY/" +
                                    layer.assetPattern.replace(MIDI_PLACEHOLDER, midi.toString())
                            )
                        },
                )
            }
        )
    }

    private fun readManifest(): SampleManifest {
        val json =
            assets.open("$ASSET_DIRECTORY/$MANIFEST_FILE").bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
        val root = JSONObject(json)
        check(root.getString("schema") == MANIFEST_SCHEMA) {
            "Unsupported piano sample manifest schema"
        }
        check(root.getInt("version") == MANIFEST_VERSION) {
            "Unsupported piano sample manifest version"
        }
        val entries = root.getJSONArray("velocityLayers")
        check(entries.length() in 1..MAX_VELOCITY_LAYERS) {
            "Piano sample manifest velocity-layer count is invalid"
        }
        val patterns = mutableSetOf<String>()
        val layers =
            (0 until entries.length()).map { index ->
                val entry = entries.getJSONObject(index)
                val pattern = entry.getString("assetPattern")
                check(pattern.contains(MIDI_PLACEHOLDER)) {
                    "Piano layer assetPattern must contain $MIDI_PLACEHOLDER"
                }
                check(patterns.add(pattern)) {
                    "Piano velocity layers must not reuse one sample pattern as fake layers"
                }
                SampleLayerManifest(
                    id = entry.getString("id"),
                    velocityMin = entry.getInt("velocityMin"),
                    velocityMax = entry.getInt("velocityMax"),
                    assetPattern = pattern,
                )
            }
        return SampleManifest(layers)
    }

    private data class SampleManifest(
        val layers: List<SampleLayerManifest>,
    )

    private data class SampleLayerManifest(
        val id: String,
        val velocityMin: Int,
        val velocityMax: Int,
        val assetPattern: String,
    )

    @Synchronized
    internal fun decode(assetPath: String): PianoSample {
        checkNotInterrupted()
        pcm.reset()
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            assets.openFd(assetPath).use { descriptor ->
                extractor.setDataSource(
                    descriptor.fileDescriptor,
                    descriptor.startOffset,
                    descriptor.length,
                )
            }

            val trackIndex =
                (0 until extractor.trackCount).firstOrNull { index ->
                    extractor
                        .getTrackFormat(index)
                        .getString(MediaFormat.KEY_MIME)
                        ?.startsWith("audio/") == true
                } ?: error("$assetPath does not contain an audio track")
            extractor.selectTrack(trackIndex)

            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = requireNotNull(inputFormat.getString(MediaFormat.KEY_MIME))
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var started = false
            var inputEnded = false
            var outputEnded = false
            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            while (!outputEnded) {
                checkNotInterrupted()
                // Fill the decoder's own bounded input queue before waiting for output.
                // Some decoders need multiple MP3 frames before returning the first PCM.
                // Block on the first input or on output when the queue is full, never spin.
                var queued = false
                while (!inputEnded) {
                    val inputIndex = codec.dequeueInputBuffer(if (started) 0L else CODEC_TIMEOUT_MICROS)
                    if (inputIndex < 0) break
                    checkNotInterrupted()
                    started = true
                    queued = true
                    val inputBuffer =
                        requireNotNull(codec.getInputBuffer(inputIndex)) {
                            "Decoder input buffer unavailable for $assetPath"
                        }
                    val sampleSize = extractor.readSampleData(inputBuffer, 0)
                    if (sampleSize < 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEnded = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, extractor.sampleFlags)
                        extractor.advance()
                    }
                }
                if (!started) continue
                val outputWait = if (queued && !inputEnded) 0L else CODEC_TIMEOUT_MICROS
                when (val outputIndex = codec.dequeueOutputBuffer(bufferInfo, outputWait)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outputFormat = codec.outputFormat
                        sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channelCount = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        pcmEncoding =
                            if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            } else {
                                AudioFormat.ENCODING_PCM_16BIT
                            }
                    }

                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                    else -> {
                        if (outputIndex >= 0) {
                            if (bufferInfo.size > 0) {
                                val outputBuffer =
                                    requireNotNull(codec.getOutputBuffer(outputIndex)) {
                                        "Decoder output buffer unavailable for $assetPath"
                                    }
                                val pcmBytes = outputBuffer.order(ByteOrder.nativeOrder())
                                pcmBytes.position(bufferInfo.offset)
                                pcmBytes.limit(bufferInfo.offset + bufferInfo.size)
                                pcm.appendPcm(
                                    bytes = pcmBytes,
                                    channelCount = channelCount,
                                    encoding = pcmEncoding,
                                    source = assetPath,
                                )
                            }
                            outputEnded =
                                bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
            }

            return PianoSample(
                pcm = pcm.finish(),
                sampleRate = sampleRate,
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    private fun checkNotInterrupted() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedException("Piano sample loading was interrupted")
        }
    }

    private companion object {
        const val ASSET_DIRECTORY = "piano/fluidr3"
        const val MANIFEST_FILE = "manifest.json"
        const val MANIFEST_SCHEMA = "automatic-piano-sample-bank"
        const val MANIFEST_VERSION = 1
        const val MIDI_PLACEHOLDER = "{midi}"
        const val MAX_VELOCITY_LAYERS = 16
        const val LOWEST_MIDI = 21
        const val HIGHEST_MIDI = 108
        const val CODEC_TIMEOUT_MICROS = 10_000L
    }
}

/** Loader-thread scratch space. Bulk reads avoid a direct-buffer call for every channel sample. */
internal class PianoPcmBuffer {
    private var values = FloatArray(16_384)
    private var shorts = ShortArray(0)
    private var floats = FloatArray(0)
    private var size = 0

    fun reset() {
        size = 0
    }

    fun appendPcm(bytes: ByteBuffer, channelCount: Int, encoding: Int, source: String) {
        require(channelCount > 0) { "Invalid channel count in $source" }
        val bytesPerSample = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> Short.SIZE_BYTES
            AudioFormat.ENCODING_PCM_FLOAT -> Float.SIZE_BYTES
            else -> error("Unsupported PCM encoding $encoding in $source")
        }
        val frames = bytes.remaining() / bytesPerSample / channelCount
        val samples = frames * channelCount
        if (size + frames > values.size) values = values.copyOf(maxOf(size + frames, values.size * 2))
        val output = values
        var cursor = 0
        if (encoding == AudioFormat.ENCODING_PCM_16BIT) {
            if (shorts.size < samples) shorts = ShortArray(samples)
            val input = shorts
            bytes.asShortBuffer().get(input, 0, samples)
            if (channelCount == 2) {
                // The sum of two signed shorts fits exactly in a Float. Both divisions
                // in the original stereo average are powers of two, so the result is exact.
                for (i in 0 until frames) {
                    output[size + i] = (input[cursor] + input[cursor + 1]) / 65536f
                    cursor += 2
                }
            } else {
                for (i in 0 until frames) {
                    var mixed = 0f
                    repeat(channelCount) { mixed += input[cursor++] / 32768f }
                    output[size + i] = mixed / channelCount
                }
            }
        } else {
            if (floats.size < samples) floats = FloatArray(samples)
            val input = floats
            bytes.asFloatBuffer().get(input, 0, samples)
            for (i in 0 until frames) {
                var mixed = 0f
                repeat(channelCount) { mixed += input[cursor++] }
                output[size + i] = mixed / channelCount
            }
        }
        size += frames
    }

    fun finish(): FloatArray = normalizePeak(values.copyOf(size))
}

/**
 * Scales a decoded sample so its peak reaches [PIANO_SAMPLE_TARGET_PEAK].
 *
 * The FluidR3 MP3 renders peak at only about -21 dBFS (RMS -33 to -42 dBFS), which left the
 * headset mix far too quiet. Normalising every pitch to the same peak restores ~20 dB of level
 * and evens out the register balance; the bus compressor then handles chords.
 */
internal fun normalizePeak(
    pcm: FloatArray,
    targetPeak: Float = PIANO_SAMPLE_TARGET_PEAK,
): FloatArray {
    var peak = 0f
    for (v in pcm) {
        val a = kotlin.math.abs(v)
        if (a > peak) peak = a
    }
    if (peak < 1e-6f) return pcm
    val gain = (targetPeak / peak).coerceAtMost(PIANO_SAMPLE_MAX_GAIN)
    for (i in pcm.indices) pcm[i] *= gain
    return pcm
}

internal const val PIANO_SAMPLE_TARGET_PEAK = 0.9f
private const val PIANO_SAMPLE_MAX_GAIN = 24f
