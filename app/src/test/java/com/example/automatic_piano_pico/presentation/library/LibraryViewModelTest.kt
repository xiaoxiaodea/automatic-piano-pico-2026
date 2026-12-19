package com.example.automatic_piano_pico.presentation.library

import com.example.automatic_piano_pico.data.entities.SourceEntity
import com.example.automatic_piano_pico.importing.BuiltInDemoCatalog
import com.example.automatic_piano_pico.importing.FolderAccessManager
import com.example.automatic_piano_pico.importing.FolderListingResult
import com.example.automatic_piano_pico.importing.FolderPickResult
import com.example.automatic_piano_pico.importing.FolderPicker
import com.example.automatic_piano_pico.importing.ImportOperations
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
import com.example.automatic_piano_pico.library.PlaybackPreferences
import com.example.automatic_piano_pico.library.PlaybackPreferencesStore
import com.example.automatic_piano_pico.library.ReadyDuplicate
import com.example.automatic_piano_pico.library.SelectedPieceStore
import com.example.automatic_piano_pico.presentation.components.caption
import com.example.automatic_piano_pico.presentation.components.rollTime
import com.example.automatic_piano_pico.presentation.fullspace.FullSpacePlaybackSession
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
class LibraryViewModelTest {
    @Test
    fun expiredFolderPermissionBecomesARecoverableUiStateWithoutCrashing() = runTest {
        val folder = folder(accessible = true)
        val repository = LibraryRepositoryFake(initialFolder = folder)
        val viewModel =
            viewModel(
                repository = repository,
                accessManager =
                    FakeFolderAccessManager(
                        validated =
                            folder.copy(
                                accessible = false,
                                problem = "Folder permission expired. Select the folder again.",
                            )
                    ),
            )

        advanceUntilIdle()

        assertFalse(requireNotNull(viewModel.uiState.folder).accessible)
        assertTrue(viewModel.uiState.folder?.problem.orEmpty().contains("expired"))
        viewModel.dispose()
    }

    @Test
    fun replaceablePickerPersistsSelectionAndQueuesScan() = runTest {
        val repository = LibraryRepositoryFake()
        val picker = FolderPickerFake()
        val operations = ImportOperationsFake()
        val selected = folder(accessible = true)
        val viewModel =
            viewModel(
                repository = repository,
                accessManager = FakeFolderAccessManager(persisted = selected),
                picker = picker,
                operations = operations,
            )
        viewModel.chooseFolder()

        picker.complete(FolderPickResult.Selected(selected.uri))
        advanceUntilIdle()

        assertEquals(selected.uri, viewModel.uiState.folder?.uri)
        assertEquals(listOf(selected.uri), operations.scannedFolders)
        viewModel.dispose()
    }

    @Test
    fun deletingSelectedPieceClearsStableSelection() = runTest {
        val piece = piece("ready")
        val repository = LibraryRepositoryFake(initialPieces = listOf(piece))
        val selection = SelectionStoreFake(piece.id)
        val viewModel =
            viewModel(
                repository = repository,
                selection = selection,
            )
        advanceUntilIdle()

        viewModel.deletePiece(piece.id)
        advanceUntilIdle()

        assertNull(selection.selectedPieceId.value)
        assertTrue(repository.deletedPieces.contains(piece.id))
        viewModel.dispose()
    }

    @Test
    fun fullSpaceSessionPreventsDeletingTheActivePiece() = runTest {
        val piece = piece("active")
        val repository = LibraryRepositoryFake(initialPieces = listOf(piece))
        val session = PlaybackSessionFake(active = piece.id)
        val viewModel =
            viewModel(
                repository = repository,
                session = session,
            )
        advanceUntilIdle()

        viewModel.deletePiece(piece.id)
        advanceUntilIdle()

        assertTrue(repository.deletedPieces.isEmpty())
        assertTrue(viewModel.uiState.message.orEmpty().contains("全空间"))
        viewModel.dispose()
    }

