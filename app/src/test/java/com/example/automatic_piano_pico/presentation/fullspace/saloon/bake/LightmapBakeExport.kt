package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import com.example.automatic_piano_pico.presentation.fullspace.saloon.KeyProfile
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MeshBuilder
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MeshSet
import com.example.automatic_piano_pico.presentation.fullspace.saloon.BandAutomataDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.BandClockwork
import com.example.automatic_piano_pico.presentation.fullspace.saloon.OrreryDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.BandCouplingDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.DrumMachineDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MachineDrives
import com.example.automatic_piano_pico.presentation.fullspace.saloon.PlayerPianoGears
import com.example.automatic_piano_pico.presentation.fullspace.saloon.XylophoneAutomatonDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.PlayerPianoDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.PlayerPianoMechanism
import com.example.automatic_piano_pico.presentation.fullspace.saloon.ProceduralTextures
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MusicBarrel
import com.example.automatic_piano_pico.presentation.fullspace.saloon.Rot3
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonAutomataDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonDecorDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonLightPlan
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonLooks
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonMaterial
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonRoomDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonPreviewExport
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SurfaceSource
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import org.junit.Test

/**
 * Tool, not an assertion: when `SALOON_BAKE_DIR` is set, writes everything the Blender bake
 * (`tools/saloon_assets/bake_lightmaps.py`) needs into that directory:
 *
 * - `layout.bin`: the lightmap layout the app ships with the baked pages;
 * - `page_N.bin`: the baked surfaces of page N, split by material, with both UV sets;
 * - `occluders.bin`: everything else that stands still (piano case, machines' frames, glass,
 *   metal trim), which is not baked but casts shadows and bounces light;
 * - in SALOON_CONTACTS mode, instrument layouts and meshes replace the parked occluders;
 * - `textures/`: the painted textures (`.argb`: int32 size, then size² ARGB pixels from the top
 *   row), so the bake sees the same colours as the app;
 * - `scene.json`: the parts of each binary, every material's look, the props and the lights.
 *
 * Binaries are little-endian float32 positions, normals, uv0 and uv1 (v down from the image top)
 * and int32 triangle indices, one part after another.
 */
class LightmapBakeExport {
    @Test
    fun exportWhenRequested() {
        val dir = System.getenv("SALOON_BAKE_DIR")?.let(::File) ?: return
        dir.mkdirs()
        val room = SaloonBake.room()
        val layout = SaloonBake.layout(room)
        File(dir, "layout.bin").outputStream().use { layout.write(it) }
        val parts = requireNotNull(LightmapAtlas.apply(layout, SaloonBake.sources(room)))

        val json = StringBuilder("{\n")
        val contacts = System.getenv("SALOON_CONTACTS") == "1"
        if (contacts) appendInstruments(json, dir)
        json.append("  \"pageSize\": ${layout.pageSize},\n  \"pages\": [\n")
        for (page in 0 until layout.pageCount) {
            val mine = parts.filter { it.page == page }
            val file = "page_$page.bin"
            json.append("    {\"file\": \"$file\", \"parts\": [")
            json.append(writeParts(File(dir, file), mine.map { Chunk(it.material.name, it.positions, it.normals, it.uv0, it.uv1, it.indices) }))
            json.append("]}${if (page + 1 < layout.pageCount) "," else ""}\n")
        }
        json.append("  ],\n")

        val at = SaloonRoomDesign.PIANO_POSITION
        val playing = System.getenv("SALOON_PLAYING") == "1"
        require(!playing || !contacts)
        if (!contacts) appendOccluders(json, dir, playing, at, room)

        // Materials, with the textures the bake paints them with.
        val textures = File(dir, "textures").apply { mkdirs() }
        val assets = File("src/main/assets").absoluteFile
        if (playing) appendRoomPreview(json, dir, assets) else appendFixtures(json, dir, assets, room)
        json.append("  \"materials\": {\n")
        val materials = SaloonMaterial.entries
        materials.forEachIndexed { i, m ->
            val look = SaloonLooks.of(m)
            val texture =
                look?.source?.let { source ->
                    source.finishId?.let { File(assets, "saloon/finish/${it}_diffuse.png").absolutePath }
                        ?: source.scanId?.let { File(assets, "saloon/tex/${it}_diffuse.jpg").absolutePath }
                        ?: painted(textures, source).absolutePath
                }
            json.append("    \"${m.name}\": {")
            json.append("\"tileU\": ${m.uvTileMeters}, \"tileV\": ${m.uvTileV}, ")
            if (look != null) {
                json.append("\"tint\": [${look.tint.r}, ${look.tint.g}, ${look.tint.b}], ")
                json.append("\"roughness\": ${look.roughness ?: 0.6f}, \"metallic\": ${look.metallic}, ")
                if (playing) {
                    look.source?.finishId?.let { id ->
                        val mask = File(assets, "saloon/finish/${id}_rough.png")
                        val normal = File(assets, "saloon/finish/${id}_normal.png")
                        json.append("\"mask\": \"${mask.absolutePath}\", \"normal\": \"${normal.absolutePath}\", \"strength\": ${look.normalScale}, ")
                    }
                }
                json.append("\"texture\": ${texture?.let { "\"$it\"" } ?: "null"}")
            } else {
                json.append("\"special\": true")
            }
            json.append("}${if (i + 1 < materials.size) "," else ""}\n")
        }
        json.append("  },\n")

