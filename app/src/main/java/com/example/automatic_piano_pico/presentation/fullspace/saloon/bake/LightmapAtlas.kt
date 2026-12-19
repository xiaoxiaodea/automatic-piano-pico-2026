package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.MeshBuilder
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonLooks
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonMaterial
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One static surface to bake: everything in the room built with one material. */
class BakeSource(
    val material: SaloonMaterial,
    val builder: MeshBuilder,
)

/**
 * Where one patch of a source lies on a lightmap page. Texel coordinates run right and down from
 * the top-left corner of the page image; the chart's metric (u, v) corner (minU, minV) sits at
 * (originX, originY) and every metre adds [density] texels.
 */
class ChartPlacement(
    val patch: Int,
    val page: Int,
    val originX: Float,
    val originY: Float,
    val density: Float,
    val minU: Float,
    val minV: Float,
)

/** The charts of one source, with the counts that prove the geometry is the one that was baked. */
class SourceLayout(
    val material: SaloonMaterial,
    val vertexCount: Int,
    val indexCount: Int,
    val patchCount: Int,
    val charts: List<ChartPlacement>,
)

/** The whole lightmap layout, shipped with the baked pages so the app never re-packs. */
class LightmapLayout(
    val pageSize: Int,
    val pageCount: Int,
    val sources: List<SourceLayout>,
) {
    fun write(out: OutputStream) {
        val data = DataOutputStream(BufferedOutputStream(out))
        data.writeInt(MAGIC)
        data.writeInt(VERSION)
        data.writeInt(pageSize)
        data.writeInt(pageCount)
        data.writeInt(sources.size)
        for (s in sources) {
            data.writeUTF(s.material.name)
            data.writeInt(s.vertexCount)
            data.writeInt(s.indexCount)
            data.writeInt(s.patchCount)
            data.writeInt(s.charts.size)
            for (c in s.charts) {
                data.writeInt(c.patch)
                data.writeInt(c.page)
                data.writeFloat(c.originX)
                data.writeFloat(c.originY)
                data.writeFloat(c.density)
                data.writeFloat(c.minU)
                data.writeFloat(c.minV)
            }
        }
        data.flush()
    }

    companion object {
        private const val MAGIC = 0x534C4D31 // "SLM1"
        private const val VERSION = 1

        fun read(input: InputStream): LightmapLayout {
            val data = DataInputStream(BufferedInputStream(input))
            check(data.readInt() == MAGIC) { "not a saloon lightmap layout" }
            check(data.readInt() == VERSION) { "unsupported lightmap layout version" }
            val pageSize = data.readInt()
            val pageCount = data.readInt()
            val sources =
                List(data.readInt()) {
                    val material = SaloonMaterial.valueOf(data.readUTF())
                    val vertexCount = data.readInt()
                    val indexCount = data.readInt()
                    val patchCount = data.readInt()
                    val charts =
                        List(data.readInt()) {
                            ChartPlacement(
                                patch = data.readInt(),
                                page = data.readInt(),
                                originX = data.readFloat(),
                                originY = data.readFloat(),
                                density = data.readFloat(),
                                minU = data.readFloat(),
                                minV = data.readFloat(),
                            )
                        }
                    SourceLayout(material, vertexCount, indexCount, patchCount, charts)
                }
            return LightmapLayout(pageSize, pageCount, sources)
        }
    }
}

/** One material's visible triangles on one lightmap page, ready to become a mesh. */
class BakedPart(
    val page: Int,
    val material: SaloonMaterial,
    val positions: FloatArray,
    val normals: FloatArray,
    val tangents: FloatArray,
    val uv0: FloatArray,
    /** Lightmap UV: u to the right, v down from the top row of the page image, both 0..1. */
    val uv1: FloatArray,
    val indices: IntArray,
) {
    val vertexCount: Int
        get() = positions.size / 3

    val triangleCount: Int
        get() = indices.size / 3
}

/**
 * Lays the static room out on lightmap pages. Every patch of every source ([MeshBuilder.patchRange])
 * is already a flat chart in metres (its UV times the material's tile size), so the layout only
 * has to scale each chart to its texel density and shelf-pack the rectangles. Patches the guest can
 * never see are left out (and are not drawn). The density is the largest that fits the pages;
 * `importance` scales it per patch so near, eye-level surfaces get more texels than the ceiling.
 * Deterministic: the same geometry always gives the same layout.
 */
