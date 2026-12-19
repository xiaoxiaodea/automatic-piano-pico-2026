package com.example.automatic_piano_pico.presentation.fullspace

import com.example.automatic_piano_pico.data.entities.SourceEntity
import com.example.automatic_piano_pico.library.AuthorizedFolder
import com.example.automatic_piano_pico.library.DiscoveredSource
import com.example.automatic_piano_pico.library.ImportJobRecord
import com.example.automatic_piano_pico.library.ImportStatus
import com.example.automatic_piano_pico.library.LibraryPiece
import com.example.automatic_piano_pico.library.LibraryRepository
import com.example.automatic_piano_pico.library.LibraryTask
import com.example.automatic_piano_pico.library.InMemoryPlaybackPreferencesStore
import com.example.automatic_piano_pico.library.PerformanceDocument
import com.example.automatic_piano_pico.library.PieceStatus
import com.example.automatic_piano_pico.library.PlaybackMode
import com.example.automatic_piano_pico.library.PlaybackPreferences
import com.example.automatic_piano_pico.library.PlaybackPreferencesStore
import com.example.automatic_piano_pico.library.ReadyDuplicate
import com.example.automatic_piano_pico.library.SelectedPieceStore
import com.example.automatic_piano_pico.playback.PlaybackState
import com.example.automatic_piano_pico.presentation.PlayerController
import com.example.automatic_piano_pico.presentation.PlayerUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FullSpacePlayerViewModelTest {
    @Test
    fun emptyLibraryDoesNotInitializeAudioPlayer() = runTest {
        val repository = FakeLibraryRepository()
        val factory = FakePlayerFactory()
        val viewModel = createViewModel(repository, FakeSelectionStore(), FakeSession(), factory)

        advanceUntilIdle()

        assertTrue(viewModel.uiState.pieces.isEmpty())
        assertEquals(0, factory.createCount)
        assertNull(viewModel.playerController)
        viewModel.dispose()
    }

    @Test
    fun mainPanelSelectionIsTheDefaultFullSpacePiece() = runTest {
        val first = piece("first", "First")
        val second = piece("second", "Second")
        val repository =
            FakeLibraryRepository(
                pieces = listOf(first, second),
                documents =
                    mutableMapOf(
                        first.id to document(first),
                        second.id to document(second),
                    ),
            )
        val selection = FakeSelectionStore(second.id)
        val factory = FakePlayerFactory()
        val session = FakeSession()
        val viewModel = createViewModel(repository, selection, session, factory)

        advanceUntilIdle()

        assertEquals(second.id, viewModel.uiState.selectedPieceId)
        assertEquals(listOf("Second.performance.json"), factory.player.loadedFiles)
        assertEquals(second.id, session.active)
        viewModel.dispose()
    }

    @Test
    fun switchingPieceStopsAndSilencesBeforeLoadingTheNextPerformance() = runTest {
        val first = piece("first", "First")
        val second = piece("second", "Second")
        val repository =
            FakeLibraryRepository(
                pieces = listOf(first, second),
                documents =
                    mutableMapOf(
                        first.id to document(first),
                        second.id to document(second),
                    ),
            )
        val factory = FakePlayerFactory()
        val session = FakeSession()
        val viewModel = createViewModel(repository, FakeSelectionStore(first.id), session, factory)
        advanceUntilIdle()
        val stopsBeforeSwitch = factory.player.stopAndSilenceCount

        viewModel.selectPiece(second.id)
        advanceUntilIdle()

        assertTrue(factory.player.stopAndSilenceCount > stopsBeforeSwitch)
        assertEquals(
            listOf("First.performance.json", "Second.performance.json"),
            factory.player.loadedFiles,
        )
        assertEquals(second.id, session.active)
        viewModel.dispose()
    }

    @Test
    fun damagedPieceShowsRecoverableErrorAndValidSelectionRecovers() = runTest {
        val damaged = piece("damaged", "Damaged")
        val valid = piece("valid", "Valid")
        val repository =
            FakeLibraryRepository(
                pieces = listOf(damaged, valid),
                documents =
                    mutableMapOf(
                        damaged.id to document(damaged, "damaged"),
                        valid.id to document(valid),
                    ),
            )
        val session = FakeSession()
        val viewModel =
            createViewModel(
                repository,
                FakeSelectionStore(damaged.id),
                session,
                FakePlayerFactory(),
            )
        advanceUntilIdle()
        assertTrue(viewModel.uiState.errorMessage.orEmpty().contains("damaged"))
        assertNull(session.active)

        viewModel.selectPiece(valid.id)
        advanceUntilIdle()

        assertNull(viewModel.uiState.errorMessage)
        assertEquals(valid.id, session.active)
        viewModel.dispose()
    }

    @Test
    fun leavingFullSpaceStopsNotesReleasesAudioAndClearsDeleteGuard() = runTest {
        val piece = piece("piece", "Piece")
        val repository =
            FakeLibraryRepository(
                pieces = listOf(piece),
                documents = mutableMapOf(piece.id to document(piece)),
            )
        val factory = FakePlayerFactory()
        val session = FakeSession()
        val scene = RecordingSceneEnvironment()
        val model = RecordingPianoModel()
        val viewModel =
            createViewModel(
                repository,
                FakeSelectionStore(piece.id),
                session,
                factory,
                scene,
                model,
            )
        advanceUntilIdle()

        viewModel.dispose()

        assertTrue(factory.player.stopAndSilenceCount > 0)
        assertTrue(factory.player.disposed)
        assertNull(session.active)
        assertEquals(1, scene.enterCount)
        assertEquals(1, scene.exitCount)
        assertEquals(1, model.releaseCount)
        assertEquals(listOf(piece.id), model.selectedPieces)
    }

    @Test
    fun disposalCallbackRunsExactlyOnce() = runTest {
        val repository = FakeLibraryRepository(pieces = emptyList())
        var disposalCount = 0
        val viewModel =
            FullSpacePlayerViewModel(
                repository = repository,
                selectedPieceStore = FakeSelectionStore(null),
                playbackSession = FakeSession(),
                playerFactory = FakePlayerFactory(),
                onDisposed = { disposalCount += 1 },
                scope =
                    CoroutineScope(
                        SupervisorJob() + StandardTestDispatcher(testScheduler)
                    ),
            )

        viewModel.dispose()
        viewModel.dispose()

        assertEquals(1, disposalCount)
    }

    @Test
    fun restoresAndPersistsPlaybackPreferences() = runTest {
        val piece = piece("piece", "Piece")
        val preferences =
            InMemoryPlaybackPreferencesStore(
                PlaybackPreferences(
                    lastPlayedPieceId = piece.id,
                    positionSeconds = 1.25,
                    speed = 1.5,
                    mode = PlaybackMode.REPEAT_ONE,
                    audioOffsetSeconds = 0.04,
                )
            )
        val factory = FakePlayerFactory()
        val viewModel =
            createViewModel(
                repository =
                    FakeLibraryRepository(
                        pieces = listOf(piece),
                        documents = mutableMapOf(piece.id to document(piece)),
                    ),
                selection = FakeSelectionStore(piece.id),
                session = FakeSession(),
                factory = factory,
                preferences = preferences,
            )

        advanceUntilIdle()

        assertEquals(1.5, factory.player.lastSpeed, 0.0)
        assertEquals(true, factory.player.lastLooping)
        assertEquals(0.04, factory.player.lastAudioOffset, 0.0)
        assertEquals(1.25, factory.player.lastSeek, 0.0)

        viewModel.setPlaybackMode(PlaybackMode.REPEAT_ALL)
        viewModel.setSpeed(2.0)
        viewModel.setAudioOffsetSeconds(-0.03)

        assertEquals(PlaybackMode.REPEAT_ALL, preferences.preferences.value.mode)
        assertEquals(2.0, preferences.preferences.value.speed, 0.0)
        assertEquals(-0.03, preferences.preferences.value.audioOffsetSeconds, 0.0)
        viewModel.dispose()
    }

    @Test
    fun sequentialCompletionLoadsAndStartsTheNextReadyPiece() = runTest {
        val first = piece("first", "First")
        val second = piece("second", "Second")
        val factory = FakePlayerFactory()
        val viewModel =
            createViewModel(
                repository =
                    FakeLibraryRepository(
                        pieces = listOf(first, second),
                        documents =
                            mutableMapOf(
                                first.id to document(first),
                                second.id to document(second),
                            ),
                    ),
                selection = FakeSelectionStore(first.id),
                session = FakeSession(),
                factory = factory,
            )
        advanceUntilIdle()
        factory.player.uiState =
            factory.player.uiState.copy(playbackState = PlaybackState.COMPLETED)

        viewModel.onPlaybackSnapshot()
        advanceUntilIdle()

        assertEquals(second.id, viewModel.uiState.selectedPieceId)
        assertEquals(
            listOf("First.performance.json", "Second.performance.json"),
            factory.player.loadedFiles,
        )
        assertEquals(1, factory.player.toggleCount)
        viewModel.dispose()
    }

    @Test
    fun repeatAllCompletionWrapsFromLastPieceToFirst() = runTest {
        val first = piece("first", "First")
        val second = piece("second", "Second")
        val factory = FakePlayerFactory()
        val viewModel =
            createViewModel(
                repository =
                    FakeLibraryRepository(
                        pieces = listOf(first, second),
                        documents =
                            mutableMapOf(
                                first.id to document(first),
                                second.id to document(second),
                            ),
                    ),
                selection = FakeSelectionStore(second.id),
                session = FakeSession(),
                factory = factory,
            )
        advanceUntilIdle()
        viewModel.setPlaybackMode(PlaybackMode.REPEAT_ALL)
        factory.player.uiState =
            factory.player.uiState.copy(playbackState = PlaybackState.COMPLETED)

        viewModel.onPlaybackSnapshot()
        advanceUntilIdle()

        assertEquals(first.id, viewModel.uiState.selectedPieceId)
        assertEquals(
            listOf("Second.performance.json", "First.performance.json"),
            factory.player.loadedFiles,
        )
        assertEquals(1, factory.player.toggleCount)
        viewModel.dispose()
    }

    @Test
    fun persistPlaybackStateWritesOnceOnPauseAndStopAndSkipsIdenticalSnapshots() = runTest {
        val piece = piece("piece", "Piece")
        val preferences = CountingPlaybackPreferencesStore()
        val factory = FakePlayerFactory()
        val viewModel =
            createViewModel(
                repository =
                    FakeLibraryRepository(
                        pieces = listOf(piece),
                        documents = mutableMapOf(piece.id to document(piece)),
                    ),
                selection = FakeSelectionStore(piece.id),
                session = FakeSession(),
                factory = factory,
                preferences = preferences,
            )
        advanceUntilIdle()
        val writesAfterLoad = preferences.updateCount

        // Idle READY snapshots must not write to preferences.
        repeat(20) { viewModel.onPlaybackSnapshot() }
        assertEquals(writesAfterLoad, preferences.updateCount)

        // Transition READY -> PLAYING persists once, then skips within the same whole second.
        factory.player.uiState =
            factory.player.uiState.copy(playbackState = PlaybackState.PLAYING, position = 1.2)
        viewModel.onPlaybackSnapshot()
        assertEquals(writesAfterLoad + 1, preferences.updateCount)
        factory.player.uiState = factory.player.uiState.copy(position = 1.8)
        repeat(10) { viewModel.onPlaybackSnapshot() }
        assertEquals(writesAfterLoad + 1, preferences.updateCount)

        // Transition PLAYING -> PAUSED persists once with exact position, then zero times while paused.
        factory.player.uiState =
            factory.player.uiState.copy(playbackState = PlaybackState.PAUSED, position = 1.85)
        viewModel.onPlaybackSnapshot()
        val writesAfterPause = preferences.updateCount
        assertEquals(writesAfterLoad + 2, writesAfterPause)
        assertEquals(1.85, preferences.preferences.value.positionSeconds, 0.0001)
        repeat(50) { viewModel.onPlaybackSnapshot() }
        assertEquals(writesAfterPause, preferences.updateCount)

        // Transition PAUSED -> STOPPED persists once, then zero times while stopped.
        factory.player.uiState =
            factory.player.uiState.copy(playbackState = PlaybackState.STOPPED, position = 0.0)
        viewModel.onPlaybackSnapshot()
        val writesAfterStop = preferences.updateCount
        assertEquals(writesAfterPause + 1, writesAfterStop)
        assertEquals(0.0, preferences.preferences.value.positionSeconds, 0.0001)
        repeat(50) { viewModel.onPlaybackSnapshot() }
        assertEquals(writesAfterStop, preferences.updateCount)

        viewModel.dispose()
    }

    @Test
    fun restoresAndPersistsBandAndSpatialAudioPreferences() = runTest {
        val piece = piece("piece", "Piece")
        val repository =
            FakeLibraryRepository(
                pieces = listOf(piece),
                documents = mutableMapOf(piece.id to document(piece)),
            )
        val preferences =
            InMemoryPlaybackPreferencesStore(
                PlaybackPreferences(
                    bandEnabled = false,
                    spatialAudioEnabled = false,
                )
            )
        val firstFactory = FakePlayerFactory()
        val firstViewModel =
            createViewModel(
                repository = repository,
                selection = FakeSelectionStore(piece.id),
                session = FakeSession(),
                factory = firstFactory,
                preferences = preferences,
            )
        advanceUntilIdle()

        assertFalse(firstViewModel.uiState.bandEnabled)
        assertFalse(firstViewModel.uiState.spatialAudioEnabled)
        assertFalse(firstFactory.player.bandEnabled)

        firstViewModel.setBandEnabled(true)
        firstViewModel.setSpatialAudioEnabled(true)
        assertTrue(firstViewModel.uiState.bandEnabled)
        assertTrue(firstViewModel.uiState.spatialAudioEnabled)
        assertTrue(firstFactory.player.bandEnabled)
        assertTrue(preferences.preferences.value.bandEnabled)
        assertTrue(preferences.preferences.value.spatialAudioEnabled)

        firstViewModel.setBandEnabled(false)
        firstViewModel.setSpatialAudioEnabled(false)
        firstViewModel.dispose()

        // Re-entering Full Space restores persisted band & spatial audio preferences.
        val secondFactory = FakePlayerFactory()
        val secondViewModel =
            createViewModel(
                repository = repository,
                selection = FakeSelectionStore(piece.id),
                session = FakeSession(),
                factory = secondFactory,
                preferences = preferences,
            )
        advanceUntilIdle()

        assertFalse(secondViewModel.uiState.bandEnabled)
        assertFalse(secondViewModel.uiState.spatialAudioEnabled)
        assertFalse(secondFactory.player.bandEnabled)
        secondViewModel.dispose()
    }

    @Test
    fun prevAndNextNavigateAcrossReadyRollsWithWrapAndAutoPlay() = runTest {
        val first = piece("first", "First")
        val second = piece("second", "Second")
        val third = piece("third", "Third")
        val repository =
            FakeLibraryRepository(
                pieces = listOf(first, second, third),
                documents =
                    mutableMapOf(
                        first.id to document(first),
                        second.id to document(second),
                        third.id to document(third),
                    ),
            )
        val factory = FakePlayerFactory()
        val viewModel =
            createViewModel(
                repository = repository,
                selection = FakeSelectionStore(first.id),
                session = FakeSession(),
                factory = factory,
            )
        advanceUntilIdle()
        assertEquals(first.id, viewModel.uiState.selectedPieceId)
        assertEquals(0, factory.player.toggleCount)

        viewModel.selectNextPiece()
        advanceUntilIdle()
        assertEquals(second.id, viewModel.uiState.selectedPieceId)
        assertEquals(1, factory.player.toggleCount)

        viewModel.selectNextPiece()
        advanceUntilIdle()
        assertEquals(third.id, viewModel.uiState.selectedPieceId)
        assertEquals(2, factory.player.toggleCount)

        // Wraps from last back to first.
        viewModel.selectNextPiece()
        advanceUntilIdle()
        assertEquals(first.id, viewModel.uiState.selectedPieceId)
        assertEquals(3, factory.player.toggleCount)

        // Wraps from first back to last.
        viewModel.selectPreviousPiece()
        advanceUntilIdle()
        assertEquals(third.id, viewModel.uiState.selectedPieceId)
        assertEquals(4, factory.player.toggleCount)

        viewModel.selectPreviousPiece(autoPlay = false)
        advanceUntilIdle()
        assertEquals(second.id, viewModel.uiState.selectedPieceId)
        assertEquals(4, factory.player.toggleCount)

        viewModel.dispose()
    }

    @Test
    fun hostLifecycleForwardsBackgroundAndForegroundToPianoModel() = runTest {
        val piece = piece("piece", "Piece")
        val model = RecordingPianoModel()
        val viewModel =
            createViewModel(
                repository =
                    FakeLibraryRepository(
                        pieces = listOf(piece),
                        documents = mutableMapOf(piece.id to document(piece)),
                    ),
                selection = FakeSelectionStore(piece.id),
                session = FakeSession(),
                factory = FakePlayerFactory(),
                pianoModel = model,
            )
        advanceUntilIdle()

        viewModel.onHostBackgrounded()
        viewModel.onHostForegrounded()

        assertEquals(1, model.backgroundCount)
        assertEquals(1, model.foregroundCount)
        viewModel.dispose()
    }

    private fun kotlinx.coroutines.test.TestScope.createViewModel(
        repository: FakeLibraryRepository,
        selection: FakeSelectionStore,
        session: FakeSession,
        factory: FakePlayerFactory,
        sceneEnvironment: SceneEnvironmentPort = NoOpSceneEnvironment,
        pianoModel: PianoModelPort = NoOpPianoModel,
        preferences: PlaybackPreferencesStore = InMemoryPlaybackPreferencesStore(),
    ): FullSpacePlayerViewModel =
        FullSpacePlayerViewModel(
            repository = repository,
            selectedPieceStore = selection,
            playbackPreferencesStore = preferences,
            playbackSession = session,
            playerFactory = factory,
            sceneEnvironment = sceneEnvironment,
            pianoModel = pianoModel,
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
        )

    private fun piece(
        id: String,
        title: String,
    ) =
        LibraryPiece(
            id = id,
            sourceId = "source-$id",
            title = title,
            composer = null,
            duration = 3.0,
            noteCount = 8,
            schemaVersion = 1,
            performanceRelativePath = "library/$id/performance/performance.v1.json",
            coverRelativePath = null,
            status = PieceStatus.READY,
            createdAt = 1,
            updatedAt = 1,
        )

    private fun document(
        piece: LibraryPiece,
        json: String = "{}",
    ) =
        PerformanceDocument(
            piece = piece,
            fileName = "${piece.title}.performance.json",
            json = json,
        )
}