        json.append("  \"props\": [\n")
        SaloonRoomDesign.PROPS.forEachIndexed { i, p ->
            val glb = File(assets, "saloon/props/${p.asset.lowercase()}.glb").absolutePath
            json.append("    {\"asset\": \"${p.asset}\", \"file\": \"$glb\", \"position\": ${vec(p.position)}, \"yaw\": ${p.yawDegrees}, \"scale\": ${p.scale}}")
            json.append("${if (i + 1 < SaloonRoomDesign.PROPS.size) "," else ""}\n")
        }
        json.append("  ],\n")

        json.append("  \"lights\": [\n")
        val lights = if (playing || contacts) {
            SaloonLightPlan.BAKE.mapNotNull { light ->
                when {
                    light.name == "piano_lamp" -> SaloonLightPlan.PERFORMANCE_LANTERN
                    light.name.startsWith("machine_lantern") -> light.copy(candela = SaloonLightPlan.MACHINE_LIVE_CANDELA, sourceRadius = 0.019f)
                    light.name.startsWith("piano_cabinet") || light.name.startsWith("piano_gear") -> null
                    else -> light
                }
            } + SaloonLightPlan.CASE_LIGHTS.map { it.copy(position = it.position + at) }
        } else SaloonLightPlan.BAKE
        lights.forEachIndexed { i, l ->
            json.append("    {\"name\": \"${l.name}\", \"position\": ${vec(l.position)}, \"candela\": ${l.candela}, ")
            json.append("\"color\": [${l.tone.rgb.r}, ${l.tone.rgb.g}, ${l.tone.rgb.b}], \"radius\": ${l.sourceRadius}")
            l.spot?.let { s ->
                json.append(", \"spot\": {\"pitch\": ${s.pitchDegrees}, \"inner\": ${s.innerDegrees}, \"outer\": ${s.outerDegrees}}")
            }
            l.window?.let { w ->
                json.append(", \"window\": {\"width\": ${w.width}, \"height\": ${w.height}, \"facing\": ${vec(w.facing)}, \"beam\": ${vec(w.beam)}}")
            }
            json.append("}${if (i + 1 < lights.size) "," else ""}\n")
        }
        json.append("  ],\n")
        // Room bounds and the paths people wear into the floor: door to bar, piano and card table.
        val r = SaloonRoomDesign
        val door = "[0.0, ${r.FRONT - 0.3f}]"
        json.append("  \"room\": {\"left\": ${r.LEFT}, \"right\": ${r.RIGHT}, \"back\": ${r.BACK}, \"front\": ${r.FRONT}, \"ceiling\": ${r.CEILING}, ")
        json.append("\"paths\": [[$door, [${r.BAR_FRONT_X + 0.5f}, 1.3]], [$door, [0.0, -1.2]], [$door, [${r.CARD_TABLE.x - 0.6f}, ${r.CARD_TABLE.z}]]]},\n")
        json.append("  \"guestEye\": [0.0, 1.6, 0.0]\n}\n")
        File(dir, "scene.json").writeText(json.toString())
        println("bake export: ${parts.size} parts on ${layout.pageCount} pages, ${lights.size} lights -> $dir")
    }

    /** The bake sees the parked silhouette. Design views get one rigid body per
     * independent spindle so a camera can record the very same shapes in motion.
     */
    private fun appendClockwork(json: StringBuilder, dir: File, playing: Boolean): List<Chunk> {
        val parked = mutableListOf<Chunk>()
        val bodies = mutableListOf<String>()
        val fronts = mutableListOf<String>()
        fun body(name: String, pivot: V3, axis: V3, turns: Double, chunks: List<Chunk>) {
            if (!playing) {
                parked.addAll(chunks)
                return
            }
            val file = File(dir, "$name.bin")
            val parts = writeParts(file, chunks)
            bodies += """{"file":"${file.name}", "pivot":${vec(pivot)}, "axis":${vec(axis)}, "turns":$turns, "parts":[$parts]}"""
        }
        for (bank in BandClockwork.ALL) {
            val axis = bank.placement.rotation.apply(V3(0f, 0f, 1f))
            if (playing) {
                val frame = bank.bounds
                val center = bank.placement.place(V3(frame.across(0.5f), frame.up(0.5f), bank.centre.pivot.z))
                val width = frame.right - frame.left
                val height = frame.top - frame.bottom
                fronts += """{"name":"${bank.name}", "center":${vec(center)}, "normal":${vec(axis)}, "width":$width, "height":$height}"""
            }
            for (rotor in bank.rotors) {
                val at = bank.placement.place(rotor.pivot)
                val angle = Math.toDegrees(rotor.radians(0.0).toDouble()).toFloat()
                val rotation = bank.placement.rotation * Rot3.aboutZ(angle)
                val pose: (V3) -> V3 = { v -> at + rotation.apply(v) }
                val chunks = posedMeshes(mapOf(rotor.material.name to listOf(rotor.mesh() to pose)))
                body("works_${bank.name}_${rotor.shaft.name}", at, axis, rotor.turnsPerSecond, chunks)
            }
        }
        val kit = BandClockwork.DRUMS.placement
        val onCylinder: (V3) -> V3 = { v -> kit.place(MusicBarrel.PIVOT + v) }
        val cylinder = MusicBarrel.movingParts().entries.associate { (material, mesh) ->
            material.name to listOf(mesh to onCylinder)
        }
        body("music_barrel", kit.place(MusicBarrel.PIVOT), kit.rotation.apply(V3(1f, 0f, 0f)),
            MusicBarrel.TURNS_PER_SECOND, posedMeshes(cylinder))
        for (orbit in OrreryDesign.ORBITS) {
            val chunks = posedMeshes(SaloonPreviewExport().orreryAction(orbit))
            body("orbit_${orbit.name}", orbit.pivot, V3(0f, 1f, 0f), 1.0 / orbit.periodSeconds, chunks)
        }
        if (playing) json.append("  \"fronts\": [${fronts.joinToString()}],\n")
        if (playing) json.append("  \"clockwork\": [${bodies.joinToString()}],\n")
        return parked
    }

    /** Keep the posed room out of the static bake, including the occluder pass. The image
     * surfaces use the runtime's vertices, orientation and bottom-up UVs for each wall.
     */
    private fun appendRoomPreview(json: StringBuilder, dir: File, assets: File) {
        val pictures = SaloonDecorDesign.PICTURES
        val canvases = pictures.map { p ->
            val b = SaloonDecorDesign.canvas(p)
            Chunk(p.asset, b.positionsArray(), b.normalsArray(), b.uvArray(), null, b.indexArray())
        }
        val file = File(dir, "room_preview.bin")
        val parts = posedMeshes(SaloonPreviewExport().roomAction(includeOrrery = false)) + canvases
        json.append("  \"roomPreview\": {\"file\": \"${file.name}\", \"parts\": [")
        json.append(writeParts(file, parts))
        json.append("], \"pictures\": {\n")
        json.append(pictures.joinToString(",\n") { p ->
            val image = File(assets, "saloon/art/${p.asset}.jpg")
            require(image.isFile) { "Missing picture $image" }
            val roughness = if (p.framed) 0.42f else 0.9f
            "    \"${p.asset}\": {\"texture\": \"${image.absolutePath}\", \"roughness\": $roughness}"
        })
        json.append("\n  }},\n")
    }

    private fun appendFixtures(json: StringBuilder, dir: File, assets: File, room: MeshSet) {
        val groups = FixtureBake.groups(FixtureBake.roomParts(room))
        val layout = FixtureBake.layout(groups)
        File(dir, "fixtures_layout.bin").outputStream().use { layout.write(it) }
        val materials = mutableListOf<String>()
        val fixed = mutableListOf<Chunk>()
        val moving = mutableListOf<Chunk>()
        val charts = layout.sources.iterator()
        for (group in groups) for (r in group.receivers) {
            val single = LightmapLayout(layout.pageSize, 1, listOf(charts.next()))
            val part = requireNotNull(LightmapAtlas.apply(single, listOf(r.source))).single()
            val p = r.picture
            val f = r.finish
            val name = p?.asset ?: f?.let { "finish_${it.name}" } ?: part.material.name
            if (p != null) {
                val image = File(assets, "saloon/art/${p.asset}.jpg")
                require(image.isFile) { "Missing picture $image" }
                materials += """"$name":{"texture":"${image.absolutePath}","tint":[1,1,1],"clamp":true,"metallic":0,"roughness":${if (p.framed) 0.55f else 0.9f}}"""
            } else if (f != null) {
                val c = f.rgb
                materials += """"$name":{"texture":null,"tint":[${c.r},${c.g},${c.b}],"roughness":${f.roughness},"metallic":${f.metallic}}"""
            }
            val chunks = if (group.pivot == null) fixed else moving
            chunks += Chunk(name, part.positions, part.normals, part.uv0, part.uv1, part.indices)
        }
        json.append("  \"fixtures\": {\"size\": ${layout.pageSize},\n")
        for ((id, chunks) in listOf("fixed" to fixed, "moving" to moving)) {
            val file = File(dir, "fixtures_$id.bin")
            json.append("    \"$id\": {\"file\":\"${file.name}\", \"parts\":[${writeParts(file, chunks)}]},\n")
        }
        json.append("    \"materials\": {${materials.joinToString()}}},\n")
    }

    /** Preserve the action's UVs and rotate its normals, including scaled bellows and paper.
     * The preview's three basis axes stay perpendicular, so inverse-transpose is column / length².
     */
    private fun posedMeshes(action: Map<String, List<Pair<MeshBuilder, (V3) -> V3>>>): List<Chunk> = buildList {
        for ((name, parts) in action) {
            val material = when (name) {
                "IVORY_KEY" -> SaloonMaterial.IVORY
                "EBONY_KEY" -> SaloonMaterial.EBONY_TRIM
                else -> SaloonMaterial.valueOf(name)
            }
            for ((mesh, pose) in parts) {
                val p = mesh.positionsArray()
                val n = mesh.normalsArray()
                val origin = pose(V3.ZERO)
                fun axis(v: V3): V3 {
                    val a = pose(v) - origin
                    return a * (1f / (a.length() * a.length()))
                }
                val x = axis(V3(1f, 0f, 0f))
                val y = axis(V3(0f, 1f, 0f))
                val z = axis(V3(0f, 0f, 1f))
                for (i in p.indices step 3) {
                    val q = pose(V3(p[i], p[i + 1], p[i + 2]))
                    val normal = (x * n[i] + y * n[i + 1] + z * n[i + 2]).normalized()
                    p[i] = q.x
                    p[i + 1] = q.y
                    p[i + 2] = q.z
                    n[i] = normal.x
                    n[i + 1] = normal.y
                    n[i + 2] = normal.z
                }
                add(Chunk(material.name, p, n, mesh.uvArray(), null, mesh.indexArray()))
            }
        }
    }

    private fun appendOccluders(json: StringBuilder, dir: File, playing: Boolean, at: V3, room: MeshSet) {
        // Occluders: the live parts of the room and everything that stands still in it.
        val still = MeshSet()
        for ((m, b) in FixtureBake.roomParts(room).entries()) {
            if (playing || !FixtureBake.receives(m)) still.of(m).append(b)
        }
        BandAutomataDesign.build(still)
        if (playing) for ((finish, b) in SaloonDecorDesign.finishes()) still.of(finish.bakeAs).append(b)
        still.of(SaloonMaterial.GLASS).append(SaloonRoomDesign.windowPanes())
        val piano = MeshSet().also {
            PlayerPianoDesign.buildCase(it)
            PlayerPianoMechanism.buildStatic(it)
        }
        for ((m, b) in piano.entries()) still.of(m).appendTransformed(b, Rot3.IDENTITY, V3.ZERO, at)
        // SALOON_PLAYING is for design previews only. Keep the normal bake at rest.
        if (!playing) {
            // The glass bases stay on the surface. Their 1.8 mm rattle is narrower
            // than the penumbra of the oil lamp. The preview already places these.
            val glass = SaloonAutomataDesign.tumbler()
            val drink = SaloonAutomataDesign.whiskey()
            for (p in SaloonRoomDesign.GLASSES) {
                still.of(SaloonMaterial.GLASS).appendTransformed(glass, Rot3.IDENTITY, V3.ZERO, p)
                still.of(SaloonMaterial.WHISKEY).appendTransformed(drink, Rot3.IDENTITY, V3.ZERO, p)
            }
            for (midi in PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI) {
                val black = PianoKeyboardGeometry.isBlack(midi)
                val key = KeyProfile.forNote(midi).mesh()
                still.of(if (black) SaloonMaterial.EBONY_TRIM else SaloonMaterial.IVORY)
                    .appendTransformed(key, Rot3.IDENTITY, V3.ZERO, PlayerPianoDesign.keyCenter(midi, 0f) + at)
            }
            // Moving parts at rest still cast their shadows: the gear wheels and the band's strikers.
            for (train in PlayerPianoGears.TRAINS) {
                for (shaft in train.shafts) {
                    still.of(SaloonMaterial.BRASS).appendTransformed(PlayerPianoGears.shaftWheels(train, shaft), Rot3.IDENTITY, V3.ZERO, V3(0f, shaft.y, shaft.z) + at)
                }
            }
        }
        val kit = DrumMachineDesign
        for (s in kit.STRIKERS) {
            still.of(s.arm).appendTransformed(kit.arm(s), kit.PLACEMENT.rotation, V3.ZERO, kit.PLACEMENT.place(s.pivot))
            still.of(s.ball).appendTransformed(kit.ballHead(s.ballRadius), kit.PLACEMENT.rotation, V3.ZERO, kit.PLACEMENT.place(s.pivot + s.headRest))
        }
        still.of(SaloonMaterial.BRASS).appendTransformed(kit.cymbal(), kit.PLACEMENT.rotation * Rot3.aboutX(kit.CYMBAL_TILT), V3.ZERO, kit.PLACEMENT.place(kit.CYMBAL))
        still.of(SaloonMaterial.STEEL).appendTransformed(kit.triangle(), kit.PLACEMENT.rotation, V3.ZERO, kit.PLACEMENT.place(kit.TRIANGLE_HOOK))
        // The drive standards beside the piano at rest: gears, coupling, flywheel, miter, the pinned
        // drum, and the flyball governor with its balls hanging.
        for (drive in MachineDrives.ALL) {
            for (shaft in drive.train.shafts) {
                still.of(MachineDrives.material(drive, shaft)).appendTransformed(MachineDrives.shaftMesh(drive, shaft), Rot3.IDENTITY, V3.ZERO, V3(0f, shaft.y, shaft.z))
            }
            val governor = BandCouplingDesign.posedGovernor(drive, BandCouplingDesign.MIN_DEGREES, drive.spindlePhase)
            for ((m, b) in governor.entries()) still.of(m).append(b)
        }
        // The pneumatic motors at rest: each bellows' moving board and its push rod.
        for (s in kit.STRIKERS) {
            val deg = s.bellowsDegrees(0f)
            still.of(s.boardWood).appendTransformed(PlayerPianoMechanism.bellowsBoard(s.bellows), kit.PLACEMENT.rotation * Rot3.aboutX(-deg), V3.ZERO, kit.PLACEMENT.place(s.boardOrigin))
            still.of(SaloonMaterial.STEEL).appendTransformed(MeshBuilder().also { PlayerPianoMechanism.tube(it, s.lidTip(deg), s.crankAt(0f), 0.0035f) }, kit.PLACEMENT.rotation, V3.ZERO, kit.PLACEMENT.position)
        }
        val xy = XylophoneAutomatonDesign
        for (midi in xy.FIRST_MIDI..xy.LAST_MIDI) {
            val s = xy.striker(midi)
            val pivot = xy.PLACEMENT.place(xy.malletPivot(midi))
            still.of(s.arm).appendTransformed(xy.malletArm(s), xy.PLACEMENT.rotation, V3.ZERO, pivot)
            still.of(s.ball).appendTransformed(xy.malletHead(s), xy.PLACEMENT.rotation, V3.ZERO, pivot)
            val x = V3(xy.barX(midi), 0f, 0f)
            val deg = s.bellowsDegrees(0f)
            val board = xy.PLACEMENT.rotation * Rot3.aboutX(-deg)
            still.of(s.boardWood).appendTransformed(xy.pneumaticBoard(s), board, V3.ZERO, xy.PLACEMENT.place(s.boardOrigin + x))
            still.of(SaloonMaterial.LEATHER).appendTransformed(xy.pneumaticCloth(s), board, V3.ZERO, xy.PLACEMENT.place(s.boardOrigin + x))
            still.of(SaloonMaterial.STEEL).appendTransformed(MeshBuilder().also { PlayerPianoMechanism.tube(it, s.lidTip(deg) + x, s.crankAt(0f) + x, 0.0018f, 6) }, xy.PLACEMENT.rotation, V3.ZERO, xy.PLACEMENT.position)
        }
        val occluders = still.entries().map { (m, b) -> Chunk(m.name, b.positionsArray(), b.normalsArray(), b.uvArray(), null, b.indexArray()) }
        val parked = appendClockwork(json, dir, playing)
        val moving = if (playing) posedMeshes(SaloonPreviewExport().pianoAction()) else emptyList()
        json.append("  \"occluders\": {\"file\": \"occluders.bin\", \"parts\": [")
        json.append(writeParts(File(dir, "occluders.bin"), occluders + moving + parked))
        json.append("]},\n")
    }

    /** Two local atlases share a world-space bake. The runtime keeps the piano under its own root. */
    private fun appendInstruments(json: StringBuilder, dir: File) {
        appendDrives(json, dir)
        val probes = SaloonProbe.entries.filter { it.drive == null }.joinToString { probe ->
            """{"name":"${probe.id}","position":${vec(probe.position)},"width":${probe.width}}"""
        }
        json.append("  \"probes\": [$probes],\n")
        val pages = InstrumentBake.entries.map { group ->
            val src = group.sources(group.build())
            val layout = group.layout(src)
            File(dir, group.layoutAsset.substringAfterLast('/')).outputStream().use { layout.write(it) }
            val chunks = requireNotNull(LightmapAtlas.apply(layout, src)).map { part ->
                val p = part.positions
                for (i in p.indices step 3) {
                    p[i] += group.origin.x
                    p[i + 1] += group.origin.y
                    p[i + 2] += group.origin.z
                }
                Chunk(part.material.name, p, part.normals, part.uv0, part.uv1, part.indices)
            }
            val file = File(dir, "${group.id}.bin")
            val parts = writeParts(file, chunks)
            """{"name":"${group.id}","size":${group.size},"file":"${file.name}","parts":[$parts]}"""
        }
        json.append("  \"instruments\": [${pages.joinToString()}],\n")
    }

    /** A full turn of the pinned drum spans two bars. Use five phases coprime to
     * both gear ratios so the crank, intermediate and drum all sample distinct angles.
     */
    private fun appendDrives(json: StringBuilder, dir: File) {
        val sources = DriveBake.sources()
        val layout = DriveBake.layout(sources)
        File(dir, DriveBake.LAYOUT_ASSET.substringAfterLast('/')).outputStream().use { layout.write(it) }
        val parts = requireNotNull(DriveBake.apply(layout, sources))
        val probes = SaloonProbe.entries.filter { it.drive != null }.joinToString { probe ->
            """{"name":"${probe.id}","position":${vec(probe.position)},"width":${probe.width}}"""
        }
        val poses = (0..4).joinToString { phase ->
            val chunks = mutableListOf<Chunk>()
            fun place(name: String, rotation: Rot3, translation: V3) {
                val part = parts.getValue(name)
                fun transform(src: FloatArray, offset: V3): FloatArray {
                    val result = FloatArray(src.size)
                    for (i in src.indices step 3) {
                        val v = rotation.apply(V3(src[i], src[i + 1], src[i + 2])) + offset
                        result[i] = v.x
                        result[i + 1] = v.y
                        result[i + 2] = v.z
                    }
                    return result
                }
                chunks += Chunk(part.material.name, transform(part.positions, translation),
                    transform(part.normals, V3.ZERO), part.uv0, part.uv1, part.indices)
            }
            fun degrees(rad: Float) = Math.toDegrees(rad.toDouble()).toFloat()
            val g = BandCouplingDesign
            val spread = g.governorDegrees(phase / 4f)
            for (d in MachineDrives.ALL) {
                val crank = d.inputRadians(phase * 2.0 / 5)
                for (shaft in d.train.shafts) {
                    place("${shaft.name}_shaft", Rot3.aboutX(degrees(shaft.angle(crank))), V3(0f, shaft.y, shaft.z))
                }
                val turn = Rot3.aboutY(degrees(d.spindleRadians(d.crank.angle(crank))))
                val name = "${d.name}_governor"
                fun pivot(v: V3) = d.spindleBase + turn.apply(v)
                place(name, turn, d.spindleBase)
                for ((k, sign) in listOf(1f, -1f).withIndex()) {
                    place("${name}_arm_$k", turn * Rot3.aboutZ(sign * spread), pivot(g.hinge(sign)))
                    place("${name}_link_$k", turn * Rot3.aboutZ(g.linkDegrees(spread, sign)), pivot(g.linkFoot(spread, sign)))
                }
                place("${name}_sleeve", turn, pivot(V3(0f, g.sleeveY(spread), 0f)))
            }
            check(chunks.size == parts.size)
            val file = File(dir, "drives_$phase.bin")
            """{"file":"${file.name}","parts":[${writeParts(file, chunks)}]}"""
        }
        json.append("  \"drives\": {\"size\":${DriveBake.SIZE},\"probes\":[$probes],\"poses\":[$poses]},\n")
    }

    private class Chunk(
        val material: String,
        val positions: FloatArray,
        val normals: FloatArray,
        val uv0: FloatArray,
        val uv1: FloatArray?,
        val indices: IntArray,
    )

    /** Writes the chunks one after another; returns their JSON descriptions. */
    private fun writeParts(
        file: File,
        chunks: List<Chunk>,
    ): String {
        val entries = ArrayList<String>()
        FileChannel.open(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE).use { ch ->
            var offset = 0L
            for (c in chunks) {
                val vertices = c.positions.size / 3
                val bytes = 4 * (c.positions.size + c.normals.size + c.uv0.size + (c.uv1?.size ?: 0) + c.indices.size)
                val buf = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)
                c.positions.forEach { buf.putFloat(it) }
                c.normals.forEach { buf.putFloat(it) }
                c.uv0.forEach { buf.putFloat(it) }
                c.uv1?.forEach { buf.putFloat(it) }
                c.indices.forEach { buf.putInt(it) }
                buf.flip()
                while (buf.hasRemaining()) ch.write(buf)
                entries += "{\"material\": \"${c.material}\", \"offset\": $offset, \"vertices\": $vertices, \"indices\": ${c.indices.size}, \"uv1\": ${c.uv1 != null}}"
                offset += bytes
            }
        }
        return entries.joinToString(", ")
    }

    private fun painted(
        dir: File,
        source: SurfaceSource,
    ): File {
        val file = File(dir, "${source.name.lowercase()}.argb")
        if (file.isFile) return file
        val size = if (source == SurfaceSource.ACTION_WOOD || source == SurfaceSource.ROLL_PAPER) 256 else 512
        val pixels =
            when (source) {
                SurfaceSource.ROLL_PAPER -> ProceduralTextures.paperPixels(size)
                SurfaceSource.ACTION_WOOD -> ProceduralTextures.maplePixels(size)
                SurfaceSource.TIN -> ProceduralTextures.pressedTinPixels(size, normal = false)
                SurfaceSource.WALLPAPER -> ProceduralTextures.wallpaperPixels(size)
                SurfaceSource.METAL_WEAR -> ProceduralTextures.metalWearPixels(size, roughnessMap = false)
                SurfaceSource.FELT -> ProceduralTextures.feltPixels(size)
                SurfaceSource.IVORY -> ProceduralTextures.agedIvoryPixels(size, seed = 40)
                SurfaceSource.VENEER -> ProceduralTextures.veneerPixels(size, roughnessMap = false)
                SurfaceSource.VENEER_TURNED -> ProceduralTextures.veneerPixels(size, roughnessMap = false, turned = true)
                SurfaceSource.CALFSKIN -> ProceduralTextures.calfskinPixels(size, roughnessMap = false)
                else -> error("$source is a scan")
            }
        return writePixels(file, size, pixels)
    }

    private fun writePixels(file: File, size: Int, pixels: IntArray): File {
        val buf = ByteBuffer.allocate(4 + 4 * pixels.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(size)
        pixels.forEach { buf.putInt(it) }
        file.writeBytes(buf.array())
        return file
    }

    private fun vec(v: V3) = "[${v.x}, ${v.y}, ${v.z}]"
}
