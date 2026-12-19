package com.example.automatic_piano_pico.presentation.fullspace.saloon

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.BakedPart
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.FurnitureBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.InstrumentBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.SaloonProbe
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ImageBasedLightReceiverComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.SamplerMagFilter
import com.pico.spatial.core.ecs.resource.SamplerMinFilter
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import java.io.File
import java.util.EnumMap

/** One photo-scanned PBR surface (CC0, Poly Haven) decoded from app assets. */
class ScannedSurface(
    val diffuse: Bitmap,
    val normal: Bitmap?,
    val roughness: Bitmap?,
)

/** Decoded scanned surfaces and local lighting panoramas; produced on a background thread. */
class SaloonTextures(
    val surfaces: Map<String, ScannedSurface>,
    val environmentFiles: Map<SaloonProbe, File>,
    /** Painted pressed-tin ceiling tile (colour and normal), generated and cached on first launch. */
    val tin: ScannedSurface,
    /** Printed palmette wallpaper, generated and cached on first launch. */
    val wallpaper: ScannedSurface,
    /** Tarnish, grime and polishing scratches for every metal, tinted per metal. */
    val metalWear: ScannedSurface,
    /** Pressed wool felt, tinted per use. */
    val felt: ScannedSurface,
    val actionWood: ScannedSurface,
    val rollPaper: ScannedSurface,
    /** Three differently yellowed ivory key tops, so neighbouring keys never look identical. */
    val ivory: List<Bitmap>,
    /** Paintings, bills and the night outside, by asset name (`assets/saloon/art`). */
    val art: Map<String, Bitmap>,
    /** Air and light: three smoke puffs, flame glow, dust speck, light shaft and street dirt. */
    val puffs: List<Bitmap>,
    val glow: Bitmap,
    val speck: Bitmap,
    val beam: Bitmap,
    val dirt: Bitmap,
    /** Painted mahogany veneer (colour and satin roughness), along U and turned (along V). */
    val veneer: ScannedSurface,
    val veneerTurned: ScannedSurface,
    /** A painted calfskin drum head, the whole head on one image. */
    val calfskin: ScannedSurface,
) {
    fun surface(id: String): ScannedSurface = surfaces.getValue(id)

    companion object {
        /** Surface id → whether its colour map keeps full 2K detail (large, close surfaces). */
        private val SURFACES =
            mapOf(
                SaloonSurfaces.FLOOR to true,
                SaloonSurfaces.PANELS to false,
                SaloonSurfaces.WAINSCOT to true,
                SaloonSurfaces.ROOF to false,
                SaloonSurfaces.ROSEWOOD to true,
                SaloonSurfaces.WORN_CABINET to true,
                SaloonSurfaces.LEATHER to false,
            )

        fun prepare(
            cacheDir: File,
            assets: AssetManager,
        ): SaloonTextures {
            val dir = File(cacheDir, "saloon")
            ProceduralTextures.pruneOldVersions(dir)
            val environment = SaloonProbe.entries.mapNotNull { probe ->
                environmentFile(dir, assets, probe)?.let { probe to it }
            }.toMap()
            val surfaces =
                SURFACES.mapValues { (id, fullDetail) ->
                    ScannedSurface(
                        diffuse = requireNotNull(decode(assets, "$id/diffuse", if (fullDetail) 1 else 2)),
                        normal = decode(assets, "$id/nor_gl", 2),
                        roughness = decode(assets, "$id/rough", 2),
                    )
                }
            val tin =
                ScannedSurface(
                    diffuse = ProceduralTextures.cached(dir, "tin_diffuse") { ProceduralTextures.pressedTin(512, normal = false) },
                    normal = ProceduralTextures.cached(dir, "tin_normal") { ProceduralTextures.pressedTin(512, normal = true) },
                    roughness = null,
                )
            val wallpaper =
                ScannedSurface(
                    diffuse = ProceduralTextures.cached(dir, "wallpaper") { ProceduralTextures.wallpaper(512) },
                    normal = null,
                    roughness = null,
                )
            val p = ProceduralTextures
            fun finished(source: SurfaceSource): ScannedSurface {
                val id = requireNotNull(source.finishId)
                fun load(channel: String): Bitmap =
                    assets.open("saloon/finish/${id}_$channel.png").use { requireNotNull(BitmapFactory.decodeStream(it)) }
                return ScannedSurface(load("diffuse"), load("normal"), load("rough"))
            }
            val metalWear = finished(SurfaceSource.METAL_WEAR)
            val felt = ScannedSurface(ProceduralTextures.cached(dir, "felt") { ProceduralTextures.felt(256) }, null, null)
            val ivory = (0 until IVORY_VARIANTS).map { k -> ProceduralTextures.cached(dir, "ivory_$k") { ProceduralTextures.agedIvory(256, seed = 40 + k) } }
            val art =
                listOf("night_street", "night_sky").mapNotNull { name ->
                    artwork(assets, name)?.let { name to it }
                }.toMap()
            return SaloonTextures(
                surfaces, environment, tin, wallpaper, metalWear, felt,
                actionWood = ScannedSurface(p.cached(dir, "maple") { p.alphaBitmap(p.maplePixels(256), 256, 256) }, null, null),
                rollPaper = ScannedSurface(p.cached(dir, "paper") { p.alphaBitmap(p.paperPixels(256), 256, 256) }, null, null),
                ivory = ivory, art = art,
                puffs = listOf(5, 17, 29).map { seed -> p.alphaBitmap(p.puffPixels(128, seed), 128, 128) },
                glow = p.alphaBitmap(p.glowPixels(64), 64, 64),
                speck = p.alphaBitmap(p.speckPixels(16), 16, 16),
                beam = p.alphaBitmap(p.beamPixels(64, 256), 64, 256),
                dirt = ProceduralTextures.cached(dir, "dirt") { p.alphaBitmap(p.dirtPixels(512), 512, 512) },
                veneer = finished(SurfaceSource.VENEER),
                veneerTurned = finished(SurfaceSource.VENEER_TURNED),
                calfskin =
                    ScannedSurface(
                        diffuse = p.cached(dir, "calfskin") { p.calfskin(256, roughnessMap = false) },
                        normal = null,
                        roughness = p.cached(dir, "calfskin_rough") { p.calfskin(128, roughnessMap = true) },
                    ),
            )
        }

        internal fun artwork(assets: AssetManager, name: String): Bitmap? =
            runCatching { assets.open("saloon/art/$name.jpg").use { BitmapFactory.decodeStream(it) } }.getOrNull()

        const val IVORY_VARIANTS = 3

        private const val ENVIRONMENT_ASSET = "saloon/env/cowboy_town_saloon.png"

        /** The IBL loader takes a storage path. Refresh stale files after an in-place
         * upgrade even when a panorama has been rebaked with the same dimensions.
         */
        private fun environmentFile(dir: File, assets: AssetManager, probe: SaloonProbe): File? {
            dir.mkdirs()
            val target = File(dir, probe.asset.substringAfterLast('/'))
            return runCatching {
                val bytes = assets.open(probe.asset).use { it.readBytes() }
                if (!target.isFile || !target.readBytes().contentEquals(bytes)) {
                    val tmp = File.createTempFile("light", ".png", dir)
                    tmp.writeBytes(bytes)
                    check(tmp.renameTo(target))
                }
                target
            }.getOrElse {
                if (probe != SaloonProbe.ROOM) return null
                val fallback = File(dir, "environment_saloon_v2.png")
                runCatching {
                    assets.open(ENVIRONMENT_ASSET).use { input -> fallback.outputStream().use { input.copyTo(it) } }
                    fallback
                }.getOrElse {
                    ProceduralTextures.cached(dir, "environment") { ProceduralTextures.saloonEnvironment(1024, 512) }
                    ProceduralTextures.cacheFile(dir, "environment")
                }
            }
        }

        private fun decode(
            assets: AssetManager,
            key: String,
            sampleSize: Int,
        ): Bitmap? {
            val (id, map) = key.split("/")
            val path = "saloon/tex/${id}_$map.jpg"
            return runCatching {
                assets.open(path).use { input ->
                    BitmapFactory.decodeStream(
                        input,
                        null,
                        BitmapFactory.Options().apply { inSampleSize = sampleSize },
                    )
                }
            }.getOrNull()
        }
    }
}

