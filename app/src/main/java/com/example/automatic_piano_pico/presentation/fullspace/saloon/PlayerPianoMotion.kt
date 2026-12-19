package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * How every moving part of the player piano moves, as pure functions of key timing, paper travel
 * and the music's pulse, so the choreography is testable without a renderer.
 *
 * Key-driven: each hammer is thrown onto its string, rebounds and is caught at the check while
 * the key is held, then falls back; dampers lift and pneumatics collapse with the key.
 * Paper-driven: the take-up spool pulls the paper, the chain turns the air motor, the tempo box
 * breathes with the motor's strokes. Pulse-driven: the treadles pump one stroke per beat, feet
 * alternating, and the exhausters and reservoir follow them, so the whole wind system plays the
 * rhythm the way a player-pianist pumps it.
 */
object PlayerPianoMotion {
    const val REBOUND_SECONDS = 0.10f
    const val CHECK_FRACTION = 0.45f
    const val RETURN_SECONDS = 0.14f

    const val TREADLE_MIN_DEGREES = 8f
    const val TREADLE_MAX_DEGREES = 20f

    /** Paper speed of the roll at 1× (window height over its time span), metres per second. */
    val NOMINAL_PAPER_SPEED = PlayerPianoDesign.ROLL_HEIGHT / 4.0f

    /** Blow time by velocity: forte lands in 28 ms, pianissimo in 60 ms. */
    fun strikeSeconds(velocity: Int): Float = 0.060f - 0.032f * (velocity.coerceIn(1, 127) / 127f)

    /**
     * Stroke fraction of a hammer (0 at rest, 1 on the string) [sinceDown] seconds after its key
     * went down; [sinceUp] is the time since release, or null while held. A key released before the
     * blow lands still completes it, as a real escapement would.
     */
    fun hammerFraction(
        sinceDown: Float,
        sinceUp: Float?,
        strikeSeconds: Float,
    ): Float {
        if (sinceDown < 0f) return 0f
        if (sinceUp == null) return heldFraction(sinceDown, strikeSeconds)
        val returnStart = max(sinceDown - sinceUp, strikeSeconds)
        val t = sinceDown - returnStart
        if (t < 0f) return heldFraction(sinceDown, strikeSeconds)
        return heldFraction(returnStart, strikeSeconds) * (1f - smooth(t / RETURN_SECONDS))
    }

    /** True once a released hammer is back at rest and needs no more updates. */
    fun hammerAtRest(
        sinceDown: Float,
        sinceUp: Float?,
        strikeSeconds: Float,
    ): Boolean = sinceUp != null && sinceDown - max(sinceDown - sinceUp, strikeSeconds) >= RETURN_SECONDS

    private fun heldFraction(
        t: Float,
        strike: Float,
    ): Float =
        when {
            t < strike -> (t / strike).let { it * it }
            t < strike + REBOUND_SECONDS -> 1f - (1f - CHECK_FRACTION) * smooth((t - strike) / REBOUND_SECONDS)
            else -> CHECK_FRACTION
        }

    // ---- Drive train -------------------------------------------------------------------------

    /** Chain travel (metres, along [PlayerPianoMechanism.CHAIN]) for a take-up spool angle. */
    fun chainTravel(takeUpRadians: Float): Float = -takeUpRadians * PlayerPianoMechanism.TAKE_UP_SPROCKET_RADIUS

    /** The motor turns faster than the spool by the sprocket ratio. */
    fun crankRadians(takeUpRadians: Float): Float =
        takeUpRadians * PlayerPianoMechanism.TAKE_UP_SPROCKET_RADIUS / PlayerPianoMechanism.MOTOR_SPROCKET_RADIUS

    /** The governor bellows opens with the tempo and shivers with each of the motor's 5 strokes. */
    fun governorDegrees(
        rate: Float,
        crankRadians: Float,
        activity: Float,
    ): Float {
        val g = PlayerPianoMechanism.GOVERNOR
        val base = g.minDegrees + (g.maxDegrees - g.minDegrees) * (0.3f + 0.35f * rate.coerceIn(0f, 2f))
        return min(g.maxDegrees, base + 0.6f * activity * sin(5f * crankRadians))
    }

    /** Knife-valve slider offset along X for the playback rate (the tempo lever). */
    fun knifeValveOffset(rate: Float): Float = PlayerPianoMechanism.KNIFE_VALVE_TRAVEL * (rate - 1f).coerceIn(-1f, 1f)

    // ---- Wind ----------------------------------------------------------------------------------

