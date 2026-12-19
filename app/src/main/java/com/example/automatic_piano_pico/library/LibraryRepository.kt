package com.example.automatic_piano_pico.library

import androidx.room.withTransaction
import com.example.automatic_piano_pico.data.dao.JobAndSourceRow
import com.example.automatic_piano_pico.data.db.LibraryDatabase
import com.example.automatic_piano_pico.data.entities.ConversionJobEntity
import com.example.automatic_piano_pico.data.entities.FolderGrantEntity
import com.example.automatic_piano_pico.data.entities.PieceEntity
import com.example.automatic_piano_pico.data.entities.SourceEntity
import com.example.automatic_piano_pico.importing.BuiltInDemoCatalog
import java.io.FileNotFoundException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class DiscoveredSource(
    val id: String,
    val jobId: String,
    val batchId: String,
    val originalName: String,
    val extension: String,
    val mimeType: String?,
    val sourceType: ScoreSourceType,
    val sourceTreeUri: String?,
    val documentUri: String,
    val fileSize: Long,
    val lastModified: Long,
)

data class ImportJobRecord(
    val job: ConversionJobEntity,
    val source: SourceEntity,
)

data class ReadyDuplicate(
    val pieceId: String,
    val sourceRelativePath: String,
)

interface LibraryRepository {
    val tasks: Flow<List<LibraryTask>>
    val readyPieces: Flow<List<LibraryPiece>>
    val authorizedFolder: Flow<AuthorizedFolder?>

    suspend fun saveAuthorizedFolder(folder: AuthorizedFolder)

    suspend fun currentAuthorizedFolder(): AuthorizedFolder?

    suspend fun createPendingImport(source: DiscoveredSource): Boolean

    suspend fun recordScanFailure(
        source: DiscoveredSource,
        errorCode: String,
        errorMessage: String,
    )

    suspend fun getImportJob(jobId: String): ImportJobRecord?

    suspend fun recoverableJobs(): List<ImportJobRecord>

    suspend fun updateJob(
        jobId: String,
        status: ImportStatus,
        progress: Int,
        attemptCount: Int? = null,
        converterName: String? = null,
        converterVersion: String? = null,
        errorCode: String? = null,
        errorMessage: String? = null,
        resultPieceId: String? = null,
        workRequestId: String? = null,
    )

    suspend fun updateCopiedSource(
        sourceId: String,
        sourceHash: String,
        fileSize: Long,
        localRelativePath: String,
    )

    suspend fun findReadyDuplicate(
        sourceHash: String,
        converterName: String,
        converterVersion: String,
    ): ReadyDuplicate?

    suspend fun markReady(
        source: SourceEntity,
        piece: LibraryPiece,
        jobId: String,
        converterName: String,
        converterVersion: String,
    ): Boolean

    suspend fun markWaiting(
        source: SourceEntity,
        jobId: String,
        converterName: String,
        converterVersion: String,
        message: String,
    ): Boolean

    suspend fun markDuplicate(
        source: SourceEntity,
        jobId: String,
        converterName: String,
        converterVersion: String,
        duplicate: ReadyDuplicate,
    ): Boolean

    suspend fun markCancelled(jobId: String)

    suspend fun cancelBatch(batchId: String)

    suspend fun prepareRetry(jobId: String): Boolean

    suspend fun sourceForPiece(pieceId: String): SourceEntity? = null

    suspend fun prepareReconversion(
        pieceId: String,
        converterName: String,
        converterVersion: String,
    ): ImportJobRecord? = null

    suspend fun performanceDocument(pieceId: String): PerformanceDocument

    suspend fun deletePiece(pieceId: String)

    suspend fun reconcilePrivateStorage(): OrphanCleanupResult = OrphanCleanupResult()
}

