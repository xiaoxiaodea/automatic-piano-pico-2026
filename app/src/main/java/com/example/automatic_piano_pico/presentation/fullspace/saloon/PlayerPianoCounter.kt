package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Roll revolution register. A single-start worm on the supply axle turns a bronze wheel
 * and a smaller graduated dial parallel to the glass. Both front shafts run in
 * the bridge cantilevered from the left wall of the spoolbox.
 */
internal object PlayerPianoCounter {
    private val spool = PlayerPianoDesign.TOP_SPOOL_CENTER
    private const val X = -0.303f
    private const val WORM_RADIUS = 0.008f
    private const val PITCH = PlayerPianoGears.PITCH
    val train = GearTrainBuilder(side = 1f, firstLayerX = 0f).run {
        val main = wheel(0, 44)
        val input = input("register_wheel", spool.y - WORM_RADIUS - main.radius, 0f, listOf(main))
        driven("register_dial", input, 0, 30, 180f, emptyList())
        build()
    }

    fun axis(shaft: GearShaft) = V3(X, shaft.y, spool.z)

    /** Right-hand thread, seen at the underside, advances towards −X through one pitch per turn. */
    fun radians(shaft: GearShaft, top: Float): Float {
        val n = train.shafts.first().wheels.single().teeth
        return shaft.angle(top / n + PI.toFloat() / n)
    }

    fun wheel(shaft: GearShaft) = MeshBuilder(0.35f).apply {
        appendTransformed(PlayerPianoGears.shaftWheels(train, shaft), Rot3.aboutY(-90f), V3.ZERO, V3.ZERO)
        val front = Rot3.aboutX(90f)
        if (shaft === train.shafts.last()) {
            lathe(V3.ZERO, listOf(0.006f to 0f, 0.006f to 0.012f, 0.016f to 0.013f, 0.015f to 0.016f), 24, front)
            for (k in 0 until 15) {
                val a = Rot3.aboutZ(k * 24f)
                roundedBox(a.apply(V3(0f, 0.012f, 0.0165f)), V3(0.0013f, if (k % 5 == 0) 0.006f else 0.003f, 0.0014f), rotation = a)
            }
        }
    }

    /** Cut the worm into the same local mesh as the music-roll flanges. */
    fun addWorm(mesh: MeshBuilder) {
        val half = 4 * PITCH
        val along = Rot3.aboutZ(-90f)
        mesh.lathe(V3(X - half, 0f, 0f), listOf(0.006f to 0f, 0.006f to 2f * half), 14, along)
        fun ridge(i: Int, offset: Float, radius: Float): V3 {
            val t = i / 14f
            val a = 2f * PI.toFloat() * t
            return V3(X - half + PITCH * (t + offset), -radius * cos(a), -radius * sin(a))
        }
        for (i in 0 until 112) {
            val j = i + 1
            mesh.quad(ridge(i, -0.31f, 0.0058f), ridge(j, -0.31f, 0.0058f), ridge(j, 0f, 0.010f), ridge(i, 0f, 0.010f))
            mesh.quad(ridge(i, 0f, 0.010f), ridge(j, 0f, 0.010f), ridge(j, 0.31f, 0.0058f), ridge(i, 0.31f, 0.0058f))
        }
    }

    fun build(meshes: MeshSet) {
        val iron = meshes.of(SaloonMaterial.IRON)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val face = Rot3.aboutX(90f)
        for ((i, shaft) in train.shafts.withIndex()) {
            val p = axis(shaft)
            iron.roundedBox(p + V3(0.030f, 0f, -0.022f), V3(0.079f, 0.014f, 0.011f), 0.002f, steps = 1)
            brass.lathe(p + V3(0f, 0f, -0.024f), listOf(0.012f to 0f, 0.012f to 0.009f, 0.007f to 0.017f), 12, face)
            steel.lathe(p + V3(0f, 0f, -0.03f), listOf(0.0035f to 0f, 0.0035f to (if (i == 0) 0.038f else 0.049f)), 8, face)
        }
        val p = axis(train.shafts.last())
        val tip = p + V3(0.018f, 0f, 0.016f)
        PlayerPianoMechanism.tube(steel, p + V3(0.058f, 0f, 0.016f), tip, 0.002f)
        iron.roundedBox(p + V3(0.058f, 0f, 0.008f), V3(0.007f, 0.009f, 0.018f), 0.001f, steps = 1)
        val left = V3(-0.35f, spool.y, spool.z)
        brass.lathe(left, listOf(0.009f to 0f, 0.009f to 0.013f), 12, Rot3.aboutZ(-90f))
        iron.roundedBox(left + V3(0.006f, 0.021f, 0f), V3(0.009f, 0.044f, 0.014f), 0.002f, steps = 1)
    }
}
