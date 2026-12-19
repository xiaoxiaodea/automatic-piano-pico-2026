package com.example.automatic_piano_pico.presentation

import com.example.automatic_piano_pico.adapters.PianoKeyboardStateOutput
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.playback.FakeAudioOutput
import com.example.automatic_piano_pico.playback.FakeClock
import com.example.automatic_piano_pico.playback.FakeKeyboardOutput
import com.example.automatic_piano_pico.playback.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerViewModelTest {
    @Test
    fun constructionDoesNotAutoLoadTheBuiltInPerformance() {
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = FakeAudioOutput(),
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = FakeClock(),
                startRealtimeDriver = false,
            )

        assertEquals(PlaybackState.UNLOADED, viewModel.uiState.playbackState)
        viewModel.dispose()
    }

    @Test
    fun validPieceCanRecoverAfterARecoverableParseError() {
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = FakeAudioOutput(),
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = FakeClock(),
                startRealtimeDriver = false,
            )
        viewModel.loadPerformance("broken.json", """{"schema":"wrong"}""")
        assertEquals(PlaybackState.ERROR, viewModel.uiState.playbackState)

        viewModel.loadPerformance("smoke.performance.json", resource("smoke.performance.json"))

        assertEquals(PlaybackState.READY, viewModel.uiState.playbackState)
        assertEquals("Smoke Test", viewModel.uiState.title)
        viewModel.dispose()
    }

    @Test
    fun switchSilenceExplicitlyReleasesAllOutputs() {
        val audio = FakeAudioOutput()
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = audio,
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = FakeClock(),
                startRealtimeDriver = false,
            )
        viewModel.loadPerformance("smoke.performance.json", resource("smoke.performance.json"))
        viewModel.togglePlayPause()
        val before = audio.allOffCount()

        viewModel.stopAndSilence()

        assertTrue(audio.allOffCount() > before)
        viewModel.dispose()
    }

    @Test
    fun pageDestructionCallsAllNotesOffAndDisposesAudio() {
        val audio = FakeAudioOutput()
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = audio,
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = FakeClock(),
                startRealtimeDriver = false,
            )
        viewModel.loadPerformance("smoke.performance.json", resource("smoke.performance.json"))
        viewModel.togglePlayPause()
        val allOffBefore = audio.allOffCount()

        viewModel.onPageDestroyed()

        assertTrue(audio.allOffCount() > allOffBefore)
        assertTrue(audio.disposed)
        assertTrue(audio.activeNotes.isEmpty())
    }

    @Test
    fun audioInitializationFailureCannotBeClearedByLoadingAPerformance() {
        val audio = FakeAudioOutput(IllegalStateException("unsupported output"))
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = audio,
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = FakeClock(),
                startRealtimeDriver = false,
            )

        viewModel.loadPerformance("smoke.performance.json", resource("smoke.performance.json"))

        assertEquals(PlaybackState.ERROR, viewModel.uiState.playbackState)
        assertTrue(viewModel.uiState.errorMessage.orEmpty().contains("unsupported output"))
    }

    @Test
    fun asynchronousAudioFailureMovesPlayerToError() {
        val audio = FakeAudioOutput()
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = audio,
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = FakeClock(),
                startRealtimeDriver = false,
            )
        viewModel.loadPerformance("smoke.performance.json", resource("smoke.performance.json"))
        viewModel.togglePlayPause()

        audio.fail("AudioTrack.write() failed with code -6")

        assertEquals(PlaybackState.ERROR, viewModel.uiState.playbackState)
        assertTrue(viewModel.uiState.errorMessage.orEmpty().contains("AudioTrack.write"))
        assertTrue(audio.activeNotes.isEmpty())
    }

    @Test
    fun audioFocusInterruptionPausesPlaybackAndClearsActiveNotes() {
        val audio = FakeAudioOutput()
        val clock = FakeClock()
        val spatialKeyboard = FakeKeyboardOutput()
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = audio,
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = clock,
                startRealtimeDriver = false,
                additionalKeyboardOutput = spatialKeyboard,
            )
        viewModel.loadPerformance("smoke.performance.json", resource("smoke.performance.json"))
        viewModel.togglePlayPause()
        clock.advance(0.5)
        viewModel.refreshUi()

        audio.interrupt()

        assertEquals(PlaybackState.PAUSED, viewModel.uiState.playbackState)
        assertTrue(viewModel.uiState.errorMessage.orEmpty().contains("focus"))
        assertTrue(audio.activeNotes.isEmpty())
        assertTrue(viewModel.uiState.activeKeys.isEmpty())
        assertTrue(spatialKeyboard.activeNotes.isEmpty())
    }

    @Test
    fun deniedPlaybackFocusDoesNotStartTheScheduler() {
        val audio = FakeAudioOutput(prepareResult = false)
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = audio,
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = FakeClock(),
                startRealtimeDriver = false,
            )
        viewModel.loadPerformance("smoke.performance.json", resource("smoke.performance.json"))

        viewModel.togglePlayPause()

        assertEquals(PlaybackState.READY, viewModel.uiState.playbackState)
        assertTrue(viewModel.uiState.errorMessage.orEmpty().contains("音频焦点"))
        assertTrue(viewModel.uiState.playbackPending)
    }

    @Test
    fun playbackRequestedBeforeAudioIsReadyStartsOnTheReadyCallback() {
        val audio =
            FakeAudioOutput(
                prepareResult = false,
                readyOnInitialize = false,
            )
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = audio,
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = FakeClock(),
                startRealtimeDriver = false,
            )
        viewModel.loadPerformance("smoke.performance.json", resource("smoke.performance.json"))

        viewModel.togglePlayPause()

        assertEquals(PlaybackState.READY, viewModel.uiState.playbackState)
        assertTrue(viewModel.uiState.playbackPending)
        assertEquals(null, viewModel.uiState.errorMessage)
        assertEquals(1, audio.prepareAttempts)

        audio.prepareResult = true
        audio.ready()

        assertEquals(PlaybackState.PLAYING, viewModel.uiState.playbackState)
        assertTrue(!viewModel.uiState.playbackPending)
        assertEquals(2, audio.prepareAttempts)
    }

    @Test
    fun completedPlaybackCanBeStartedAgainFromTheFullSpaceAction() {
        val audio = FakeAudioOutput()
        val viewModel =
            PlayerViewModel(
                parser = PerformanceParser(),
                audioOutput = audio,
                keyboardOutput = PianoKeyboardStateOutput(),
                clock = FakeClock(),
                startRealtimeDriver = false,
            )
        viewModel.loadPerformance("smoke.performance.json", resource("smoke.performance.json"))
        viewModel.seek(viewModel.uiState.duration)
        assertEquals(PlaybackState.COMPLETED, viewModel.uiState.playbackState)

        viewModel.togglePlayPause()

        assertEquals(PlaybackState.PLAYING, viewModel.uiState.playbackState)
        assertEquals(0.0, viewModel.uiState.position, 0.000_001)
        assertTrue(audio.noteOnIds().containsAll(listOf(0, 1, 2, 3)))
    }

    private fun resource(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource(name)) { "Missing test resource $name" }
            .readText()
}
