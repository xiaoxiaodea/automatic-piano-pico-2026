package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs

/** Small, receiver-bound masks. The lower half of the texture is for joints and folds,
 * the upper half holds a softer penumbra for the more distant spring and hammer heads. */
internal object PianoContact {
    private val m = PlayerPianoMechanism
    const val SIZE = 64
    private const val LIFT = 0.0004f
    private const val HAMMER_RADIUS = 0.018f

    fun pixels(): IntArray =
        IntArray(SIZE * SIZE * 2) { i ->
            // Android rows count down from the top, mesh V counts up from the bottom.
            val x = (i % SIZE + 0.5f - SIZE / 2f) / (SIZE * 0.46f)
            val y = (i / SIZE % SIZE + 0.5f - SIZE / 2f) / (SIZE * 0.46f)
            val coverage = (1f - x * x - y * y).coerceAtLeast(0f)
            val peak = if (i < SIZE * SIZE) 36 else 120
            (peak * coverage * coverage + 0.5f).toInt() shl 24
        }

    private fun patch(x: Float, y: Float, v: Float) =
        MeshBuilder().apply {
            quadUv(
                V3(-x, -y, 0f), V3(x, -y, 0f), V3(x, y, 0f), V3(-x, y, 0f),
                floatArrayOf(0f, v, 1f, v, 1f, v + 0.5f, 0f, v + 0.5f),
            )
        }

    /** Same footprint on the brass slide plate and on the top of each moving maple lid. */
    fun joint() = patch(0.016f, 0.009f, 0f)

    fun slide(valve: V3) = valve + V3(0f, -0.002f, -0.0021f + LIFT)

    private val lidSeat = V3(0f, 0.006f + LIFT, m.MOTOR_LID_DEPTH * 0.9f - 0.003f)

    fun clevis(k: Int, degrees: Float) = m.motorLidHinge(k) + m.rotateX(lidSeat, -degrees)

    fun clevisAngle(degrees: Float) = -90f - degrees

    fun felt() = patch(HAMMER_RADIUS, 0.035f, 0.5f)

    fun outsideSpoolbox(midi: Int) =
        abs(m.hammerX(midi)) > PlayerPianoDesign.ROLL_BOX_HALF_WIDTH + 0.006f + HAMMER_RADIUS

    /** Project the felt onto the spruce soundboard, always behind the strings and cast ribs. */
    fun hammer(midi: Int, degrees: Float): V3 {
        val tip = m.hammerPivot(midi) + m.rotateX(m.HAMMER_FELT_FRONT, degrees)
        return V3(tip.x, tip.y - 0.008f, -0.314f + LIFT)
    }

    /** Matches [PlayerPianoMechanism.bellowsLeather] in the cloth's unit-height space.
     * Parenting these strips to the cloth also handles the inverted exhausters. */
    fun folds(spec: BellowsSpec): MeshBuilder =
        MeshBuilder().apply {
            val w = spec.width * 0.49f - 0.001f
            val inset = minOf(0.006f, spec.depth * 0.06f)
            fun edge(x: Float, f: Int) =
                V3(x, f * 0.25f, spec.depth * 0.98f + LIFT - (f % 2) * inset)
            val springs = PlayerPianoWindwork.seatOffsets(spec)
            for (f in 0..3) {
                fun strip(x0: Float, x1: Float, u0: Float, u1: Float, v0: Float, v1: Float) {
                    quadUv(
                        edge(x0, f), edge(x1, f), edge(x1, f + 1), edge(x0, f + 1),
                        floatArrayOf(u0, v0, u1, v0, u1, v1, u0, v1),
                    )
                }
                // Deepest at the two inward seams. Fade away before the side gussets.
                val v = (f % 2) * 0.25f
                val inner = w - 0.012f
                strip(-w, -inner, 0f, 0.5f, v, 0.25f - v)
                strip(-inner, inner, 0.5f, 0.5f, v, 0.25f - v)
                strip(inner, w, 0.5f, 1f, v, 0.25f - v)
                for (x in springs) {
                    strip(x - 0.027f, x + 0.027f, 0f, 1f, 0.5f + f * 0.125f, 0.5f + (f + 1) * 0.125f)
                }
            }
        }
}

/** Prepared with the rest of the mechanism, before the main-thread upload. */
internal class PianoContactMeshes {
    val mask = ProceduralTextures.alphaBitmap(PianoContact.pixels(), PianoContact.SIZE, PianoContact.SIZE * 2)
    val exhaust = PreparedMesh.from("exhaust_folds", PianoContact.folds(PlayerPianoMechanism.EXHAUSTERS.first()))
    val reservoir = PreparedMesh.from("reservoir_folds", PianoContact.folds(PlayerPianoMechanism.RESERVOIR))
    val joint = PreparedMesh.from("drive_contacts", PianoContact.joint())
    val felt = PreparedMesh.from("felt_contacts", PianoContact.felt())
}
