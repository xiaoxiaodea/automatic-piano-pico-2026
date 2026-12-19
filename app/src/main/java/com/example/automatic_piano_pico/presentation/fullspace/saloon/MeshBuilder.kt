package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Small immutable vector used while building static meshes off the main thread. */
data class V3(
    val x: Float,
    val y: Float,
    val z: Float,
) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)

    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)

    operator fun times(s: Float) = V3(x * s, y * s, z * s)

    fun length(): Float = sqrt(x * x + y * y + z * z)

    fun normalized(): V3 {
        val l = length()
        return if (l < 1e-9f) this else V3(x / l, y / l, z / l)
    }

    companion object {
        val ZERO = V3(0f, 0f, 0f)
    }
}

/** Row-major 3×3 rotation. */
class Rot3 private constructor(private val m: FloatArray) {
    fun apply(v: V3): V3 =
        V3(
            m[0] * v.x + m[1] * v.y + m[2] * v.z,
            m[3] * v.x + m[4] * v.y + m[5] * v.z,
            m[6] * v.x + m[7] * v.y + m[8] * v.z,
        )

    operator fun times(o: Rot3): Rot3 {
        val r = FloatArray(9)
        for (row in 0 until 3) {
            for (col in 0 until 3) {
                r[row * 3 + col] =
                    m[row * 3] * o.m[col] + m[row * 3 + 1] * o.m[3 + col] + m[row * 3 + 2] * o.m[6 + col]
            }
        }
        return Rot3(r)
    }

    companion object {
        val IDENTITY = Rot3(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f))

        fun aboutX(degrees: Float): Rot3 {
            val a = degrees * PI.toFloat() / 180f
            val c = cos(a)
            val s = sin(a)
            return Rot3(floatArrayOf(1f, 0f, 0f, 0f, c, -s, 0f, s, c))
        }

        fun aboutY(degrees: Float): Rot3 {
            val a = degrees * PI.toFloat() / 180f
            val c = cos(a)
            val s = sin(a)
            return Rot3(floatArrayOf(c, 0f, s, 0f, 1f, 0f, -s, 0f, c))
        }

        fun aboutZ(degrees: Float): Rot3 {
            val a = degrees * PI.toFloat() / 180f
            val c = cos(a)
            val s = sin(a)
            return Rot3(floatArrayOf(c, -s, 0f, s, c, 0f, 0f, 0f, 1f))
        }
    }
}

/** Which local axis the texture U coordinate (the wood grain) follows on a box. */
enum class GrainAxis { LONGEST, X, Y, Z }

/**
 * Accumulates triangles for one material into flat arrays.
 *
 * Geometry is authored in metres. UVs are planar and measured in metres divided by
 * [uvTileMeters], so a repeating texture keeps a constant physical scale on every part — boards of
 * different lengths show the same grain size instead of a stretched image. Triangles are wound
 * counter-clockwise when seen from outside, with explicit outward normals.
 */
/** One elliptical cross-section of a light volume: its centre, semi-axes and brightness (0..1). */
class VolumeRing(
    val center: V3,
    val a: V3,
    val b: V3,
    val brightness: Float,
)

