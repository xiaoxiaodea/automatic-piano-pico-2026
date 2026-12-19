package com.example.automatic_piano_pico.importing

import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import com.example.automatic_piano_pico.library.AuthorizedFolder
import com.example.automatic_piano_pico.library.DiscoveredSource
import com.example.automatic_piano_pico.library.ImportStatus
import com.example.automatic_piano_pico.library.LibraryRepository
import com.example.automatic_piano_pico.library.ScoreSourceType
import com.example.automatic_piano_pico.workers.ImportScoreWorker
import com.example.automatic_piano_pico.workers.ScanFolderWorker
import java.util.UUID
import java.util.concurrent.TimeUnit

interface ImportOperations {
    fun enqueueFolderScan(folder: AuthorizedFolder): String

    suspend fun enqueueBuiltInExample(assetName: String): String

    suspend fun retry(jobId: String): Boolean

    suspend fun reconvert(pieceId: String): Boolean

    suspend fun cancelJob(jobId: String)

    suspend fun cancelBatch(batchId: String)
}

class ImportCoordinator(
    private val workManager: WorkManager,
    private val repository: LibraryRepository,
    private val builtInScoreProvider: BuiltInScoreProvider,
    private val converterRegistry: ScoreConverterRegistry,
) : ImportOperations {
    override fun enqueueFolderScan(folder: AuthorizedFolder): String {
        val batchId = UUID.randomUUID().toString()
        val request =
            OneTimeWorkRequestBuilder<ScanFolderWorker>()
                .setInputData(
                    Data.Builder()
                        .putString(ScanFolderWorker.KEY_BATCH_ID, batchId)
                        .putString(ScanFolderWorker.KEY_TREE_URI, folder.uri)
                        .build()
                )
                .addTag(batchTag(batchId))
                .build()
        workManager.enqueueUniqueWork(
            scanWorkName(folder.uri),
            ExistingWorkPolicy.KEEP,
            request,
        )
        return batchId
    }

    override suspend fun enqueueBuiltInExample(assetName: String): String {
        val assetSize = builtInScoreProvider.size(assetName)
        val batchId = UUID.randomUUID().toString()
        val descriptor =
            FolderFileDescriptor(
                documentUri = AndroidFolderAccessManager.ASSET_PREFIX + assetName,
                name = assetName,
                mimeType = "application/json",
                size = assetSize,
                lastModified = 1L,
            )
        val sourceId = ImportIdentity.sourceId("built-in", descriptor)
        val jobId =
            ImportIdentity.jobId(
                sourceId,
                PerformanceJsonImporter.NAME,
                PerformanceJsonImporter.VERSION,
            )
        val created =
            repository.createPendingImport(
                DiscoveredSource(
                    id = sourceId,
                    jobId = jobId,
                    batchId = batchId,
                    originalName = assetName,
                    extension = ScoreSourceType.normalizedExtension(assetName),
                    mimeType = descriptor.mimeType,
                    sourceType = ScoreSourceType.PERFORMANCE_JSON,
                    sourceTreeUri = null,
                    documentUri = descriptor.documentUri,
                    fileSize = assetSize,
                    lastModified = descriptor.lastModified,
                )
            )
        when {
            created -> enqueueImport(jobId, batchId, ExistingWorkPolicy.KEEP)
            repository.prepareRetry(jobId) ->
                enqueueImport(jobId, batchId, ExistingWorkPolicy.REPLACE)
            repository.getImportJob(jobId)
                ?.job
                ?.status
                ?.let { ImportStatus.fromStorage(it) }
                ?.isTerminal == false ->
                enqueueImport(jobId, batchId, ExistingWorkPolicy.KEEP)
        }
        return jobId
    }

    suspend fun enqueueImport(
        jobId: String,
        batchId: String,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
    ) {
        val reconversionRequested =
            repository.getImportJob(jobId)?.job?.errorCode ==
                ImportScoreWorker.RECONVERT_REQUESTED
        val request =
            OneTimeWorkRequestBuilder<ImportScoreWorker>()
                .setInputData(
                    Data.Builder()
                        .putString(ImportScoreWorker.KEY_JOB_ID, jobId)
                        .build()
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    MIN_BACKOFF_SECONDS,
                    TimeUnit.SECONDS,
                )
                .addTag(batchTag(batchId))
                .addTag(jobTag(jobId))
                .build()
        repository.updateJob(
            jobId = jobId,
            status = ImportStatus.QUEUED,
            progress = 0,
            errorCode =
                ImportScoreWorker.RECONVERT_REQUESTED.takeIf { reconversionRequested },
            errorMessage =
                "Repair requested; the last playable package remains until replacement succeeds."
                    .takeIf { reconversionRequested },
            workRequestId = request.id.toString(),
        )
        workManager.enqueueUniqueWork(importWorkName(jobId), policy, request)
    }

    override suspend fun retry(jobId: String): Boolean {
        val record = repository.getImportJob(jobId) ?: return false
        if (!repository.prepareRetry(jobId)) return false
        enqueueImport(jobId, record.job.batchId, ExistingWorkPolicy.REPLACE)
        return true
    }

    override suspend fun reconvert(pieceId: String): Boolean {
        val source = repository.sourceForPiece(pieceId) ?: return false
        val sourceType = ScoreSourceType.fromStorage(source.sourceType)
        if (!sourceType.isPlayableInput) return false
        val converter = converterRegistry.converterFor(sourceType)
        val record =
            repository.prepareReconversion(
                pieceId = pieceId,
                converterName = converter.name,
                converterVersion = converter.version,
            ) ?: return false
        enqueueImport(record.job.id, record.job.batchId, ExistingWorkPolicy.REPLACE)
        return true
    }

    override suspend fun cancelJob(jobId: String) {
        repository.markCancelled(jobId)
        workManager.cancelUniqueWork(importWorkName(jobId)).await()
    }

    override suspend fun cancelBatch(batchId: String) {
        repository.cancelBatch(batchId)
        workManager.cancelAllWorkByTag(batchTag(batchId)).await()
        repository.cancelBatch(batchId)
    }

    companion object {
        private const val MIN_BACKOFF_SECONDS = 10L

        fun importWorkName(jobId: String): String = "score-import-$jobId"

        fun scanWorkName(treeUri: String): String =
            "folder-scan-${ImportIdentity.stableKey(treeUri)}"

        fun batchTag(batchId: String): String = "score-batch-$batchId"

        fun jobTag(jobId: String): String = "score-job-$jobId"
    }
}

fun interface BuiltInScoreProvider {
    suspend fun size(assetName: String): Long
}
