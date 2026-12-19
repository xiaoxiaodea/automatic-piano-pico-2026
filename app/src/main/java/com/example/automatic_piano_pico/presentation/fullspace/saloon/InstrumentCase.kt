package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Joinery and fixed ornament in each instrument's own frame. The backboard carries
 * the bearings. All the chasing stays behind the moving wheels or outside their sweep.
 */
internal class InstrumentCase(private val bank: BandClockwork, private val meshes: MeshSet) {
    private val wood = meshes.of(SaloonMaterial.VENEER)
    private val turned = meshes.of(SaloonMaterial.VENEER_TURNED)
    private val ebony = meshes.of(SaloonMaterial.EBONY_TRIM)
    private val enamel = meshes.of(SaloonMaterial.PETROL_ENAMEL)
    private val gold = meshes.of(SaloonMaterial.BRASS)
    private val bronze = meshes.of(SaloonMaterial.CAST_GOLD)
    private val copper = meshes.of(SaloonMaterial.COPPER)
    private val gunmetal = meshes.of(SaloonMaterial.IRON)
    private val steel = meshes.of(SaloonMaterial.BLUED_STEEL)
    private val face = Rot3.aboutX(90f)
    private val drum = bank === BandClockwork.DRUMS
    private val p = bank.centre.pivot
    private val z = p.z
    private val base = z - 0.039f
    private val mid = (bank.bounds.left + bank.bounds.right) / 2f

    fun build() {
        joinery()
        CaseMarquetry(meshes, base).build(bank)
        if (drum) wings() else arcade()
        pocket(bank.satellites)
        dial()
        for (rotor in bank.rotors) bearing(rotor)
    }

    private fun joinery() {
        val (left, right, floor, top) = bank.bounds
        val width = right - left
        val height = top - floor
        val depth = if (drum) 0.066f else 0.108f
        val y = (floor + top) / 2f
        wood.roundedBox(V3(mid, y, base - 0.012f), V3(width, height, 0.024f), 0.004f, 1, grain = GrainAxis.X)
        for (edge in listOf(top, floor)) {
            val inward = if (edge == top) -1f else 1f
            val front = z + 0.006f
            wood.roundedBox(V3(mid, edge, front - depth / 2f), V3(width + 0.070f, 0.032f, depth), 0.006f, 2, grain = GrainAxis.X)
            ebony.roundedBox(V3(mid, edge + inward * 0.019f, z - 0.004f),
                V3(width + 0.046f, 0.012f, 0.025f), 0.003f, 1)
            bronze.roundedBox(V3(mid, edge + inward * 0.004f, front),
                V3(width + 0.060f, 0.0035f, 0.003f), 0.0012f, 1)
            for (x in listOf(left, right)) {
                bronze.roundedBox(V3(x, edge, front + 0.001f), V3(0.045f, 0.030f, 0.007f), 0.003f, 1)
                stud(V3(x, edge, front + 0.004f), 0.0065f)
            }
        }
        for (x in listOf(left, right)) {
            val c = V3(x, floor + 0.016f, z - 0.014f)
            val h = height - 0.032f
            turned.lathe(c, listOf(
                0.027f to 0f, 0.027f to 0.018f, 0.020f to 0.024f, 0.019f to 0.034f,
                0.023f to 0.040f, 0.019f to 0.052f, 0.0155f to h - 0.050f,
                0.023f to h - 0.039f, 0.019f to h - 0.025f, 0.027f to h - 0.016f, 0.027f to h,
            ), 20)
            for (dy in listOf(0.014f, h - 0.023f)) {
                bronze.lathe(c + V3(0f, dy, 0f), listOf(0.028f to 0f, 0.028f to 0.006f, 0.024f to 0.009f), 20)
            }
        }
    }

    /** Milled ring with a long sloping inner return, and a narrow polished outer edge. */
    private fun rim(m: MeshBuilder, center: V3, radius: Float, width: Float, rise: Float, n: Int = 88) {
        val inner = radius - width
        m.lathe(center, listOf(
            inner to 0f, radius to 0f, radius to rise * 0.58f, radius - width * 0.22f to rise,
            inner + width * 0.46f to rise, inner to rise * 0.40f, inner to 0f,
        ), n, face, capBottom = false, capTop = false)
    }

