package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/** Shallow, two-tone marquetry cut into the stationary veneer panels. Dimensions in metres. */
internal class CaseMarquetry(meshes: MeshSet, private val surface: Float) {
    private val line = meshes.of(SaloonMaterial.CAST_GOLD)
    private val dark = meshes.of(SaloonMaterial.EBONY_TRIM)
    private val light = meshes.of(SaloonMaterial.MAPLE)
    private val shade = meshes.of(SaloonMaterial.SPRUCE)

    fun build(bank: BandClockwork) {
        val (left, right, bottom, top) = bank.bounds
        val x0 = left + 0.037f
        val x1 = right - 0.037f
        val y0 = bottom + 0.035f
        val y1 = top - 0.035f
        // The long sprays start at the two outer corners of the ensemble. Smaller fans stop
        // short of the scroll, lyre and pipes. Keep the centre of the field unbroken.
        frame(x0, y0, x1, y1)
        if (bank === BandClockwork.DRUMS) {
            spray(x0, y1, 0.321f, -0.157f)
            spray(x0, y0, 0.208f, 0.094f)
            spray(x1, y1, -0.159f, -0.164f)
            spray(x1, y0, -0.130f, 0.092f)
        } else {
            spray(x1, y1, -0.287f, -0.127f)
            spray(x0, y1, 0.203f, -0.206f)
            spray(x0, y0, 0.134f, 0.096f)
            spray(x1, y0, -0.091f, 0.093f)
        }
    }

    /** A brass hairline between ebony fillets, mitred at each corner. */
    private fun frame(left: Float, bottom: Float, right: Float, top: Float) {
        fun loop(inset: Float, height: Float): List<V3> {
            val r = 0.014f - inset
            val l = left + inset
            val b = bottom + inset
            val t = top - inset
            val rightX = right - inset
            fun v(x: Float, y: Float) = V3(x, y, surface + height)
            return listOf(v(l + r, b), v(rightX - r, b), v(rightX, b + r), v(rightX, t - r),
                v(rightX - r, t), v(l + r, t), v(l, t - r), v(l, b + r))
        }
        val outer = loop(-0.004f, 0.0004f)
        val inner = loop(0.004f, 0.0004f)
        val a = loop(-0.00125f, 0.0016f)
        val b = loop(0.00125f, 0.0016f)
        for (i in outer.indices) {
            val j = (i + 1) % outer.size
            dark.quad(outer[i], outer[j], a[j], a[i])
            line.quad(a[i], a[j], b[j], b[i])
            dark.quad(b[i], b[j], inner[j], inner[i])
        }
    }

    /** Signed spans turn one fan of hand-cut leaves into four different corner pieces. */
    private fun spray(x: Float, y: Float, width: Float, height: Float) {
        val dx0 = 0.015f * sign(width)
        val dy0 = 0.015f * sign(height)
        val root = V3(x + dx0, y + dy0, surface + 0.0012f)
        fun v(u: Float, t: Float) = root + V3(u * (width - dx0), t * (height - dy0), 0f)
        val size = min(1f, min(abs(width), abs(height)) / 0.17f)
        fun leaf(bend: V3, end: V3, halfWidth: Float) {
            // Adjacent pieces meet on a raised centre vein. A dark cut outlines both edges.
            val steps = 12
            fun section(i: Int): List<V3> {
                val t = i.toFloat() / steps
                val u = 1f - t
                val p = root * (u * u) + bend * (2f * t * u) + end * (t * t)
                val d = (bend - root) * u + (end - bend) * t
                val n = V3(-d.y, d.x, 0f).normalized()
                val w = halfWidth * size * (0.015f + sin(PI.toFloat() * t) * (0.46f + t))
                val edge = n * (w * 1.29f)
                return listOf(p - edge, p - n * w, p + V3(0f, 0f, 0.0016f * w / halfWidth),
                    p + n * w, p + edge)
            }
            var a = section(0)
            for (i in 1..steps) {
                val b = section(i)
                dark.quad(a[0], b[0], b[1], a[1])
                shade.quad(a[1], b[1], b[2], a[2])
                light.quad(a[2], b[2], b[3], a[3])
                dark.quad(a[3], b[3], b[4], a[4])
                a = b
            }
        }
        leaf(v(0.33f, 0.09f), v(0.97f, 0.022f), 0.0047f)
        leaf(v(0.31f, 0.19f), v(0.63f, 0.152f), 0.0068f)
        leaf(v(0.21f, 0.24f), v(0.385f, 0.389f), 0.009f)
        leaf(v(0.19f, 0.31f), v(0.152f, 0.63f), 0.0068f)
        leaf(v(0.09f, 0.33f), v(0.022f, 0.97f), 0.0047f)
        val c = root.copy(z = surface + 0.003f)
        val dx = V3(0.0075f, 0f, 0f)
        val dy = V3(0f, 0.0075f, 0f)
        line.quad(c - dx, c - dy, c + dx, c + dy)
    }
}
