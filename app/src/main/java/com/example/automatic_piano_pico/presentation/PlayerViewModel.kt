package com.example.automatic_piano_pico.presentation

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.automatic_piano_pico.adapters.AudioTrackRouting
import com.example.automatic_piano_pico.adapters.PianoKeyState
import com.example.automatic_piano_pico.adapters.PianoKeyboardStateOutput
import com.example.automatic_piano_pico.adapters.PlatformAudioOutput
import com.example.automatic_piano_pico.adapters.CompositePianoKeyboardOutput
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.domain.band.BandArranger
import com.example.automatic_piano_pico.playback.MonotonicPerformanceClock
import com.example.automatic_piano_pico.playback.PerformanceClock
import com.example.automatic_piano_pico.playback.PerformanceScheduler
import com.example.automatic_piano_pico.playback.PlaybackDriver
import com.example.automatic_piano_pico.playback.PlaybackSnapshot
import com.example.automatic_piano_pico.playback.PlaybackState
import com.example.automatic_piano_pico.ports.NoteAudioOutput
import com.example.automatic_piano_pico.ports.NoteAudioOutputListener
import com.example.automatic_piano_pico.ports.PianoKeyboardOutput
import java.util.concurrent.atomic.AtomicBoolean

data class PlayerUiState(
    val title: String = "自动钢琴",
    val playbackState: PlaybackState = PlaybackState.UNLOADED,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val speed: Double = 1.0,
    val looping: Boolean = false,
    val audioOffsetSeconds: Double = 0.0,
    val activeKeys: Map<Int, PianoKeyState> = emptyMap(),
    val audioReady: Boolean = false,
    val playbackPending: Boolean = false,
    val bandEnabled: Boolean = false,
    val errorMessage: String? = null,
)