class RoomLibraryRepository(
    private val database: LibraryDatabase,
    private val fileStore: LibraryFileStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : LibraryRepository {
    private val sourceDao = database.sourceDao()
    private val jobDao = database.conversionJobDao()
    private val pieceDao = database.pieceDao()
    private val folderDao = database.folderGrantDao()

    override val tasks: Flow<List<LibraryTask>> =
        jobDao.observeWithSources().map { rows ->
            rows.map { row ->
                LibraryTask(
                    id = row.id,
                    batchId = row.batchId,
                    sourceId = row.sourceId,
                    originalName = row.originalName,
                    status = ImportStatus.fromStorage(row.status),
                    progress = row.progress.coerceIn(0, 100),
                    converterName = row.converterName,
                    converterVersion = row.converterVersion,
                    attemptCount = row.attemptCount,
                    errorCode = row.errorCode,
                    errorMessage = row.errorMessage,
                    resultPieceId = row.resultPieceId,
                    createdAt = row.createdAt,
                    startedAt = row.startedAt,
                    finishedAt = row.finishedAt,
                )
            }
        }

    override val readyPieces: Flow<List<LibraryPiece>> =
        pieceDao.observeReady().map { rows ->
            // Preserve the DAO's newest-first order for user imports.
            rows.map { it.piece.toModel(BuiltInDemoCatalog.programIndex(it.documentUri)) }
                .sortedBy { it.programIndex ?: -1 }
        }

    override val authorizedFolder: Flow<AuthorizedFolder?> =
        folderDao.observeCurrent().map { it?.toModel() }

    override suspend fun saveAuthorizedFolder(folder: AuthorizedFolder) =
        withContext(ioDispatcher) {
            folderDao.upsert(
                FolderGrantEntity(
                    treeUri = folder.uri,
                    displayName = folder.displayName,
                    grantedAt = folder.grantedAt,
                    lastScannedAt = folder.lastScannedAt,
                    accessible = folder.accessible,
                    problem = folder.problem,
                )
            )
        }

    override suspend fun currentAuthorizedFolder(): AuthorizedFolder? =
        withContext(ioDispatcher) { folderDao.getCurrent()?.toModel() }

    override suspend fun createPendingImport(source: DiscoveredSource): Boolean =
        withContext(ioDispatcher) {
            database.withTransaction {
                sourceDao.insert(source.toEntity())
                jobDao.insert(source.toJobEntity(status = ImportStatus.DISCOVERED)) != -1L
            }
        }

    override suspend fun recordScanFailure(
        source: DiscoveredSource,
        errorCode: String,
        errorMessage: String,
    ) {
        withContext(ioDispatcher) {
            database.withTransaction {
                sourceDao.insert(source.toEntity())
                jobDao.insert(
                    source.toJobEntity(
                        status = ImportStatus.FAILED,
                        errorCode = errorCode,
                        errorMessage = errorMessage,
                    )
                )
            }
        }
    }

    override suspend fun getImportJob(jobId: String): ImportJobRecord? =
        withContext(ioDispatcher) { jobDao.getWithSource(jobId)?.toRecord() }

    override suspend fun recoverableJobs(): List<ImportJobRecord> =
        withContext(ioDispatcher) { jobDao.getRecoverableWithSources().map { it.toRecord() } }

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
    ) {
        withContext(ioDispatcher) {
            val existing = jobDao.get(jobId) ?: return@withContext
            val existingStatus = ImportStatus.fromStorage(existing.status)
            if (
                existingStatus.isTerminal &&
                    existingStatus != ImportStatus.UNKNOWN &&
                    status != existingStatus
            ) {
                return@withContext
            }
            val timestamp = now()
            jobDao.update(
                existing.copy(
                    status = status.name,
                    progress = progress.coerceIn(0, 100),
                    converterName = converterName ?: existing.converterName,
                    converterVersion = converterVersion ?: existing.converterVersion,
                    attemptCount = attemptCount ?: existing.attemptCount,
                    errorCode = errorCode,
                    errorMessage = errorMessage,
                    resultPieceId = resultPieceId,
                    startedAt =
                        if (
                            existing.startedAt == null &&
                                status in
                                    setOf(
                                        ImportStatus.COPYING,
                                        ImportStatus.CONVERTING,
                                        ImportStatus.VALIDATING,
                                    )
                        ) {
                            timestamp
                        } else {
                            existing.startedAt
                        },
                    finishedAt = if (status.isTerminal) timestamp else null,
                    workRequestId = workRequestId ?: existing.workRequestId,
                )
            )
        }
    }

    override suspend fun updateCopiedSource(
        sourceId: String,
        sourceHash: String,
        fileSize: Long,
        localRelativePath: String,
    ) {
        withContext(ioDispatcher) {
            val existing = sourceDao.get(sourceId) ?: return@withContext
            require(
                localRelativePath.isBlank() ||
                    !FilePathRules.isAbsoluteOrUnsafe(localRelativePath)
            ) {
                "Database paths must be blank or safe relative paths"
            }
            sourceDao.update(
                existing.copy(
                    sourceHash = sourceHash,
                    fileSize = fileSize,
                    localRelativePath = localRelativePath,
                    importedAt = now(),
                )
            )
        }
    }

    override suspend fun findReadyDuplicate(
        sourceHash: String,
        converterName: String,
        converterVersion: String,
    ): ReadyDuplicate? =
        withContext(ioDispatcher) {
            pieceDao.findReadyMatch(sourceHash, converterName, converterVersion)?.let {
                ReadyDuplicate(it.pieceId, it.sourceRelativePath)
            }
        }

    override suspend fun markReady(
        source: SourceEntity,
        piece: LibraryPiece,
        jobId: String,
        converterName: String,
        converterVersion: String,
    ): Boolean {
        require(!FilePathRules.isAbsoluteOrUnsafe(source.localRelativePath))
        require(!FilePathRules.isAbsoluteOrUnsafe(piece.performanceRelativePath))
        piece.coverRelativePath?.let { coverPath ->
            require(!FilePathRules.isAbsoluteOrUnsafe(coverPath))
        }
        return withContext(ioDispatcher) {
            database.withTransaction {
                val job = requireNotNull(jobDao.get(jobId))
                if (ImportStatus.fromStorage(job.status) == ImportStatus.CANCELLED) {
                    return@withTransaction false
                }
                val updatedAt = now()
                pieceDao.markOlderConverterVersionsOutdated(
                    sourceHash = source.sourceHash,
                    converterName = converterName,
                    currentConverterVersion = converterVersion,
                    updatedAt = updatedAt,
                )
                jobDao.markOlderConverterVersionsOutdated(
                    sourceHash = source.sourceHash,
                    converterName = converterName,
                    currentConverterVersion = converterVersion,
                    updatedAt = updatedAt,
                )
                sourceDao.update(source)
                pieceDao.upsert(piece.toEntity())
                jobDao.update(
                    job.copy(
                        status = ImportStatus.READY.name,
                        progress = 100,
                        converterName = converterName,
                        converterVersion = converterVersion,
                        errorCode = null,
                        errorMessage = null,
                        resultPieceId = piece.id,
                        finishedAt = updatedAt,
                    )
                )
                retireReplacedDemo(source)
                true
            }
        }
    }

    override suspend fun markWaiting(
        source: SourceEntity,
        jobId: String,
        converterName: String,
        converterVersion: String,
        message: String,
    ): Boolean {
        require(!FilePathRules.isAbsoluteOrUnsafe(source.localRelativePath))
        return withContext(ioDispatcher) {
            database.withTransaction {
                val job = requireNotNull(jobDao.get(jobId))
                if (ImportStatus.fromStorage(job.status) == ImportStatus.CANCELLED) {
                    return@withTransaction false
                }
                sourceDao.update(source)
                jobDao.update(
                    job.copy(
                        status = ImportStatus.WAITING_FOR_CONVERTER.name,
                        progress = 100,
                        converterName = converterName,
                        converterVersion = converterVersion,
                        errorCode = "CONVERTER_UNAVAILABLE",
                        errorMessage = message,
                        resultPieceId = null,
                        finishedAt = now(),
                    )
                )
                true
            }
        }
    }

    override suspend fun markDuplicate(
        source: SourceEntity,
        jobId: String,
        converterName: String,
        converterVersion: String,
        duplicate: ReadyDuplicate,
    ): Boolean {
        require(!FilePathRules.isAbsoluteOrUnsafe(duplicate.sourceRelativePath))
        return withContext(ioDispatcher) {
            database.withTransaction {
                val job = requireNotNull(jobDao.get(jobId))
                if (ImportStatus.fromStorage(job.status) == ImportStatus.CANCELLED) {
                    return@withTransaction false
                }
                sourceDao.update(source.copy(localRelativePath = duplicate.sourceRelativePath))
                jobDao.update(
                    job.copy(
                        status = ImportStatus.READY.name,
                        progress = 100,
                        converterName = converterName,
                        converterVersion = converterVersion,
                        errorCode = "DUPLICATE",
                        errorMessage = "This score already exists in the local library.",
                        resultPieceId = duplicate.pieceId,
                        finishedAt = now(),
                    )
                )
                retireReplacedDemo(source)
                true
            }
        }
    }

    // Run inside the publishing transaction. A failed replacement leaves the old roll playable.
    // User imports can share a package with a demo. Keep that package and its user-owned job.
    private suspend fun retireReplacedDemo(source: SourceEntity) {
        if (source.sourceTreeUri != null) return
        val uri = BuiltInDemoCatalog.replacedUri(source.documentUri) ?: return
        for (owner in sourceDao.builtInIds(uri)) {
            for (piece in pieceDao.getBySource(owner)) {
                val other = sourceDao.otherOwner(piece.id, owner)
                if (other == null) pieceDao.delete(piece.id)
                else pieceDao.upsert(piece.copy(sourceId = other))
            }
            sourceDao.delete(owner)
        }
    }

    override suspend fun markCancelled(jobId: String) {
        withContext(ioDispatcher) {
            val progress = jobDao.get(jobId)?.progress ?: 0
            updateJob(
                jobId = jobId,
                status = ImportStatus.CANCELLED,
                progress = progress,
                errorCode = "CANCELLED",
                errorMessage = "Import cancelled.",
            )
        }
    }

    override suspend fun cancelBatch(batchId: String) {
        withContext(ioDispatcher) {
            jobDao.cancelBatch(batchId, "Import batch cancelled.", now())
        }
    }

    override suspend fun prepareRetry(jobId: String): Boolean =
        withContext(ioDispatcher) {
            val job = jobDao.get(jobId) ?: return@withContext false
            if (ImportStatus.fromStorage(job.status) !in setOf(ImportStatus.FAILED, ImportStatus.CANCELLED)) {
                return@withContext false
            }
            jobDao.update(
                job.copy(
                    status = ImportStatus.QUEUED.name,
                    progress = 0,
                    attemptCount = 0,
                    errorCode = null,
                    errorMessage = null,
                    resultPieceId = null,
                    startedAt = null,
                    finishedAt = null,
                    workRequestId = null,
                )
            )
            true
        }

    override suspend fun sourceForPiece(pieceId: String): SourceEntity? =
        withContext(ioDispatcher) {
            val piece = pieceDao.get(pieceId) ?: return@withContext null
            sourceDao.get(piece.sourceId)
        }

    override suspend fun prepareReconversion(
        pieceId: String,
        converterName: String,
        converterVersion: String,
    ): ImportJobRecord? =
        withContext(ioDispatcher) {
            database.withTransaction {
                val piece = pieceDao.get(pieceId) ?: return@withTransaction null
                val source = sourceDao.get(piece.sourceId) ?: return@withTransaction null
                val existing =
                    jobDao.getForConverter(
                        sourceId = source.id,
                        converterName = converterName,
                        converterVersion = converterVersion,
                    )
                if (
                    existing != null &&
                        !ImportStatus.fromStorage(existing.status).isTerminal
                ) {
                    return@withTransaction null
                }
                val jobId =
                    existing?.id
                        ?: com.example.automatic_piano_pico.importing.ImportIdentity.jobId(
                            source.id,
                            converterName,
                            converterVersion,
                        )
                val queued =
                    (
                        existing
                            ?: ConversionJobEntity(
                                id = jobId,
                                batchId = source.batchId,
                                sourceId = source.id,
                                status = ImportStatus.QUEUED.name,
                                progress = 0,
                                converterName = converterName,
                                converterVersion = converterVersion,
                                attemptCount = 0,
                                errorCode = null,
                                errorMessage = null,
                                resultPieceId = pieceId,
                                createdAt = now(),
                                startedAt = null,
                                finishedAt = null,
                                workRequestId = null,
                            )
                        ).copy(
                        status = ImportStatus.QUEUED.name,
                        progress = 0,
                        converterName = converterName,
                        converterVersion = converterVersion,
                        attemptCount = 0,
                        errorCode = RECONVERT_REQUESTED,
                        errorMessage =
                            "Repair requested; the last playable package remains until replacement succeeds.",
                        resultPieceId = pieceId,
                        startedAt = null,
                        finishedAt = null,
                        workRequestId = null,
                    )
                if (existing == null) {
                    check(jobDao.insert(queued) != -1L) {
                        "Unable to create reconversion job"
                    }
                } else {
                    jobDao.update(queued)
                }
                ImportJobRecord(queued, source)
            }
        }

    override suspend fun performanceDocument(pieceId: String): PerformanceDocument =
        withContext(ioDispatcher) {
            val entity = pieceDao.get(pieceId)
                ?: throw FileNotFoundException("Piece $pieceId is not in the local library")
            if (PieceStatus.fromStorage(entity.status) != PieceStatus.READY) {
                throw FileNotFoundException("Piece $pieceId is not ready for playback")
            }
            val piece = entity.toModel()
            PerformanceDocument(
                piece = piece,
                fileName = "${piece.title}.performance.json",
                json = fileStore.readText(piece.performanceRelativePath),
            )
        }

    override suspend fun deletePiece(pieceId: String) {
        withContext(ioDispatcher) {
            LibraryPackageCoordinator.mutex.withLock {
                val piece = pieceDao.get(pieceId) ?: return@withLock
                val ownerSource = sourceDao.get(piece.sourceId) ?: return@withLock
                val relatedSourceIds =
                    if (ownerSource.sourceHash.isBlank()) {
                        listOf(piece.sourceId)
                    } else {
                        sourceDao.idsForContent(
                            sourceHash = ownerSource.sourceHash,
                            sourceType = ownerSource.sourceType,
                        ).ifEmpty { listOf(piece.sourceId) }
                    }
                val relatedPieces =
                    relatedSourceIds.flatMap { sourceId -> pieceDao.getBySource(sourceId) }
                val packageIds =
                    (relatedPieces.map { it.id } + relatedSourceIds)
                        .toSet()
                database.withTransaction {
                    relatedSourceIds.forEach { sourceId ->
                        pieceDao.deleteBySource(sourceId)
                    }
                    sourceDao.delete(relatedSourceIds)
                }
                packageIds.forEach { packageId ->
                    runCatching { fileStore.deletePackage(packageId) }
                }
            }
            reconcilePrivateStorage()
        }
    }

    override suspend fun reconcilePrivateStorage(): OrphanCleanupResult =
        withContext(ioDispatcher) {
            LibraryPackageCoordinator.mutex.withLock {
                val retainedPackageIds =
                    database.withTransaction {
                        buildSet {
                            sourceDao.getAll().forEach { source ->
                                FilePathRules.privatePackageId(source.localRelativePath)?.let(::add)
                            }
                            pieceDao.getAll().forEach { piece ->
                                FilePathRules.privatePackageId(
                                    piece.performanceRelativePath
                                )?.let(::add)
                                piece.coverRelativePath
                                    ?.let(FilePathRules::privatePackageId)
                                    ?.let(::add)
                            }
                            jobDao.getRecoverableWithSources().forEach { row ->
                                row.recoverablePackageId()?.let(::add)
                            }
                        }
                    }
                fileStore.cleanupOrphanPackages(retainedPackageIds)
            }
        }

    private fun JobAndSourceRow.recoverablePackageId(): String? {
        if (sourceHash.isBlank()) return null
        val sourceType = ScoreSourceType.fromStorage(sourceType)
        return if (sourceType.isPlayableInput) {
            val name = converterName?.takeIf { it.isNotBlank() } ?: return null
            val version = converterVersion?.takeIf { it.isNotBlank() } ?: return null
            com.example.automatic_piano_pico.importing.ImportIdentity.pieceId(
                sourceHash = sourceHash,
                converterName = name,
                converterVersion = version,
            )
        } else {
            sourceId
        }
    }

    private fun DiscoveredSource.toEntity(): SourceEntity =
        SourceEntity(
            id = id,
            batchId = batchId,
            originalName = originalName,
            extension = extension,
            mimeType = mimeType,
            sourceType = sourceType.storageValue,
            sourceHash = "",
            sourceTreeUri = sourceTreeUri,
            documentUri = documentUri,
            localRelativePath = "",
            fileSize = fileSize,
            lastModified = lastModified,
            importedAt = now(),
        )

    private fun DiscoveredSource.toJobEntity(
        status: ImportStatus,
        errorCode: String? = null,
        errorMessage: String? = null,
    ): ConversionJobEntity =
        ConversionJobEntity(
            id = jobId,
            batchId = batchId,
            sourceId = id,
            status = status.name,
            progress = if (status == ImportStatus.FAILED) 100 else 0,
            converterName = null,
            converterVersion = null,
            attemptCount = 0,
            errorCode = errorCode,
            errorMessage = errorMessage,
            resultPieceId = null,
            createdAt = now(),
            startedAt = null,
            finishedAt = if (status.isTerminal) now() else null,
            workRequestId = null,
        )

    private fun JobAndSourceRow.toRecord(): ImportJobRecord =
        ImportJobRecord(
            job =
                ConversionJobEntity(
                    id = jobId,
                    batchId = jobBatchId,
                    sourceId = sourceId,
                    status = jobStatus,
                    progress = jobProgress,
                    converterName = converterName,
                    converterVersion = converterVersion,
                    attemptCount = attemptCount,
                    errorCode = errorCode,
                    errorMessage = errorMessage,
                    resultPieceId = resultPieceId,
                    createdAt = createdAt,
                    startedAt = startedAt,
                    finishedAt = finishedAt,
                    workRequestId = workRequestId,
                ),
            source =
                SourceEntity(
                    id = sourceId,
                    batchId = sourceBatchId,
                    originalName = originalName,
                    extension = extension,
                    mimeType = mimeType,
                    sourceType = sourceType,
                    sourceHash = sourceHash,
                    sourceTreeUri = sourceTreeUri,
                    documentUri = documentUri,
                    localRelativePath = localRelativePath,
                    fileSize = fileSize,
                    lastModified = lastModified,
                    importedAt = importedAt,
                ),
        )

    private fun FolderGrantEntity.toModel(): AuthorizedFolder =
        AuthorizedFolder(
            uri = treeUri,
            displayName = displayName,
            grantedAt = grantedAt,
            lastScannedAt = lastScannedAt,
            accessible = accessible,
            problem = problem,
        )

    private fun PieceEntity.toModel(programIndex: Int? = null): LibraryPiece =
        LibraryPiece(
            id = id,
            sourceId = sourceId,
            title = title,
            composer = composer,
            duration = duration,
            noteCount = noteCount,
            schemaVersion = schemaVersion,
            performanceRelativePath = performanceRelativePath,
            coverRelativePath = coverRelativePath,
            status = PieceStatus.fromStorage(status),
            programIndex = programIndex,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    private fun LibraryPiece.toEntity(): PieceEntity =
        PieceEntity(
            id = id,
            sourceId = sourceId,
            title = title,
            composer = composer,
            duration = duration,
            noteCount = noteCount,
            schemaVersion = schemaVersion,
            performanceRelativePath = performanceRelativePath,
            coverRelativePath = coverRelativePath,
            status = status.name,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    private companion object {
        const val RECONVERT_REQUESTED = "RECONVERT_REQUESTED"
    }
}
