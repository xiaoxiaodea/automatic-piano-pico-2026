package com.example.automatic_piano_pico.adapters

import android.media.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PianoPcmBufferTest {
    @Test
    fun stereoShortsMatchTheOriginalMixForEverySignedShortAndAcrossBufferGrowth() {
        val pcm = PianoPcmBuffer()
        val random = Random(42L)
        val reference = FloatArray(140_544)
        var first = 0
        while (first < reference.size) {
            val count = minOf(1152, reference.size - first)
            // A codec can return a read-only direct window with unrelated data on both sides.
            val data = ByteBuffer.allocateDirect(8 + count * 4 + 16).order(ByteOrder.nativeOrder())
            data.position(8)
            repeat(count) { i ->
                val left = (first + i).toShort()
                val right = if (first < 65_536) left else random.nextInt().toShort()
                data.putShort(left).putShort(right)
                reference[first + i] = (left / 32768f + right / 32768f) / 2
            }
            data.limit(data.position())
            data.position(8)
            val window = data.asReadOnlyBuffer().order(ByteOrder.nativeOrder())
            pcm.appendPcm(window, 2, AudioFormat.ENCODING_PCM_16BIT, "stereo")
            first += count
        }
        assertBitsEqual(normalizePeak(reference), pcm.finish())
    }

    @Test
    fun floatAndMultichannelBlocksMatchTheOriginalChannelOrderAndNormalization() {
        val pcm = PianoPcmBuffer()
        val random = Random(123L)
        for (channels in listOf(1, 2, 3, 6)) {
            for (format in listOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)) {
                pcm.reset()
                val reference = FloatArray(1901)
                val data = ByteBuffer.allocate(reference.size * channels * 4).order(ByteOrder.LITTLE_ENDIAN)
                for (i in reference.indices) {
                    var mixed = 0f
                    repeat(channels) {
                        if (format == AudioFormat.ENCODING_PCM_FLOAT) {
                            val value = (random.nextFloat() - 0.5f) / 10f
                            data.putFloat(value)
                            mixed += value
                        } else {
                            val value = (random.nextInt() % 1000).toShort()
                            data.putShort(value)
                            mixed += value / 32768f
                        }
                    }
                    reference[i] = mixed / channels
                }
                data.flip()
                pcm.appendPcm(data, channels, format, "sample")
                assertBitsEqual(normalizePeak(reference), pcm.finish())
            }
        }
    }

    @Test
    fun reusingScratchSpaceCannotOverwriteAPublishedNoteOrLeakThePreviousTail() {
        val pcm = PianoPcmBuffer()
        val chord = ByteBuffer.allocate(8).putShort(1234).putShort(1234).putShort(-24).putShort(24)
        chord.flip()
        pcm.appendPcm(chord, 2, AudioFormat.ENCODING_PCM_16BIT, "first")
        val published = pcm.finish()
        val original = published.copyOf()
        pcm.reset()
        pcm.appendPcm(ByteBuffer.allocate(4), 2, AudioFormat.ENCODING_PCM_16BIT, "second")
        assertBitsEqual(floatArrayOf(0f), pcm.finish())
        assertBitsEqual(original, published)
        pcm.reset()
        assertEquals(0, pcm.finish().size)
        assertThrows(IllegalArgumentException::class.java) {
            pcm.appendPcm(ByteBuffer.allocate(4), 0, AudioFormat.ENCODING_PCM_16BIT, "invalid")
        }
        assertThrows(IllegalStateException::class.java) {
            pcm.appendPcm(ByteBuffer.allocate(4), 2, -1, "unknown")
        }
    }

    private fun assertBitsEqual(expected: FloatArray, actual: FloatArray) {
        assertArrayEquals(IntArray(expected.size) { expected[it].toRawBits() }, IntArray(actual.size) { actual[it].toRawBits() })
    }
}
