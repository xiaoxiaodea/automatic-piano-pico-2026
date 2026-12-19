package com.example.automatic_piano_pico

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.automatic_piano_pico.data.db.LibraryDatabase
import com.example.automatic_piano_pico.data.entities.ConversionJobEntity
import com.example.automatic_piano_pico.data.entities.PieceEntity
import com.example.automatic_piano_pico.data.entities.SourceEntity
import com.example.automatic_piano_pico.importing.ImportIdentity
import com.example.automatic_piano_pico.library.ImportStatus
import com.example.automatic_piano_pico.library.LibraryPiece
import com.example.automatic_piano_pico.library.PieceStatus
import com.example.automatic_piano_pico.library.RoomLibraryRepository
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryDatabaseInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @get:Rule
    val migrationHelper =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            LibraryDatabase::class.java,
        )

    @Test
    fun initialVersionOneSchemaCanBeCreatedAndValidatedByRoom() {
        context.deleteDatabase(MIGRATION_DATABASE)
        migrationHelper.createDatabase(MIGRATION_DATABASE, 1).close()

        val database =
            Room.databaseBuilder(
                context,
                LibraryDatabase::class.java,
                MIGRATION_DATABASE,
            ).build()
        try {
            val sqlite = database.openHelper.writableDatabase
            assertEquals(1, sqlite.version)
            sqlite.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='pieces'"
            ).use { cursor ->
                assertEquals(1, cursor.count)
            }
        } finally {
            database.close()
            context.deleteDatabase(MIGRATION_DATABASE)
        }
    }

    @Test
    fun daoFlowsOnlyExposeReadyPiecesAndStateUpdatesPersist() = runBlocking {
        val database =
            Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val readySource = source("ready")
            val oldSource = source("outdated")
            database.sourceDao().insert(readySource)
            database.sourceDao().insert(oldSource)
            database.conversionJobDao().insert(job(readySource, "READY"))
            database.conversionJobDao().insert(job(oldSource, "OUTDATED"))
            database.pieceDao().upsert(piece(readySource, "READY"))
            database.pieceDao().upsert(piece(oldSource, "OUTDATED"))

            assertEquals(
                listOf(readySource.id),
                database.sourceDao().idsForContent(
                    sourceHash = readySource.sourceHash,
                    sourceType = readySource.sourceType,
                ),
            )
            val ready = database.pieceDao().observeReady().first()
            assertEquals(listOf("piece-ready"), ready.map { it.piece.id })
            assertEquals(
                "piece-ready",
                database.pieceDao().findReadyMatch(
                    sourceHash = readySource.sourceHash,
                    converterName = "performance-json-importer",
                    converterVersion = "1.0.0",
                )?.pieceId,
            )

            val job = requireNotNull(database.conversionJobDao().get("job-ready"))
            database.conversionJobDao().update(job.copy(status = "FAILED", errorMessage = "field"))
            assertEquals("field", database.conversionJobDao().get("job-ready")?.errorMessage)

            database.conversionJobDao().update(job)
            assertEquals(
                1,
                database.pieceDao().markOlderConverterVersionsOutdated(
                    sourceHash = readySource.sourceHash,
                    converterName = "performance-json-importer",
                    currentConverterVersion = "2.0.0",
                    updatedAt = 3,
                ),
            )
            assertEquals("OUTDATED", database.pieceDao().get("piece-ready")?.status)
            assertEquals("READY", database.conversionJobDao().get("job-ready")?.status)
            assertEquals(
                1,
                database.conversionJobDao().markOlderConverterVersionsOutdated(
                    sourceHash = readySource.sourceHash,
                    converterName = "performance-json-importer",
                    currentConverterVersion = "2.0.0",
                    updatedAt = 3,
                ),
            )
            assertEquals("OUTDATED", database.conversionJobDao().get("job-ready")?.status)
        } finally {
            database.close()
        }
    }

    @Test
    fun inProgressJobSurvivesDatabaseReopenAndRemainsRecoverable() = runBlocking {
        val databaseName = "library-restart-${UUID.randomUUID()}.db"
        context.deleteDatabase(databaseName)
        val first =
            Room.databaseBuilder(context, LibraryDatabase::class.java, databaseName).build()
        val source = source("restart")
        first.sourceDao().insert(source)
        first.conversionJobDao().insert(
            job(source, "CONVERTING").copy(
                progress = 70,
                finishedAt = null,
            )
        )
        first.close()

        val reopened =
            Room.databaseBuilder(context, LibraryDatabase::class.java, databaseName).build()
        try {
            assertNotNull(reopened.sourceDao().get(source.id))
            assertEquals(
                "CONVERTING",
                reopened.conversionJobDao().get("job-restart")?.status,
            )
            assertNull(reopened.pieceDao().get("piece-restart"))
            val recoverable =
                RoomLibraryRepository(
                    database = reopened,
                    fileStore = FakeLibraryFileStore(),
                ).recoverableJobs()
            assertEquals(listOf("job-restart"), recoverable.map { it.job.id })
        } finally {
            reopened.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun cancellingABatchDoesNotRewriteTerminalJobs() = runBlocking {
        val database =
            Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val statuses =
                listOf(
                    "READY",
                    "WAITING_FOR_CONVERTER",
                    "FAILED",
                    "CANCELLED",
                    "OUTDATED",
                    "COPYING",
                )
            statuses.forEach { status ->
                val source = source("cancel-${status.lowercase()}")
                database.sourceDao().insert(source)
                database.conversionJobDao().insert(job(source, status))
            }

            database.conversionJobDao().cancelBatch(
                batchId = "batch-cancel",
                message = "cancelled",
                finishedAt = 5,
            )

            statuses.dropLast(1).forEach { status ->
                assertEquals(
                    status,
                    database.conversionJobDao()
                        .get("job-cancel-${status.lowercase()}")
                        ?.status,
                )
            }
            assertEquals(
                "CANCELLED",
                database.conversionJobDao().get("job-cancel-copying")?.status,
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun publishingANewerConverterVersionAtomicallyOutdatesTheOldVersion() = runBlocking {
        val database =
            Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val source = source("upgrade")
            val oldJob = job(source, "READY")
            val newJob =
                job(source, "VALIDATING").copy(
                    id = "job-upgrade-v2",
                    converterVersion = "2.0.0",
                    resultPieceId = null,
                    finishedAt = null,
                )
            database.sourceDao().insert(source)
            database.conversionJobDao().insert(oldJob)
            database.conversionJobDao().insert(newJob)
            database.pieceDao().upsert(piece(source, "READY"))
            val fileStore = FakeLibraryFileStore()
            val repository =
                RoomLibraryRepository(
                    database = database,
                    fileStore = fileStore,
                )

            assertTrue(
                repository.markReady(
                    source =
                        source.copy(
                            localRelativePath =
                                "library/piece-upgrade-v2/source/original.performance.json"
                        ),
                    piece =
                        LibraryPiece(
                            id = "piece-upgrade-v2",
                            sourceId = source.id,
                            title = "Upgrade v2",
                            composer = null,
                            duration = 3.0,
                            noteCount = 8,
                            schemaVersion = 1,
                            performanceRelativePath =
                                "library/piece-upgrade-v2/performance/performance.v1.json",
                            coverRelativePath = null,
                            status = PieceStatus.READY,
                            createdAt = 4,
                            updatedAt = 4,
                        ),
                    jobId = newJob.id,
                    converterName = "performance-json-importer",
                    converterVersion = "2.0.0",
                )
            )

            assertEquals("OUTDATED", database.pieceDao().get("piece-upgrade")?.status)
            assertEquals("OUTDATED", database.conversionJobDao().get(oldJob.id)?.status)
            assertEquals("READY", database.pieceDao().get("piece-upgrade-v2")?.status)
            assertEquals("READY", database.conversionJobDao().get(newJob.id)?.status)
        } finally {
            database.close()
        }
    }

    @Test
    fun failedConverterUpgradeLeavesThePreviousReadyPiecePlayable() = runBlocking {
        val database =
            Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val source = source("failed-upgrade")
            val oldJob = job(source, "READY")
            val failedJob =
                job(source, "CONVERTING").copy(
                    id = "job-failed-upgrade-v2",
                    converterVersion = "2.0.0",
                    progress = 70,
                    resultPieceId = null,
                    finishedAt = null,
                )
            database.sourceDao().insert(source)
            database.conversionJobDao().insert(oldJob)
            database.conversionJobDao().insert(failedJob)
            database.pieceDao().upsert(piece(source, "READY"))
            val repository =
                RoomLibraryRepository(
                    database = database,
                    fileStore = FakeLibraryFileStore(),
                )

            repository.updateJob(
                jobId = failedJob.id,
                status = ImportStatus.FAILED,
                progress = 100,
                attemptCount = 1,
                converterName = failedJob.converterName,
                converterVersion = failedJob.converterVersion,
                errorCode = "MIDI_TRUNCATED",
                errorMessage = "new converter rejected the source",
            )

            assertEquals("READY", database.pieceDao().get("piece-failed-upgrade")?.status)
            assertEquals("READY", database.conversionJobDao().get(oldJob.id)?.status)
            assertEquals("FAILED", database.conversionJobDao().get(failedJob.id)?.status)
            assertEquals(
                listOf("piece-failed-upgrade"),
                repository.readyPieces.first().map { it.id },
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun repositoryDeletionUsesOnlyPrivatePackageIdsAndNeverTheOriginalUri() = runBlocking {
        val database =
            Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val source = source("fake-delete")
            val piece = piece(source, "READY")
            database.sourceDao().insert(source)
            database.conversionJobDao().insert(job(source, "READY"))
            database.pieceDao().upsert(piece)
            val fileStore =
                FakeLibraryFileStore().apply {
                    packages += piece.id
                    packages += source.id
                }
            val repository =
                RoomLibraryRepository(
                    database = database,
                    fileStore = fileStore,
                )

            repository.deletePiece(piece.id)

            assertNull(database.sourceDao().get(source.id))
            assertNull(database.pieceDao().get(piece.id))
            assertTrue(piece.id in fileStore.deletedPackageIds)
            assertTrue(source.id in fileStore.deletedPackageIds)
            assertTrue(
                fileStore.deletedPackageIds.none { privateId ->
                    privateId == source.documentUri || privateId.startsWith("content://")
                }
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun reconciliationKeepsPublishedAndRecoverablePackagesButRemovesTerminalOrphans() =
        runBlocking {
            val database =
                Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
            try {
                val readySource =
                    source("retained").copy(
                        localRelativePath =
                            "library/piece-retained/source/original.performance.json"
                    )
                val readyPiece =
                    piece(readySource, "READY").copy(
                        performanceRelativePath =
                            "library/piece-retained/performance/performance.v1.json"
                    )
                database.sourceDao().insert(readySource)
                database.conversionJobDao().insert(job(readySource, "READY"))
                database.pieceDao().upsert(readyPiece)

                val recoverableSource =
                    source("recoverable").copy(
                        sourceHash = "recoverable-content-hash",
                        localRelativePath = "",
                    )
                val recoverableJob =
                    job(recoverableSource, "VALIDATING").copy(
                        resultPieceId = null,
                        finishedAt = null,
                    )
                database.sourceDao().insert(recoverableSource)
                database.conversionJobDao().insert(recoverableJob)
                val recoverablePackageId =
                    ImportIdentity.pieceId(
                        recoverableSource.sourceHash,
                        requireNotNull(recoverableJob.converterName),
                        requireNotNull(recoverableJob.converterVersion),
                    )

                val cancelledSource =
                    source("cancelled-orphan").copy(
                        sourceHash = "cancelled-content-hash",
                        localRelativePath = "",
                    )
                val cancelledJob = job(cancelledSource, "CANCELLED")
                database.sourceDao().insert(cancelledSource)
                database.conversionJobDao().insert(cancelledJob)
                val cancelledPackageId =
                    ImportIdentity.pieceId(
                        cancelledSource.sourceHash,
                        requireNotNull(cancelledJob.converterName),
                        requireNotNull(cancelledJob.converterVersion),
                    )

                val fileStore =
                    FakeLibraryFileStore().apply {
                        packages += readyPiece.id
                        packages += recoverablePackageId
                        packages += cancelledPackageId
                        packages += "piece-unreferenced"
                    }
                val repository = RoomLibraryRepository(database, fileStore)

                val result = repository.reconcilePrivateStorage()

                assertTrue(readyPiece.id in fileStore.packages)
                assertTrue(recoverablePackageId in fileStore.packages)
                assertFalse(cancelledPackageId in fileStore.packages)
                assertFalse("piece-unreferenced" in fileStore.packages)
                assertEquals(
                    setOf(cancelledPackageId, "piece-unreferenced"),
                    result.removedPackageIds,
                )
            } finally {
                database.close()
            }
        }

    @Test
    fun deletionFailureIsCompensatedWithoutLosingTheDatabaseOutcome() = runBlocking {
        val database =
            Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val source = source("delete-compensation")
            val piece = piece(source, "READY")
            database.sourceDao().insert(source)
            database.conversionJobDao().insert(job(source, "READY"))
            database.pieceDao().upsert(piece)
            val fileStore =
                FakeLibraryFileStore().apply {
                    packages += piece.id
                    packages += source.id
                    undeletablePackageIds += piece.id
                    undeletablePackageIds += source.id
                }
            val repository = RoomLibraryRepository(database, fileStore)

            repository.deletePiece(piece.id)

            assertNull(database.sourceDao().get(source.id))
            assertNull(database.pieceDao().get(piece.id))
            assertTrue(piece.id in fileStore.packages)
            assertTrue(source.id in fileStore.packages)
            assertTrue(fileStore.cleanupCallCount > 0)

            fileStore.undeletablePackageIds.clear()
            repository.reconcilePrivateStorage()

            assertFalse(piece.id in fileStore.packages)
            assertFalse(source.id in fileStore.packages)
        } finally {
            database.close()
        }
    }

    @Test
    fun explicitRetryStartsANewBoundedAttemptCycle() = runBlocking {
        val database =
            Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val source = source("retry-cycle")
            database.sourceDao().insert(source)
            database.conversionJobDao().insert(
                job(source, "FAILED").copy(
                    attemptCount = 3,
                    errorCode = "IO_FAILED",
                    errorMessage = "temporary",
                )
            )
            val repository =
                RoomLibraryRepository(
                    database = database,
                    fileStore = FakeLibraryFileStore(),
                )

            assertTrue(repository.prepareRetry("job-retry-cycle"))

            val retried = requireNotNull(database.conversionJobDao().get("job-retry-cycle"))
            assertEquals("QUEUED", retried.status)
            assertEquals(0, retried.attemptCount)
            assertNull(retried.errorCode)
            assertNull(retried.finishedAt)
        } finally {
            database.close()
        }
    }

    private fun source(suffix: String) =
        SourceEntity(
            id = "source-$suffix",
            batchId = if (suffix.startsWith("cancel-")) "batch-cancel" else "batch-$suffix",
            originalName = "$suffix.performance.json",
            extension = "performance.json",
            mimeType = "application/json",
            sourceType = "performance-json",
            sourceHash = "hash-$suffix",
            sourceTreeUri = "content://tree",
            documentUri = "content://tree/$suffix",
            localRelativePath = "library/source-$suffix/source/original.performance.json",
            fileSize = 100,
            lastModified = 1,
            importedAt = 1,
        )

    private fun job(
        source: SourceEntity,
        status: String,
    ) =
        ConversionJobEntity(
            id = "job-${source.id.removePrefix("source-")}",
            batchId = source.batchId,
            sourceId = source.id,
            status = status,
            progress = 100,
            converterName = "performance-json-importer",
            converterVersion = "1.0.0",
            attemptCount = 1,
            errorCode = null,
            errorMessage = null,
            resultPieceId =
                if (status == "READY") {
                    "piece-${source.id.removePrefix("source-")}"
                } else {
                    null
                },
            createdAt = 1,
            startedAt = 1,
            finishedAt = 2,
            workRequestId = null,
        )

    private fun piece(
        source: SourceEntity,
        status: String,
    ) =
        PieceEntity(
            id = "piece-${source.id.removePrefix("source-")}",
            sourceId = source.id,
            title = source.originalName,
            composer = null,
            duration = 3.0,
            noteCount = 8,
            schemaVersion = 1,
            performanceRelativePath =
                "library/${source.id}/performance/performance.v1.json",
            coverRelativePath = null,
            status = status,
            createdAt = 1,
            updatedAt = 1,
        )

    companion object {
        private const val MIGRATION_DATABASE = "library-initial-schema-test"
    }
}