/** Asset ids of the scanned CC0 surfaces under `assets/saloon/tex`. */
object SaloonSurfaces {
    const val FLOOR = "old_wooden_floor_02"
    const val PANELS = "wooden_panels"
    const val WAINSCOT = "dark_paneled_wood"
    const val ROOF = "roof_planks"
    const val ROSEWOOD = "rosewood_veneer1"
    const val WORN_CABINET = "wood_cabinet_worn_long"
    const val LEATHER = "brown_leather"
}

/** Mesh data converted from a [MeshBuilder], ready to upload on the main thread. */
class PreparedMesh(
    val name: String,
    private val model: MeshModel,
) {
    fun upload(): MeshResource = MeshResource.createWithMeshModel(model, name = name)

    companion object {
        fun from(
            name: String,
            builder: MeshBuilder,
        ): PreparedMesh {
            val mesh = builder.displayMesh()
            val p = mesh.positionsArray()
            val n = mesh.normalsArray()
            val t = mesh.tangentsArray()
            val uv = mesh.uvArray()
            val count = mesh.vertexCount
            val positions = ArrayList<Vector3>(count)
            val normals = ArrayList<Vector3>(count)
            val tangents = ArrayList<Vector4>(count)
            val uvs = ArrayList<Vector2>(count)
            for (i in 0 until count) {
                positions += Vector3(p[i * 3], p[i * 3 + 1], p[i * 3 + 2])
                normals += Vector3(n[i * 3], n[i * 3 + 1], n[i * 3 + 2])
                tangents += Vector4(t[i * 3], t[i * 3 + 1], t[i * 3 + 2], 1f)
                uvs += Vector2(uv[i * 2], uv[i * 2 + 1])
            }
            val model = MeshModel(positions, mesh.indexArray().toList(), normals, tangents, uvs)
            return PreparedMesh(name, model)
        }

        /** The baked diffuse shader reads position and one atlas lookup. Give that
         * lookup UV0 so it needs no material UVs, normals or tangent frames.
         */
        fun diffuse(name: String, part: BakedPart): PreparedMesh =
            atlasMesh(name, part.positions, part.uv1, part.indices, flipV = true)

        internal fun furniture(name: String, part: FurnitureBake.Mesh): PreparedMesh =
            atlasMesh(name, part.xyz, part.uv, part.indices, flipV = false)

        private fun atlasMesh(name: String, p: FloatArray, uv: FloatArray, indices: IntArray, flipV: Boolean): PreparedMesh {
            val count = p.size / 3
            val positions = ArrayList<Vector3>(count)
            val atlas = ArrayList<Vector2>(count)
            for (i in 0 until count) {
                positions += Vector3(p[i * 3], p[i * 3 + 1], p[i * 3 + 2])
                val v = uv[i * 2 + 1]
                atlas += Vector2(uv[i * 2], if (flipV) 1f - v else v)
            }
            return PreparedMesh(name, MeshModel(positions, indices.toList(), null, null, atlas))
        }

        /** Reflective finishes use both the surface scan and the baked lightmap. */
        fun from(
            name: String,
            part: BakedPart,
        ): PreparedMesh {
            val count = part.vertexCount
            val p = part.positions
            val n = part.normals
            val t = part.tangents
            val positions = ArrayList<Vector3>(count)
            val normals = ArrayList<Vector3>(count)
            val tangents = ArrayList<Vector4>(count)
            val uv0 = ArrayList<Vector2>(count)
            val uv1 = ArrayList<Vector2>(count)
            for (i in 0 until count) {
                positions += Vector3(p[i * 3], p[i * 3 + 1], p[i * 3 + 2])
                normals += Vector3(n[i * 3], n[i * 3 + 1], n[i * 3 + 2])
                tangents += Vector4(t[i * 3], t[i * 3 + 1], t[i * 3 + 2], 1f)
                uv0 += Vector2(part.uv0[i * 2], part.uv0[i * 2 + 1])
                // The layout counts v down from the image's top row; this runtime samples with v
                // up from the bottom row (seen on device: unflipped, the walls showed the floor).
                uv1 += Vector2(part.uv1[i * 2], 1f - part.uv1[i * 2 + 1])
            }
            return PreparedMesh(name, MeshModel(positions, part.indices.toList(), normals, tangents, uv0, uv1))
        }
    }
}

