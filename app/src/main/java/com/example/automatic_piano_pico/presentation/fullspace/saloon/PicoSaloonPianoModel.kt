package com.example.automatic_piano_pico.presentation.fullspace.saloon

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import com.example.automatic_piano_pico.BuildConfig
import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyMotionAnimator
import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyMotionState
import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import com.example.automatic_piano_pico.presentation.fullspace.PianoModelPort
import com.example.automatic_piano_pico.presentation.fullspace.PianoSpatialAudioBinder
import com.example.automatic_piano_pico.presentation.fullspace.applyBandStudyView
import com.example.automatic_piano_pico.presentation.fullspace.studyingDrive
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollPlacement
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollSource
import com.example.automatic_piano_pico.presentation.fullspace.roll.PicoPianoRoll
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.BakedPart
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.DriveBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.FixtureBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.FurnitureBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.InstrumentBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.LightmapAtlas
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.LightmapLayout
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.SaloonBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.SaloonProbe
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ImageBasedLightComponent
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.SpotLightComponent
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.ImageBasedLightingGenerationOption
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The Full Space scene: a steampunk-tinged frontier saloon at night with a code-built, glazed
 * upright player piano whose whole mechanism runs with the music.
 *
 * The room and the piano are merged per-material meshes over CC0 photo-scanned surfaces, dressed
 * with CC0 scanned props. The architecture's night lighting is baked offline ([SaloonBake]) and
 * shares its light plan with [InstrumentBake]. Local environment probes supply highlights.
 * The legacy light rig is used only if the baked assets cannot load. The keys are GPU instances that tip
 * about a balance pivot. Hammers, dampers and pneumatics follow them ([PlayerPianoMechanismRig]).
 * Spools, gears, motor and treadles follow the inertial drive clock.
 */