object LightmapAtlas {
    /** Texels kept clear around each chart; the bake's margin fills them with the edge colour. */
    const val PAD = 4

    private class Chart(
        val source: Int,
        val patch: Int,
        val minU: Float,
        val minV: Float,
        val sizeU: Float,
        val sizeV: Float,
        val weight: Float,
    ) {
        var density = 0f
        var w = 0
        var h = 0
        var page = 0
        var x = 0
        var y = 0
    }

    fun layout(
        sources: List<BakeSource>,
        pageSize: Int,
        pages: Int,
        importance: (center: V3, normal: V3) -> Float,
        hidden: (center: V3, normal: V3) -> Boolean,
    ): LightmapLayout {
        val charts = ArrayList<Chart>()
        for ((s, src) in sources.withIndex()) {
            val b = src.builder
            val p = b.positionsArray()
            val n = b.normalsArray()
            val uv = b.uvArray()
            val tris = trianglesByPatch(b)
            for (k in 0 until b.patchCount) {
                val range = b.patchRange(k)
                if (range.isEmpty() || tris[k].isEmpty()) continue
                var cx = 0f
                var cy = 0f
                var cz = 0f
                var nx = 0f
                var ny = 0f
                var nz = 0f
                var minU = Float.MAX_VALUE
                var minV = Float.MAX_VALUE
                var maxU = -Float.MAX_VALUE
                var maxV = -Float.MAX_VALUE
                for (v in range) {
                    cx += p[v * 3]
                    cy += p[v * 3 + 1]
                    cz += p[v * 3 + 2]
                    nx += n[v * 3]
                    ny += n[v * 3 + 1]
                    nz += n[v * 3 + 2]
                    val cu = uv[v * 2] * b.tileU
                    val cv = uv[v * 2 + 1] * b.tileV
                    minU = min(minU, cu)
                    minV = min(minV, cv)
                    maxU = max(maxU, cu)
                    maxV = max(maxV, cv)
                }
                val count = range.count().toFloat()
                val center = V3(cx / count, cy / count, cz / count)
                val nl = sqrt(nx * nx + ny * ny + nz * nz)
                // A closed lathe body has no single facing; treat it as facing up.
                val normal = if (nl < 1e-3f * count) V3(0f, 1f, 0f) else V3(nx / nl, ny / nl, nz / nl)
                if (hidden(center, normal)) continue
                charts += Chart(s, k, minU, minV, maxU - minU, maxV - minV, importance(center, normal))
            }
        }
        // Largest base density (texels per metre) that fits the pages.
        var lo = 1f
        var hi = 4000f
        repeat(28) {
            val mid = (lo + hi) / 2f
            if (pack(charts, mid, pageSize, pages)) lo = mid else hi = mid
        }
        check(pack(charts, lo, pageSize, pages)) { "static room does not fit $pages lightmap pages" }
        val bySource = charts.groupBy { it.source }
        return LightmapLayout(
            pageSize = pageSize,
            pageCount = pages,
            sources =
                sources.mapIndexed { s, src ->
                    SourceLayout(
                        material = src.material,
                        vertexCount = src.builder.vertexCount,
                        indexCount = src.builder.indexCount,
                        patchCount = src.builder.patchCount,
                        charts =
                            bySource[s].orEmpty().sortedBy { it.patch }.map { c ->
                                ChartPlacement(c.patch, c.page, c.x + PAD + 0.5f, c.y + PAD + 0.5f, c.density, c.minU, c.minV)
                            },
                    )
                },
        )
    }

    /** Give the renderer a tighter bounding box for each large mesh. A chart always
     * stays intact, including its tangents, UVs and padding. The offline atlas is unchanged.
     */
    enum class Partition {
        NONE, ROOM, BAND, RIG;

