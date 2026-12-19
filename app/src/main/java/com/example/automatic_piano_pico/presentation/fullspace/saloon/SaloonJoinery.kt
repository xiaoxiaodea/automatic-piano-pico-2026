package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A mitred frame around a recess. Each pair gives the inset from the outside edge and the
 * distance forward from the backing. The four rails share their mitres, so a bead or a cove
 * costs eight triangles per change in section and leaves the centre open.
 */
internal fun MeshBuilder.moulding(
    center: V3,
    width: Float,
    height: Float,
    profile: List<Pair<Float, Float>>,
    rotation: Rot3 = Rot3.IDENTITY,
) {
    fun corner(i: Int, inset: Float, depth: Float): V3 {
        val x = width / 2f - inset
        val y = height / 2f - inset
        return center + rotation.apply(V3(if (i == 0 || i == 3) -x else x, if (i < 2) -y else y, depth))
    }
    for (k in 1 until profile.size) {
        val (a, z0) = profile[k - 1]
        val (b, z1) = profile[k]
        for (i in 0..3) {
            val j = (i + 1) % 4
            quad(corner(i, a, z0), corner(j, a, z0), corner(j, b, z1), corner(i, b, z1))
        }
    }
}

/** Shallow elliptical head over a pair of stiles. The section runs from outside to inside. */
private fun MeshBuilder.arch(
    spring: V3,
    halfSpan: Float,
    rise: Float,
    profile: List<Pair<Float, Float>>,
    segments: Int,
    rotation: Rot3,
) {
    fun point(i: Int, p: Pair<Float, Float>): V3 {
        val angle = PI.toFloat() * i / segments
        return spring + rotation.apply(V3((halfSpan - p.first) * cos(angle), (rise - p.first) * sin(angle), p.second))
    }
    for (i in 0 until segments) {
        for (k in 1 until profile.size) {
            val a = profile[k - 1]
            val b = profile[k]
            quad(point(i, a), point(i + 1, a), point(i + 1, b), point(i, b))
        }
    }
}

/** Wall joinery shares the room's baked wood meshes and the live fittings' brass. */
internal object SaloonJoinery {
    /** A swinging half-door with a scalloped head, open slats and a pair of barrel hinges. */
    fun batwing(meshes: MeshSet, side: Float, z: Float) {
        val wood = meshes.of(SaloonMaterial.WALNUT)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val x = 0.33f * side
        val hinge = 0.64f * side
        for (rail in listOf(0.065f, 0.595f)) {
            wood.roundedBox(V3(rail * side, 0.946f, z), V3(0.076f, 0.988f, 0.054f), 0.005f, steps = 1)
        }
        wood.roundedBox(V3(x, 0.555f, z), V3(0.454f, 0.206f, 0.048f), 0.005f, steps = 1)
        trim.moulding(V3(x, 0.555f, z - 0.024f), 0.424f, 0.151f,
            listOf(0f to 0f, 0.01f to 0.011f, 0.026f to 0f), WallFacing.FRONT.rotation)
        for (i in 0..10) {
            val at = V3(x, 0.696f + 0.068f * i, z)
            trim.roundedBox(at, V3(0.459f, 0.071f, 0.012f), rotation = Rot3.aboutX(37f))
        }
        // Each side of the S-curve has a straight underside over the louvres.
        val profile = listOf(0.027f to 1.719f, 0.113f to 1.702f, 0.175f to 1.668f,
            0.263f to 1.599f, 0.34f to 1.559f, 0.438f to 1.536f, 0.528f to 1.539f, 0.633f to 1.565f)
        val edge = profile.map { (u, y) -> V3(side * u, y, z - 0.027f) }.sortedBy { it.x }
        val back = V3(0f, 0f, 0.054f)
        for ((a, b) in edge.zipWithNext()) {
            val p = a.copy(y = 1.411f)
            val q = b.copy(y = 1.411f)
            wood.quad(a, b, q, p)
            wood.quad(p + back, q + back, b + back, a + back)
            wood.quad(a, a + back, b + back, b)
            wood.quad(p, q, q + back, p + back)
            PlayerPianoMechanism.tube(trim, a, b, 0.009f, 6)
        }
        for (end in listOf(edge.first(), edge.last())) {
            val p = end.copy(y = 1.411f)
            if (end == edge.first()) wood.quad(p, p + back, end + back, end)
            else wood.quad(p, end, end + back, p + back)
        }
        for (y in listOf(0.57f, 1.455f)) {
            brass.lathe(V3(hinge, y, z - 0.016f), listOf(0.014f to -0.082f, 0.022f to -0.07f,
                0.017f to -0.044f, 0.017f to 0.043f, 0.022f to 0.07f, 0.014f to 0.082f), 12)
            brass.roundedBox(V3(0.634f * side, y, z - 0.03f), V3(0.145f, 0.04f, 0.006f))
        }
    }

