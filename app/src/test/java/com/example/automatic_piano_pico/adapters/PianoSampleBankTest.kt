package com.example.automatic_piano_pico.adapters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class PianoSampleBankTest {
    @Test
    fun resumedVoiceStartsInsideTheSampleWithoutReplayingTheGainAttack() {
        val sample = PianoSample(FloatArray(48_001), sampleRate = 48_000)
        val targetGain = 0.17

        val fresh =
            requireNotNull(
                pianoVoiceStartParameters(sample, 0.0, targetGain, replayAttack = true)
            )
        val resumed =
            requireNotNull(
                pianoVoiceStartParameters(sample, 0.25, targetGain, replayAttack = false)
            )

        assertEquals(0.0, fresh.sourcePosition, 0.0)
        assertEquals(0.0, fresh.initialGain, 0.0)
        assertEquals(12_000.0, resumed.sourcePosition, 0.0)
        assertEquals(targetGain, resumed.initialGain, 0.0)
        assertNull(pianoVoiceStartParameters(sample, 2.0, targetGain, replayAttack = false))
    }

    @Test
    fun selectsTheDeclaredVelocityLayerWithoutDuplicatingSamples() {
        val quiet = sample(0.1f)
        val loud = sample(0.9f)
        val bank =
            PianoSampleBank(
                listOf(
                    PianoVelocityLayer("quiet", 1, 63, samples(quiet)),
                    PianoVelocityLayer("loud", 64, 127, samples(loud)),
                )
            )

        assertSame(quiet, bank.sampleFor(60, 40))
        assertSame(loud, bank.sampleFor(60, 100))
    }

    @Test
    fun rejectsVelocityGapsAndIncompleteKeyRanges() {
        assertThrows(IllegalArgumentException::class.java) {
            PianoSampleBank(
                listOf(
                    PianoVelocityLayer("partial", 1, 63, samples(sample(0.1f))),
                    PianoVelocityLayer("gap", 65, 127, samples(sample(0.2f))),
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            PianoSampleBank(
                listOf(
                    PianoVelocityLayer(
                        "missing-key",
                        1,
                        127,
                        (21..107).associateWith { sample(0.1f) },
                    )
                )
            )
        }
    }

    private fun samples(sample: PianoSample): Map<Int, PianoSample> =
        (21..108).associateWith { sample }

    private fun sample(value: Float): PianoSample =
        PianoSample(floatArrayOf(value, value), sampleRate = 48_000)
}
