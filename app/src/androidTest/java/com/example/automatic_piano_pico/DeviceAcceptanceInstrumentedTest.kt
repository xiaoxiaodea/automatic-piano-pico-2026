package com.example.automatic_piano_pico

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.automatic_piano_pico.adapters.PlatformAudioOutput
import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.importing.BuiltInDemoCatalog
import com.example.automatic_piano_pico.ports.NoteAudioOutputListener
import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyMotionState
import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceAcceptanceInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun packageIdentityMatchesTheProductionApplication() {
        assertEquals(
            "com.example.automatic_piano_pico",
            instrumentation.targetContext.packageName,
        )
    }

    @Test
    fun builtInDemoCollectionIsPackagedAndPlayable() {
        val context = instrumentation.targetContext
        val parser = PerformanceParser()

        BuiltInDemoCatalog.pieces.forEach { demo ->
            val json =
                context.assets.open(demo.assetName).bufferedReader(Charsets.UTF_8).use {
                    it.readText()
                }
            val performance = parser.parse(demo.assetName, json)

            assertEquals(demo.title, performance.title)
            assertEquals(demo.durationSeconds, performance.duration, 0.0001)
            assertEquals(demo.noteCount, performance.notes.size)
            assertTrue(performance.notes.any { it.hand == Hand.LEFT })
            assertTrue(performance.notes.any { it.hand == Hand.RIGHT })
        }
    }

    @Test
    fun sampledPianoDecodesAndWritesToAudioTrackInTheForeground() {
        ActivityScenario.launch(AudioHostActivity::class.java).use { scenario ->
            val ready = CountDownLatch(1)
            val failure = AtomicReference<String?>()
            val audioOutput = AtomicReference<PlatformAudioOutput>()
            scenario.onActivity { activity ->
                audioOutput.set(
                    PlatformAudioOutput(activity).also { output ->
                        output.setEventListener(
                            object : NoteAudioOutputListener {
                                override fun onReady() {
                                    ready.countDown()
                                }

                                override fun onInterrupted(message: String) {
                                    failure.compareAndSet(null, message)
                                }

                                override fun onFailure(
                                    message: String,
                                    cause: Throwable?,
                                ) {
                                    failure.compareAndSet(null, message)
                                    ready.countDown()
                                }
                            }
                        )
                        output.initialize()
                    }
                )
            }

            val output = requireNotNull(audioOutput.get())
            try {
                assertTrue("Timed out decoding all 88 piano samples", ready.await(45, TimeUnit.SECONDS))
                assertNull(failure.get())
                assertTrue("Audio focus was not granted to the foreground activity", output.prepareForPlayback())

                output.noteOn(noteId = 1, midi = 60, velocity = 100, channel = 0)
                SystemClock.sleep(750L)
                output.noteOff(noteId = 1, midi = 60, channel = 0)
                SystemClock.sleep(150L)

                assertNull(failure.get())
            } finally {
                output.dispose()
            }
        }
    }

    @Test
    fun proceduralPianoHas88BoundaryMappedKeysAndDownwardMotion() {
        val keys = PianoKeyboardGeometry.keys
        val state = PianoKeyMotionState()
        val low = keys.first { it.midi == 21 }
        val high = keys.first { it.midi == 108 }

        assertEquals(88, keys.size)
        assertEquals(21, keys.first().midi)
        assertEquals(108, keys.last().midi)
        state.press(1, low.midi)
        state.press(2, high.midi)
        assertTrue(state.yPosition(low) < low.baseY)
        assertTrue(state.yPosition(high) < high.baseY)
        state.releaseAll()
        assertEquals(low.baseY, state.yPosition(low), 0.000_001f)
        assertEquals(high.baseY, state.yPosition(high), 0.000_001f)
    }
}
