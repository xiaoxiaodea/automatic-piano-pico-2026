package com.example.automatic_piano_pico.presentation.fullspace

import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.ports.PianoKeyboardOutput
import com.pico.spatial.core.container.SpatialViewContent

interface FullSpacePlaybackSession {
    fun activate(pieceId: String)

    fun clear()

    fun isPieceInUse(pieceId: String): Boolean
}

class DefaultFullSpacePlaybackSession : FullSpacePlaybackSession {
    @Volatile private var activePieceId: String? = null

    override fun activate(pieceId: String) {
        activePieceId = pieceId
    }

    override fun clear() {
        activePieceId = null
    }

    override fun isPieceInUse(pieceId: String): Boolean = activePieceId == pieceId
}

interface SceneEnvironmentPort {
    fun onFullSpaceEntered() = Unit

    fun attach(content: SpatialViewContent) = Unit

    fun onFullSpaceExited() = Unit

    fun release() = Unit
}

interface PianoModelPort : PianoKeyboardOutput {
    suspend fun attach(content: SpatialViewContent) = Unit

    fun onPerformanceSelected(pieceId: String) = Unit

    fun onHostBackgrounded() = Unit

    fun onHostForegrounded() = Unit

    fun release() = Unit

    override fun keyDown(
        noteId: Int,
        midi: Int,
        hand: Hand,
        finger: Int,
        velocity: Int,
    ) = Unit

    override fun keyUp(
        noteId: Int,
        midi: Int,
    ) = Unit

    override fun releaseAllKeys() = Unit
}

object NoOpSceneEnvironment : SceneEnvironmentPort

object NoOpPianoModel : PianoModelPort