private class FakePlayerFactory : FullSpacePlayerFactory {
    val player = FakePlayerController()
    var createCount = 0

    override fun create(): PlayerController {
        createCount += 1
        return player
    }
}

private class RecordingSceneEnvironment : SceneEnvironmentPort {
    var enterCount = 0
    var exitCount = 0

    override fun onFullSpaceEntered() {
        enterCount += 1
    }

    override fun onFullSpaceExited() {
        exitCount += 1
    }
}

private class RecordingPianoModel : PianoModelPort {
    val selectedPieces = mutableListOf<String>()
    var releaseCount = 0
    var backgroundCount = 0
    var foregroundCount = 0

    override fun onPerformanceSelected(pieceId: String) {
        selectedPieces += pieceId
    }

    override fun onHostBackgrounded() {
        backgroundCount += 1
    }

    override fun onHostForegrounded() {
        foregroundCount += 1
    }

    override fun release() {
        releaseCount += 1
    }
}

private class CountingPlaybackPreferencesStore(
    initial: PlaybackPreferences = PlaybackPreferences(),
) : PlaybackPreferencesStore {
    private val delegate = InMemoryPlaybackPreferencesStore(initial)
    var updateCount = 0
        private set

    override val preferences = delegate.preferences

    override fun update(settings: PlaybackPreferences) {
        updateCount += 1
        delegate.update(settings)
    }
}

