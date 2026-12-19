package com.example.automatic_piano_pico.presentation.fullspace

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.view.animation.DecelerateInterpolator
import java.util.Locale

data class PianoKeyLayout(
    val midi: Int,
    val isBlack: Boolean,
    val x: Float,
    val baseY: Float,
    val z: Float,
    val width: Float,
    val height: Float,
    val depth: Float,
)

object PianoSceneEntityNames {
    const val PIANO_ROOT = "procedural_88_key_piano"
    const val PIANO_CASE = "piano_case"
    const val KEY_RAIL = "key_rail"
    const val ENVIRONMENT_ROOT = "piano_studio_environment"
    const val STUDIO_FLOOR = "studio_floor"
    const val STUDIO_BACKDROP = "studio_backdrop"
    const val STUDIO_KEY_LIGHT = "studio_key_light"

    val fixedNames: List<String> =
        listOf(
            PIANO_ROOT,
            PIANO_CASE,
            KEY_RAIL,
            ENVIRONMENT_ROOT,
            STUDIO_FLOOR,
            STUDIO_BACKDROP,
            STUDIO_KEY_LIGHT,
        )

    fun isPicoSafe(name: String): Boolean = PICO_NAME_PATTERN.matches(name)

    private val PICO_NAME_PATTERN = Regex("[A-Za-z_][A-Za-z0-9_]*")
}

object PianoKeyboardGeometry {
    const val FIRST_MIDI = 21
    const val LAST_MIDI = 108
    const val KEY_COUNT = 88
    const val WHITE_KEY_COUNT = 52
    const val WHITE_KEY_WIDTH = 0.0235f
    const val WHITE_KEY_DEPTH = 0.24f
    const val BLACK_KEY_WIDTH = 0.014f
    const val BLACK_KEY_DEPTH = 0.145f
    const val KEY_DEPRESSION_METERS = 0.012f

    val keys: List<PianoKeyLayout> =
        buildList {
            var whiteKeysBefore = 0
            for (midi in FIRST_MIDI..LAST_MIDI) {
                val black = isBlack(midi)
                val x =
                    if (black) {
                        (whiteKeysBefore - WHITE_KEY_COUNT / 2f) * WHITE_KEY_WIDTH
                    } else {
                        ((whiteKeysBefore + 0.5f) - WHITE_KEY_COUNT / 2f) * WHITE_KEY_WIDTH
                    }
                add(
                    PianoKeyLayout(
                        midi = midi,
                        isBlack = black,
                        x = x,
                        baseY = if (black) 0.018f else 0f,
                        z = if (black) 0.0f else 0.045f,
                        width = if (black) BLACK_KEY_WIDTH else WHITE_KEY_WIDTH * 0.94f,
                        height = if (black) 0.034f else 0.026f,
                        depth = if (black) BLACK_KEY_DEPTH else WHITE_KEY_DEPTH,
                    )
                )
                if (!black) whiteKeysBefore += 1
            }
            check(size == KEY_COUNT)
            check(count { !it.isBlack } == WHITE_KEY_COUNT)
        }

    fun isBlack(midi: Int): Boolean =
        Math.floorMod(midi, 12) in setOf(1, 3, 6, 8, 10)

    fun entityName(midi: Int): String {
        require(midi in FIRST_MIDI..LAST_MIDI)
        return String.format(Locale.US, "key_%03d", midi).also {
            check(PianoSceneEntityNames.isPicoSafe(it))
        }
    }
}

class PianoKeyMotionState {
    private val midiByNoteId = linkedMapOf<Int, Int>()
    private val pressCounts = IntArray(PianoKeyboardGeometry.LAST_MIDI + 1)

    @Synchronized
    fun press(
        noteId: Int,
        midi: Int,
    ): Set<Int> {
        require(midi in PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI)
        if (midiByNoteId[noteId] == midi) return emptySet()
        val changed = linkedSetOf<Int>()
        midiByNoteId.put(noteId, midi)?.let { previous ->
            pressCounts[previous] = (pressCounts[previous] - 1).coerceAtLeast(0)
            if (pressCounts[previous] == 0) changed += previous
        }
        if (pressCounts[midi] == 0) changed += midi
        pressCounts[midi] += 1
        return changed
    }

    @Synchronized
    fun release(
        noteId: Int,
        midi: Int,
    ): Set<Int> {
        val actual = midiByNoteId.remove(noteId) ?: return emptySet()
        pressCounts[actual] = (pressCounts[actual] - 1).coerceAtLeast(0)
        return if (pressCounts[actual] == 0) setOf(actual) else emptySet()
    }

    @Synchronized
    fun releaseAll(): Set<Int> {
        val changed = midiByNoteId.values.toSet()
        midiByNoteId.clear()
        pressCounts.fill(0)
        return changed
    }

    @Synchronized
    fun isPressed(midi: Int): Boolean =
        midi in pressCounts.indices && pressCounts[midi] > 0

    @Synchronized
    fun pressCount(midi: Int): Int =
        if (midi in pressCounts.indices) pressCounts[midi] else 0

    fun yPosition(layout: PianoKeyLayout): Float =
        layout.baseY -
            if (isPressed(layout.midi)) PianoKeyboardGeometry.KEY_DEPRESSION_METERS else 0f
}

object PianoKeyAnimationTiming {
    const val RELEASE_DURATION_MILLIS = 90L
    const val SLOWEST_PRESS_DURATION_MILLIS = 85L
    const val FASTEST_PRESS_DURATION_MILLIS = 32L

    fun pressDurationMillis(velocity: Int): Long {
        val normalized = velocity.coerceIn(1, 127) / 127.0
        return (
            SLOWEST_PRESS_DURATION_MILLIS -
                normalized *
                    (SLOWEST_PRESS_DURATION_MILLIS - FASTEST_PRESS_DURATION_MILLIS)
            ).toLong()
    }
}

/**
 * Main-thread transform interpolation shared by both piano renderers.
 *
 * Velocity changes only how quickly a key reaches its target. The target travel remains the
 * fixed 12 mm defined by [PianoKeyboardGeometry.KEY_DEPRESSION_METERS].
 */
class PianoKeyMotionAnimator(
    private val currentY: (Int) -> Float?,
    private val targetY: (Int) -> Float?,
    private val applyY: (Int, Float) -> Unit,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) {
    private val animations = mutableMapOf<Int, ValueAnimator>()

    fun animate(
        midis: Set<Int>,
        pressed: Boolean,
        velocity: Int = 64,
    ) {
        if (midis.isEmpty()) return
        runOnMain {
            midis.forEach { midi ->
                val start = currentY(midi) ?: return@forEach
                val target = targetY(midi) ?: return@forEach
                animations.remove(midi)?.cancel()
                if (start == target) {
                    applyY(midi, target)
                    return@forEach
                }
                val animation =
                    ValueAnimator.ofFloat(start, target).apply {
                        duration =
                            if (pressed) {
                                PianoKeyAnimationTiming.pressDurationMillis(velocity)
                            } else {
                                PianoKeyAnimationTiming.RELEASE_DURATION_MILLIS
                            }
                        interpolator = DecelerateInterpolator()
                        addUpdateListener { applyY(midi, it.animatedValue as Float) }
                    }
                animation.addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (animations[midi] === animation) {
                                animations.remove(midi)
                            }
                        }
                    }
                )
                animations[midi] = animation
                animation.start()
            }
        }
    }

    fun cancelAll() {
        runOnMain {
            animations.values.toList().forEach(ValueAnimator::cancel)
            animations.clear()
        }
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post(action)
    }
}