class PlayerViewModel(
    private val parser: PerformanceParser,
    private val audioOutput: NoteAudioOutput,
    private val keyboardOutput: PianoKeyboardStateOutput,
    clock: PerformanceClock,
    startRealtimeDriver: Boolean,
    additionalKeyboardOutput: PianoKeyboardOutput? = null,
    private val dispatchToPresentation: ((() -> Unit) -> Unit) = { action -> action() },
    private val playbackLogger: (String) -> Unit = {},
    /** Arrange the band machines (xylophone and drums) around every loaded piano performance. */
    arrangeBand: Boolean = false,
) : PlayerController {
    @Volatile override var bandEnabled: Boolean = arrangeBand
        private set

    /** The piano performance as loaded, before any band arrangement. */
    private var sourcePerformance: Performance? = null
    private val scheduler =
        PerformanceScheduler(
            clock,
            audioOutput,
            additionalKeyboardOutput?.let {
                CompositePianoKeyboardOutput(listOf(keyboardOutput, it))
            } ?: keyboardOutput,
        )
    private val driver = if (startRealtimeDriver) PlaybackDriver(scheduler) else null
    private val disposed = AtomicBoolean(false)
    private var loadedTitle = "自动钢琴"
    @Volatile private var currentPerformance: Performance? = null
    private var fatalAudioError: String? = null
    private var audioReady = false
    private var playbackPending = false

    override var uiState by mutableStateOf(PlayerUiState(bandEnabled = arrangeBand))
        private set

    init {
        audioOutput.setEventListener(
            object : NoteAudioOutputListener {
                override fun onReady() {
                    dispatchToPresentation {
                        if (disposed.get() || fatalAudioError != null) return@dispatchToPresentation
                        audioReady = true
                        if (playbackPending) {
                            playbackLogger("playback_audio_ready pending=true")
                            startPlaybackOrKeepPending()
                        } else {
                            refreshUi(errorMessage = null)
                        }
                    }
                }

                override fun onInterrupted(message: String) {
                    dispatchToPresentation {
                        if (disposed.get() || fatalAudioError != null) return@dispatchToPresentation
                        playbackPending = false
                        scheduler.onHostSuspended()
                        refreshUi(errorMessage = message)
                    }
                }

                override fun onFailure(
                    message: String,
                    cause: Throwable?,
                ) {
                    dispatchToPresentation {
                        if (disposed.get()) return@dispatchToPresentation
                        audioReady = false
                        playbackPending = false
                        fatalAudioError = message
                        scheduler.setError()
                        refreshUi(errorMessage = message)
                    }
                }
            }
        )
        try {
            audioOutput.initialize()
        } catch (error: RuntimeException) {
            fatalAudioError = "音频初始化失败：${error.message ?: "未知错误"}"
            scheduler.setError()
            uiState =
                uiState.copy(
                    playbackState = PlaybackState.ERROR,
                    audioReady = false,
                    errorMessage = fatalAudioError,
                )
        }
    }

    override fun loadPerformance(
        fileName: String,
        json: String,
    ) {
        if (disposed.get()) return
        playbackPending = false
        try {
            val performance = parser.parse(fileName, json)
            fatalAudioError?.let { message ->
                scheduler.setError()
                currentPerformance = null
                refreshUi(errorMessage = message)
                return
            }
            val playable = playableFor(performance)
            scheduler.load(playable)
            sourcePerformance = performance
            currentPerformance = playable
            loadedTitle = performance.title
            refreshUi(errorMessage = null)
        } catch (error: IllegalArgumentException) {
            scheduler.setError()
            currentPerformance = null
            refreshUi(
                errorMessage =
                    "无法加载曲谱 $fileName：${error.message ?: "曲谱格式无效"}"
            )
        }
    }

    fun loadBuiltInExample(context: Context) {
        runCatching {
            context.applicationContext.assets.open(BUILT_IN_PERFORMANCE).bufferedReader().use {
                it.readText()
            }
        }.onSuccess { json ->
            loadPerformance(BUILT_IN_PERFORMANCE, json)
        }.onFailure { error ->
            scheduler.setError()
            refreshUi(
                errorMessage =
                    "无法读取内置曲谱 $BUILT_IN_PERFORMANCE：${error.message ?: "未知错误"}"
            )
        }
    }

    override fun togglePlayPause() {
        val currentPlaybackState = scheduler.snapshot().state
        if (currentPlaybackState == PlaybackState.PLAYING) {
            playbackPending = false
            scheduler.pause()
            refreshUi(errorMessage = null)
        } else {
            startPlaybackOrKeepPending()
        }
    }

    override fun stop() {
        playbackPending = false
        scheduler.stop()
        refreshUi(errorMessage = null)
    }

    override fun stopAndSilence() {
        playbackPending = false
        scheduler.stop()
        audioOutput.allNotesOff()
        keyboardOutput.releaseAllKeys()
        refreshUi(errorMessage = null)
    }

    override fun seek(position: Double) {
        scheduler.seek(position)
        refreshUi()
    }

    /** Switches the band on or off, keeping the playback position and play state. */
    override fun setBandEnabled(enabled: Boolean) {
        if (disposed.get() || enabled == bandEnabled) return
        bandEnabled = enabled
        playbackLogger("band_enabled=$enabled")
        val source = sourcePerformance
        if (source == null) {
            uiState = uiState.copy(bandEnabled = enabled)
            return
        }
        val snapshot = scheduler.snapshot()
        val position = scheduler.position()
        val playing = snapshot.state == PlaybackState.PLAYING
        val playable = playableFor(source)
        scheduler.load(playable)
        currentPerformance = playable
        scheduler.seek(position)
        if (playing) startPlaybackOrKeepPending() else refreshUi(errorMessage = null)
    }

    private fun playableFor(performance: Performance): Performance =
        if (bandEnabled) {
            BandArranger.arrange(performance).also { band ->
                playbackLogger(
                    "band_arranged traps=${band.trapsNotes} xylophone=${band.xylophoneNotes} traps_reason=${band.trapsReason}"
                )
            }.performance
        } else {
            performance
        }

    override fun setLooping(looping: Boolean) {
        scheduler.setLooping(looping)
        refreshUi()
    }

    override fun setSpeed(speed: Double) {
        scheduler.setSpeed(speed)
        refreshUi()
    }

    override fun setAudioOffsetSeconds(offsetSeconds: Double) {
        scheduler.setAudioOffsetSeconds(offsetSeconds)
        refreshUi()
    }

    override fun refreshUi(errorMessage: String?) {
        if (disposed.get()) return
        val snapshot = scheduler.snapshot()
        uiState = snapshot.toUiState(errorMessage)
    }

    override fun loadedPerformance(): Performance? = currentPerformance.takeUnless { disposed.get() }

    override fun visualPositionSeconds(): Double = scheduler.position()

    override fun onAppBackgrounded() {
        playbackPending = false
        scheduler.onHostSuspended()
        refreshUi()
    }

    fun onPageDestroyed() {
        dispose()
    }

    override fun dispose() {
        if (disposed.compareAndSet(false, true)) {
            playbackPending = false
            driver?.close()
            audioOutput.setEventListener(null)
            scheduler.dispose()
            uiState =
                uiState.copy(
                    playbackState = PlaybackState.STOPPED,
                    activeKeys = emptyMap(),
                    audioReady = false,
                    playbackPending = false,
                )
        }
    }

    private fun startPlaybackOrKeepPending() {
        playbackLogger(
            "playback_prepare_attempt state=${uiState.playbackState} audio_ready=$audioReady"
        )
        if (audioOutput.prepareForPlayback()) {
            audioReady = true
            playbackPending = false
            scheduler.play()
            refreshUi(errorMessage = null)
            playbackLogger("playback_started state=${uiState.playbackState}")
            return
        }

        playbackPending = true
        scheduler.onHostSuspended()
        refreshUi(
            errorMessage =
                if (audioReady) {
                    "暂时无法获得音频焦点，准备完成后将自动开始播放。"
                } else {
                    null
                }
        )
        playbackLogger("playback_waiting_for_audio")
    }

    private fun PlaybackSnapshot.toUiState(errorMessage: String?): PlayerUiState =
        PlayerUiState(
            title = loadedTitle,
            playbackState = state,
            position = position,
            duration = duration,
            speed = speed,
            looping = looping,
            audioOffsetSeconds = audioOffsetSeconds,
            activeKeys = keyboardOutput.snapshot(),
            audioReady = audioReady,
            playbackPending = playbackPending,
            bandEnabled = bandEnabled,
            errorMessage = errorMessage,
        )

    companion object {
        fun create(
            context: Context,
            additionalKeyboardOutput: PianoKeyboardOutput? = null,
            audioTrackRouting: AudioTrackRouting? = null,
            arrangeBand: Boolean = true,
        ): PlayerViewModel {
            val applicationContext = context.applicationContext
            val mainHandler = Handler(Looper.getMainLooper())
            val viewModel =
                PlayerViewModel(
                    parser = PerformanceParser(),
                    audioOutput = PlatformAudioOutput(applicationContext, audioTrackRouting),
                    keyboardOutput = PianoKeyboardStateOutput(),
                    clock = MonotonicPerformanceClock(),
                    startRealtimeDriver = true,
                    additionalKeyboardOutput = additionalKeyboardOutput,
                    dispatchToPresentation = { action ->
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            action()
                        } else {
                            mainHandler.post(action)
                        }
                    },
                    playbackLogger = { message -> Log.i(LOG_TAG, message) },
                    arrangeBand = arrangeBand,
                )
            return viewModel
        }

        const val BUILT_IN_PERFORMANCE = "smoke.performance.json"
        private const val LOG_TAG = "AutomaticPiano"
    }
}