private class FakePlayerController : PlayerController {
    override var uiState: PlayerUiState = PlayerUiState(bandEnabled = true)
    val loadedFiles = mutableListOf<String>()
    var stopAndSilenceCount = 0
    var disposed = false
    var lastSpeed = 1.0
    var lastLooping = false
    var lastAudioOffset = 0.0
    var lastSeek = 0.0
    var toggleCount = 0

    override fun setBandEnabled(enabled: Boolean) {
        uiState = uiState.copy(bandEnabled = enabled)
    }

    override fun loadPerformance(
        fileName: String,
        json: String,
    ) {
        loadedFiles += fileName
        uiState =
            if (json == "damaged") {
                uiState.copy(
                    playbackState = PlaybackState.ERROR,
                    errorMessage = "$fileName is damaged",
                )
            } else {
                uiState.copy(
                    title = fileName,
                    playbackState = PlaybackState.READY,
                    duration = 3.0,
                    errorMessage = null,
                )
            }
    }

    override fun togglePlayPause() {
        toggleCount += 1
        uiState = uiState.copy(playbackState = PlaybackState.PLAYING)
    }

    override fun stop() = Unit

    override fun stopAndSilence() {
        stopAndSilenceCount += 1
    }

    override fun seek(position: Double) {
        lastSeek = position
        uiState = uiState.copy(position = position)
    }