class PicoSaloonPianoModel(
    private val cacheDir: File,
    private val assets: AssetManager,
    private val rollSource: PianoRollSource? = null,
    private val spatialAudioBinder: PianoSpatialAudioBinder? = null,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) : PianoModelPort {
    private val motionState = PianoKeyMotionState()
    private val released = AtomicBoolean(false)
    private val motionLogged = AtomicBoolean(false)
    private val angles = FloatArray(PianoKeyboardGeometry.LAST_MIDI + 1)
    private val meshResources = mutableListOf<AutoCloseable>()
    private var stage: Entity? = null
    private var library: SaloonMaterialLibrary? = null
    /** The instance group each key belongs to (four ivory profiles and the ebony sharps). */
    private val keyGroups = arrayOfNulls<MeshInstancesResource>(PianoKeyboardGeometry.LAST_MIDI + 1)
    private var band: BandAutomataRig? = null
    private var airSystems = 0
    private var atmosphere: SaloonAtmosphereRig? = null
    private var conductor: SaloonConductor? = null
    private var automata: SaloonAutomata? = null
    private val idleFrame = PulseFrame()
    /** Live lamps: how to set each one's intensity, its base intensity and its flicker phase. */
    private val liveLamps = mutableListOf<LiveLamp>()
    /** Baked room surfaces, whose glow swells with the lamps. */
    private val bakedSurfaces = mutableListOf<UnlitMaterial>()
    private var bakeExposure = DEFAULT_BAKE_EXPOSURE
    private var roll: PicoPianoRoll? = null
    /** Written on the main thread in attach/cleanup, read by key events from the playback thread. */
    @Volatile private var rig: PlayerPianoMechanismRig? = null
    private var frameScheduled = false
    private var sceneAttached = false
    private var hostPaused = false
    private var sampleStartNanos = 0L
    private var sampleFrames = 0
    private var lastMotionLogNanos = 0L
    private val motionLogInterval = if (studyingDrive()) 100_000_000L else MOTION_LOG_NANOS
    private val startNanos = System.nanoTime()

    private val keyAnimator =
        PianoKeyMotionAnimator(
            currentY = { midi -> if (keyGroups[midi] != null) angles[midi] else null },
            targetY = { midi ->
                if (motionState.isPressed(midi)) PlayerPianoDesign.PRESS_DEGREES else 0f
            },
            applyY = { midi, degrees ->
                angles[midi] = degrees
                updateKey(midi)
                rig?.onKeyAngle(midi, degrees / PlayerPianoDesign.PRESS_DEGREES)
            },
            mainHandler = mainHandler,
        )

    private val frameCallback =
        Choreographer.FrameCallback {
            frameScheduled = false
            if (released.get() || hostPaused) return@FrameCallback
            runCatching {
                val now = System.nanoTime()
                val pulse = conductor?.let { it.update(now); it.frame } ?: idleFrame
                animateAmbience(pulse)
                automata?.frame(pulse)
                band?.let { band ->
                    if (pulse.bandHits.isNotEmpty()) band.hit(pulse.bandHits, now)
                    band.frame(now, pulse)
                }
                breathe(pulse)
                rig?.let { r ->
                    r.frame(now, pulse)
                    if (BuildConfig.DEBUG) {
                        if (sampleStartNanos == 0L) sampleStartNanos = now else sampleFrames++
                        val elapsed = now - sampleStartNanos
                        if (elapsed >= 2_000_000_000L) {
                            Log.i(LOG_TAG, "machinery_hz=${sampleFrames * 1e9 / elapsed} ticks=$sampleFrames ns=$elapsed")
                            sampleStartNanos = now
                            sampleFrames = 0
                        }
                        if (now - lastMotionLogNanos > motionLogInterval) {
                            lastMotionLogNanos = now
                            Log.i(
                                LOG_TAG,
                                "mechanism_motion ${r.motionSummary()} ${band?.clockworkSummary()} drive_s=${pulse.motionSeconds} drive_rate=${pulse.motionRate} drive_bar=${pulse.motionBar} swing_pulse=${pulse.motionPulse} wheel_s=${pulse.wheelSeconds} clutch=${pulse.motionActivity} pulse=${"%.2f".format(pulse.pulse)} bar=${"%.2f".format(pulse.bar)} " +
                                    "rate=${"%.2f".format(pulse.rate)} energy=${"%.2f".format(pulse.energy)} activity=${"%.2f".format(pulse.activity)}",
                            )
                        }
                    }
                }
            }.onFailure { Log.w(LOG_TAG, "saloon_ambience_frame_failed", it) }
            scheduleFrame()
        }

    /** SDK entity creation stays on the main thread. Post the continuation between
     * batches so input, disposal and frame callbacks can run while the room loads.
     */
    private suspend fun yieldForInput() {
        delay(1)
        if (released.get()) throw CancellationException("Saloon closed during scene creation")
    }

    override suspend fun attach(content: SpatialViewContent) {
        checkMainThread()
        check(!released.get()) { "Saloon is already released" }
        if (stage != null) return
        val startedAt = SystemClock.elapsedRealtime()
        // Show complete assemblies. On a cold start, activating every renderer
        // in a single frame can leave the spatial runtime at half refresh.
        val root = Entity().apply {
            setName(STAGE_NAME)
            enabled = false
        }
        applyBandStudyView(root)
        stage = root
        content.addEntity(root)
        val pianoRoot =
            Entity().apply {
                setName(PIANO_NAME)
                transform().setPosition(SaloonRoomDesign.PIANO_POSITION.vec())
                root.addChild(this)
            }
        Entity().apply {
            setName(SOUND_SOURCE_NAME)
            transform().setPosition(PlayerPianoDesign.SOUND_SOURCE.vec())
            pianoRoot.addChild(this)
            spatialAudioBinder?.bindSource(this)
        }
        try {
            val prepared = withContext(Dispatchers.Default) { prepare(cacheDir, assets) }
            check(!released.get()) { "Saloon was released while preparing" }
            val preparedAt = SystemClock.elapsedRealtime()
            val lib = SaloonMaterialLibrary(prepared.textures).also { library = it }
            val probeCount = attachEnvironment(root, prepared.textures, lib)
            for ((material, mesh) in prepared.room.sortedBy { it.first == SaloonMaterial.GLASS }) {
                val unbaked = prepared.baked.isEmpty() && material in SaloonBake.BAKED
                addStatic(root, mesh, if (unbaked) lib.fallback(material) else lib.get(material))
                yieldForInput()
            }
            val bakedPages = attachBaked(root, prepared, lib)
            val fixtureMaterial = attachFixtures(root, prepared.fixtures, lib)
            // Prepare the side instruments against the same probes and atlases.
            // The backline remains hidden until its moving parts are attached.
            val bandRoot = Entity().apply {
                setName("saloon_band")
                enabled = false
                root.addChild(this)
            }
            var instrumentPages = 0
            for (group in prepared.instruments) {
                val parent = if (group.bake == InstrumentBake.PIANO) pianoRoot else bandRoot
                if (attachInstrument(parent, group, lib)) instrumentPages++
            }
            attachAmbience(root, pianoRoot, prepared, lib)
            // Avoid twelve overlapping per-pixel lights when the bake and probes loaded.
            val baked = bakedPages == SaloonBake.PAGES && instrumentPages == InstrumentBake.entries.size
            val lights = if (baked && probeCount == SaloonProbe.entries.size) 0 else addLamps(root, pianoRoot)
            attachKeys(pianoRoot, prepared, lib)
            yieldForInput()
            rig = PlayerPianoMechanismRig(lib, ::keep).also { it.attach(pianoRoot, prepared.mechanism, ::yieldForInput) }
            yieldForInput()
            conductor = rollSource?.let { SaloonConductor(it, mainHandler) }
            attachRollMechanism(pianoRoot, lib)
            automata = SaloonAutomata(lib, ::keep).also {
                it.attach(root, prepared.automata, prepared.fixtures, fixtureMaterial)
            }
            yieldForInput()
            root.enabled = true
            Log.i(LOG_TAG, "saloon_piano_visible ms=${SystemClock.elapsedRealtime() - startedAt}")
            yieldForInput()
            val furnishings = Entity().apply {
                setName("saloon_decor")
                enabled = false
                root.addChild(this)
            }
            attachDecor(furnishings, prepared, lib, fixtureMaterial != null)
            yieldForInput()
            val roles = attachProps(furnishings, bandRoot, lib, prepared.furniture)
            yieldForInput()
            automata?.bindChair(roles[SaloonRoomDesign.ROCKING_CHAIR])
            reveal(furnishings)
            Log.i(LOG_TAG, "saloon_decor_visible ms=${SystemClock.elapsedRealtime() - startedAt}")
            yieldForInput()
            val driveMap = if (prepared.drives.mapped) loadPageTexture(lib, DriveBake.TEXTURE_ASSET) else null
            band = BandAutomataRig(lib, ::keep).also {
                it.attach(bandRoot, prepared.clockwork, prepared.cylinder, prepared.shadows, prepared.drives,
                    driveMap, lib.contact(prepared.mechanism.contacts.mask), ::yieldForInput)
            }
            yieldForInput()
            atmosphere = SaloonAtmosphereRig(lib, ::keep).also { it.attach(bandRoot, prepared.textures, ::yieldForInput) }
            airSystems = atmosphere?.systems ?: 0
            yieldForInput()
            reveal(bandRoot)
            lib.finishUploads()
            Log.i(
                LOG_TAG,
                "saloon_scene_ready room=two_storey piano=glazed_player keys=88 " +
                    "mechanism=spoolbox,chain,air_motor,tempo_box,stack,hammers,dampers,sustain,exhausters,reservoir,treadles " +
                    "machines=clock,line_shaft_fans,orrery,glasses,rocking_chair,drum_machine,xylophone,side_gear_towers " +
                    "clockwork_shafts=${prepared.clockwork.size} clockwork_wheels=${prepared.clockwork.size} cylinder_parts=${prepared.cylinder.size} " +
                    "static_meshes=${prepared.room.size + prepared.instruments.sumOf { it.parts.size } + prepared.baked.size + prepared.fixtures[FixtureBake.FIXED].orEmpty().size} lights=$lights " +
                    "baked_pages=$bakedPages instrument_pages=$instrumentPages probes=$probeCount fixture_pages=${if (fixtureMaterial == null) 0 else 1} fixture_rigs=${if (fixtureMaterial == null) 0 else prepared.fixtures.size - 1} contact_wheels=${prepared.shadows.size} baked_parts=${prepared.baked.size} bake_exposure=$bakeExposure live_gain=${if (lights == 0) 0f else liveGain} " +
                    "drive_parts=${if (driveMap == null) 0 else prepared.drives.parts.size} " +
                    "air_systems=$airSystems halos=${atmosphere?.halos ?: 0} moon_beam_sprites=${atmosphere?.beams ?: 0} " +
                    "bottles=${SaloonDecorDesign.BOTTLES.size} pictures=${SaloonDecorDesign.PICTURES.size} prepare_ms=${preparedAt - startedAt} build_ms=${SystemClock.elapsedRealtime() - startedAt}",
            )
            sceneAttached = true
            scheduleFrame()
        } catch (error: Throwable) {
            cleanup()
            throw error
        }
    }

    /** Keep playback and the first hammer strike after the entrance. The opacity
     * controller is temporary so opaque parts can return to the normal depth pass.
     */
    private suspend fun reveal(group: Entity) {
        val fade = OpacityControllerComponent(0f)
        group.components.set(fade)
        group.enabled = true
        val start = awaitFrame()
        while (true) {
            val now = awaitFrame()
            if (released.get()) throw CancellationException("Saloon closed during entrance")
            val t = ((now - start) / 460_000_000f).coerceIn(0f, 1f)
            fade.opacity = t * t * (3f - 2f * t)
            if (t >= 1f) break
        }
        group.components.remove(OpacityControllerComponent::class.java)
    }

    override fun onPerformanceSelected(pieceId: String) {
        releaseAllKeys()
    }

    override fun onHostBackgrounded() {
        runOnMain {
            if (released.get() || hostPaused) return@runOnMain
            hostPaused = true
            if (frameScheduled) {
                Choreographer.getInstance().removeFrameCallback(frameCallback)
                frameScheduled = false
            }
            keyAnimator.cancelAll()
            roll?.setPaused(true)
        }
    }

    override fun onHostForegrounded() {
        runOnMain {
            if (released.get() || !hostPaused) return@runOnMain
            hostPaused = false
            sampleStartNanos = 0L
            sampleFrames = 0
            roll?.setPaused(false)
            if (sceneAttached) {
                scheduleFrame()
            }
        }
    }

    override fun keyDown(
        noteId: Int,
        midi: Int,
        hand: Hand,
        finger: Int,
        velocity: Int,
    ) {
        if (midi !in PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI) return
        rig?.keyDown(midi, velocity, System.nanoTime())
        animateKeys(motionState.press(noteId, midi), pressed = true, velocity = velocity)
        if (motionLogged.compareAndSet(false, true)) {
            runOnMain {
                Log.i(
                    LOG_TAG,
                    "piano_key_motion pivot=rear dip_deg=${PlayerPianoDesign.PRESS_DEGREES} midi=$midi",
                )
            }
        }
    }

    override fun keyUp(
        noteId: Int,
        midi: Int,
    ) {
        val released = motionState.release(noteId, midi)
        val now = System.nanoTime()
        released.forEach { rig?.keyUp(it, now) }
        animateKeys(released, pressed = false)
    }

    override fun releaseAllKeys() {
        val released = motionState.releaseAll()
        val now = System.nanoTime()
        released.forEach { rig?.keyUp(it, now) }
        animateKeys(released, pressed = false)
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        motionState.releaseAll()
        runOnMain {
            cleanup()
            Log.i(LOG_TAG, "saloon_scene_released")
        }
    }

    private fun cleanup() {
        keyAnimator.cancelAll()
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        frameScheduled = false
        sceneAttached = false
        hostPaused = false
        runCatching { roll?.release() }
        roll = null
        runCatching { conductor?.release() }
        conductor = null
        automata = null
        band = null
        atmosphere = null
        liveLamps.clear()
        bakedSurfaces.clear()
        rig = null
        runCatching { stage?.destroy() }
        stage = null
        keyGroups.fill(null)
        meshResources.asReversed().forEach { runCatching { it.close() } }
        meshResources.clear()
        runCatching { library?.close() }
        library = null
    }

    /**
     * Place the scans with their own baked UVs. Lamps with transparent flames and glass
     * still share the original glTF resources. These are also the fallback for stale layouts.
     */
    private suspend fun attachProps(
        root: Entity,
        band: Entity,
        lib: SaloonMaterialLibrary,
        furniture: Map<PropSpec, PreparedMesh>,
    ): Map<String, Entity> {
        val material = if (furniture.isEmpty()) null else loadRoomPage(lib, FurnitureBake.TEXTURE_ASSET)
        val roles = mutableMapOf<String, Entity>()
        val firstLoaded = mutableMapOf<String, Entity>()
        var placed = 0
        var baked = 0
        for (spec in SaloonRoomDesign.PROPS) {
            val mesh = furniture[spec]
            val entity =
                if (mesh != null && material != null) {
                    baked++
                    ModelEntity(keep(mesh.upload()), material).apply { setName(mesh.name) }
                } else runCatching {
                    firstLoaded[spec.asset]?.clone(Entity.CloneOptions(true, true))
                        ?: Entity.loadSuspend(spec.uri).also { firstLoaded[spec.asset] = it }
                }.onFailure { Log.w(LOG_TAG, "saloon_prop_unavailable asset=${spec.asset}", it) }
                    .getOrNull() ?: continue
            check(!released.get()) { "Saloon was released while loading props" }
            entity.transform().apply {
                setPosition(spec.position.vec())
                val half = Math.toRadians(spec.yawDegrees.toDouble() / 2.0)
                setQuaternion(Quat(0f, sin(half).toFloat(), 0f, cos(half).toFloat()))
                setScaleVector(Vector3(spec.scale, spec.scale, spec.scale))
            }
            val parent = if (spec.position == XylophoneAutomatonDesign.LAMP) band else root
            parent.addChild(entity)
            spec.role?.let { roles[it] = entity }
            placed += 1
            yieldForInput()
        }
        Log.i(LOG_TAG, "saloon_props_ready placed=$placed of=${SaloonRoomDesign.PROPS.size} unique=${firstLoaded.size} baked_furniture=$baked")
        return roles
    }

    private fun addStatic(
        parent: Entity,
        mesh: PreparedMesh,
        material: Material,
    ): ModelEntity {
        val resource = keep(mesh.upload())
        return ModelEntity(resource, material).apply {
            setName(mesh.name)
            parent.addChild(this)
        }
    }

    /** The layout and map fail as a pair. Keep the original material on fallback. */
    private suspend fun attachInstrument(
        parent: Entity,
        group: PreparedInstrument,
        lib: SaloonMaterialLibrary,
    ): Boolean {
        val texture = if (group.mapped.isEmpty()) null else withContext(Dispatchers.IO) {
            runCatching {
                TextureResource.load(
                    group.bake.textureAsset,
                    LoadType.FROM_ASSETS,
                    TextureCreateOption().apply { mipmapMode = TextureMipmapMode.GENERATE_ALL },
                )
            }.onFailure { Log.w(LOG_TAG, "instrument_lightmap_unavailable ${group.bake.id}", it) }.getOrNull()
        }
        if (released.get()) {
            texture?.close()
            error("Saloon was released while loading instrument lightmaps")
        }
        texture?.let(lib::keep)
        val finishes = mutableMapOf<SaloonMaterial, Material>()
        // A shared atlas batch may contain several wood species. Rebuild separate
        // source materials if the texture fails rather than using one tint for all.
        val parts = if (texture == null && group.mapped.isNotEmpty()) {
            withContext(Dispatchers.Default) { plainInstrument(group.bake, group.bake.build()) }
        } else group.parts
        check(!released.get())
        for ((material, mesh) in parts) {
            val finish = when {
                texture == null -> finishes.getOrPut(material) { lib.fallback(material) }
                material in group.mapped -> finishes.getOrPut(material) { lib.instrument(material, texture, group.bake) }
                else -> lib.get(material)
            }
            addStatic(parent, mesh, finish)
            yieldForInput()
        }
        return texture != null
    }

    /**
     * The baked architecture: each part glows with its page of the lightmap. Returns the number of
     * pages shown; if a page cannot be loaded its parts fall back to live lighting.
     */
    private suspend fun attachBaked(
        root: Entity,
        prepared: PreparedSaloon,
        lib: SaloonMaterialLibrary,
    ): Int {
        if (prepared.baked.isEmpty()) return 0
        bakeExposure = readTuning(cacheDir, "bake_exposure", DEFAULT_BAKE_EXPOSURE)
        val pages =
            withContext(Dispatchers.IO) {
                prepared.baked.map { it.page }.distinct().associateWith { page ->
                    runCatching {
                        TextureResource.load(
                            SaloonBake.pageAsset(page),
                            LoadType.FROM_ASSETS,
                            TextureCreateOption().apply { mipmapMode = TextureMipmapMode.GENERATE_ALL },
                        )
                    }.onFailure { Log.w(LOG_TAG, "saloon_lightmap_unavailable page=$page", it) }.getOrNull()
                }
            }
        check(!released.get()) { "Saloon was released while loading lightmaps" }
        pages.values.filterNotNull().forEach { lib.keep(it) }
        if (pages.values.any { it == null }) {
            val raw = withContext(Dispatchers.Default) {
                SaloonBake.sources(SaloonBake.room()).map { source ->
                    source.material to PreparedMesh.from("room_${source.material.name.lowercase()}", source.builder)
                }
            }
            check(!released.get())
            for ((surface, mesh) in raw) {
                addStatic(root, mesh, lib.fallback(surface))
                yieldForInput()
            }
            return 0
        }
        val finishes = mutableMapOf<Int, Material>()
        for (part in prepared.baked) {
            val finish = finishes.getOrPut(part.page) {
                lib.baked(requireNotNull(pages[part.page]), bakeExposure * lastLampGain).also { bakedSurfaces += it }
            }
            addStatic(root, part.mesh, finish)
            yieldForInput()
        }
        return pages.size
    }

    private suspend fun loadRoomPage(lib: SaloonMaterialLibrary, path: String): Material? {
        val texture = loadPageTexture(lib, path) ?: return null
        return lib.baked(texture, bakeExposure * lastLampGain).also { bakedSurfaces += it }
    }

    private suspend fun loadPageTexture(lib: SaloonMaterialLibrary, path: String): TextureResource? {
        val texture = withContext(Dispatchers.IO) {
            runCatching {
                TextureResource.load(
                    path,
                    LoadType.FROM_ASSETS,
                    TextureCreateOption().apply { mipmapMode = TextureMipmapMode.GENERATE_ALL },
                )
            }.onFailure { Log.w(LOG_TAG, "saloon_lightmap_unavailable $path", it) }.getOrNull()
        } ?: return null
        if (released.get()) {
            texture.close()
            error("Saloon was released while loading $path")
        }
        return lib.keep(texture)
    }

    /** Fixed fixtures and moving parts share a single mipmapped page and lamp gain.
     * Bind only after the entire set of charts and the texture have loaded successfully.
     */
    private suspend fun attachFixtures(
        root: Entity,
        meshes: Map<String, List<PreparedMesh>>,
        lib: SaloonMaterialLibrary,
    ): Material? {
        val material = if (meshes.isEmpty()) null else loadRoomPage(lib, FixtureBake.TEXTURE_ASSET)
        if (material == null) {
            val raw = withContext(Dispatchers.Default) {
                FixtureBake.roomParts(SaloonBake.room()).entries().filterKeys(FixtureBake::receives).map { (m, b) ->
                    m to PreparedMesh.from("fixture_${m.name.lowercase()}", b)
                }
            }
            check(!released.get())
            for ((m, mesh) in raw) {
                addStatic(root, mesh, lib.fallback(m))
                yieldForInput()
            }
            return null
        }
        for (mesh in meshes.getValue(FixtureBake.FIXED)) {
            addStatic(root, mesh, material)
            yieldForInput()
        }
        return material
    }

    private suspend fun attachDecor(
        root: Entity,
        prepared: PreparedSaloon,
        lib: SaloonMaterialLibrary,
        fixturesBaked: Boolean,
    ) {
        val art = prepared.textures.art
        if (!fixturesBaked) {
            for (picture in SaloonDecorDesign.PICTURES) {
                val bitmap = withContext(Dispatchers.IO) { SaloonTextures.artwork(assets, picture.asset) } ?: continue
                check(!released.get())
                val mesh = PreparedMesh.from("picture_${picture.asset}", SaloonDecorDesign.canvas(picture))
                addStatic(root, mesh, lib.picture(bitmap, roughness = if (picture.framed) 0.42f else 0.9f))
                yieldForInput()
            }
            val finishes = withContext(Dispatchers.Default) { SaloonDecorDesign.finishes() }
            check(!released.get())
            for ((finish, b) in finishes) {
                val mesh = PreparedMesh.from("decor_${finish.name.lowercase()}", b)
                val color = Color4(finish.rgb.r, finish.rgb.g, finish.rgb.b, 1f)
                addStatic(root, mesh, lib.pbr(color, finish.roughness, finish.metallic))
                yieldForInput()
            }
        }
        val night = lib.unlit(Color4(0.006f, 0.008f, 0.016f, 1f))
        addStatic(root, prepared.decor.nightBox, night)
        (prepared.decor.moonlitStreet ?: art["night_street"])?.let { addStatic(root, prepared.decor.street, lib.unlitPicture(it, OUTSIDE_TINT)) }
        art["night_sky"]?.let { addStatic(root, prepared.decor.sky, lib.unlitPicture(it, OUTSIDE_TINT)) }
        addStatic(root, prepared.decor.ground, lib.unlitPicture(prepared.textures.dirt, MOONLIT_GROUND, repeat = true))
        addStatic(root, prepared.decor.porch, lib.unlitPicture(prepared.textures.surface(SaloonSurfaces.FLOOR).diffuse, MOONLIT_WOOD, repeat = true))
        // Last, as they are see-through: the window panes, old crown glass.
        addStatic(root, prepared.decor.windowPanes, windowGlass(lib))
    }

    /**
     * Old crown glass in the windows: dark and nearly clear like the case glass, but rough with
     * its waves, so a lamp across the room glints in it as a soft smear instead of a sharp ball
     * of light floating in the night outside.
     */
    private fun windowGlass(lib: SaloonMaterialLibrary): PhysicallyBasedMaterial =
        lib.keep(
            PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(Color4(0.09f, 0.1f, 0.11f, 1f))
                setRoughness(WINDOW_GLASS_ROUGHNESS)
                setMetallic(0f)
                setOpacity(0.14f)
            }
        )

    private fun attachKeys(
        pianoRoot: Entity,
        prepared: PreparedSaloon,
        lib: SaloonMaterialLibrary,
    ) {
        // Five instanced profiles for 88 independently animated notes. Reuse the ivory
        // finishes across cuts, including the unnotched last C.
        val ivory = List(SaloonTextures.IVORY_VARIANTS, lib::ivoryKey)
        val notes = (PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI).groupBy { KeyProfile.forNote(it) }
        for ((profile, keys) in notes) {
            val instances = keys.map { midi ->
                angles[midi] = 0f
                MeshInstancesResource.Instance(keyId(midi), keyTransform(midi, 0f))
            }
            val sharp = profile == KeyProfile.SHARP
            val name = if (sharp) "ebony_keys" else "ivory_keys_${profile.ordinal}"
            val resource = keep(MeshInstancesResource.create(name, instances))
            val material = if (sharp) lib.ebonyKey() else ivory[profile.ordinal % ivory.size]
            val keysModel = instanced(pianoRoot, name, prepared.keys.getValue(profile), material, resource)
            lib.illuminate(keysModel, SaloonProbe.PIANO)
            for (midi in keys) keyGroups[midi] = resource
        }
    }

    /** The roll paper and its tracker bar; the spools and drive are part of the mechanism rig. */
    private suspend fun attachRollMechanism(pianoRoot: Entity, lib: SaloonMaterialLibrary) {
        val source = rollSource ?: return
        val playerRoll =
            PicoPianoRoll(
                source = source,
                paperMaterial = lib.get(SaloonMaterial.PAPER),
                illuminate = { lib.illuminate(it, SaloonProbe.PIANO) },
                placement =
                    PianoRollPlacement(
                        position = PlayerPianoDesign.ROLL_CENTER.vec(),
                        tiltXDegrees = 0f,
                        width = PlayerPianoDesign.ROLL_WIDTH,
                        height = PlayerPianoDesign.ROLL_HEIGHT,
                        lanePitch = PlayerPianoMechanism.TRACKER_HOLE_PITCH,
                    ),
                mainHandler = mainHandler,
            )
        roll = playerRoll
        playerRoll.attach(pianoRoot, ::yieldForInput)
        if (hostPaused) playerRoll.setPaused(true)
    }

    /**
     * Glass and reflections remain separate from the baked metal of the lamps.
     * The flame sprites and halos breathe with the music.
     */
    private fun attachAmbience(
        root: Entity,
        pianoRoot: Entity,
        prepared: PreparedSaloon,
        lib: SaloonMaterialLibrary,
    ) {
        addStatic(root, prepared.burners, lib.unlit(Color4(1f, 0.62f, 0.24f, 1f)))
        addStatic(root, prepared.lampChimneys, lib.glowBead(LIT_CHIMNEY))
        addStatic(
            pianoRoot,
            PreparedMesh.from("lamp_reflections", SaloonRelief.glazing()),
            lib.additive(prepared.textures.glow, Color4(0.64f, 0.54f, 0.39f, 1f)),
        )
    }

    /** Room lamps plus local lights inside the piano cabinet; returns the light count. */
    private fun addLamps(
        root: Entity,
        pianoRoot: Entity,
    ): Int {
        val room = SaloonRoomDesign.LAMPS
        liveGain = readTuning(cacheDir, "live_gain", DEFAULT_LIVE_GAIN)
        room.forEachIndexed { i, lamp ->
            val color = Color4(lamp.tone.rgb.r, lamp.tone.rgb.g, lamp.tone.rgb.b, 1f)
            val intensity = lamp.lightIntensity * liveGain
            val set: (Float) -> Unit =
                lamp.spot?.let { spot ->
                    val light = spotLight(root, "room_light_$i", lamp.position, color, intensity, lamp.lightRadius, spot)
                    val f: (Float) -> Unit = { light.intensity = it }
                    f
                } ?: pointLight(root, "room_light_$i", lamp.position, color, intensity, lamp.lightRadius).let { light ->
                    val f: (Float) -> Unit = { light.intensity = it }
                    f
                }
            if (lamp.breathes) liveLamps += LiveLamp(set, intensity, phase = i * 2.39f, flickers = lamp.tone == LampTone.FLAME)
        }
        for (lamp in SaloonLightPlan.CASE_LIGHTS) {
            val live = SaloonLightPlan.liveCase(lamp)
            val color = live.tone.rgb.let { Color4(it.r, it.g, it.b, 1f) }
            pointLight(pianoRoot, lamp.name, live.position, color, live.lightIntensity * liveGain, live.lightRadius)
        }
        return room.size + SaloonLightPlan.CASE_LIGHTS.size
    }

    private fun spotLight(
        parent: Entity,
        name: String,
        position: V3,
        color: Color4,
        intensity: Float,
        radius: Float,
        spot: SpotSpec,
    ): SpotLightComponent {
        val light = SpotLightComponent(color, intensity, radius, spot.innerDegrees, spot.outerDegrees, spot.castsShadow)
        Entity().apply {
            setName(name)
            transform().setPosition(position.vec())
            val half = Math.toRadians(spot.pitchDegrees.toDouble() / 2.0)
            transform().setQuaternion(Quat(sin(half).toFloat(), 0f, 0f, cos(half).toFloat()))
            components.set(light)
            parent.addChild(this)
        }
        return light
    }

    private fun pointLight(
        parent: Entity,
        name: String,
        position: V3,
        color: Color4,
        intensity: Float,
        radius: Float,
    ): PointLightComponent {
        val light =
            PointLightComponent(color, intensity, radius).apply {
                this.intensity = intensity
                attenuationRadius = radius
            }
        Entity().apply {
            setName(name)
            transform().setPosition(position.vec())
            components.set(light)
            parent.addChild(this)
        }
        return light
    }

    /**
     * The lamps swell a little with the music's energy, and every kerosene flame flickers on its
     * own; the baked room shimmers with them, much less, since it sums many flames.
     */
    private fun breathe(pulse: PulseFrame) {
        val gain = SaloonChoreography.lampGain(pulse.energy, pulse.activity)
        lastLampGain = gain
        val t = (System.nanoTime() - startNanos) / 1_000_000_000f
        for (lamp in liveLamps) {
            val flicker = if (lamp.flickers) 1f + FLICKER * SaloonChoreography.flicker(t, lamp.phase) else 1f
            lamp.set(lamp.base * gain * flicker)
        }
        val glow = bakeExposure * (1f + (gain - 1f) * 0.55f) * (1f + BAKED_FLICKER * SaloonChoreography.flicker(t, 0.7f))
        if (kotlin.math.abs(glow - shownGlow) > 0.001f) {
            shownGlow = glow
            val tint = Color4(glow, glow * 1.035f, glow * 1.08f, 1f)
            bakedSurfaces.forEach { it.setBaseColor(tint) }
        }
    }

    private var shownGlow = -1f

    private class LiveLamp(
        val set: (Float) -> Unit,
        val base: Float,
        val phase: Float,
        val flickers: Boolean,
    )

    private var lastLampGain = 1f

    /** Scale of every live light, so the live-lit piano and machines match the baked room. */
    private var liveGain = DEFAULT_LIVE_GAIN

    /** Each local environment lights an entire mechanism, including instanced parts.
     * Missing local maps leave those entities under the room environment.
     */
    private suspend fun attachEnvironment(
        root: Entity,
        textures: SaloonTextures,
        lib: SaloonMaterialLibrary,
    ): Int {
        val exponent = readTuning(cacheDir, "ibl_exponent", ENVIRONMENT_EXPONENT)
        var count = 0
        for ((probe, file) in textures.environmentFiles) {
            val texture = withContext(Dispatchers.IO) {
                runCatching {
                    TextureResource.load(file.absolutePath, LoadType.FROM_STORAGE, ImageBasedLightingGenerationOption())
                }.onFailure { Log.w(LOG_TAG, "probe_load_failed ${probe.id}", it) }.getOrNull()
            } ?: continue
            if (released.get()) {
                texture.close()
                error("Saloon was released while loading light probes")
            }
            lib.keep(texture)
            val light = ImageBasedLightSource.Single(texture)
            if (probe == SaloonProbe.ROOM) {
                root.components.set(StageEnvironmentLightingComponent(light, exponent))
                Log.i(LOG_TAG, "saloon_environment_lighting=custom")
            } else {
                val source = Entity().apply { setName("probe_${probe.id}") }
                root.addChild(source)
                source.components.set(ImageBasedLightComponent(light, exponent + probe.exposureOffset))
                lib.register(probe, source)
            }
            count++
        }
        return count
    }

    private fun instanced(
        parent: Entity,
        name: String,
        mesh: PreparedMesh,
        material: Material,
        instances: MeshInstancesResource,
    ): ModelEntity {
        val resource = keep(mesh.upload())
        return ModelEntity(resource, material).apply {
            setName(name)
            requireNotNull(components[ModelComponent::class.java]).meshInstances = instances
            parent.addChild(this)
        }
    }

    /** The air drifts; flames flicker, and leap on heavy bass notes. */
    private fun animateAmbience(pulse: PulseFrame) {
        val t = (System.nanoTime() - startNanos) / 1_000_000_000f
        atmosphere?.frame(t, gust = pulse.bass * pulse.activity)
    }

    private fun updateKey(midi: Int) {
        val instances = keyGroups[midi] ?: return
        instances.update(keyId(midi), keyTransform(midi, angles[midi]))
    }

    private fun keyTransform(
        midi: Int,
        degrees: Float,
    ): Transform {
        val half = Math.toRadians(degrees.toDouble() / 2.0)
        val q = Quat(sin(half).toFloat(), 0f, 0f, cos(half).toFloat())
        return Transform(PlayerPianoDesign.keyCenter(midi, degrees).vec(), q, ONE)
    }

    private fun animateKeys(
        midis: Set<Int>,
        pressed: Boolean,
        velocity: Int = 64,
    ) {
        if (midis.isEmpty() || released.get()) return
        keyAnimator.animate(midis, pressed, velocity)
    }

    private fun scheduleFrame() {
        if (frameScheduled || hostPaused || released.get()) return
        frameScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    /** Owns [resource] until cleanup; SDK resources go global because entities share them. */
    private fun <T : AutoCloseable> keep(resource: T): T {
        (resource as? Resource)?.toGlobal()
        meshResources.add(resource)
        return resource
    }

    private fun Entity.transform(): TransformComponent =
        requireNotNull(components[TransformComponent::class.java]) {
            "PICO entity has no TransformComponent"
        }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post(action)
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "PICO entity operations must run on the main thread"
        }
    }

    companion object {
        const val STAGE_NAME = "saloon_stage"
        const val PIANO_NAME = "player_piano"
        const val SOUND_SOURCE_NAME = "piano_sound_source"
        private const val MOTION_LOG_NANOS = 10_000_000_000L
        /**
         * The baked night panorama is dim. Give the keys and brass a broad reflection even
         * where moving parts are occluded from the direct lamp.
         */
        private const val ENVIRONMENT_EXPONENT = 9.63f

        /** Flicker depth of a kerosene flame's live light, and of the baked room's glow. */
        private const val FLICKER = 0.06f
        private const val BAKED_FLICKER = 0.012f
        private val IDENTITY = Quat(0f, 0f, 0f, 1f)
        private val ONE = Vector3(1f, 1f, 1f)
        private const val LOG_TAG = "AutomaticPiano"

        /**
         * The night outside, unlit: the painted street and sky, the moonlit dirt, and the porch
         * boards in the shade of the porch roof, darker than the street beyond so the near frame,
         * the open street and the far false fronts separate into depth.
         */
        private val OUTSIDE_TINT = Color4(0.95f, 0.95f, 1f, 1f)
        private val MOONLIT_GROUND = Color4(0.135f, 0.155f, 0.215f, 1f)
        private val MOONLIT_WOOD = Color4(0.05f, 0.056f, 0.082f, 1f)

        /** Roughness of the window panes' wavy old glass. */
        private const val WINDOW_GLASS_ROUGHNESS = 1f

        /** A lamp chimney's glass, lit from inside by its flame (linear, added). */
        private val LIT_CHIMNEY = Color4(0.13f, 0.085f, 0.04f, 1f)

        /**
         * The painted street with its night contrast restored: on the headset the unlit backdrop
         * read as flat grey, so the values are spread about a dark pivot (moonlit edges, the
         * lamp-lit window and the moon brighten; the shadows under the porches go deeper), keeping
         * each pixel's hue.
         */
        internal fun moonlitStreet(src: Bitmap): Bitmap {
            val w = src.width
            val h = src.height
            val px = IntArray(w * h)
            src.getPixels(px, 0, w, 0, 0, w, h)
            for (i in px.indices) {
                val c = px[i]
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val k = if (l > 1e-4f) nightContrast(l) / l else 0f
                fun q(v: Float) = ((v * k).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                px[i] = (c and -0x1000000) or (q(r) shl 16) or (q(g) shl 8) or q(b)
            }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        }

        /** Spreads values about [STREET_PIVOT] (sRGB luminance in, out). */
        internal fun nightContrast(l: Float): Float = (STREET_PIVOT * Math.pow((l / STREET_PIVOT).toDouble(), STREET_GAMMA)).toFloat()

        private const val STREET_PIVOT = 0.08f
        private const val STREET_GAMMA = 1.3

        /** Calibrated in the unlit material's colour space. */
        private const val DEFAULT_BAKE_EXPOSURE = 1.55f

        /** Used only by the missing-asset fallback. */
        private const val DEFAULT_LIVE_GAIN = 0.96f

        /**
         * Debug tuning without a rebuild: a number in `cache/saloon/<name>.txt` (write it with
         * `adb shell run-as <package>`) overrides [default]; used for `bake_exposure` and `live_gain`.
         */
        private fun readTuning(
            cacheDir: File,
            name: String,
            default: Float,
        ): Float =
            runCatching { File(cacheDir, "saloon/$name.txt").readText().trim().toFloat() }
                .getOrNull()
                ?.takeIf { it > 0f && it < 100f } ?: default

        /** The baked parts of the room, or null to light the whole room live. */
        private fun loadBake(
            assets: AssetManager,
            shell: MeshSet,
        ): List<BakedPart>? =
            runCatching {
                val layout = assets.open(SaloonBake.LAYOUT_ASSET).use { LightmapLayout.read(it) }
                for (page in 0 until layout.pageCount) assets.open(SaloonBake.pageAsset(page)).close()
                LightmapAtlas.apply(layout, SaloonBake.sources(shell), LightmapAtlas.Partition.ROOM, display = true).also {
                    if (it == null) Log.w(LOG_TAG, "saloon_bake_stale: the room changed since the lightmaps were baked")
                }
            }.onFailure { Log.w(LOG_TAG, "saloon_bake_unavailable", it) }.getOrNull()

        private fun keyId(midi: Int) = "k$midi"

        private fun plainInstrument(bake: InstrumentBake, fixed: MeshSet) =
            fixed.entries().entries.sortedBy { it.key == SaloonMaterial.GLASS }.map { (material, builder) ->
                material to PreparedMesh.from("${bake.id}_${material.name.lowercase()}", builder)
            }

        private fun prepareInstrument(bake: InstrumentBake, assets: AssetManager): PreparedInstrument {
            val fixed = bake.build()
            val mapped = runCatching {
                val layout = assets.open(bake.layoutAsset).use(LightmapLayout::read)
                val partition = if (bake == InstrumentBake.BAND) LightmapAtlas.Partition.BAND else LightmapAtlas.Partition.NONE
                requireNotNull(bake.apply(layout, fixed, partition, display = true)) { "Out-of-date instrument lightmap layout" }
            }.onFailure { Log.w(LOG_TAG, "instrument_lightmap_layout ${bake.id}", it) }
                .getOrNull().orEmpty().groupBy { it.material }
            val parts = if (mapped.isEmpty()) plainInstrument(bake, fixed) else buildList {
                for ((material, chunks) in mapped) {
                    chunks.forEachIndexed { i, part ->
                        val name = "${bake.id}_${material.name.lowercase()}_$i"
                        val mesh = if (instrumentDiffuseGain(material, bake) != null) {
                            PreparedMesh.diffuse(name, part)
                        } else PreparedMesh.from(name, part)
                        add(material to mesh)
                    }
                }
                for ((material, builder) in fixed.entries()) {
                    if (SaloonLooks.of(material) == null) {
                        add(material to PreparedMesh.from("${bake.id}_${material.name.lowercase()}", builder))
                    }
                }
            }
            return PreparedInstrument(bake, parts, mapped.keys)
        }

        private fun prepareDrives(assets: AssetManager): PreparedDrives {
            val sources = DriveBake.sources()
            val baked = runCatching {
                val layout = assets.open(DriveBake.LAYOUT_ASSET).use(LightmapLayout::read)
                requireNotNull(DriveBake.apply(layout, sources, display = true)) { "Out-of-date drive lightmap" }
            }.onFailure { Log.w(LOG_TAG, "drive_lightmap_layout", it) }.getOrNull()
            val meshes = sources.mapValues { (name, source) ->
                val part = baked?.getValue(name)
                val mesh = if (part == null) PreparedMesh.from(name, source.builder) else PreparedMesh.from(name, part)
                source.material to mesh
            }
            return PreparedDrives(meshes, baked != null)
        }

        /** Builds all CPU-side geometry and textures; safe on a background thread. */
        private suspend fun prepare(
            cacheDir: File,
            assets: AssetManager,
        ): PreparedSaloon = coroutineScope {
            // Keep the large atlas meshes serial. Image decoding can overlap the room build
            // without a second set of mesh buffers or any calls to the SDK off the main thread.
            val images = async { SaloonTextures.prepare(cacheDir, assets) }
            // Architecture and fixed instrument surfaces have independent lightmap layouts.
            val shell = SaloonBake.room()
            val baked = loadBake(assets, shell)
            val dressing = FixtureBake.roomParts(shell)
            val fixtures = runCatching {
                val layout = assets.open(FixtureBake.LAYOUT_ASSET).use(LightmapLayout::read)
                val mapped = requireNotNull(FixtureBake.display(layout, FixtureBake.groups(dressing))) { "Out-of-date fixture charts" }
                mapped.mapValues { (name, parts) ->
                    parts.mapIndexed { i, part -> PreparedMesh.diffuse("${name}_$i", part) }
                }
            }.onFailure { Log.w(LOG_TAG, "fixture_lightmap_layout", it) }.getOrDefault(emptyMap())
            val room = MeshSet()
            if (baked == null) for (source in SaloonBake.sources(shell)) room.of(source.material).append(source.builder)
            for ((m, b) in dressing.entries()) if (!FixtureBake.receives(m)) room.of(m).append(b)
            val textures = images.await()
            val decor =
                PreparedDecor(
                    street = PreparedMesh.from("outside_street_view", SaloonDecorDesign.streetBackdrop()),
                    sky = PreparedMesh.from("outside_sky_view", SaloonDecorDesign.skyBackdrop()),
                    ground = PreparedMesh.from("outside_street", SaloonDecorDesign.street()),
                    porch = PreparedMesh.from("outside_porch", SaloonDecorDesign.porch()),
                    nightBox = PreparedMesh.from("outside_night", SaloonDecorDesign.nightBox()),
                    windowPanes = PreparedMesh.from("window_panes", SaloonRoomDesign.windowPanes()),
                    moonlitStreet = textures.art["night_street"]?.let(::moonlitStreet),
                )
            PreparedSaloon(
                textures = textures,
                room = room.entries().map { (m, b) -> m to PreparedMesh.from("room_${m.name.lowercase()}", b) },
                fixtures = fixtures,
                furniture = runCatching {
                    assets.open(FurnitureBake.LAYOUT_ASSET).use { FurnitureBake.read(it, SaloonRoomDesign.PROPS) }
                        .mapValues { (spec, mesh) ->
                            PreparedMesh.furniture("furniture_${SaloonRoomDesign.PROPS.indexOf(spec)}", mesh)
                        }
                }.onFailure { Log.w(LOG_TAG, "furniture_lightmap_layout", it) }.getOrDefault(emptyMap()),
                baked = baked.orEmpty().mapIndexed { i, part ->
                    BakedMesh(part.page, part.material, PreparedMesh.diffuse("baked_${part.material.name.lowercase()}_${part.page}_$i", part))
                },
                instruments = InstrumentBake.entries.map { prepareInstrument(it, assets) },
                drives = prepareDrives(assets),
                keys = KeyProfile.entries.associateWith { PreparedMesh.from("key_${it.name.lowercase()}", it.mesh()) },
                lampChimneys = PreparedMesh.from("lamp_chimneys", SaloonAutomataDesign.lampChimneys()),
                burners = PreparedMesh.from("lamp_wicks", SaloonAtmosphereDesign.burners()),
                decor = decor,
                mechanism = PreparedMechanism.build(),
                automata = PreparedAutomata.build(),
                cylinder = MusicBarrel.movingParts().mapValues { (material, mesh) ->
                    PreparedMesh.from("cylinder_${material.name.lowercase()}", mesh)
                },
                shadows = ClockworkShadow.prepare(),
                clockwork = BandClockwork.ALL.flatMap { bank ->
                    bank.rotors.map { rotor ->
                        rotor to PreparedMesh.from("clockwork_${bank.name}_${rotor.shaft.name}", rotor.mesh())
                    }
                }.toMap(),
            )
        }
    }
}

