package com.example.automatic_piano_pico.presentation.fullspace.roll

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Supplies the scheduler-owned performance and visual playback position to the roll. */
interface PianoRollSource {
    fun rollPerformance(): Performance?

    fun rollPositionSeconds(): Double

    /** Selected speed while playing, zero during pause, loading, stop or completion. */
    fun rollPlaybackRate(): Double
}

/** Physical layout of the roll window, in metres, relative to its parent entity. */
data class PianoRollPlacement(
    val position: Vector3,
    val tiltXDegrees: Float,
    val width: Float,
    val height: Float,
    val lanePitch: Float,
)

/**
 * Map the score's dense note indices directly to the fixed pool. The prefix of [order] is
 * occupied and the suffix is free. Free departed notes before admitting new ones, so a
 * seek between full windows also works on a paused frame without a second layout pass.
 */
internal class RollHolePool(capacity: Int) {
    private val order = IntArray(capacity) { it }
    private val noteAt = IntArray(capacity)
    private val seen = BooleanArray(capacity)
    private val visible = IntArray(capacity)
    private val clipped = BooleanArray(capacity)
    private var slotOf = IntArray(0)
    private var count = 0

    inline fun reset(notes: Int, hide: (Int) -> Unit) {
        for (i in 0 until count) hide(order[i])
        count = 0
        slotOf = IntArray(notes) { -1 }
    }

    inline fun update(
        timeline: PianoRollTimeline,
        position: Double,
        spec: PianoRollWindowSpec,
        layout: (slot: Int, midi: Int, start: Double, end: Double, added: Boolean) -> Unit,
        hide: (Int) -> Unit,
    ) {
        val from = position - spec.pastSeconds
        val to = position + spec.futureSeconds
        var visibleCount = 0
        timeline.forEachVisible(position, spec, order.size) { index ->
            visible[visibleCount++] = index
            val slot = slotOf[index]
            if (slot >= 0) seen[slot] = true
        }
        // Reverse traversal allows swapping in the already-visited tail in constant time.
        for (i in count - 1 downTo 0) {
            val slot = order[i]
            if (seen[slot]) {
                seen[slot] = false
            } else {
                hide(slot)
                slotOf[noteAt[slot]] = -1
                order[i] = order[--count]
                order[count] = slot
            }
        }
        for (i in 0 until visibleCount) {
            val index = visible[i]
            var slot = slotOf[index]
            val added = slot < 0
            if (added) {
                slot = order[count++]
                slotOf[index] = slot
                noteAt[slot] = index
            }
            val note = timeline.notes[index]
            val clipping = note.start < from || note.end > to
            if (added || clipping || clipped[slot]) {
                layout(slot, note.midi, maxOf(note.start, from), minOf(note.end, to), added)
                clipped[slot] = clipping
            }
        }
    }
}

/** Tracker lights cannot change until the next onset or sounding note's end, even in a chord. */
internal class RollReadingLanes {
    val lanes = BooleanArray(PianoKeyboardGeometry.KEY_COUNT)
    private var score: PianoRollTimeline? = null
    private var sampled = Double.NaN
    private var next = Double.NaN

    fun refresh(timeline: PianoRollTimeline, position: Double): Boolean {
        if (score === timeline && position >= sampled && position < next) return false
        score = timeline
        sampled = position
        next = Double.POSITIVE_INFINITY
        lanes.fill(false)
        // Like markReadingLanes, this is independent of the visible hole limit.
        var index = timeline.firstCandidate(position)
        while (index < timeline.size) {
            val note = timeline.notes[index++]
            if (note.start > position) {
                next = minOf(next, note.start)
                break
            }
            if (note.end > position) {
                lanes[note.midi - PianoKeyboardGeometry.FIRST_MIDI] = true
                next = minOf(next, note.end)
            }
        }
        return true
    }
}