class MeshBuilder(
    private val uvTileMeters: Float = 1f,
    /** Tile size across the grain (texture V), for scans that are not square. */
    private val uvTileV: Float = uvTileMeters,
) {
    private var positions = FloatArray(3 * 1024)
    private var normals = FloatArray(3 * 1024)
    private var tangents = FloatArray(3 * 1024)
    private var uvs = FloatArray(2 * 1024)
    private var indices = IntArray(1536)
    var vertexCount = 0
        private set
    var indexCount = 0
        private set

    /**
     * First vertex of every patch: one face grid of a box, one lathe surface or cap, one quad or
     * triangle. A patch is a flat, non-overlapping chart in its own UV (metres = uv × tile), and
     * its triangles only use its own vertices, which is what the lightmap layout relies on.
     */
    // Only the display mesh uses these substitutions. The source charts and the
    // offline bake must agree exactly, including the vertex count of each bevel.
    private val displayPatches = HashMap<Int, DisplayPatch>()

    private class DisplayPatch(
        val corners: IntArray,
        val triangles: IntArray,
        val face: V3? = null,
        val inset: Float = 0f,
    )

    /**
     * Compact the selected rings and face grids before creating any SDK objects.
     * Chart numbers, UVs, winding, and vertices on the lathe seam are preserved.
     * A flat substitute uses the box's actual extent, not the inset corner of
     * the bevel. This matters for the thin hammer boards and the ivory seams.
     */
    internal fun displayMesh(): MeshBuilder {
        if (displayPatches.isEmpty()) return this
        val out = MeshBuilder(uvTileMeters, uvTileV)
        var cursor = 0
        for (patch in 0 until patchCount) {
            val range = patchRange(patch)
            val draw = displayPatches[patch]
            val base = out.vertexCount
            out.beginPatch()
            fun copy(v: Int) {
                val i = v * 3
                val position = V3(positions[i], positions[i + 1], positions[i + 2])
                val normal = V3(normals[i], normals[i + 1], normals[i + 2])
                val tangent = V3(tangents[i], tangents[i + 1], tangents[i + 2])
                val corner = if (draw?.face == null) position else position + normal * draw.inset
                out.vertex(corner, draw?.face ?: normal, tangent, uvs[2 * v], uvs[2 * v + 1])
            }
            if (draw == null) {
                for (v in range) copy(v)
            } else {
                for (v in draw.corners) copy(range.first + v)
                for (v in draw.triangles) out.pushIndex(base + v)
            }
            while (cursor < indexCount && indices[cursor] in range) {
                if (draw == null) out.pushIndex(base + indices[cursor] - range.first)
                cursor++
            }
        }
        check(cursor == indexCount && out.patchCount == patchCount)
        return out
    }

    private fun appendPatches(other: MeshBuilder, offset: Int, rotation: Rot3) {
        for (p in 0 until other.patchCount) {
            beginPatch(other.patchStarts[p] + offset)
            val draw = other.displayPatches[p] ?: continue
            displayPatches[patchCount - 1] = if (draw.face == null || rotation == Rot3.IDENTITY) draw else
                DisplayPatch(draw.corners, draw.triangles, rotation.apply(draw.face), draw.inset)
        }
    }

    private var patchStarts = IntArray(64)
    var patchCount = 0
        private set

    val isEmpty: Boolean
        get() = indexCount == 0

    /** Size in metres of one texture repeat along U and V. */
    val tileU: Float
        get() = uvTileMeters
    val tileV: Float
        get() = uvTileV

    /** Vertex range of patch [p]. */
    fun patchRange(p: Int): IntRange {
        val end = if (p + 1 < patchCount) patchStarts[p + 1] else vertexCount
        return patchStarts[p] until end
    }

    private fun beginPatch(start: Int = vertexCount) {
        if (patchCount > 0 && patchStarts[patchCount - 1] == start) return
        if (patchCount == patchStarts.size) patchStarts = patchStarts.copyOf(patchStarts.size * 2)
        patchStarts[patchCount++] = start
    }

    /**
     * Box with rounded edges of [radius]; [steps] arc segments per rounded edge. Rounded edges
     * catch highlights the way real mouldings do, which is most of what makes simple parts read as
     * crafted objects instead of placeholders.
     */
    fun roundedBox(
        center: V3,
        size: V3,
        radius: Float = 0f,
        steps: Int = 2,
        rotation: Rot3 = Rot3.IDENTITY,
        grain: GrainAxis = GrainAxis.LONGEST,
    ) {
        val h = V3(size.x / 2f, size.y / 2f, size.z / 2f)
        val r = max(0f, min(radius, min(h.x, min(h.y, h.z)) * 0.999f))
        val segments = if (r <= 0f) 0 else max(1, steps)
        val xs = axisStops(h.x, r, segments)
        val ys = axisStops(h.y, r, segments)
        val zs = axisStops(h.z, r, segments)
        val grainAxis =
            when (grain) {
                GrainAxis.LONGEST ->
                    when {
                        size.x >= size.y && size.x >= size.z -> GrainAxis.X
                        size.z >= size.y -> GrainAxis.Z
                        else -> GrainAxis.Y
                    }
                else -> grain
            }
        // Each face: normal axis, sign, then (A, B) with A × B = outward normal.
        face(Axis.X, +1, Axis.Y, ys, Axis.Z, zs, h, r, center, rotation, grainAxis)
        face(Axis.X, -1, Axis.Z, zs, Axis.Y, ys, h, r, center, rotation, grainAxis)
        face(Axis.Y, +1, Axis.Z, zs, Axis.X, xs, h, r, center, rotation, grainAxis)
        face(Axis.Y, -1, Axis.X, xs, Axis.Z, zs, h, r, center, rotation, grainAxis)
        face(Axis.Z, +1, Axis.X, xs, Axis.Y, ys, h, r, center, rotation, grainAxis)
        face(Axis.Z, -1, Axis.Y, ys, Axis.X, xs, h, r, center, rotation, grainAxis)
    }

    /**
     * Surface of revolution around the local +Y axis through [base]. [profile] lists
     * (radius, height) pairs from bottom to top; closed with flat caps when the end radius is not
     * zero. Used for turned legs, spindles, bottles, lamp parts and spools.
     */
    fun lathe(
        base: V3,
        profile: List<Pair<Float, Float>>,
        segments: Int = 24,
        rotation: Rot3 = Rot3.IDENTITY,
        capBottom: Boolean = true,
        capTop: Boolean = true,
    ) {
        require(profile.size >= 2)
        val n = profile.size
        // Smooth profile normals in the (r, y) plane.
        val pn = Array(n) { i ->
            val prev = profile[max(0, i - 1)]
            val next = profile[min(n - 1, i + 1)]
            val dr = next.first - prev.first
            val dy = next.second - prev.second
            val l = sqrt(dr * dr + dy * dy).coerceAtLeast(1e-9f)
            floatArrayOf(dy / l, -dr / l)
        }
        var arc = 0f
        val vAt = FloatArray(n)
        for (i in 1 until n) {
            val dr = profile[i].first - profile[i - 1].first
            val dy = profile[i].second - profile[i - 1].second
            arc += sqrt(dr * dr + dy * dy)
            vAt[i] = arc
        }
        beginPatch()
        val start = vertexCount
        val maxRadius = profile.maxOf { it.first }
        for (s in 0..segments) {
            val a = 2f * PI.toFloat() * s / segments
            val ca = cos(a)
            val sa = sin(a)
            for (i in 0 until n) {
                val (radius, y) = profile[i]
                val local = V3(radius * ca, y, radius * sa)
                val normal = V3(pn[i][0] * ca, pn[i][1], pn[i][0] * sa)
                val tangent = V3(-sa, 0f, ca)
                vertex(
                    base + rotation.apply(local),
                    rotation.apply(normal).normalized(),
                    rotation.apply(tangent),
                    (a * maxRadius) / uvTileMeters,
                    vAt[i] / uvTileV,
                )
            }
        }
        // A common stride for body and caps prevents cracks. Preserve the
        // original divisions wherever the radial error would exceed 0.8 mm.
        val stride = if (segments >= 10 && segments % 2 == 0 &&
            maxRadius * (1.0 - cos(2.0 * PI / segments)) <= 0.0008
        ) 2 else 1
        if (stride > 1) {
            val slices = segments / stride
            val corners = IntArray((slices + 1) * n) { it / n * stride * n + it % n }
            val faces = IntArray(slices * (n - 1) * 6)
            var k = 0
            for (slice in 0 until slices) for (j in 0 until n - 1) {
                val a = slice * n + j
                val b = a + n
                if (profile[j + 1].first > 0f) {
                    faces[k++] = a
                    faces[k++] = a + 1
                    faces[k++] = b + 1
                }
                if (profile[j].first > 0f) {
                    faces[k++] = a
                    faces[k++] = b + 1
                    faces[k++] = b
                }
            }
            displayPatches[patchCount - 1] = DisplayPatch(corners, faces.copyOf(k))
        }
        for (s in 0 until segments) {
            for (i in 0 until n - 1) {
                val a = start + s * n + i
                val b = start + (s + 1) * n + i
                // Seen from outside (+radial), (s,i) → (s,i+1) → (s+1,i+1) is counter-clockwise.
                triangle(a, a + 1, b + 1)
                triangle(a, b + 1, b)
            }
        }
        if (capBottom && profile.first().first > 1e-5f) {
            cap(base, profile.first(), segments, rotation, up = false, stride = stride)
        }
        if (capTop && profile.last().first > 1e-5f) {
            cap(base, profile.last(), segments, rotation, up = true, stride = stride)
        }
    }

    /** Join two left-to-right edges into one front-facing XY chart with continuous grain. */
    fun frontPanel(lower: List<V3>, upper: List<V3>) {
        require(lower.size >= 2 && lower.size == upper.size)
        val front = V3(0f, 0f, 1f)
        val across = V3(1f, 0f, 0f)
        beginPatch()
        for (i in lower.indices) {
            val a = lower[i]
            val b = upper[i]
            require(a.x == b.x && a.y < b.y && a.z == b.z && a.z == lower.first().z)
            require(i == 0 || a.x > lower[i - 1].x)
            val k = vertexCount
            vertex(a, front, across, a.x / tileU, a.y / tileV)
            vertex(b, front, across, b.x / tileU, b.y / tileV)
            if (i > 0) {
                triangle(k - 2, k, k + 1)
                triangle(k - 2, k + 1, k - 1)
            }
        }
    }

    /**
     * One flat quad a → b → c → d, counter-clockwise when seen from the side its normal faces.
     * Materials render both faces, so it is used for thin skins such as bellows leather.
     */
    fun quad(
        a: V3,
        b: V3,
        c: V3,
        d: V3,
    ) {
        val e1 = b - a
        val e2 = d - a
        val normal =
            V3(e1.y * e2.z - e1.z * e2.y, e1.z * e2.x - e1.x * e2.z, e1.x * e2.y - e1.y * e2.x).normalized()
        val tangent = e1.normalized()
        val bitangent =
            V3(
                normal.y * tangent.z - normal.z * tangent.y,
                normal.z * tangent.x - normal.x * tangent.z,
                normal.x * tangent.y - normal.y * tangent.x,
            )
        beginPatch()
        val start = vertexCount
        for (p in arrayOf(a, b, c, d)) {
            val u = p.x * tangent.x + p.y * tangent.y + p.z * tangent.z
            val v = p.x * bitangent.x + p.y * bitangent.y + p.z * bitangent.z
            vertex(p, normal, tangent, u / uvTileMeters, v / uvTileV)
        }
        triangle(start, start + 1, start + 2)
        triangle(start, start + 2, start + 3)
    }

    /**
     * A flat quad a → b → c → d (counter-clockwise from the side its normal faces) with explicit
     * texture coordinates, eight floats (u, v) for a, b, c, d: for pictures and beams that map one
     * image across the whole quad. v counts up from the image's bottom row, as the runtime samples.
     */
    fun quadUv(
        a: V3,
        b: V3,
        c: V3,
        d: V3,
        uv: FloatArray,
    ) {
        require(uv.size == 8)
        val e1 = b - a
        val e2 = d - a
        val normal = V3(e1.y * e2.z - e1.z * e2.y, e1.z * e2.x - e1.x * e2.z, e1.x * e2.y - e1.y * e2.x).normalized()
        val tangent = e1.normalized()
        beginPatch()
        val start = vertexCount
        arrayOf(a, b, c, d).forEachIndexed { i, p -> vertex(p, normal, tangent, uv[i * 2], uv[i * 2 + 1]) }
        triangle(start, start + 1, start + 2)
        triangle(start, start + 2, start + 3)
    }

    /** Cut only the unused corners of a puff. The texture fades to zero at r=0.45.
     * The inradius leaves a border for filtering. UVs stay in the original unit square.
     */
    internal fun puffSprite() {
        val sides = 12
        val radius = 0.48 / cos(PI / sides)
        val front = V3(0f, 0f, 1f)
        val right = V3(1f, 0f, 0f)
        val start = vertexCount
        beginPatch()
        for (i in 0 until sides) {
            val a = 2.0 * PI * i / sides
            val x = (radius * cos(a)).toFloat()
            val y = (radius * sin(a)).toFloat()
            vertex(V3(x, y, 0f), front, right, x + 0.5f, y + 0.5f)
        }
        for (i in 1 until sides - 1) triangle(start, start + i, start + i + 1)
    }

    /** One flat triangle a → b → c, counter-clockwise when seen from the side its normal faces. */
    fun tri(
        a: V3,
        b: V3,
        c: V3,
    ) {
        val e1 = b - a
        val e2 = c - a
        val normal =
            V3(e1.y * e2.z - e1.z * e2.y, e1.z * e2.x - e1.x * e2.z, e1.x * e2.y - e1.y * e2.x).normalized()
        val tangent = e1.normalized()
        val bitangent =
            V3(
                normal.y * tangent.z - normal.z * tangent.y,
                normal.z * tangent.x - normal.x * tangent.z,
                normal.x * tangent.y - normal.y * tangent.x,
            )
        beginPatch()
        val start = vertexCount
        // Planar UVs in the triangle's own plane, so it is a true flat chart at any orientation.
        for (p in arrayOf(a, b, c)) {
            val u = p.x * tangent.x + p.y * tangent.y + p.z * tangent.z
            val v = p.x * bitangent.x + p.y * bitangent.y + p.z * bitangent.z
            vertex(p, normal, tangent, u / uvTileMeters, v / uvTileV)
        }
        triangle(start, start + 1, start + 2)
    }

    /**
     * Appends another builder's triangles moved rigidly: each point p becomes
     * `to + rotation(p - from)`; normals and tangents turn with it, UVs are kept.
     */
    fun appendTransformed(
        other: MeshBuilder,
        rotation: Rot3,
        from: V3,
        to: V3,
    ) {
        val offset = vertexCount
        appendPatches(other, offset, rotation)
        for (v in 0 until other.vertexCount) {
            val p = V3(other.positions[v * 3], other.positions[v * 3 + 1], other.positions[v * 3 + 2])
            vertex(
                to + rotation.apply(p - from),
                rotation.apply(V3(other.normals[v * 3], other.normals[v * 3 + 1], other.normals[v * 3 + 2])),
                rotation.apply(V3(other.tangents[v * 3], other.tangents[v * 3 + 1], other.tangents[v * 3 + 2])),
                other.uvs[v * 2],
                other.uvs[v * 2 + 1],
            )
        }
        for (i in 0 until other.indexCount) {
            pushIndex(other.indices[i] + offset)
        }
    }

    /**
     * Extrude a convex YZ section in +X. The section walks counter-clockwise as seen from
     * +X. Profiled parts such as chain plates and felt heads need only 4n−4 triangles.
     */
    fun sectionX(center: V3, width: Float, outline: List<Pair<Float, Float>>) {
        fun side(x: Float) = outline.map { (y, z) -> center + V3(x, y, z) }
        val left = side(-width / 2f)
        val right = side(width / 2f)
        for (i in outline.indices) {
            val j = (i + 1) % outline.size
            quad(left[i], left[j], right[j], right[i])
        }
        for (i in 1 until outline.lastIndex) {
            tri(left[0], left[i + 1], left[i])
            tri(right[0], right[i], right[i + 1])
        }
    }

    /** Appends another builder's triangles. */
    fun append(other: MeshBuilder) {
        val offset = vertexCount
        appendPatches(other, offset, Rot3.IDENTITY)
        for (v in 0 until other.vertexCount) {
            vertex(
                V3(other.positions[v * 3], other.positions[v * 3 + 1], other.positions[v * 3 + 2]),
                V3(other.normals[v * 3], other.normals[v * 3 + 1], other.normals[v * 3 + 2]),
                V3(other.tangents[v * 3], other.tangents[v * 3 + 1], other.tangents[v * 3 + 2]),
                other.uvs[v * 2],
                other.uvs[v * 2 + 1],
            )
        }
        for (i in 0 until other.indexCount) {
            pushIndex(other.indices[i] + offset)
        }
    }

    fun positionsArray(): FloatArray = positions.copyOf(vertexCount * 3)

    fun normalsArray(): FloatArray = normals.copyOf(vertexCount * 3)

    fun tangentsArray(): FloatArray = tangents.copyOf(vertexCount * 3)

    fun uvArray(): FloatArray = uvs.copyOf(vertexCount * 2)

    fun indexArray(): IntArray = indices.copyOf(indexCount)

    private enum class Axis { X, Y, Z }

    private fun V3.get(axis: Axis): Float =
        when (axis) {
            Axis.X -> x
            Axis.Y -> y
            Axis.Z -> z
        }

    private fun compose(
        axis1: Axis,
        v1: Float,
        axis2: Axis,
        v2: Float,
        axis3: Axis,
        v3: Float,
    ): V3 {
        var x = 0f
        var y = 0f
        var z = 0f
        fun set(axis: Axis, v: Float) {
            when (axis) {
                Axis.X -> x = v
                Axis.Y -> y = v
                Axis.Z -> z = v
            }
        }
        set(axis1, v1)
        set(axis2, v2)
        set(axis3, v3)
        return V3(x, y, z)
    }

    private fun face(
        normalAxis: Axis,
        sign: Int,
        aAxis: Axis,
        aStops: FloatArray,
        bAxis: Axis,
        bStops: FloatArray,
        h: V3,
        r: Float,
        center: V3,
        rotation: Rot3,
        grainAxis: GrainAxis,
    ) {
        beginPatch()
        val start = vertexCount
        val faceValue = h.get(normalAxis) * sign
        val inner = V3(h.x - r, h.y - r, h.z - r)
        val faceNormal = compose(normalAxis, sign.toFloat(), aAxis, 0f, bAxis, 0f)
        // U follows the grain axis when it lies in this face, otherwise A.
        val grain =
            when (grainAxis) {
                GrainAxis.X -> Axis.X
                GrainAxis.Y -> Axis.Y
                else -> Axis.Z
            }
        val uAxis = if (grain == aAxis || grain == bAxis) grain else aAxis
        val vAxis = if (uAxis == aAxis) bAxis else aAxis
        for (j in bStops.indices) {
            for (i in aStops.indices) {
                val p = compose(normalAxis, faceValue, aAxis, aStops[i], bAxis, bStops[j])
                val clamped =
                    V3(
                        p.x.coerceIn(-inner.x, inner.x),
                        p.y.coerceIn(-inner.y, inner.y),
                        p.z.coerceIn(-inner.z, inner.z),
                    )
                val dir = p - clamped
                val (pos, nrm) =
                    if (r > 0f && dir.length() > 1e-7f) {
                        val n = dir.normalized()
                        (clamped + n * r) to n
                    } else {
                        p to faceNormal
                    }
                val tangentLocal = compose(uAxis, 1f, vAxis, 0f, normalAxis, 0f)
                vertex(
                    center + rotation.apply(pos),
                    rotation.apply(nrm).normalized(),
                    rotation.apply(tangentLocal),
                    (pos.get(uAxis) + center.get(uAxis)) / uvTileMeters,
                    (pos.get(vAxis) + center.get(vAxis)) / uvTileV,
                )
            }
        }
        val na = aStops.size
        val nb = bStops.size
        if (r > 0f && r <= 0.0041f) {
            displayPatches[patchCount - 1] = DisplayPatch(
                intArrayOf(0, na - 1, na * nb - 1, na * (nb - 1)),
                intArrayOf(0, 1, 2, 0, 2, 3),
                rotation.apply(faceNormal),
                r * (sqrt(3f) - 1f),
            )
        } else if (na > 4 && nb > 4) {
            // Keep the bevel and its highlight on the larger mouldings.
            val cols = intArrayOf(0, na / 2 - 1, na / 2, na - 1)
            val rows = intArrayOf(0, nb / 2 - 1, nb / 2, nb - 1)
            val corners = IntArray(16) { rows[it / 4] * na + cols[it % 4] }
            displayPatches[patchCount - 1] = DisplayPatch(corners, BEVEL_INDICES)
        }
        for (j in 0 until bStops.size - 1) {
            for (i in 0 until na - 1) {
                val a = start + j * na + i
                triangle(a, a + 1, a + na + 1)
                triangle(a, a + na + 1, a + na)
            }
        }
    }

    private fun cap(
        base: V3,
        ring: Pair<Float, Float>,
        segments: Int,
        rotation: Rot3,
        up: Boolean,
        stride: Int,
    ) {
        val (radius, y) = ring
        val normal = rotation.apply(V3(0f, if (up) 1f else -1f, 0f))
        val tangent = rotation.apply(V3(1f, 0f, 0f))
        beginPatch()
        val center = vertexCount
        vertex(base + rotation.apply(V3(0f, y, 0f)), normal, tangent, 0f, 0f)
        for (s in 0..segments) {
            val a = 2f * PI.toFloat() * s / segments
            val local = V3(radius * cos(a), y, radius * sin(a))
            vertex(
                base + rotation.apply(local),
                normal,
                tangent,
                local.x / uvTileMeters,
                local.z / uvTileV,
            )
        }
        if (stride > 1) {
            val slices = segments / stride
            val corners = IntArray(slices + 2) { if (it == 0) 0 else 1 + (it - 1) * stride }
            val faces = IntArray(3 * slices)
            for (s in 0 until slices) {
                faces[3 * s + 1] = if (up) s + 2 else s + 1
                faces[3 * s + 2] = if (up) s + 1 else s + 2
            }
            displayPatches[patchCount - 1] = DisplayPatch(corners, faces)
        }
        for (s in 0 until segments) {
            if (up) {
                triangle(center, center + 2 + s, center + 1 + s)
            } else {
                triangle(center, center + 1 + s, center + 2 + s)
            }
        }
    }

    /**
     * A tube of light for the light-volume shader: smooth-shaded elliptical [rings] joined in
     * order, open at both ends. U carries each ring's brightness (the shader multiplies it in),
     * V runs along the tube. Normals point outward, so the shader's facing term is brightest
     * along the middle of the tube and falls to nothing at its silhouette.
     */
    fun lightVolume(
        rings: List<VolumeRing>,
        segments: Int = 32,
    ) {
        require(rings.size >= 2 && segments >= 8)
        beginPatch()
        val start = vertexCount
        fun cross(a: V3, b: V3) = V3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
        fun at(i: Int, c: Float, s: Float) = rings[i].center + rings[i].a * c + rings[i].b * s
        for (i in rings.indices) {
            for (k in 0..segments) {
                val angle = 2.0 * Math.PI * k / segments
                val c = kotlin.math.cos(angle).toFloat()
                val s = kotlin.math.sin(angle).toFloat()
                val p = at(i, c, s)
                val around = rings[i].b * c - rings[i].a * s
                val along = at(minOf(i + 1, rings.lastIndex), c, s) - at(maxOf(i - 1, 0), c, s)
                var n = cross(around, along).normalized()
                val out = p - rings[i].center
                if (n.x * out.x + n.y * out.y + n.z * out.z < 0f) n = n * -1f
                vertex(p, n, along.normalized(), rings[i].brightness, i.toFloat() / rings.lastIndex)
            }
        }
        val row = segments + 1
        for (i in 0 until rings.lastIndex) {
            for (k in 0 until segments) {
                val a = start + i * row + k
                triangle(a, a + row, a + 1)
                triangle(a + 1, a + row, a + row + 1)
            }
        }
    }

    private fun vertex(
        p: V3,
        n: V3,
        t: V3,
        u: Float,
        v: Float,
    ) {
        ensureVertexCapacity()
        val i = vertexCount
        positions[i * 3] = p.x
        positions[i * 3 + 1] = p.y
        positions[i * 3 + 2] = p.z
        normals[i * 3] = n.x
        normals[i * 3 + 1] = n.y
        normals[i * 3 + 2] = n.z
        tangents[i * 3] = t.x
        tangents[i * 3 + 1] = t.y
        tangents[i * 3 + 2] = t.z
        uvs[i * 2] = u
        uvs[i * 2 + 1] = v
        vertexCount += 1
    }

    private fun triangle(
        a: Int,
        b: Int,
        c: Int,
    ) {
        pushIndex(a)
        pushIndex(b)
        pushIndex(c)
    }

    private fun pushIndex(i: Int) {
        if (indexCount == indices.size) indices = indices.copyOf(indices.size * 2)
        indices[indexCount++] = i
    }

    private fun ensureVertexCapacity() {
        if (vertexCount * 3 + 3 > positions.size) {
            val newVertices = positions.size / 3 * 2
            positions = positions.copyOf(newVertices * 3)
            normals = normals.copyOf(newVertices * 3)
            tangents = tangents.copyOf(newVertices * 3)
            uvs = uvs.copyOf(newVertices * 2)
        }
    }

    companion object {
        private val BEVEL_INDICES = IntArray(54).also { result ->
            for (row in 0..2) for (column in 0..2) {
                val a = 4 * row + column
                intArrayOf(a, a + 1, a + 5, a, a + 5, a + 4).copyInto(result, (3 * row + column) * 6)
            }
        }

        /** Coordinates along one axis: flat span plus arc samples into each rounded edge. */
        internal fun axisStops(
            half: Float,
            radius: Float,
            segments: Int,
        ): FloatArray {
            if (radius <= 0f || segments == 0) return floatArrayOf(-half, half)
            val inner = half - radius
            val stops = ArrayList<Float>()
            for (i in segments downTo 0) {
                stops += -inner - radius * sin(i * PI.toFloat() / 2f / segments)
            }
            for (i in 0..segments) {
                stops += inner + radius * sin(i * PI.toFloat() / 2f / segments)
            }
            // Collapse duplicates when the flat span is zero.
            return stops.distinctBy { (it * 1e6f).toInt() }.toFloatArray()
        }
    }
}