    private fun dial() {
        val r = bank.bezelRadius
        val c = p.copy(z = base)
        val front = z - 0.006f
        // The deep well isolates the silhouette from all the tubes and straps behind.
        ebony.lathe(c, listOf(r + 0.005f to 0f, r + 0.004f to 0.012f), 88, face)
        enamel.lathe(c, listOf(r - 0.007f to 0.012f, r - 0.007f to 0.016f), 88, face)
        rim(wood, c + V3(0f, 0f, 0.009f), r + 0.005f, 0.018f, 0.025f)
        rim(bronze, c + V3(0f, 0f, 0.013f), r - 0.002f, 0.013f, 0.022f)
        rim(gold, p.copy(z = front + 0.001f), r - 0.004f, 0.004f, 0.003f)
        val field = p.copy(z = front - 0.005f)
        rim(enamel, field, r - 0.010f, r - bank.centre.outside - 0.015f, 0.005f)
        rim(bronze, field.copy(z = front), bank.centre.outside + 0.008f, 0.003f, 0.002f)
    }

    private fun stud(c: V3, r: Float) {
        gunmetal.lathe(c, listOf(r to 0f, r to 0.0015f), 12, face)
        gold.lathe(c, listOf(r * 0.65f to 0.0015f, r * 0.52f to 0.003f), 8, face)
    }

    /** The convex envelope of all three tooth circles makes a single bearing plate.
     * The narrowest clearance includes the bead width and the chord error of each arc.
     */
    private fun pocket(wheels: List<BandClockwork.Rotor>) {
        val depth = base + 0.009f
        val circles = wheels.flatMap { rotor ->
            val c = rotor.pivot.copy(z = depth)
            (0 until 48).map {
                val a = 2f * PI.toFloat() * it / 48f
                c + V3(cos(a), sin(a), 0f) * (rotor.outside + 0.012f)
            }
        }.sortedWith(compareBy({ it.x }, { it.y }))
        fun half(points: List<V3>): List<V3> {
            val hull = mutableListOf<V3>()
            for (point in points) {
                while (hull.size > 1) {
                    val a = hull.last() - hull[hull.lastIndex - 1]
                    val b = point - hull.last()
                    if (a.x * b.y > a.y * b.x) break
                    hull.removeAt(hull.lastIndex)
                }
                hull += point
            }
            return hull
        }
        val path = half(circles).dropLast(1) + half(circles.asReversed())
        val middle = wheels[1].pivot.copy(z = depth)
        for (i in 1..path.lastIndex) gunmetal.tri(middle, path[i - 1], path[i])
        chase(ebony, path, 0.015f)
        chase(bronze, path.map { it.copy(z = it.z + 0.004f) }, 0.0035f)
        // The two plate fasteners sit in the open wedge above the centre pinion.
        for (dx in listOf(-0.018f, 0.018f)) {
            val seat = middle + V3(dx, wheels[1].outside + 0.022f, 0f)
            stud(seat, 0.0075f)
            gunmetal.roundedBox(seat.copy(z = seat.z + 0.0032f), V3(0.0065f, 0.0012f, 0.0006f),
                rotation = Rot3.aboutZ(if (dx > 0f) 23f else -41f))
        }
    }

    private fun bearing(rotor: BandClockwork.Rotor) {
        val c = rotor.pivot
        val main = rotor === bank.centre
        val r = if (main) 0.012f + rotor.wheel.radius * 0.13f else 0.014f
        if (!main) {
            // A shallow socket lets the satellite gears cast a thin shadow on the enamel.
            val socket = c.copy(z = base + 0.0095f)
            ebony.lathe(socket, listOf(
                rotor.outside - 0.010f to 0f, rotor.outside - 0.011f to 0.004f,
            ), 40, face)
            rim(copper, socket.copy(z = base + 0.012f), r * 1.57f, 0.004f, 0.005f, 28)
        }
        gunmetal.lathe(c, listOf(0.0078f to -0.030f, 0.0078f to 0.016f), 16, face)
        val hub = c.copy(z = z + 0.012f)
        steel.lathe(hub, listOf(r to 0f, r to 0.004f, r * 0.83f to 0.007f), 28, face)
        if (main) {
            rim(gold, hub.copy(z = hub.z + 0.005f), r * 0.95f, 0.0045f, 0.003f, 40)
            gold.lathe(hub, listOf(r * 0.57f to 0.007f, r * 0.55f to 0.014f, r * 0.46f to 0.016f), 24, face)
            enamel.lathe(hub, listOf(r * 0.39f to 0.016f, r * 0.34f to 0.019f,
                r * 0.22f to 0.0215f, r * 0.08f to 0.022f), 20, face)
        } else {
            gold.lathe(hub, listOf(0.0085f to 0.007f, 0.0075f to 0.010f), 12, face)
            gunmetal.roundedBox(c.copy(z = z + 0.0222f), V3(0.009f, 0.0015f, 0.0006f), rotation = Rot3.aboutZ(38f))
        }
    }

