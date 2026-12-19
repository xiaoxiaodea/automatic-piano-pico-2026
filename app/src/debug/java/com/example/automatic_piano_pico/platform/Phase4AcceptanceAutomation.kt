package com.example.automatic_piano_pico.platform

import android.content.Intent
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Debug-only runtime acceptance trigger. It lets automated PICO validation exercise Spatial
 * containers without unreliable coordinate taps and is excluded entirely from Release builds.
 */
object Phase4AcceptanceAutomation {
    const val EXTRA_ENABLED = "automatic_piano_phase4_acceptance"
    const val EXTRA_RUN_ID = "automatic_piano_phase4_run_id"
    const val PEDAL_ASSET = "phase4_pedal.performance.json"
    const val SOAK_MILLIS = 10L * 60L * 1_000L

    /** Debug-only showcase: open Full Space and loop one piece without the acceptance script. */
    const val EXTRA_SHOWCASE = "automatic_piano_showcase"
    const val EXTRA_SHOWCASE_PIECE = "automatic_piano_showcase_piece"
    const val EXTRA_SHOWCASE_VIEW = "automatic_piano_showcase_view"
    const val EXTRA_SHOWCASE_RISE = "automatic_piano_showcase_rise"
    const val DEFAULT_SHOWCASE_PIECE = "Entertainer"

    private val homeStarted = AtomicBoolean(false)
    private val playbackStarted = AtomicBoolean(false)

    @Volatile var enabled: Boolean = false
        private set

    @Volatile var runId: String = "disabled"
        private set

    @Volatile var showcase: Boolean = false
        private set

    @Volatile var showcasePiece: String = DEFAULT_SHOWCASE_PIECE
        private set

    @Volatile var instrumentStudy: String? = null
        private set

    @Volatile var driveStudy: Boolean = false
        private set

    @Volatile var lecternStudy: Boolean = false
        private set

    @Volatile var studyRise: Float = 0.37f
        private set

    fun configure(
        intent: Intent?,
        debuggable: Boolean,
    ) {
        enabled = debuggable && intent?.getBooleanExtra(EXTRA_ENABLED, false) == true
        runId =
            intent?.getStringExtra(EXTRA_RUN_ID)
                ?.take(64)
                ?.takeIf { it.isNotBlank() }
                ?: "unspecified"
        showcase =
            !enabled && debuggable && intent?.getBooleanExtra(EXTRA_SHOWCASE, false) == true
        showcasePiece =
            intent?.getStringExtra(EXTRA_SHOWCASE_PIECE)
                ?.take(64)
                ?.takeIf { it.isNotBlank() }
                ?: DEFAULT_SHOWCASE_PIECE
        driveStudy = showcase && intent?.getStringExtra(EXTRA_SHOWCASE_VIEW) == "coast"
        lecternStudy = showcase && intent?.getStringExtra(EXTRA_SHOWCASE_VIEW) == "lectern"
        instrumentStudy =
            intent?.getStringExtra(EXTRA_SHOWCASE_VIEW)
                ?.takeIf { showcase && (it == "drums" || it == "xylophone" || it == "piano" || it == "metronome") }
        studyRise = intent?.getFloatExtra(EXTRA_SHOWCASE_RISE, 0.37f)?.takeIf { it in 0f..1.4f } ?: 0.37f
        homeStarted.set(false)
        playbackStarted.set(false)
    }

    fun tryStartShowcaseHome(): Boolean = showcase && homeStarted.compareAndSet(false, true)

    fun tryStartShowcasePlayback(): Boolean =
        showcase && playbackStarted.compareAndSet(false, true)

    fun tryStartHome(): Boolean = enabled && homeStarted.compareAndSet(false, true)

    fun tryStartPlayback(): Boolean = enabled && playbackStarted.compareAndSet(false, true)
}