    @Test
    fun demoCollectionQueuesEveryBuiltInPiece() = runTest {
        val operations = ImportOperationsFake()
        val viewModel =
            viewModel(
                repository = LibraryRepositoryFake(),
                operations = operations,
            )

        viewModel.importDemoCollection()
        advanceUntilIdle()

        assertEquals(
            listOf(
                "demo_scale.performance.json",
                "demo_chords.performance.json",
                "demo_arpeggio.performance.json",
                "demo_clockwork_frontier.performance.json",
                "demo_swan_lake.performance.json",
                "demo_ode_to_joy.performance.json",
                "demo_canon_in_d.performance.json",
                "demo_the_entertainer.performance.json",
                "demo_clair_de_lune.performance.json",
                "demo_moonlight_sonata_1.performance.json",
                "demo_nocturne_op9_no2.performance.json",
                "demo_rondo_alla_turca.performance.json",
                "demo_maple_leaf_rag.performance.json",
                "demo_bach_prelude_c_major.performance.json",
                "demo_fur_elise.performance.json",
                "demo_flight_of_the_bumblebee.performance.json",
                "demo_pathetique.performance.json",
                "demo_mozart_variations_k265.performance.json",
                "demo_chopin_ballade_no_1.performance.json",
                "demo_bach_toccata_fugue_d_minor.performance.json",
                "demo_unity.performance.json",
                "demo_wellerman.performance.json",
                "demo_songbie.performance.json",
                "demo_last_train.performance.json",
            ),
            operations.builtInAssets,
        )
        assertTrue(viewModel.uiState.message.orEmpty().contains("24 首演示曲目"))
        viewModel.dispose()
    }

    @Test
    fun startupQueuesClassicsAndPopWithoutTheDeveloperStudies() = runTest {
        val operations = ImportOperationsFake()
        val viewModel =
            viewModel(
                repository = LibraryRepositoryFake(),
                operations = operations,
                autoImportProgram = true,
            )

        advanceUntilIdle()

        assertEquals(
            BuiltInDemoCatalog.programPieces.map { it.assetName },
            operations.builtInAssets,
        )
        assertEquals(20, operations.builtInAssets.size)
        assertTrue(viewModel.uiState.message.orEmpty().contains("20 首内置曲目"))
        viewModel.dispose()
    }

    @Test
    fun searchAndEveryLibrarySortModeAreDeterministic() = runTest {
        val alpha =
            piece(
                id = "alpha",
                title = "Alpha",
                composer = "Chopin",
                duration = 3.0,
                createdAt = 1,
                updatedAt = 1,
            )
        val beta =
            piece(
                id = "beta",
                title = "Beta",
                duration = 1.0,
                createdAt = 3,
                updatedAt = 3,
            )
        val gamma =
            piece(
                id = "gamma",
                title = "Gamma",
                duration = 2.0,
                createdAt = 2,
                updatedAt = 2,
            )
        val viewModel =
            viewModel(
                repository =
                    LibraryRepositoryFake(initialPieces = listOf(alpha, beta, gamma)),
                preferences =
                    InMemoryPlaybackPreferencesStore(
                        PlaybackPreferences(lastPlayedPieceId = gamma.id)
                    ),
            )
        advanceUntilIdle()

        assertEquals(listOf("beta", "gamma", "alpha"), viewModel.uiState.pieces.map { it.id })

        viewModel.setSearchQuery("chopin")
        assertEquals(listOf("alpha"), viewModel.uiState.pieces.map { it.id })
        assertEquals(3, viewModel.uiState.totalPieceCount)

        viewModel.setSearchQuery("")
        viewModel.setSortMode(LibrarySortMode.TITLE)
        assertEquals(listOf("alpha", "beta", "gamma"), viewModel.uiState.pieces.map { it.id })

        viewModel.setSortMode(LibrarySortMode.DURATION)
        assertEquals(listOf("alpha", "gamma", "beta"), viewModel.uiState.pieces.map { it.id })

        viewModel.setSortMode(LibrarySortMode.RECENT_PLAYED)
        assertEquals("gamma", viewModel.uiState.pieces.first().id)
        viewModel.dispose()
    }

    @Test
    fun aNewlySelectedRollCanArriveBeforeTheLibraryRefresh() = runTest {
        val old = piece("old")
        val replacement = piece("replacement")
        val repository = LibraryRepositoryFake(initialPieces = listOf(old))
        val selection = SelectionStoreFake(old.id)
        val model = viewModel(repository = repository, selection = selection)
        advanceUntilIdle()
        selection.select(replacement.id)
        advanceUntilIdle()
        assertEquals(replacement.id, selection.selectedPieceId.value)
        repository.publish(listOf(replacement))
        advanceUntilIdle()
        assertEquals(replacement.id, model.uiState.selectedPieceId)
        model.dispose()
    }