/**
 * A perforated player-piano roll synchronized to the performance scheduler.
 *
 * The paper scrolls downward past a brass tracker bar. Each hole is one note: its lane is the
 * pitch (bass on the left) and its length is the note duration. Lanes whose note is crossing the
 * tracker bar glow amber, mirroring the keys that are pressed at that instant. Scrolling speed is
 * expressed in performance time, so changing playback speed changes paper speed just like a
 * player piano's tempo lever.
 *
 * Fully visible holes ride on a single scrolling parent transform; only perforations that cross a
 * window edge are re-laid out each frame, and only enabled holes are drawn. Every Entity operation
 * runs on the main thread.
 *
 * [onPaperTravel] receives the paper travel in metres every frame so the caller can turn spools.
 */
class PicoPianoRoll(
    private val source: PianoRollSource,
    private val placement: PianoRollPlacement,
    /** Shared with the windings and owned by the scene material library. */
    private val paperMaterial: Material,
    private val spec: PianoRollWindowSpec = PianoRollWindowSpec(),
    private val maxHoles: Int = DEFAULT_MAX_HOLES,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
    private val illuminate: (Entity) -> Unit = {},
    private val onPaperTravel: (Float) -> Unit = {},
) {
    private val released = AtomicBoolean(false)
    private val resources = mutableListOf<AutoCloseable>()
    private val holes = ArrayList<HoleSlot>(maxHoles)
    private val pool = RollHolePool(maxHoles)
    private val laneHighlights = arrayOfNulls<Entity>(PianoKeyboardGeometry.KEY_COUNT)
    private val tracker = RollReadingLanes()
    private val shownLanes = BooleanArray(PianoKeyboardGeometry.KEY_COUNT)
    private val timelineExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "piano-roll-timeline").apply { isDaemon = true }
        }

    private var root: Entity? = null
    private var scrollRoot: TransformComponent? = null
    private var timeline = PianoRollTimeline.EMPTY
    private var timelinePerformance: Performance? = null
    private var pendingPerformance: Performance? = null
    private var lastPosition = Double.NaN
    private var frameScheduled = false
    private var paused = false

    private val laneWidth = placement.lanePitch
    private val usableWidth = laneWidth * PianoKeyboardGeometry.KEY_COUNT
    private val metersPerSecond = placement.height / spec.totalSeconds.toFloat()
    private val trackerY =
        -placement.height / 2f + placement.height * (spec.pastSeconds / spec.totalSeconds).toFloat()

    private val frameCallback =
        Choreographer.FrameCallback {
            frameScheduled = false
            if (released.get() || paused) return@FrameCallback
            runCatching { renderFrame() }
                .onFailure { Log.w(LOG_TAG, "piano_roll_frame_failed", it) }
            scheduleFrame()
        }

    /** Builds the roll under [parent]; must run on the main thread after the piano is placed. */
    suspend fun attach(parent: Entity, yieldForInput: suspend () -> Unit) {
        checkMainThread()
        check(!released.get()) { "Piano roll is already released" }
        if (root != null) return
        val rollRoot =
            Entity().apply {
                setName(ROLL_ROOT_NAME)
                transform().setPosition(placement.position)
                transform().setEulerAngles(EulerAngles(placement.tiltXDegrees, 0f, 0f))
            }
        try {
            buildStaticParts(rollRoot, yieldForInput)
            parent.addChild(rollRoot)
            root = rollRoot
        } catch (error: Throwable) {
            runCatching { rollRoot.destroy() }
            closeResources()
            throw error
        }
        Log.i(
            LOG_TAG,
            "piano_roll_ready max_holes=$maxHoles window_s=${spec.totalSeconds} " +
                "paper_m=(${placement.width}x${placement.height}) mps=$metersPerSecond",
        )
        scheduleFrame()
    }

    fun setPaused(paused: Boolean) {
        runOnMain {
            if (released.get() || this.paused == paused) return@runOnMain
            this.paused = paused
            if (paused) {
                if (frameScheduled) {
                    Choreographer.getInstance().removeFrameCallback(frameCallback)
                    frameScheduled = false
                }
            } else if (root != null) {
                scheduleFrame()
            }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        timelineExecutor.shutdownNow()
        runOnMain {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            root?.destroy()
            root = null
            scrollRoot = null
            holes.clear()
            pool.reset(0) {}
            laneHighlights.fill(null)
            closeResources()
            Log.i(LOG_TAG, "piano_roll_released")
        }
    }

    private suspend fun buildStaticParts(rollRoot: Entity, yieldForInput: suspend () -> Unit) {
        val unitBox = keep(MeshResource.createBox(Vector3(1f, 1f, 1f), 0f))
        val holeMaterial = keep(unlit(HOLE_COLOR, toneMapped = true))
        val glowMaterial = keep(unlit(GLOW_COLOR, toneMapped = false))
        val brassMaterial =
            keep(
                PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                    setCullingMode(MaterialCullingMode.NONE)
                    setBaseColor(BRASS_COLOR)
                    setMetallic(0.9f)
                    setRoughness(0.32f)
                }
            )

        ModelEntity(unitBox, paperMaterial).apply {
            setName("roll_paper")
            illuminate(this)
            transform().setScaleVector(Vector3(placement.width, placement.height, PAPER_THICKNESS))
            rollRoot.addChild(this)
        }
        ModelEntity(unitBox, brassMaterial).apply {
            setName("roll_tracker_bar")
            illuminate(this)
            transform().setPosition(Vector3(0f, trackerY, TRACKER_Z))
            transform().setScaleVector(
                Vector3(placement.width * 1.04f, TRACKER_HEIGHT, TRACKER_DEPTH)
            )
            rollRoot.addChild(this)
        }

        val scrolling =
            Entity().apply {
                setName("roll_scroll")
                transform().setPosition(Vector3(0f, trackerY, HOLE_Z))
                rollRoot.addChild(this)
            }
        scrollRoot = scrolling.transform()
        // Holes and lane glows need per-hole scale, which mesh instances do not apply on this
        // runtime (a scaled instance renders at mesh size), so they are pooled entities scaled
        // through their TransformComponent. Only enabled entities are drawn.
        repeat(maxHoles) { index ->
            if (index % POOL_BATCH == 0) yieldForInput()
            val entity =
                ModelEntity(unitBox, holeMaterial).apply {
                    setName("roll_hole_$index")
                    enabled = false
                    scrolling.addChild(this)
                }
            holes.add(HoleSlot(entity, entity.transform()))
        }
        for (lane in 0 until PianoKeyboardGeometry.KEY_COUNT) {
            if (lane % POOL_BATCH == 0) yieldForInput()
            val midi = PianoKeyboardGeometry.FIRST_MIDI + lane
            laneHighlights[lane] =
                ModelEntity(unitBox, glowMaterial).apply {
                    setName("roll_reading_$midi")
                    enabled = false
                    transform().setPosition(Vector3(rollLaneOffset(midi) * usableWidth, trackerY, GLOW_Z))
                    transform().setScaleVector(Vector3(laneWidth * 0.9f, TRACKER_HEIGHT * 1.6f, 0.0008f))
                    rollRoot.addChild(this)
                }
        }
    }

    private fun renderFrame() {
        val performance = source.rollPerformance()
        if (performance !== timelinePerformance && performance !== pendingPerformance) {
            requestTimeline(performance)
        }
        val position = if (timelinePerformance == null) 0.0 else source.rollPositionSeconds()
        if (position == lastPosition) return
        lastPosition = position

        val travel = (position * metersPerSecond).toFloat()
        scrollRoot?.setPosition(Vector3(0f, trackerY - travel, HOLE_Z))
        onPaperTravel(travel)
        updateHoles(position)
        updateReadingLanes(position)
    }

    private fun requestTimeline(performance: Performance?) {
        pendingPerformance = performance
        if (performance == null) {
            applyTimeline(null, PianoRollTimeline.EMPTY)
            return
        }
        timelineExecutor.execute {
            val built = PianoRollTimeline.from(performance)
            mainHandler.post {
                if (!released.get() && pendingPerformance === performance) {
                    applyTimeline(performance, built)
                }
            }
        }
    }

    private fun applyTimeline(
        performance: Performance?,
        built: PianoRollTimeline,
    ) {
        pool.reset(built.size) { holes[it].entity.enabled = false }
        timeline = built
        timelinePerformance = performance
        pendingPerformance = null
        lastPosition = Double.NaN
        Log.i(LOG_TAG, "piano_roll_loaded perforations=${built.size}")
    }

    private fun updateHoles(position: Double) {
        pool.update(
            timeline, position, spec,
            layout = { index, midi, start, end, added ->
                val slot = holes[index]
                val height = ((end - start) * metersPerSecond).toFloat().coerceAtLeast(MIN_HOLE_HEIGHT)
                val centerY = (((start + end) / 2.0) * metersPerSecond).toFloat()
                if (added || centerY != slot.centerY) {
                    slot.transform.setPosition(Vector3(rollLaneOffset(midi) * usableWidth, centerY, 0f))
                    slot.centerY = centerY
                }
                if (height != slot.height) {
                    slot.transform.setScaleVector(Vector3(laneWidth * HOLE_WIDTH_FRACTION, height, HOLE_DEPTH))
                    slot.height = height
                }
                if (added) slot.entity.enabled = true
            },
            hide = { holes[it].entity.enabled = false },
        )
    }

    private fun updateReadingLanes(position: Double) {
        if (!tracker.refresh(timeline, position)) return
        val readingLanes = tracker.lanes
        for (lane in readingLanes.indices) {
            if (readingLanes[lane] != shownLanes[lane]) {
                shownLanes[lane] = readingLanes[lane]
                laneHighlights[lane]?.enabled = readingLanes[lane]
            }
        }
    }

    private fun scheduleFrame() {
        if (frameScheduled || paused || released.get()) return
        frameScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun unlit(
        color: Color4,
        toneMapped: Boolean,
    ): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setCullingMode(MaterialCullingMode.NONE)
            setBaseColor(color)
            setApplyToneMapping(toneMapped)
        }

    /** Owns [resource] until release; the unit box and materials are shared, so they go global. */
    private fun <T : AutoCloseable> keep(resource: T): T {
        (resource as? Resource)?.toGlobal()
        resources.add(resource)
        return resource
    }

    private fun closeResources() {
        resources.asReversed().forEach { runCatching { it.close() } }
        resources.clear()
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

    private class HoleSlot(val entity: Entity, val transform: TransformComponent) {
        var centerY = Float.NaN
        var height = Float.NaN
    }

    companion object {
        const val ROLL_ROOT_NAME = "player_piano_roll"
        private const val POOL_BATCH = 12
        const val DEFAULT_MAX_HOLES = 160
        private const val HOLE_WIDTH_FRACTION = 0.62f
        private const val MIN_HOLE_HEIGHT = 0.0012f
        private const val PAPER_THICKNESS = 0.0006f
        private const val HOLE_Z = 0.0009f
        private const val HOLE_DEPTH = 0.0005f
        private const val TRACKER_Z = 0.0022f
        private const val TRACKER_HEIGHT = 0.0032f
        private const val TRACKER_DEPTH = 0.0026f
        private const val GLOW_Z = 0.0040f
        private val HOLE_COLOR = Color4(0.035f, 0.028f, 0.022f, 1f)
        private val GLOW_COLOR = Color4(1.0f, 0.64f, 0.24f, 1f)
        private val BRASS_COLOR = Color4(0.78f, 0.58f, 0.28f, 1f)
        private const val LOG_TAG = "AutomaticPiano"
    }
}
