package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Inlaid frieze, profiled rails and fittings. All parts join the case's existing material batches. */
internal object PlayerPianoCasework {
    val tempoLever = V3(0.42f, 0.696f, 0.191f)
    val sustainLever = V3(-0.42f, 0.696f, 0.191f)
    private val front = Rot3.aboutX(90f)

    fun build(meshes: MeshSet) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        val dark = meshes.of(SaloonMaterial.EBONY_TRIM)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val wood = meshes.of(SaloonMaterial.VENEER)
        val m = PlayerPianoDesign

        // Compound bead under the cornice, with a narrower echo along the fallboard.
        for ((y, z, w) in listOf(Triple(1.426f, 0.036f, 1.278f), Triple(0.764f, 0.036f, 1.244f))) {
            dark.sectionX(V3(0f, y, z), w, listOf(
                -0.005f to -0.001f, 0.005f to -0.001f, 0.005f to 0.005f,
                0.002f to 0.009f, -0.001f to 0.009f, -0.005f to 0.004f,
            ))
            PlayerPianoMechanism.tube(brass, V3(-w / 2f, y, z + 0.009f), V3(w / 2f, y, z + 0.009f), 0.0012f)
        }
        crest(brass, dark)
        for (side in listOf(-1f, 1f)) {
            // The two graduated levers share a slotted brass escutcheon, cut to their travels.
            val speed = side > 0f
            val pivot = if (speed) tempoLever else sustainLever + V3(-0.0125f, 0f, 0f)
            val run = if (speed) 0.084f else 0.025f
            brass.roundedBox(pivot + V3(0f, 0f, -0.004f), V3(run + 0.055f, 0.026f, 0.003f), 0.001f, steps = 1)
            dark.roundedBox(pivot + V3(0f, 0f, -0.002f), V3(run + 0.013f, 0.007f, 0.0015f))
            val steps = if (speed) 16 else 1
            for (i in 0..steps) {
                val length = if (i % 4 == 0 || !speed) 0.0055f else 0.0025f
                dark.roundedBox(pivot + V3(run * (i.toFloat() / steps - 0.5f), 0.005f + length / 2f, -0.002f), V3(0.001f, length, 0.0012f))
            }
            for (end in listOf(-1f, 1f)) {
                steel.lathe(pivot + V3(end * (run / 2f + 0.018f), 0f, -0.003f), listOf(0.003f to 0f, 0.002f to 0.002f), 6, front)
            }

            // Fluted square pilasters carry a stepped capital and a separate candle socket.
            val px = m.SCONCE_X * side
            for (k in -1..1) {
                val x = px + k * 0.011f
                PlayerPianoMechanism.tube(dark, V3(x, 0.813f, 0.059f), V3(x, 1.387f, 0.059f), 0.0026f, 6)
            }
            for (y in listOf(0.808f, 1.392f)) {
                wood.roundedBox(V3(px, y, 0.055f), V3(0.063f, 0.016f, 0.032f), 0.003f, steps = 1)
                brass.roundedBox(V3(px, y, 0.056f), V3(0.066f, 0.003f, 0.034f))
            }
            brass.lathe(V3(px, 1f, 0.059f), listOf(0.022f to 0f, 0.021f to 0.004f, 0.010f to 0.008f, 0.007f to 0.017f), 16, front)
            // Canted cheek fillet and inset stringing on the keybed.
            val x = side * (m.CASE_WIDTH / 2f - 0.096f)
            dark.roundedBox(V3(x - side * 0.008f, 0.705f, 0.195f), V3(0.183f, 0.009f, 0.005f), 0.002f, steps = 1)
            brass.roundedBox(V3(x - side * 0.008f, 0.705f, 0.198f), V3(0.169f, 0.002f, 0.002f))
            // Ground the two front feet in the plinth and turn stepped ferrules around each leg.
            dark.roundedBox(V3(x, 0.044f, 0.023f), V3(0.077f, 0.078f, 0.032f), 0.004f, steps = 1)
            for ((y, radius) in listOf(0.104f to 0.036f, 0.139f to 0.026f, 0.525f to 0.023f, 0.654f to 0.038f)) {
                brass.lathe(V3(x, y, 0.13f), listOf(
                    radius to 0f, radius + 0.002f to 0.002f, radius + 0.002f to 0.005f, radius to 0.008f,
                ), 20)
            }
        }
    }

    private fun crest(gold: MeshBuilder, dark: MeshBuilder) {
        val c = V3(0f, 1.38f, PlayerPianoDesign.FRAME_FRONT_Z)
        dark.lathe(c, listOf(0.035f to 0f, 0.034f to 0.010f), 32, front)
        gold.lathe(c + V3(0f, 0f, 0.009f), listOf(0.034f to 0f, 0.033f to 0.003f, 0.030f to 0.003f, 0.030f to 0f), 32, front, false, false)
        // A pierced lyre on an ebony roundel, with fine wing-shaped inlays along the grain.
        fun lyre(x: Float, y: Float) = c + V3(x, y, 0.0108f)
        fun stroke(a: V3, b: V3, r: Float) = PlayerPianoMechanism.tube(gold, a, b, r, 6)
        for (k in -2..2) stroke(lyre(k * 0.0034f, -0.013f), lyre(k * 0.0034f, 0.012f), 0.0006f)
        for (y in listOf(-0.019f, 0.012f)) stroke(lyre(-0.014f, y), lyre(0.014f, y), 0.0015f)
        for (sign in listOf(-1f, 1f)) {
            val curve = listOf(0f to -0.019f, 0.005f to -0.014f, 0.012f to -0.012f, 0.017f to -0.005f,
                0.016f to 0.002f, 0.012f to 0.011f, 0.014f to 0.018f, 0.018f to 0.017f)
            curve.map { (x, y) -> lyre(sign * x, y) }.zipWithNext { a, b -> stroke(a, b, 0.0016f) }
            stroke(c + V3(sign * 0.033f, 0f, 0.007f), c + V3(sign * 0.112f, 0f, 0.007f), 0.0011f)
            // Swept, tapered brass ribbons. The viewer sees a single fine glint along each edge.
            fun band(t: Float, h: Float) = c + V3(sign * (0.151f + 0.434f * t), h, 0.0007f)
            for (k in 0..1) {
                var previous = band(0f, 0f)
                for (i in 1..18) {
                    val t = i / 18f
                    val y = sin(PI.toFloat() * t) * (if (k == 0) 0.012f else -0.012f) * cos(PI.toFloat() * t)
                    val next = band(t, y)
                    val edge = V3(0f, sign * 0.0028f * (1.08f - t), 0f)
                    gold.quad(previous, next, next + edge, previous + edge)
                    previous = next
                }
            }
        }
    }
}