/**
 * Materials and textures for the saloon, created lazily on the main thread and closed together.
 * Thin, open and mirrored parts keep both faces. Closed, outward-wound instances opt into backface culling.
 */
class SaloonMaterialLibrary(
    decoded: SaloonTextures,
) : AutoCloseable {
    private var staging: SaloonTextures? = decoded
    private val textures get() = checkNotNull(staging) { "Scene upload is complete" }

    /** The SDK owns the uploaded resources. Release only our references, leaving SDK
     * bitmap lifetimes intact for any queued render-thread work.
     */
    fun finishUploads() {
        staging = null
        uploaded.clear()
    }

    private val resources = mutableListOf<AutoCloseable>()
    private val materials = EnumMap<SaloonMaterial, Material>(SaloonMaterial::class.java)
    private val uploaded = mutableMapOf<Bitmap, TextureResource>()

    fun get(material: SaloonMaterial): Material = materials.getOrPut(material) { create(material) }

    // Separate cache: the same metal can also be used on an open tube or a mirrored bellows.
    private val solids = EnumMap<SaloonMaterial, Material>(SaloonMaterial::class.java)

    fun solid(material: SaloonMaterial): Material = solids.getOrPut(material) {
        require(SaloonLooks.of(material) != null)
        create(material).also {
            when (it) {
                is UnlitMaterial -> it.setCullingMode(MaterialCullingMode.BACK)
                is PhysicallyBasedMaterial -> it.setCullingMode(MaterialCullingMode.BACK)
                else -> error("Unexpected solid material $material")
            }
        }
    }

    private val probes = EnumMap<SaloonProbe, Entity>(SaloonProbe::class.java)

    fun register(probe: SaloonProbe, source: Entity) {
        probes[probe] = source
    }

    /** Bound once per mesh or instance group, with no per-frame lookups. */
    fun illuminate(model: Entity, probe: SaloonProbe) {
        probes[probe]?.let { model.components.set(ImageBasedLightReceiverComponent(it)) }
    }

    private val wheelMaterials = EnumMap<SaloonMaterial, Material>(SaloonMaterial::class.java)
    private val percussionMaterials = EnumMap<SaloonMaterial, Material>(SaloonMaterial::class.java)

    /** The exposed sticks and felt pick up the dark timber below. Preserve their
     * light grain without the piano's lamp boost. One colour lookup per instance.
     */
    fun percussion(material: SaloonMaterial): Material = percussionMaterials.getOrPut(material) {
        val look = requireNotNull(SaloonLooks.of(material))
        val tint = when (material) {
            SaloonMaterial.FELT_WHITE -> Color4(0.82f, 0.815f, 0.775f, 1f)
            SaloonMaterial.MAPLE -> Color4(0.87f, 0.97f, 1f, 1f)
            else -> look.tint.color()
        }
        val roughness = look.roughness ?: if (look.metallic > 0f) 0.43f else 0.69f
        pbr(tint, roughness, look.metallic, look.source?.let(::surfaceOf)?.diffuse)
    }

    /** Hammered bronze has a softer, warmer return than a polished wheel rim. */
    fun cymbal(): Material = scanned(textures.metalWear, Color4(0.80f, 0.64f, 0.35f, 1f),
        roughness = 0.37f, metallic = 0.93f, normalScale = 0.48f)

    /** The cut rims are thicker and clearer than the thin panes on the piano. */
    fun tumbler(): Material = keep(
        PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
            setCullingMode(MaterialCullingMode.BACK)
            setBaseColor(Color4(0.29f, 0.33f, 0.35f, 1f))
            setRoughness(0.23f)
            setMetallic(0f)
            setOpacity(0.16f)
        }
    )

    /** A wider specular lobe on the flat machined webs than on the small brass fittings. */
    fun wheel(material: SaloonMaterial): Material = wheelMaterials.getOrPut(material) {
        val brass = material == SaloonMaterial.BRASS
        val copper = material == SaloonMaterial.COPPER
        val tint = when {
            brass -> Color4(0.84f, 0.77f, 0.53f, 1f)
            copper -> Color4(0.59f, 0.34f, 0.26f, 1f)
            else -> Color4(0.70f, 0.57f, 0.36f, 1f)
        }
        scanned(textures.metalWear, tint, roughness = if (brass) 0.355f else 0.47f,
            metallic = if (brass) 0.92f else 0.87f, normalScale = 0.61f)
    }

    /** Moving brass beside the case carries phase-averaged light and occlusion on
     * its own charts. The local probe keeps the reflection responsive as the shaft turns.
     */
    fun driveMetal(material: SaloonMaterial, atlas: TextureResource?): Material {
        val look = requireNotNull(SaloonLooks.of(material))
        val brass = material == SaloonMaterial.BRASS
        val finish = pbr(
            if (atlas == null) look.tint.color() else WHITE,
            if (brass) 0.265f else 0.43f,
            look.metallic,
            if (atlas == null) textures.metalWear.diffuse else null,
        )
        if (atlas != null) {
            finish.setBaseColorTextureParameter(MaterialTextureParameter(atlas, clamped(), LIGHTMAP_UV))
        }
        textures.metalWear.normal?.let {
            finish.setNormalTextureParameter(repeating(it, linear = true))
            finish.setNormalScale(if (brass) 0.32f else 0.65f)
        }
        return finish
    }

    fun pbr(
        color: Color4,
        roughness: Float,
        metallic: Float = 0f,
        texture: Bitmap? = null,
    ): PhysicallyBasedMaterial =
        keep(
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(color)
                setRoughness(roughness)
                setMetallic(metallic)
                texture?.let { setBaseColorTextureParameter(repeating(it, linear = false)) }
            }
        )

    /**
     * A photo-scanned surface: colour (sRGB), normal and roughness (linear) maps, all repeating so
     * the mesh's metre-based UVs reproduce the scan's real-world scale. [tint] multiplies colour.
     */
    fun scanned(
        surface: ScannedSurface,
        tint: Color4 = WHITE,
        roughness: Float? = null,
        metallic: Float = 0f,
        normalScale: Float = 1f,
    ): PhysicallyBasedMaterial =
        keep(
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(tint)
                setMetallic(metallic)
                setBaseColorTextureParameter(repeating(surface.diffuse, linear = false))
                surface.normal?.let {
                    setNormalTextureParameter(repeating(it, linear = true))
                    if (normalScale != 1f) setNormalScale(normalScale)
                }
                val roughnessMap = surface.roughness
                if (roughness == null && roughnessMap != null) {
                    setRoughness(1f)
                    setRoughnessTextureParameter(repeating(roughnessMap, linear = true))
                } else {
                    setRoughness(roughness ?: 0.5f)
                }
            }
        )

    /** Yellowed ivory key tops, variant [k] of [SaloonTextures.IVORY_VARIANTS]. */
    fun ivoryKey(k: Int): PhysicallyBasedMaterial =
        scanned(ScannedSurface(textures.ivory[k], null, null), Color4(1.19f, 1.12f, 0.99f, 1f), roughness = 0.51f)
            .apply {
                setCullingMode(MaterialCullingMode.BACK)
                setEmissiveColor(Color4(0.205f, 0.165f, 0.115f, 1f))
            }

    /** Ebony sharps, worn to a satin sheen. */
    fun ebonyKey(): PhysicallyBasedMaterial =
        scanned(textures.surface(SaloonSurfaces.ROSEWOOD), Color4(0.09f, 0.075f, 0.07f, 1f), roughness = 0.42f)
            .apply { setCullingMode(MaterialCullingMode.BACK) }

    /** A picture: its image varnished (paintings) or matte (paper bills), lit by the lamps. */
    fun picture(
        bitmap: Bitmap,
        roughness: Float,
    ): PhysicallyBasedMaterial =
        keep(
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(WHITE)
                setRoughness(roughness)
                setMetallic(0f)
                setBaseColorTextureParameter(MaterialTextureParameter(texture(bitmap, linear = false), clamped(), 0))
            }
        )

    /** Unlit and textured, for the night outside: the image times [tint], untouched by the lamps. */
    fun unlitPicture(
        bitmap: Bitmap,
        tint: Color4,
        repeat: Boolean = false,
    ): UnlitMaterial =
        keep(
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(tint)
                setApplyToneMapping(false)
                setBaseColorTextureParameter(if (repeat) repeating(bitmap, linear = false) else MaterialTextureParameter(texture(bitmap, linear = false), clamped(), 0))
            }
        )

    /** Soft contact masks ride just above their receiver. Only the alpha channel is sampled. */
    fun contact(bitmap: Bitmap): UnlitMaterial =
        keep(
            UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setBaseColor(Color4(0f, 0f, 0f, 1f))
                setApplyToneMapping(false)
                setBaseColorTextureParameter(MaterialTextureParameter(texture(bitmap), clamped(), 0))
            }
        )

    /** Light caught in the air: additive, no depth writes, the image times [tint]. */
    fun additive(
        bitmap: Bitmap,
        tint: Color4,
    ): UnlitMaterial =
        keep(
            UnlitMaterial.create(BlendingMode.ADD).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setBaseColor(tint)
                setApplyToneMapping(false)
                setBaseColorTextureParameter(MaterialTextureParameter(texture(bitmap, linear = false), clamped(), 0))
            }
        )

    /** A speck that glows: additive, untextured, no depth writes. */
    fun glowBead(color: Color4): UnlitMaterial =
        keep(
            UnlitMaterial.create(BlendingMode.ADD).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setBaseColor(color)
                setApplyToneMapping(false)
            }
        )

    /** A texture for [bitmap], uploaded once and owned by the library (for particles too). */
    fun texture(
        bitmap: Bitmap,
        linear: Boolean = false,
    ): TextureResource =
        uploaded.getOrPut(bitmap) {
            keep(
                TextureResource.create(
                    bitmap,
                    TextureCreateOption().apply {
                        mipmapMode = TextureMipmapMode.GENERATE_ALL
                        if (linear) textureEncoding = TextureEncoding.LINEAR
                    },
                )
            )
        }

    fun unlit(color: Color4): UnlitMaterial =
        keep(
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(color)
                setApplyToneMapping(false)
            }
        )

    /**
     * Owns [resource] until [close]. SDK resources become global first: materials and textures are
     * shared by many entities, and a non-global resource is released with the first entity that
     * is destroyed.
     */
    fun <T : AutoCloseable> keep(resource: T): T {
        (resource as? Resource)?.toGlobal()
        resources.add(resource)
        return resource
    }

    override fun close() {
        resources.asReversed().forEach { runCatching { it.close() } }
        resources.clear()
        materials.clear()
        solids.clear()
        probes.clear()
        wheelMaterials.clear()
        percussionMaterials.clear()
        finishUploads()
    }

    /** Reconstruct the scanned material only if its atlas failed to load. */
    fun fallback(material: SaloonMaterial): Material {
        val look = SaloonLooks.of(material) ?: return get(material)
        val surface = look.source?.let(::surfaceOf)
        return if (surface == null) {
            pbr(look.tint.color(), look.roughness ?: 0.5f, look.metallic)
        } else {
            scanned(surface, look.tint.color(), look.roughness, look.metallic, look.normalScale)
        }
    }

    private fun create(material: SaloonMaterial): Material =
        when (material) {
            // Backlit art glass and the night beyond the windows.
            SaloonMaterial.STAINED_AMBER -> unlit(Color4(0.86f, 0.56f, 0.2f, 1f))
            SaloonMaterial.STAINED_GREEN -> unlit(Color4(0.38f, 0.44f, 0.2f, 1f))
            SaloonMaterial.NIGHT_WINDOW -> unlit(Color4(0.035f, 0.06f, 0.13f, 1f))
            SaloonMaterial.GLASS -> keep(
                PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setCullingMode(MaterialCullingMode.BACK)
                    setBaseColor(Color4(0.10f, 0.12f, 0.12f, 1f))
                    setRoughness(0.48f)
                    setMetallic(0f)
                    setOpacity(0.052f)
                }
            )
            else -> {
                val look = requireNotNull(SaloonLooks.of(material)) { "no look for $material" }
                // Small moving fittings use the same baked light probes as their
                // mechanism. Their normals rotate with the part. One colour sample
                // keeps the instanced valves, dampers and mallets inexpensive.
                val image = look.source?.let(::surfaceOf)?.diffuse
                // These small parts live directly under the warm action lamp.
                // White-balance the paper, felt and bare metal against its amber probe.
                val tint = when (material) {
                    SaloonMaterial.PAPER -> Color4(2.65f, 3.50f, 4.25f, 1f)
                    SaloonMaterial.MAPLE -> Color4(1.29f, 1.68f, 2.02f, 1f)
                    SaloonMaterial.FELT_WHITE -> Color4(1.22f, 1.53f, 1.83f, 1f)
                    SaloonMaterial.BRASS -> Color4(0.89f, 0.89f, 0.73f, 1f)
                    SaloonMaterial.STEEL -> Color4(0.65f, 0.79f, 0.94f, 1f)
                    else -> look.tint.color()
                }
                val roughness = look.roughness ?: if (look.metallic > 0f) 0.335f else 0.69f
                pbr(tint, roughness, look.metallic, image)
            }
        }

    /** Diffuse surfaces and the band's shaded ironwork share the room shader.
     * Reflective charts carry reflectance on UV1 so highlights follow the viewpoint.
     */
    fun instrument(material: SaloonMaterial, lightmap: TextureResource, group: InstrumentBake): Material {
        val look = requireNotNull(SaloonLooks.of(material))
        if (material == SaloonMaterial.VENEER_TURNED) {
            return keep(
                PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                    setCullingMode(MaterialCullingMode.BACK)
                    setBaseColor(Color4(0f, 0f, 0f, 1f))
                    setRoughness(0.39f)
                    setMetallic(0f)
                    setEmissiveColor(Color4(1.36f, 1.25f, 1.2f, 1f))
                    setEmissiveTextureParameter(MaterialTextureParameter(lightmap, clamped(), LIGHTMAP_UV))
                }
            )
        }
        instrumentDiffuseGain(material, group)?.let { return baked(lightmap, it) }
        val surface = look.source?.let(::surfaceOf)
        val base = MaterialTextureParameter(lightmap, clamped(), LIGHTMAP_UV)
        return keep(
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setCullingMode(MaterialCullingMode.BACK)
                val enamel = material == SaloonMaterial.PETROL_ENAMEL
                val polished = group == InstrumentBake.BAND &&
                    (material == SaloonMaterial.CAST_GOLD || material == SaloonMaterial.BRASS)
                // The atlas includes the scan, the individual pipe's shadow and local spill.
                // The original UVs still carry the fine-scale normal map.
                setBaseColor(if (enamel) Color4(0.70f, 0.39f, 0.49f, 1f) else WHITE)
                setBaseColorTextureParameter(base)
                setMetallic(look.metallic)
                // A diffuse return from the paint beneath the enamel. The bright pipe
                // faces keep a small fraction of the occluded gold in the hood's shadow.
                val returnLight = if (enamel) Color4(0.27f, 0.32f, 0.31f, 1f) else Color4(0.053f, 0.046f, 0.041f, 1f)
                setEmissiveColor(returnLight)
                setEmissiveTextureParameter(base)
                surface?.normal?.let {
                    setNormalTextureParameter(repeating(it, linear = true))
                    if (polished) setNormalScale(0.40f) else if (look.normalScale != 1f) setNormalScale(look.normalScale)
                }
                val rough = surface?.roughness
                if (polished) {
                    setRoughness(0.345f)
                } else if (rough != null && look.roughness == null) {
                    setRoughness(1f)
                    setRoughnessTextureParameter(repeating(rough, linear = true))
                } else {
                    setRoughness(look.roughness ?: 0.5f)
                }
            }
        )
    }

    /** Diffuse meshes bind the baked albedo, indirect light and contact shadows on UV0. */
    fun baked(
        lightmap: TextureResource,
        exposure: Float,
    ): UnlitMaterial = keep(
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setCullingMode(MaterialCullingMode.BACK)
            setApplyToneMapping(true)
            setBaseColor(Color4(exposure, exposure, exposure, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(lightmap, clamped(), 0))
        }
    )

    private fun surfaceOf(source: SurfaceSource): ScannedSurface =
        when (source) {
            SurfaceSource.TIN -> textures.tin
            SurfaceSource.WALLPAPER -> textures.wallpaper
            SurfaceSource.METAL_WEAR -> textures.metalWear
            SurfaceSource.FELT -> textures.felt
            SurfaceSource.ACTION_WOOD -> textures.actionWood
            SurfaceSource.ROLL_PAPER -> textures.rollPaper
            SurfaceSource.VENEER -> textures.veneer
            SurfaceSource.VENEER_TURNED -> textures.veneerTurned
            SurfaceSource.CALFSKIN -> textures.calfskin
            SurfaceSource.IVORY -> ScannedSurface(textures.ivory.first(), null, null)
            else -> textures.surface(requireNotNull(source.scanId))
        }

    private fun Rgb.color() = Color4(r, g, b, 1f)

    private fun clamped(): MaterialTextureSampler =
        MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            magFilter = SamplerMagFilter.LINEAR
            minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
        }

    private fun repeating(
        bitmap: Bitmap,
        linear: Boolean,
    ): MaterialTextureParameter {
        val texture = texture(bitmap, linear)
        val sampler =
            MaterialTextureSampler().apply {
                sWrapMode = SamplerWrapMode.REPEAT
                tWrapMode = SamplerWrapMode.REPEAT
                magFilter = SamplerMagFilter.LINEAR
                minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
            }
        return MaterialTextureParameter(texture, sampler, 0)
    }

    private companion object {
        val WHITE = Color4(1f, 1f, 1f, 1f)

        /** Reflective surfaces use the second UV set for their lightmap. */
        const val LIGHTMAP_UV = 1
    }
}

/** This choice controls both the mesh layout and its material. */
internal fun instrumentDiffuseGain(material: SaloonMaterial, group: InstrumentBake): Float? = when {
    material == SaloonMaterial.VENEER_TURNED -> null
    material == SaloonMaterial.STEEL -> if (group == InstrumentBake.BAND) 1.14f else 0.56f
    material == SaloonMaterial.IRON -> if (group == InstrumentBake.BAND) 1.14f else 0.58f
    material == SaloonMaterial.VENEER -> 1.50f
    requireNotNull(SaloonLooks.of(material)).metallic > 0f -> null
    group == InstrumentBake.PIANO -> 1.40f
    else -> 1.14f
}