    /** A swept bead with two facets. Its widths are measured across the curve. */
    private fun chase(m: MeshBuilder, path: List<V3>, width: Float, taper: Boolean = false) {
        fun rail(i: Int): List<V3> {
            val v = path[i]
            val t = (path[minOf(i + 1, path.lastIndex)] - path[maxOf(i - 1, 0)]).normalized()
            val w = if (taper) width * (0.15f + 0.85f * sin(PI.toFloat() * i / path.lastIndex)) else width
            val n = V3(-t.y, t.x, 0f) * (w / 2f)
            return listOf(v - n, v + V3(0f, 0f, w * 0.30f), v + n)
        }
        var prev = rail(0)
        for (i in 1..path.lastIndex) {
            val next = rail(i)
            for (j in 0..1) m.quad(prev[j], next[j], next[j + 1], prev[j + 1])
            prev = next
        }
    }

    private fun curve(a: V3, b: V3, c: V3, d: V3) = (0..28).map { i ->
        val t = i / 28f
        val u = 1f - t
        a * (u * u * u) + b * (3f * u * u * t) + c * (3f * u * t * t) + d * (t * t * t)
    }

    /** One sweeping enamel panel on the bass side and a short, tightly wound
     * scroll on the treble side. Only the large dial is shared between them.
     */
    private fun wings() {
        fun v(x: Float, y: Float) = V3(x, y, base + 0.007f)
        val upper = (0..44).map {
            val t = it / 44f
            v(-0.551f + t * 0.746f, 0.190f + 0.188f * sin(PI.toFloat() * 0.72f * t))
        }
        val lower = (0..44).map {
            val t = it / 44f
            v(-0.551f + t * 0.746f, 0.173f - 0.103f * sin(PI.toFloat() * 0.82f * t))
        }
        enamel.frontPanel(lower, upper)
        for (i in 1..upper.lastIndex) {
            val l = lower[i - 1]
            val r = lower[i]
            val a = upper[i - 1]
            val b = upper[i]
            val down = V3(0f, 0f, -0.007f)
            bronze.quad(a, b, b + down, a + down)
            bronze.quad(r, l, l + down, r + down)
        }
        for ((path, sign) in listOf(upper to 1, lower to -1)) {
            chase(bronze, path, 0.009f)
            chase(gold, path.map { it + V3(0f, sign * 0.009f, 0f) }, 0.0025f)
        }
        val tip = v(-0.551f, 0.181f)
        stud(tip, 0.011f)

        // A logarithmic spiral wrapping the small independent wheel. Every
        // quarter turn increases its radius by phi. Meet the top rail tangentially.
        val finial = bank.rotors.last()
        val center = finial.pivot.copy(z = base + 0.004f)
        val arc = (0..48).map {
            val degrees = it * 153f / 48f
            val angle = Math.toRadians((degrees - 46f).toDouble()).toFloat()
            val r = 0.068f * Math.pow(BandClockwork.PHI.toDouble(), degrees / 90.0).toFloat()
            center + V3(cos(angle) * r, sin(angle) * r, 0f)
        }
        val scroll = arc + curve(arc.last(), v(0.487f, 0.347f), v(0.416f, 0.322f), v(0.360f, 0.307f)).drop(1)
        chase(ebony, scroll, 0.028f)
        chase(gold, scroll.map { it + V3(0f, 0f, 0.008f) }, 0.006f)
        stud(arc.first().copy(z = base + 0.012f), 0.009f)
        val tail = curve(v(0.357f, 0.109f), v(0.482f, 0.109f), v(0.579f, 0.050f), v(0.685f, 0.136f))
        chase(bronze, tail, 0.013f, taper = true)
        rim(bronze, center, finial.outside + 0.010f, 0.004f, 0.007f, 52)
    }

