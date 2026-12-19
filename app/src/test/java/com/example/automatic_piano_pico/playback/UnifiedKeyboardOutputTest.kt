package com.example.automatic_piano_pico.playback

import com.example.automatic_piano_pico.adapters.CompositePianoKeyboardOutput
import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.ports.PianoKeyboardOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedKeyboardOutputTest {
    @Test
    fun schedulerFansTheSameEventsTo2dAnd3dForPlaySeekPauseAndLoop() {
        val clock = FakeClock()
        val audio = FakeAudioOutput()
        val twoD = RecordingKeyboardOutput()
        val threeD = RecordingKeyboardOutput()
        val scheduler =
            PerformanceScheduler(
                clock,
                audio,
                CompositePianoKeyboardOutput(listOf(twoD, threeD)),
            )
        fun assertUnified() {
            assertEquals(twoD.events, threeD.events)
            assertEquals(audio.activeNotes.keys, twoD.active)
            assertEquals(twoD.active, threeD.active)
        }
        val performance =
            PerformanceParser().parse("smoke.performance.json", resource("smoke.performance.json"))
        scheduler.load(performance)

        scheduler.play()
        assertUnified()
        scheduler.setSpeed(0.5)
        clock.advance(0.2)
        scheduler.update()
        assertUnified()
        scheduler.setSpeed(1.0)
        clock.advance(0.2)
        scheduler.update()
        assertUnified()
        scheduler.setSpeed(1.5)
        clock.advance(0.4)
        scheduler.update()
        assertUnified()
        scheduler.seek(1.6)
        assertUnified()
        scheduler.pause()
        assertUnified()
        assertTrue(twoD.active.isEmpty())
        scheduler.setLooping(true)
        scheduler.play()
        clock.advance(performance.duration)
        scheduler.update()
        assertUnified()
        scheduler.stop()
        assertUnified()
        assertTrue(threeD.active.isEmpty())
    }

    private fun resource(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource(name)).readText()
}

private class RecordingKeyboardOutput : PianoKeyboardOutput {
    sealed interface Event {
        data class Down(val id: Int, val midi: Int) : Event
        data class Up(val id: Int, val midi: Int) : Event
        data object AllUp : Event
    }

    val events = mutableListOf<Event>()
    val active = mutableSetOf<Int>()

    override fun keyDown(
        noteId: Int,
        midi: Int,
        hand: Hand,
        finger: Int,
        velocity: Int,
    ) {
        events += Event.Down(noteId, midi)
        active += noteId
    }

    override fun keyUp(
        noteId: Int,
        midi: Int,
    ) {
        events += Event.Up(noteId, midi)
        active -= noteId
    }

    override fun releaseAllKeys() {
        events += Event.AllUp
        active.clear()
    }
}