class PreparedInstrument(
    val bake: InstrumentBake,
    val parts: List<Pair<SaloonMaterial, PreparedMesh>>,
    val mapped: Set<SaloonMaterial>,
)

class PreparedDrives(
    val parts: Map<String, Pair<SaloonMaterial, PreparedMesh>>,
    val mapped: Boolean,
)

class PreparedSaloon(
    val textures: SaloonTextures,
    val room: List<Pair<SaloonMaterial, PreparedMesh>>,
    val baked: List<BakedMesh>,
    val fixtures: Map<String, List<PreparedMesh>>,
    val furniture: Map<PropSpec, PreparedMesh>,
    val instruments: List<PreparedInstrument>,
    val drives: PreparedDrives,
    val keys: Map<KeyProfile, PreparedMesh>,
    val lampChimneys: PreparedMesh,
    val burners: PreparedMesh,
    val decor: PreparedDecor,
    val mechanism: PreparedMechanism,
    val automata: PreparedAutomata,
    val cylinder: Map<SaloonMaterial, PreparedMesh>,
    val clockwork: Map<BandClockwork.Rotor, PreparedMesh>,
    val shadows: Map<BandClockwork.Rotor, ClockworkShadow>,
)

/** One baked part of the architecture: a material's triangles on one lightmap page. */
class BakedMesh(
    val page: Int,
    val material: SaloonMaterial,
    val mesh: PreparedMesh,
)

/** CPU-side meshes of the windows and night outside. */
class PreparedDecor(
    val street: PreparedMesh,
    val sky: PreparedMesh,
    val ground: PreparedMesh,
    val porch: PreparedMesh,
    val nightBox: PreparedMesh,
    /** The windows' glass, drawn with its own rough material. */
    val windowPanes: PreparedMesh,
    /** The street backdrop with its night contrast restored, or null to show the painting as is. */
    val moonlitStreet: Bitmap?,
)

internal fun V3.vec(): Vector3 = Vector3(x, y, z)