    /**
     * How far foot [foot] has the treadle down (0 up .. 1 fully down) at continuous pulse count
     * [pulse]: one stroke per pulse, feet alternating, each foot bottoming on its own pulse.
     * [effort] (0..1) scales the stroke, so loud passages are pumped harder and idle pedals rest.
     */
    fun pedalDepth(
        foot: Int,
        pulse: Double,
        effort: Float,
    ): Float {
        val u = ((((pulse - foot) % 2.0) + 2.0) % 2.0) / 2.0
        val d = (1.0 + cos(2.0 * PI * u)) / 2.0
        return (d * effort.coerceIn(0f, 1f)).toFloat()
    }

    /** Front of the treadle raised by this many degrees; pressing lowers it. */
    fun treadleDegrees(depth: Float): Float = TREADLE_MAX_DEGREES - (TREADLE_MAX_DEGREES - TREADLE_MIN_DEGREES) * depth.coerceIn(0f, 1f)

    /** A pressed treadle pushes its exhauster shut (the pumping stroke); its spring re-opens it. */
    fun exhausterDegrees(
        foot: Int,
        depth: Float,
    ): Float {
        val m = PlayerPianoMechanism
        val spec = m.EXHAUSTERS[foot]
        if (depth <= 0f) return spec.maxDegrees
        if (depth >= 1f) return spec.minDegrees
        val arm = m.TREADLE_HINGES[foot] + m.rotateX(m.TREADLE_ARM, -treadleDegrees(depth))
        return m.exhausterAngle(foot, arm)
    }

    /**
     * The reservoir is drawn down a little by every stroke, re-opens as the stack uses wind
     * ([load] 0..1), and rises fully on its springs when nobody pumps.
     */
    fun reservoirDegrees(
        pulse: Double,
        load: Float,
        activity: Float,
    ): Float {
        val spec = PlayerPianoMechanism.RESERVOIR
        val stroke = ((1.0 + cos(2.0 * PI * (pulse - kotlin.math.floor(pulse)))) / 2.0).toFloat()
        val pumped = (0.58f - 0.2f * stroke + 0.3f * load).coerceIn(0f, 1f)
        val f = 1f + (pumped - 1f) * activity.coerceIn(0f, 1f)
        return spec.minDegrees + (spec.maxDegrees - spec.minDegrees) * f
    }

    /** Height of a bellows wedge whose board is open by [degrees]. */
    fun bellowsHeight(
        spec: BellowsSpec,
        degrees: Float,
    ): Float = max(0.0005f, spec.depth * tan(Math.toRadians(degrees.toDouble())).toFloat())

    /** Wind demand from the number of keys down, saturating like a real stack's draw. */
    fun load(keysDown: Int): Float = 1f - exp(-keysDown / 6f)

    /** Dial angle for a reading [fraction] (0..1): 270° clockwise from lower left. */
    fun gaugeDegrees(fraction: Float): Float = 225f - 270f * fraction.coerceIn(0f, 1f)

    /** Tempo scale: 1× playback points straight up. */
    fun tempoGauge(rate: Float): Float = (rate / 2f).coerceIn(0f, 1f)

    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

/**
 * Paper wound on the two spools during one piece: the music roll on top shrinks while the
 * take-up spool below grows, so both turn at changing speeds for a steady paper speed. Angles
 * are closed-form integrals of travel / radius.
 */
class PaperWinding(lengthMeters: Float) {
    val length = lengthMeters.coerceAtLeast(0.01f)
    private val topCore = PlayerPianoDesign.SPOOL_RADIUS
    private val bottomCore = PlayerPianoDesign.SPOOL_RADIUS * 0.85f

    /** Paper thickness, thinned for very long pieces so a full roll still fits its flanges. */
    val thickness = min(0.0001f, (MAX_RADIUS * MAX_RADIUS - topCore * topCore) * PI.toFloat() / length)
    private val topStart = topRadius(0f)

    private fun clamp(x: Float) = x.coerceIn(0f, length)

    fun topRadius(travel: Float): Float = sqrt(topCore * topCore + (length - clamp(travel)) * thickness / PI.toFloat())

    fun bottomRadius(travel: Float): Float = sqrt(bottomCore * bottomCore + clamp(travel) * thickness / PI.toFloat())

    fun topRadians(travel: Float): Float = 2f * PI.toFloat() * (topStart - topRadius(travel)) / thickness

    fun bottomRadians(travel: Float): Float = 2f * PI.toFloat() * (bottomRadius(travel) - bottomCore) / thickness

    companion object {
        /** Wound paper stays inside the 34 mm spool flanges. */
        const val MAX_RADIUS = 0.031f
    }
}
