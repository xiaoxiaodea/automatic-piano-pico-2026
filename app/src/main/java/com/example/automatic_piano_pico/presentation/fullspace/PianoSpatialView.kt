package com.example.automatic_piano_pico.presentation.fullspace

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.automatic_piano_pico.presentation.components.Cabinet
import com.example.automatic_piano_pico.presentation.components.CabinetButton
import com.example.automatic_piano_pico.presentation.components.CabinetFrame
import com.example.automatic_piano_pico.presentation.components.Lyre
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun PianoSpatialView(
    sceneEnvironment: SceneEnvironmentPort,
    pianoModel: PianoModelPort,
    modifier: Modifier = Modifier,
    whenReady: @Composable () -> Unit = {},
    onReturn: () -> Unit,
    controls: @Composable () -> Unit,
) {
    var ready by remember(sceneEnvironment, pianoModel) { mutableStateOf(false) }
    var errorMessage by remember(sceneEnvironment, pianoModel) { mutableStateOf<String?>(null) }
    val attachmentOwner = remember(sceneEnvironment, pianoModel) { FullSpaceAttachmentOwner() }
    Box(modifier = modifier) {
        SpatialView(
            modifier = Modifier.fillMaxSize(),
            attachments = {
                // Anchored at its top edge: taller pages grow down toward the floor, never up
                // into the sightlines to the piano or the xylophone.
                AttachmentPanel(
                    id = FULL_SPACE_CONTROLS_ID,
                    alignment = AttachmentPanelComponent.Alignment.TOP_CENTER,
                ) {
                    PicoTheme {
                        controls()
                    }
                }
            },
            initial = { content, attachments ->
                runCatching {
                    sceneEnvironment.attach(content)
                    pianoModel.attach(content)
                    val controlsEntity =
                        requireNotNull(attachments.entity(FULL_SPACE_CONTROLS_ID)) {
                            "Full Space playback controls attachment is unavailable"
                        }
                    requireNotNull(
                        controlsEntity.components[TransformComponent::class.java]
                    ).apply {
                        setPosition(FullSpaceLecternLayout.POSITION)
                        setQuaternion(FullSpaceLecternLayout.rotation())
                        applyLecternStudyView(this)
                    }
                    content.addEntity(controlsEntity)
                    attachmentOwner.own(controlsEntity)
                    Log.i(
                        LOG_TAG,
                        "full_space_controls_ready layout=lectern anchor=top_center " +
                            "position_m=${FullSpaceLecternLayout.POSITION} " +
                            "yaw_deg=${FullSpaceLecternLayout.YAW_DEGREES} " +
                            "pitch_deg=${FullSpaceLecternLayout.PITCH_DEGREES}",
                    )
                }.onSuccess {
                    ready = true
                }.onFailure { error ->
                    runCatching { attachmentOwner.release() }
                    runCatching { pianoModel.release() }
                    runCatching { sceneEnvironment.release() }
                    // The stage can be removed while the baked textures are loading.
                    if (error is CancellationException) throw error
                    Log.e(LOG_TAG, "piano_scene_attach_failed", error)
                    errorMessage = error.message ?: "无法创建三维钢琴场景，请返回曲库后重试。"
                }
            },
        )
        // Keep playback effects after the SpatialView. Inserting a sibling before
        // it as loading finishes would dispose the live attachment and its scene.
        if (ready) {
            whenReady()
        } else {
            CabinetFrame(Modifier.align(Alignment.Center).width(360.dp)) {
                Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Lyre(54.dp)
                    Text(if (errorMessage == null) "正在布置演奏厅…" else "演奏厅暂时无法打开",
                        style = PicoTheme.typography.titleLarge, color = Cabinet.Ivory)
                    if (errorMessage != null) CabinetButton("返回曲库", onReturn)
                }
            }
        }
    }
    DisposableEffect(sceneEnvironment, pianoModel) {
        onDispose {
            attachmentOwner.release()
            pianoModel.release()
            sceneEnvironment.release()
        }
    }
}

private class FullSpaceAttachmentOwner {
    private val released = AtomicBoolean(false)
    private var entity: Entity? = null

    fun own(attachment: Entity) {
        check(!released.get()) { "Full Space attachment owner is already released" }
        check(entity == null) { "Full Space playback controls are already attached" }
        entity = attachment
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        entity?.destroy()
        entity = null
        Log.i(LOG_TAG, "full_space_controls_released")
    }
}

private const val LOG_TAG = "AutomaticPiano"
private const val FULL_SPACE_CONTROLS_ID = "automatic_piano_full_space_controls"
/**
 * The control lectern stands low at the listener's front-right, like a reading desk at hip
 * height, turned toward the listener and tilted back so its face meets their gaze.
 *
 * [POSITION] is the panel's top-edge centre (the attachment is anchored `TOP_CENTER`). Seen from
 * the listener's eye (origin, 1.6 m), that edge lies about 42° below eye level, at 59° to the
 * right. That keeps the whole panel right of the piano case (its right side is at about 29°)
 * and below the xylophone machine (whose feet are no lower than about 37° below eye level, from
 * 51° rightward). It is 0.97 m from the eye and about 0.75 m from the right shoulder.
 */
internal object FullSpaceLecternLayout {
    val POSITION = Vector3(0.62f, 0.95f, -0.37f)
    const val YAW_DEGREES = -59f
    const val PITCH_DEGREES = -45f

    /** Yaw about +Y, then pitch about the panel's own X axis. */
    fun rotation(): Quat {
        val halfYaw = Math.toRadians(YAW_DEGREES / 2.0)
        val halfPitch = Math.toRadians(PITCH_DEGREES / 2.0)
        val cy = cos(halfYaw).toFloat()
        val sy = sin(halfYaw).toFloat()
        val cp = cos(halfPitch).toFloat()
        val sp = sin(halfPitch).toFloat()
        return Quat(cy * sp, sy * cp, -sy * sp, cy * cp)
    }
}
