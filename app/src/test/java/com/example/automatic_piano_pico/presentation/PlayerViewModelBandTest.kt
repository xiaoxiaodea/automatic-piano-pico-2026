package com.example.automatic_piano_pico.presentation

import com.example.automatic_piano_pico.adapters.PianoKeyboardStateOutput
import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.playback.FakeAudioOutput
import com.example.automatic_piano_pico.playback.FakeClock
import com.example.automatic_piano_pico.playback.PlaybackState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerViewModelBandTest {
    private val json = File("src/main/assets/demo_the_entertainer.performance.json").readText()

    private fun viewModel(
        clock: FakeClock,
        band: Boolean,
    ) = PlayerViewModel(
        parser = PerformanceParser(),
        audioOutput = FakeAudioOutput(),
        keyboardOutput = PianoKeyboardStateOutput(),
        clock = clock,
        startRealtimeDriver = false,
        arrangeBand = band,
    )

    @Test
    fun `the band is arranged on load and can be switched off mid-piece`() {
        val clock = FakeClock()
        val vm = viewModel(clock, band = true)
        vm.loadPerformance("demo_the_entertainer.performance.json", json)
        assertTrue(vm.bandEnabled)
        assertTrue(vm.loadedPerformance()!!.notes.any { it.instrument != Instrument.PIANO })

        vm.seek(42.0)
        vm.setBandEnabled(false)
        assertFalse(vm.bandEnabled)
        assertTrue(vm.loadedPerformance()!!.notes.all { it.instrument == Instrument.PIANO })
        assertEquals(42.0, vm.visualPositionSeconds(), 0.05)

        vm.setBandEnabled(true)
        assertTrue(vm.loadedPerformance()!!.notes.any { it.instrument == Instrument.TRAPS })
        vm.dispose()
    }

    @Test
    fun `switching the band keeps playing`() {
        val clock = FakeClock()
        val vm = viewModel(clock, band = false)
        vm.loadPerformance("demo_the_entertainer.performance.json", json)
        vm.togglePlayPause()
        assertEquals(PlaybackState.PLAYING, vm.uiState.playbackState)
        vm.setBandEnabled(true)
        vm.refreshUi()
        assertEquals(PlaybackState.PLAYING, vm.uiState.playbackState)
        assertTrue(vm.uiState.bandEnabled)
        vm.dispose()
    }

    @Test
    fun `toggling band updates PlayerUiState immediately when paused or ready`() {
        val clock = FakeClock()
        val vm = viewModel(clock, band = true)
        assertTrue(vm.uiState.bandEnabled)

        // Even before loading a piece, uiState updates immediately.
        vm.setBandEnabled(false)
        assertFalse(vm.uiState.bandEnabled)

        vm.loadPerformance("demo_the_entertainer.performance.json", json)
        assertEquals(PlaybackState.READY, vm.uiState.playbackState)
        assertFalse(vm.uiState.bandEnabled)

        // Toggle while READY updates uiState immediately without calling refreshUi().
        vm.setBandEnabled(true)
        assertTrue(vm.uiState.bandEnabled)

        // Start, pause, then toggle while PAUSED updates uiState immediately.
        vm.togglePlayPause()
        clock.advance(1.0)
        vm.togglePlayPause()
        assertEquals(PlaybackState.PAUSED, vm.uiState.playbackState)
        vm.setBandEnabled(false)
        assertFalse(vm.uiState.bandEnabled)
        vm.setBandEnabled(true)
        assertTrue(vm.uiState.bandEnabled)

        vm.dispose()
    }
}