    @Test
    fun replacementKeepsItsProgramNumberEvenWhenImportedLast() = runTest {
        val rolls = BuiltInDemoCatalog.programPieces.indices.map { index ->
            piece("roll-$index", createdAt = if (index == 8) 100L else index.toLong())
                .copy(programIndex = index)
        }
        val model = viewModel(repository = LibraryRepositoryFake(initialPieces = rolls.reversed()))
        advanceUntilIdle()
        assertEquals(rolls, model.uiState.pieces)
        model.dispose()
    }

    @Test
    fun filteredCoverAndSelectionUseTheSameVisiblePiece() = runTest {
        val chopin = piece("night", "Nocturne Op. 9 No. 2 · Frédéric Chopin")
        val bach = piece("bach", "Prelude", "Bach")
        val selection = SelectionStoreFake(bach.id)
        val model = viewModel(
            repository = LibraryRepositoryFake(initialPieces = listOf(chopin, bach)),
            selection = selection,
        )
        advanceUntilIdle()
        assertEquals(bach, model.uiState.featuredPiece)
        model.setSearchQuery("肖邦")
        assertEquals(chopin, model.uiState.featuredPiece)
        assertEquals(bach.id, selection.selectedPieceId.value)
        model.setSearchQuery("missing")
        assertNull(model.uiState.featuredPiece)
        model.setSearchQuery("")
        assertEquals(bach, model.uiState.featuredPiece)
        model.setSearchQuery("肖邦")
        model.selectPiece(requireNotNull(model.uiState.featuredPiece).id)
        advanceUntilIdle()
        assertEquals(chopin.id, selection.selectedPieceId.value)
        model.dispose()
    }

    @Test
    fun catalogBylinesAreSeparateAndImportedTitlesStayIntact() {
        val caption = piece("ragtime", "The Entertainer · Scott Joplin").caption()
        assertEquals("演艺人", caption.name)
        assertEquals("斯科特·乔普林", caption.byline)
        val own = piece("personal", "第三乐章 · 变奏", "  作者  ").caption()
        assertEquals("第三乐章 · 变奏", own.name)
        assertEquals("作者", own.byline)
        assertEquals("未知作曲家", piece("blank", composer = "  ").caption().byline)
    }

    @Test
    fun durationNeverShowsSixtySecondsAtMinuteBoundaries() {
        assertEquals("0:00", rollTime(-.1))
        assertEquals("0:59", rollTime(59.99))
        assertEquals("1:00", rollTime(60.0))
        assertEquals("100:02", rollTime(6002.8))
    }

    @Test
    fun damagedPieceCanQueueTargetedSourceReconversion() = runTest {
        val piece = piece("repair")
        val operations = ImportOperationsFake()
        val viewModel =
            viewModel(
                repository = LibraryRepositoryFake(initialPieces = listOf(piece)),
                operations = operations,
            )
        advanceUntilIdle()

        viewModel.reconvert(piece.id)
        advanceUntilIdle()

        assertEquals(listOf(piece.id), operations.reconvertedPieces)
        assertTrue(viewModel.uiState.message.orEmpty().contains("可播放版本"))
        viewModel.dispose()
    }

    private fun kotlinx.coroutines.test.TestScope.viewModel(
        repository: LibraryRepositoryFake,
        accessManager: FakeFolderAccessManager = FakeFolderAccessManager(),
        picker: FolderPickerFake = FolderPickerFake(),
        operations: ImportOperationsFake = ImportOperationsFake(),
        selection: SelectionStoreFake = SelectionStoreFake(),
        session: PlaybackSessionFake = PlaybackSessionFake(),
        preferences: PlaybackPreferencesStore = InMemoryPlaybackPreferencesStore(),
        autoImportProgram: Boolean = false,
    ) =
        LibraryViewModel(
            repository = repository,
            folderAccessManager = accessManager,
            folderPicker = picker,
            importCoordinator = operations,
            selectedPieceStore = selection,
            playbackPreferencesStore = preferences,
            playbackSession = session,
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            autoImportProgram = autoImportProgram,
        )

