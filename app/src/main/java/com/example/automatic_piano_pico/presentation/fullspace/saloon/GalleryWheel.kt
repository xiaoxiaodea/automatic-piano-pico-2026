package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Open clock wheel for the gallery drives. Local +Z faces the audience. A tooth is centred
 * on +Y at zero rotation, so the drive can use [GearShaft.angle] without a phase correction.
 * All dimensions are in metres. The flat back leaves room for the next layer of the movement.
 */
object GalleryWheel {
    private const val ADDENDUM = 0.95f
    private val TURN = 2f * PI.toFloat()
    private const val BORE = 0.00835f
    private val alongZ = Rot3.aboutX(90f)

    /** Size the visible tooth circle, including the addendum, rather than the pitch circle. */
    fun outside(wheel: GearWheel): Float =
        wheel.radius + min(ADDENDUM * wheel.pitch / PI.toFloat(), 0.006f)

    fun sized(teeth: Int, outerRadius: Float): GearWheel {
        val module = outerRadius / (teeth * 0.5f + ADDENDUM)
        require(module * ADDENDUM <= 0.006f)
        return GearWheel(0, teeth, module * PI.toFloat())
    }

    fun build(wheel: GearWheel, thickness: Float): MeshBuilder {
        val radius = wheel.radius
        val module = wheel.pitch / PI.toFloat()
        val root = radius - 1.20f * module
        val tip = outside(wheel)
        val half = thickness * 0.5f
        val band = (radius * 0.103f).coerceIn(0.0075f, 0.016f)
        val inside = root - band
        val hub = 0.012f + 0.092f * radius
        val arms = when {
            wheel.teeth < 28 -> 5
            wheel.teeth < 56 -> 6
            else -> 8
        }
        return MeshBuilder(0.35f).apply {
            rim(wheel.teeth, root, tip, inside, half)
            collar(hub, half, if (wheel.teeth < 44) 14 else 24)
            for (k in 0 until arms) spoke(TURN * k / arms, hub, inside, half)
        }
    }

    /** One continuous rim. Each gap shares the ends of the adjacent tapered teeth. */
    private fun MeshBuilder.rim(n: Int, root: Float, tip: Float, inside: Float, h: Float) {
        val step = TURN / n
        val cut = min(0.0015f, h * 0.25f)
        val innerCut = cut * 0.85f
        val back = V3(0f, 0f, -2f * h)
        val chamfer = V3(0f, 0f, cut)
        for (k in 0 until n) {
            val angle = k * step
            // Half-widths in fractions of a pitch. Leave clearance even on a 16:16 mesh.
            val a = polar(root, angle - 0.322f * step, h)
            val d = polar(root, angle + 0.322f * step, h)
            val e = polar(root, angle + 0.678f * step, h)
            val b = polar(tip, angle - 0.124f * step, h)
            val c = polar(tip, angle + 0.124f * step, h)
            val lo = angle - step * 0.5f
            val hi = angle + step * 0.5f
            val f = polar(inside + innerCut, lo, h)
            val g = polar(inside + innerCut, hi, h)
            val u = polar(inside, lo, h - innerCut)
            val v = polar(inside, hi, h - innerCut)
            val i = polar(inside, lo, -h)
            val j = polar(inside, hi, -h)

            // Front lands and a polished facet along the window's inner edge.
            quad(f, a, d, g)
            tri(d, e, g)
            quad(f, g, v, u)
            quad(u, v, j, i)
            quad(i, j, d + back, a + back)
            tri(j, e + back, d + back)
            quad(d, d + back, e + back, e)

            // Grind the front edge of the crest back along both flanks. The back retains
            // the full working profile, including the flat clearance at the root.
            val p = b + (a - b) * (cut / (tip - root))
            val q = c + (d - c) * (cut / (tip - root))
            quad(a, p, q, d)
            quad(d + back, c + back, b + back, a + back)
            quad(a, a + back, b + back, b - chamfer)
            tri(a, b - chamfer, p)
            quad(b - chamfer, b + back, c + back, c - chamfer)
            quad(b - chamfer, c - chamfer, q, p)
            quad(c - chamfer, c + back, d + back, d)
            tri(c - chamfer, d, q)
        }
    }

    /** Raised shoulder and a real through bore. Even the flats of the bore clear an 8 mm axle. */
    private fun MeshBuilder.collar(r: Float, h: Float, sides: Int) {
        val height = min(0.0106f, h + 0.0038f)
        val boss = BORE + (r - BORE) * 0.52f
        lathe(
            V3.ZERO,
            listOf(
                BORE to -h, r * 0.91f to -h, r to -h * 0.68f,
                r to h * 0.72f, r * 0.90f to h, boss to h,
                boss to height - 0.0013f, boss - 0.0013f to height,
                BORE to height, BORE to -h,
            ),
            sides, alongZ, capBottom = false, capTop = false,
        )
    }

    /** Straight cast web with short flared feet, a flat face and two bevels. */
    private fun MeshBuilder.spoke(angle: Float, hub: Float, inside: Float, h: Float) {
        val radial = polar(1f, angle, 0f)
        val tangent = V3(-radial.y, radial.x, 0f)
        fun section(radius: Float, width: Float): Array<V3> {
            val at = radial * radius
            fun point(x: Float, z: Float) = at + tangent * (width * x) + V3(0f, 0f, h * z)
            return arrayOf(
                point(-1f, -0.64f), point(-1f, 0.46f), point(-0.72f, 0.76f),
                point(0.72f, 0.76f), point(1f, 0.46f), point(1f, -0.64f),
            )
        }
        val span = inside - hub
        val width = 0.0019f + 0.036f * inside
        // The shoulder ends are buried in the hub and rim.
        var prev = section(hub - 0.0025f, width * 1.72f)
        for (next in listOf(
            section(hub + 0.15f * span, width * 1.13f),
            section(inside - 0.13f * span, width * 0.94f),
            section(inside + 0.0015f, width * 1.47f),
        )) {
            for (i in prev.indices) {
                val j = (i + 1) % prev.size
                quad(prev[i], next[i], next[j], prev[j])
            }
            prev = next
        }
    }

    private fun polar(r: Float, a: Float, z: Float) = V3(-r * sin(a), r * cos(a), z)
}