        // Equal diffuse finishes have identical shader inputs once colour and shadow
        // come entirely from the atlas. Group within a page, never across the two
        // cabinets. Keep varnish and metals separate for their different responses.
        internal fun sharedFinish(material: SaloonMaterial): Boolean = when {
            this == ROOM || this == RIG -> true
            material == SaloonMaterial.VENEER || material == SaloonMaterial.VENEER_TURNED -> false
            else -> SaloonLooks.of(material)?.metallic == 0f
        }

        // Whole charts travel together. Only group a chart with a side of the
        // saloon if every vertex is on that side. Long floorboards, crossbeams
        // and the ceiling keep independent bounds from the bar and stair rails.
        internal fun sector(p: FloatArray, vertices: IntRange): Int = when (this) {
            NONE, RIG -> 0
            BAND -> if (p[3 * vertices.first] > 0f) 1 else 0
            ROOM -> when {
                vertices.all { p[3 * it + 2] > 0.1f } -> 1
                vertices.all { p[3 * it] < -2.7f } -> 2
                vertices.all { p[3 * it] > 2.7f } -> 3
                vertices.all { p[3 * it + 1] > 2.55f } -> 4
                else -> 0
            }
        }

        internal fun separate(material: SaloonMaterial, triangleCount: Int, p: FloatArray, vertices: IntRange): Boolean =
            when (this) {
                NONE, RIG -> false
                ROOM -> when (material) {
                    SaloonMaterial.WALNUT, SaloonMaterial.EBONY_TRIM, SaloonMaterial.MAHOGANY ->
                        vertices.all { p[it * 3 + 2] > 0.1f }
                    else -> false
                }
                // Keep small fittings in a single draw. The xylophone and drums are
                // on opposite sides of the piano, with clear space between their cases.
                BAND -> triangleCount >= 6000 && vertices.all { p[it * 3] > 0f }
            }
    }

    /**
     * Splits [sources] by page, material and optional zone with lightmap UVs from [layout]. Returns
     * null when the geometry is not the one that was baked (a source is missing or its counts
     * differ), so the caller can fall back to live lighting instead of showing a scrambled bake.
     */
    fun apply(
        layout: LightmapLayout,
        sources: List<BakeSource>,
        partition: Partition = Partition.NONE,
        display: Boolean = false,
    ): List<BakedPart>? {
        // Several paintings, bottle finishes and pivots can share a base material.
        // Match these by export order. Single-material layouts may arrive reordered.
        val ordered = sources.size == layout.sources.size && sources.indices.all { sources[it].material == layout.sources[it].material }
        val byMaterial = if (ordered) emptyMap() else sources.associateBy { it.material }
        if (!ordered && byMaterial.size != sources.size) return null
        val parts = LinkedHashMap<Triple<Int, SaloonMaterial?, Int>, PartBuffer>()
        for ((i, s) in layout.sources.withIndex()) {
            val source = if (ordered) sources[i].builder else byMaterial[s.material]?.builder ?: return null
            if (source.vertexCount != s.vertexCount || source.indexCount != s.indexCount || source.patchCount != s.patchCount) return null
            val b = if (display) source.displayMesh() else source
            val finish = if (display && partition.sharedFinish(s.material)) null else s.material
            val p = b.positionsArray()
            val n = b.normalsArray()
            val t = b.tangentsArray()
            val uv = b.uvArray()
            val idx = b.indexArray()
            val tris = trianglesByPatch(b)
            for (c in s.charts) {
                if (c.patch >= b.patchCount || c.page >= layout.pageCount) return null
                val range = b.patchRange(c.patch)
                val split = when {
                    display -> partition.sector(p, range)
                    partition.separate(s.material, s.indexCount / 3, p, range) -> 1
                    else -> 0
                }
                val out = parts.getOrPut(Triple(c.page, finish, split)) { PartBuffer(s.material) }
                val first = range.first
                val base = out.vertexCount
                for (v in range) {
                    val cu = uv[v * 2] * b.tileU
                    val cv = uv[v * 2 + 1] * b.tileV
                    out.vertex(
                        p, n, t, uv, v,
                        (c.originX + (cu - c.minU) * c.density) / layout.pageSize,
                        (c.originY + (cv - c.minV) * c.density) / layout.pageSize,
                    )
                }
                for (tri in tris[c.patch]) {
                    for (k in 0..2) out.index(idx[tri * 3 + k] - first + base)
                }
            }
        }
        return parts.map { (key, buf) -> buf.toPart(key.first, buf.representative) }
    }