    private fun folder(accessible: Boolean) =
        AuthorizedFolder(
            uri = "content://scores/tree",
            displayName = "Scores",
            grantedAt = 1,
            lastScannedAt = null,
            accessible = accessible,
        )

    private fun piece(
        id: String,
        title: String = id,
        composer: String? = null,
        duration: Double = 1.0,
        createdAt: Long = 1,
        updatedAt: Long = 1,
    ) =
        LibraryPiece(
            id = id,
            sourceId = "source-$id",
            title = title,
            composer = composer,
            duration = duration,
            noteCount = 1,
            schemaVersion = 1,
            performanceRelativePath = "library/$id/performance/performance.v1.json",
            coverRelativePath = null,
            status = PieceStatus.READY,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
}

private class FolderPickerFake : FolderPicker {
    private var callback: ((FolderPickResult) -> Unit)? = null

    override fun launch(onResult: (FolderPickResult) -> Unit) {
        callback = onResult
    }

    fun complete(result: FolderPickResult) {
        requireNotNull(callback)(result)
        callback = null
    }
}

private class FakeFolderAccessManager(
    private val persisted: AuthorizedFolder? = null,
    private val validated: AuthorizedFolder? = null,
) : FolderAccessManager {
    override suspend fun persistSelection(uri: String): AuthorizedFolder =
        persisted ?: error("No persisted folder configured")

    override suspend fun validate(folder: AuthorizedFolder): AuthorizedFolder = validated ?: folder

    override suspend fun listFiles(folder: AuthorizedFolder): FolderListingResult =
        FolderListingResult.Success(emptyList())
}

private class ImportOperationsFake : ImportOperations {
    val scannedFolders = mutableListOf<String>()
    val builtInAssets = mutableListOf<String>()
    val reconvertedPieces = mutableListOf<String>()

    override fun enqueueFolderScan(folder: AuthorizedFolder): String {
        scannedFolders += folder.uri
        return "batch"
    }

    override suspend fun enqueueBuiltInExample(assetName: String): String {
        builtInAssets += assetName
        return "job-${builtInAssets.size}"
    }

    override suspend fun retry(jobId: String): Boolean = true

    override suspend fun reconvert(pieceId: String): Boolean {
        reconvertedPieces += pieceId
        return true
    }

    override suspend fun cancelJob(jobId: String) = Unit

    override suspend fun cancelBatch(batchId: String) = Unit
}

private class SelectionStoreFake(initial: String? = null) : SelectedPieceStore {
    private val selected = MutableStateFlow(initial)
    override val selectedPieceId = selected

    override fun select(pieceId: String?) {
        selected.value = pieceId
    }
}

private class PlaybackSessionFake(var active: String? = null) : FullSpacePlaybackSession {
    override fun activate(pieceId: String) {
        active = pieceId
    }

    override fun clear() {
        active = null
    }

    override fun isPieceInUse(pieceId: String): Boolean = active == pieceId
}

private class LibraryRepositoryFake(
    initialFolder: AuthorizedFolder? = null,
    initialPieces: List<LibraryPiece> = emptyList(),
) : LibraryRepository {
    private val folderState = MutableStateFlow(initialFolder)
    private val taskState = MutableStateFlow<List<LibraryTask>>(emptyList())
    private val pieceState = MutableStateFlow(initialPieces)
    val deletedPieces = mutableListOf<String>()

    fun publish(pieces: List<LibraryPiece>) {
        pieceState.value = pieces
    }

    override val tasks: Flow<List<LibraryTask>> = taskState
    override val readyPieces: Flow<List<LibraryPiece>> = pieceState
    override val authorizedFolder: Flow<AuthorizedFolder?> = folderState

    override suspend fun saveAuthorizedFolder(folder: AuthorizedFolder) {
        folderState.value = folder
    }

    override suspend fun currentAuthorizedFolder(): AuthorizedFolder? = folderState.value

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
        error("No documents")

    override suspend fun deletePiece(pieceId: String) {
        deletedPieces += pieceId
        pieceState.value = pieceState.value.filterNot { it.id == pieceId }
    }
}