    override fun setLooping(looping: Boolean) {
        lastLooping = looping
        uiState = uiState.copy(looping = looping)
    }

    override fun setSpeed(speed: Double) {
        lastSpeed = speed
        uiState = uiState.copy(speed = speed)
    }

    override fun setAudioOffsetSeconds(offsetSeconds: Double) {
        lastAudioOffset = offsetSeconds
        uiState = uiState.copy(audioOffsetSeconds = offsetSeconds)
    }

    override fun refreshUi(errorMessage: String?) = Unit

    override fun onAppBackgrounded() = Unit

    override fun dispose() {
        disposed = true
    }
}

private class FakeSelectionStore(initial: String? = null) : SelectedPieceStore {
    private val mutable = MutableStateFlow(initial)
    override val selectedPieceId = mutable

    override fun select(pieceId: String?) {
        mutable.value = pieceId
    }
}

private class FakeSession : FullSpacePlaybackSession {
    var active: String? = null

    override fun activate(pieceId: String) {
        active = pieceId
    }

    override fun clear() {
        active = null
    }

    override fun isPieceInUse(pieceId: String): Boolean = active == pieceId
}

private class FakeLibraryRepository(
    pieces: List<LibraryPiece> = emptyList(),
    private val documents: MutableMap<String, PerformanceDocument> = mutableMapOf(),
) : LibraryRepository {
    private val folderFlow = MutableStateFlow<AuthorizedFolder?>(null)
    private val taskFlow = MutableStateFlow<List<LibraryTask>>(emptyList())
    private val pieceFlow = MutableStateFlow(pieces)

    override val tasks: Flow<List<LibraryTask>> = taskFlow
    override val readyPieces: Flow<List<LibraryPiece>> = pieceFlow
    override val authorizedFolder: Flow<AuthorizedFolder?> = folderFlow

    override suspend fun saveAuthorizedFolder(folder: AuthorizedFolder) {
        folderFlow.value = folder
    }

    override suspend fun currentAuthorizedFolder(): AuthorizedFolder? = folderFlow.value

    override suspend fun createPendingImport(source: DiscoveredSource): Boolean = true

    override suspend fun recordScanFailure(
        source: DiscoveredSource,
        errorCode: String,
        errorMessage: String,
    ) = Unit

    override suspend fun getImportJob(jobId: String): ImportJobRecord? = null

    override suspend fun recoverableJobs(): List<ImportJobRecord> = emptyList()

    override suspend fun updateJob(
        jobId: String,
        status: ImportStatus,
        progress: Int,
        attemptCount: Int?,
        converterName: String?,
        converterVersion: String?,
        errorCode: String?,
        errorMessage: String?,
        resultPieceId: String?,
        workRequestId: String?,
    ) = Unit

    override suspend fun updateCopiedSource(
        sourceId: String,
        sourceHash: String,
        fileSize: Long,
        localRelativePath: String,
    ) = Unit

    override suspend fun findReadyDuplicate(
        sourceHash: String,
        converterName: String,
        converterVersion: String,
    ): ReadyDuplicate? = null

    override suspend fun markReady(
        source: SourceEntity,
        piece: LibraryPiece,
        jobId: String,
        converterName: String,
        converterVersion: String,
    ) = true

    override suspend fun markWaiting(
        source: SourceEntity,
        jobId: String,
        converterName: String,
        converterVersion: String,
        message: String,
    ) = true

    override suspend fun markDuplicate(
        source: SourceEntity,
        jobId: String,
        converterName: String,
        converterVersion: String,
        duplicate: ReadyDuplicate,
    ) = true

    override suspend fun markCancelled(jobId: String) = Unit

    override suspend fun cancelBatch(batchId: String) = Unit

    override suspend fun prepareRetry(jobId: String): Boolean = false

    override suspend fun performanceDocument(pieceId: String): PerformanceDocument =
        documents[pieceId] ?: error("missing private performance file")

    override suspend fun deletePiece(pieceId: String) {
        pieceFlow.value = pieceFlow.value.filterNot { it.id == pieceId }
    }
}