    /** Triangles of each patch: a patch's triangles only use its own vertices. */
    private fun trianglesByPatch(b: MeshBuilder): Array<IntArray> {
        val patchOfVertex = IntArray(b.vertexCount)
        for (k in 0 until b.patchCount) for (v in b.patchRange(k)) patchOfVertex[v] = k
        val idx = b.indexArray()
        val lists = Array(b.patchCount) { ArrayList<Int>() }
        for (t in 0 until idx.size / 3) lists[patchOfVertex[idx[t * 3]]] += t
        return Array(b.patchCount) { lists[it].toIntArray() }
    }

    /** Shelf-packs every chart at [base] density; false if it needs more than [pages] pages. */
    private fun pack(
        charts: List<Chart>,
        base: Float,
        pageSize: Int,
        pages: Int,
    ): Boolean {
        val inner = pageSize - 2 * PAD - 2
        for (c in charts) {
            var d = base * c.weight
            // A chart larger than a page is scaled down to fit.
            val longest = max(c.sizeU, c.sizeV)
            if (longest * d > inner) d = inner / longest
            c.density = d
            c.w = ceil(c.sizeU * d - 1e-3f).toInt().coerceAtLeast(1) + 1 + 2 * PAD
            c.h = ceil(c.sizeV * d - 1e-3f).toInt().coerceAtLeast(1) + 1 + 2 * PAD
        }
        val order = charts.indices.sortedWith(compareByDescending<Int> { charts[it].h }.thenByDescending { charts[it].w }.thenBy { it })
        var page = 0
        var x = 0
        var y = 0
        var shelf = 0
        for (i in order) {
            val c = charts[i]
            if (x + c.w > pageSize) {
                x = 0
                y += shelf
                shelf = 0
            }
            if (y + c.h > pageSize) {
                page += 1
                if (page >= pages) return false
                x = 0
                y = 0
                shelf = 0
            }
            c.page = page
            c.x = x
            c.y = y
            x += c.w
            shelf = max(shelf, c.h)
        }
        return true
    }

    /** Growable vertex and index arrays for one part. */
    private class PartBuffer(val representative: SaloonMaterial) {
        private var pos = FloatArray(3 * 256)
        private var nor = FloatArray(3 * 256)
        private var tan = FloatArray(3 * 256)
        private var uv0 = FloatArray(2 * 256)
        private var uv1 = FloatArray(2 * 256)
        private var idx = IntArray(768)
        var vertexCount = 0
            private set
        private var indexCount = 0

        fun vertex(
            p: FloatArray,
            n: FloatArray,
            t: FloatArray,
            uv: FloatArray,
            v: Int,
            u1: Float,
            v1: Float,
        ) {
            if ((vertexCount + 1) * 3 > pos.size) {
                val cap = pos.size / 3 * 2
                pos = pos.copyOf(cap * 3)
                nor = nor.copyOf(cap * 3)
                tan = tan.copyOf(cap * 3)
                uv0 = uv0.copyOf(cap * 2)
                uv1 = uv1.copyOf(cap * 2)
            }
            val o = vertexCount
            for (k in 0..2) {
                pos[o * 3 + k] = p[v * 3 + k]
                nor[o * 3 + k] = n[v * 3 + k]
                tan[o * 3 + k] = t[v * 3 + k]
            }
            uv0[o * 2] = uv[v * 2]
            uv0[o * 2 + 1] = uv[v * 2 + 1]
            uv1[o * 2] = u1
            uv1[o * 2 + 1] = v1
            vertexCount += 1
        }

        fun index(i: Int) {
            if (indexCount == idx.size) idx = idx.copyOf(idx.size * 2)
            idx[indexCount++] = i
        }

        fun toPart(
            page: Int,
            material: SaloonMaterial,
        ) = BakedPart(
            page,
            material,
            pos.copyOf(vertexCount * 3),
            nor.copyOf(vertexCount * 3),
            tan.copyOf(vertexCount * 3),
            uv0.copyOf(vertexCount * 2),
            uv1.copyOf(vertexCount * 2),
            idx.copyOf(indexCount),
        )
    }
}