    /** The opening has room for the two lamps. Its uprights stop at the chair rail. */
    fun musicBay(meshes: MeshSet) {
        val room = SaloonRoomDesign
        val oak = meshes.of(SaloonMaterial.WALNUT)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val wood = meshes.of(SaloonMaterial.MAHOGANY)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val wall = room.BACK + 0.02f
        val spring = V3(0f, 2.205f, wall)
        val bottom = room.WAINSCOT_TOP + 0.035f
        val span = 1.24f
        val rise = 0.394f
        val upright = span - 0.054f
        // Coved outer rail, recessed field, raised inner bead and a narrow dark reveal.
        oak.arch(spring, span, rise, listOf(
            0f to 0f, 0f to 0.039f, 0.011f to 0.051f, 0.02f to 0.051f,
            0.033f to 0.03f, 0.074f to 0.03f, 0.084f to 0.046f, 0.091f to 0.046f,
        ), 32, Rot3.IDENTITY)
        trim.arch(spring, span, rise, listOf(0.091f to 0.046f, 0.108f to 0.03f, 0.108f to 0f), 32, Rot3.IDENTITY)
        for (side in listOf(-1f, 1f)) {
            val x = side * upright
            val h = spring.y - bottom
            wood.roundedBox(V3(x, bottom + h / 2f, wall + 0.016f), V3(0.108f, h, 0.032f), 0.004f, steps = 1)
            for (i in -1..1) {
                oak.lathe(V3(x + i * 0.027f, bottom + 0.1f, wall + 0.032f),
                    listOf(0.005f to 0f, 0.009f to 0.025f, 0.009f to h - 0.12f, 0.005f to h - 0.095f), 8)
            }
            for (y in listOf(bottom + 0.05f, spring.y - 0.05f)) {
                oak.roundedBox(V3(x, y, wall + 0.025f), V3(0.126f, 0.1f, 0.05f), 0.004f, steps = 1)
                trim.moulding(V3(x, y, wall + 0.05f), 0.109f, 0.085f,
                    listOf(0f to 0f, 0.005f to 0.006f, 0.012f to 0f))
                brass.lathe(V3(x, y, wall + 0.05f),
                    listOf(0.02f to 0f, 0.017f to 0.004f, 0.011f to 0.005f, 0.007f to 0.01f),
                    12, Rot3.aboutX(90f), capBottom = false)
            }
        }
        // Central key block drops below the moulding. It stays above the candelabra.
        val key = spring + V3(0f, rise - 0.05f, 0.032f)
        wood.roundedBox(key, V3(0.13f, 0.157f, 0.064f), 0.008f, steps = 1)
        trim.moulding(key + V3(0f, 0f, 0.032f), 0.103f, 0.128f, listOf(0f to 0f, 0.01f to 0.007f, 0.016f to 0f))
        oak.lathe(key + V3(0f, 0f, 0.032f), listOf(0.035f to 0f, 0.03f to 0.012f, 0.02f to 0.006f, 0.013f to 0.017f),
            16, Rot3.aboutX(90f), capBottom = false)
    }

    /** An arched looking glass on the back bar, with a bevelled fillet around the silvering. */
    fun mirror(meshes: MeshSet, center: V3, width: Float) {
        val facing = WallFacing.LEFT.rotation
        val wood = meshes.of(SaloonMaterial.MAHOGANY)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val glass = meshes.of(SaloonMaterial.MIRROR)
        val h = 1.14f
        val base = center + V3(0f, -0.65f, 0f)
        val spring = base + V3(0f, h, 0f)
        val r = width / 2f
        val rise = 0.205f
        val border = 0.04f
        val back = V3(0.006f, 0f, 0f)
        val w = r - border
        val across = V3(0f, 0f, w)
        glass.quad(base + across + back, base - across + back, spring - across + back, spring + across + back)
        fun crown(i: Int): V3 {
            val a = i * PI.toFloat() / 16f
            return spring + back + V3(0f, (rise - border) * sin(a), -w * cos(a))
        }
        for (i in 0 until 16) glass.tri(spring + back, crown(i), crown(i + 1))
        wood.arch(spring, r, rise, listOf(0f to 0f, 0f to 0.024f, 0.008f to 0.033f, 0.025f to 0.027f), 16, facing)
        trim.arch(spring, r, rise, listOf(0.025f to 0.027f, border to 0.014f, border to 0f), 16, facing)
        for (side in listOf(-1f, 1f)) {
            wood.roundedBox(base + V3(0.014f, h / 2f, side * (r - border / 2f)), V3(0.028f, h, border), 0.004f, steps = 1)
        }
        wood.roundedBox(base + V3(0.015f, 0f, 0f), V3(0.03f, 0.044f, width), 0.005f, steps = 1)
    }
}
