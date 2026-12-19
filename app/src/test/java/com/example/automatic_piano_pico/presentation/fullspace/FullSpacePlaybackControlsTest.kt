package com.example.automatic_piano_pico.presentation.fullspace

import com.example.automatic_piano_pico.playback.PlaybackState
import com.example.automatic_piano_pico.presentation.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullSpacePlaybackControlsTest {
    @Test
    fun actionLabelMatchesThePlaybackAction() {
        assertEquals("Play", fullSpacePlaybackActionLabel(PlaybackState.READY))
        assertEquals("Pause", fullSpacePlaybackActionLabel(PlaybackState.PLAYING))
        assertEquals("Resume", fullSpacePlaybackActionLabel(PlaybackState.PAUSED))
        assertEquals("Play", fullSpacePlaybackActionLabel(PlaybackState.COMPLETED))
    }

    @Test
    fun playIsAvailableWhileAudioFinishesLoading() {
        assertTrue(
            isFullSpacePlaybackActionEnabled(
                playerState =
                    PlayerUiState(
                        playbackState = PlaybackState.READY,
                        audioReady = true,
                    ),
                loadingPieceId = null,
            )
        )
        assertTrue(
            isFullSpacePlaybackActionEnabled(
                playerState =
                    PlayerUiState(
                        playbackState = PlaybackState.READY,
                        audioReady = false,
                    ),
                loadingPieceId = null,
            )
        )
        assertFalse(
            isFullSpacePlaybackActionEnabled(
                playerState =
                    PlayerUiState(
                        playbackState = PlaybackState.UNLOADED,
                        audioReady = true,
                    ),
                loadingPieceId = null,
            )
        )
        assertFalse(
            isFullSpacePlaybackActionEnabled(
                playerState =
                    PlayerUiState(
                        playbackState = PlaybackState.READY,
                        audioReady = true,
                        playbackPending = true,
                    ),
                loadingPieceId = null,
            )
        )
    }

    @Test
    fun pendingPlaybackHasImmediateVisibleFeedback() {
        assertEquals(
            "Starting…",
            fullSpacePlaybackActionLabel(
                playbackState = PlaybackState.READY,
                playbackPending = true,
            ),
        )
    }

    @Test
    fun visibleActionLabelsAreChinese() {
        listOf(PlaybackState.READY, PlaybackState.STOPPED, PlaybackState.COMPLETED).forEach { state ->
            assertEquals("播放", fullSpacePlaybackActionDisplayLabel(state))
        }
        assertEquals("暂停", fullSpacePlaybackActionDisplayLabel(PlaybackState.PLAYING))
        assertEquals("继续", fullSpacePlaybackActionDisplayLabel(PlaybackState.PAUSED))
        assertEquals(
            "正在开始…",
            fullSpacePlaybackActionDisplayLabel(
                playbackState = PlaybackState.READY,
                playbackPending = true,
            ),
        )
    }

    @Test
    fun stopIsUnavailableWithoutAUsablePerformance() {
        assertFalse(isFullSpaceStopEnabled(playerState = null, loadingPieceId = null))
        assertFalse(
            isFullSpaceStopEnabled(
                playerState = PlayerUiState(playbackState = PlaybackState.ERROR),
                loadingPieceId = null,
            )
        )
        assertTrue(
            isFullSpaceStopEnabled(
                playerState = PlayerUiState(playbackState = PlaybackState.PLAYING),
                loadingPieceId = null,
            )
        )
    }

    @Test
    fun uiPollingRunsOnlyWhilePlaying() {
        assertTrue(shouldPollPlaybackUi(PlaybackState.PLAYING))
        listOf(
            null,
            PlaybackState.UNLOADED,
            PlaybackState.READY,
            PlaybackState.PAUSED,
            PlaybackState.STOPPED,
            PlaybackState.COMPLETED,
            PlaybackState.ERROR,
        ).forEach { state ->
            assertFalse("Expected idle polling paused for $state", shouldPollPlaybackUi(state))
        }
    }
}