    /** One descending rank on the long side of the flywheel, like the resonators above. */
    private fun arcade() {
        fun v(x: Float, y: Float, offset: Float = 0f) = V3(x, y, base + offset)
        val sill = 0.367f
        fun pipeHeight(t: Float) = 0.253f * Math.pow(BandClockwork.LONG.toDouble(), t * 1.65).toFloat()
        val crown = (0..28).map {
            val t = -0.054f + it * 1.108f / 28
            v(0.151f + t * 0.306f, sill + pipeHeight(t) + 0.020f, 0.007f)
        }
        for (i in 1..crown.lastIndex) {
            val a = crown[i - 1]
            val b = crown[i]
            ebony.quad(a.copy(y = sill), b.copy(y = sill), b, a)
        }
        for (i in 0..9) {
            val t = i / 9f
            val x = 0.151f + i * 0.034f
            val height = pipeHeight(t)
            val foot = v(x, sill, 0.0235f)
            val r = 0.0155f - t * 0.003f
            val lip = 0.052f + t * 0.017f
            bronze.lathe(foot, listOf(
                0.006f to 0f, r to lip - 0.006f, r to lip + 0.002f,
                r to height - 0.012f, r + 0.001f to height - 0.009f, r + 0.001f to height,
            ), 16)
            for (h in listOf(lip, height - 0.009f)) {
                gold.lathe(foot, listOf(r + 0.0008f to h - 0.004f, r + 0.0016f to h - 0.0025f,
                    r + 0.0016f to h, r to h + 0.001f), 16, capBottom = false, capTop = false)
            }
            val at = foot + V3(0f, lip + 0.006f, r * 0.94f)
            gunmetal.roundedBox(at, V3(r * 1.27f, 0.009f, 0.003f), 0.001f, 1)
            gold.tri(at + V3(-0.64f * r, 0.004f, 0.002f), at + V3(0.64f * r, 0.004f, 0.002f),
                at + V3(0f, 0.021f, r * 0.07f))
        }
        // A mitred return roots the curved moulding in the soundboard.
        val front = crown.map { it + V3(0f, 0f, 0.029f) }
        for (i in 1..crown.lastIndex) {
            wood.quad(crown[i], crown[i - 1], front[i - 1], front[i])
        }
        chase(ebony, front, 0.018f)
        chase(gold, front.map { it + V3(0f, 0f, 0.005f) }, 0.0035f)
        for (point in listOf(front.first(), front.last())) stud(point, 0.006f)
        wood.roundedBox(v(0.304f, sill, 0.017f), V3(0.359f, 0.028f, 0.052f), 0.005f, 1)
        bronze.roundedBox(v(0.304f, sill + 0.002f, 0.043f), V3(0.351f, 0.004f, 0.002f))
        // This single arch rises from the lyre on the left and dies into the rim.
        val spring = v(-0.438f, 0.205f, 0.006f)
        val arc = curve(spring, v(-0.443f, 0.499f), v(-0.399f, 0.618f), v(-0.216f, 0.642f))
        chase(ebony, arc, 0.030f)
        chase(bronze, arc.map { it + V3(0f, 0f, 0.009f) }, 0.0055f)
        stud(spring + V3(0f, 0f, 0.009f), 0.012f)
        val sweep = curve(spring, v(-0.351f, 0.052f), v(-0.22f, 0.073f), v(-0.072f, 0.158f))
        chase(bronze, sweep, 0.009f, taper = true)
        lyre()
    }

    /** A small chased lyre in the spandrel below the flywheel. */
    private fun lyre() {
        val foot = V3(-0.256f, 0.114f, base + 0.010f)
        for (side in listOf(-1, 1)) {
            val arm = (0..24).map { i ->
                val t = i / 24f
                val x = 0.048f * sin(t * PI.toFloat() * 0.67f) + 0.012f * sin(t * PI.toFloat() * 2.36f)
                foot + V3(x * side, 0.085f * (1f - cos(t * PI.toFloat() * 0.51f)), 0f)
            }
            chase(gold, arm, 0.011f)
            stud(arm.last(), 0.008f)
            val vine = (0..18).map { i ->
                val t = i / 18f
                foot + V3(side * (0.008f + t * 0.132f), 0.028f * t + 0.007f * sin(t * 2f * PI.toFloat()), 0f)
            }
            chase(bronze, vine, 0.006f, true)
        }
        for (i in -2..2) {
            val low = i * i * 0.00075f
            gold.roundedBox(foot + V3(i * 0.010f, (0.073f + low) / 2f, 0f),
                V3(0.0023f, 0.073f - low, 0.0016f))
        }
        bronze.roundedBox(foot + V3(0f, 0.073f, 0f), V3(0.103f, 0.005f, 0.004f), 0.0015f, 1)
    }
}
