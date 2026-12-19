package com.example.automatic_piano_pico.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.automatic_piano_pico.importing.FolderFileDescriptor
import com.example.automatic_piano_pico.importing.FolderListingResult
import com.example.automatic_piano_pico.importing.ImportIdentity
import com.example.automatic_piano_pico.library.DiscoveredSource
import com.example.automatic_piano_pico.library.ScoreSourceType
import com.example.automatic_piano_pico.platform.appServices
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class ScanFolderWorker(
    appContext: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result {
        val batchId = inputData.getString(KEY_BATCH_ID) ?: return Result.failure()
        val treeUri = inputData.getString(KEY_TREE_URI) ?: return Result.failure()
        val services = applicationContext.appServices
        val repository = services.libraryRepository
        val folder =
            repository.currentAuthorizedFolder()?.takeIf { it.uri == treeUri }
                ?: return Result.success()
        val validated = services.folderAccessManager.validate(folder)
        if (repository.currentAuthorizedFolder()?.uri != treeUri) {
            return Result.success()
        }
        repository.saveAuthorizedFolder(validated)
        if (!validated.accessible) {
            recordFolderFailure(
                batchId = batchId,
                treeUri = treeUri,
                message = validated.problem ?: "Folder access is unavailable.",
            )
            return Result.failure()
        }

        return when (val listing = services.folderAccessManager.listFiles(validated)) {
            is FolderListingResult.AccessDenied -> {
                if (repository.currentAuthorizedFolder()?.uri != treeUri) {
                    return Result.success()
                }
                repository.saveAuthorizedFolder(
                    validated.copy(accessible = false, problem = listing.message)
                )
                recordFolderFailure(batchId, treeUri, listing.message)
                Result.failure()
            }

            is FolderListingResult.Success -> {
                val scanResult = services.scoreFileScanner.scan(listing.files)
                val total = (scanResult.candidates.size + scanResult.issues.size).coerceAtLeast(1)
                var processed = 0
                for (issue in scanResult.issues) {
                    currentCoroutineContext().ensureActive()
                    if (repository.currentAuthorizedFolder()?.uri != treeUri) {
                        return Result.success()
                    }
                    val descriptor =
                        issue.descriptor
                            ?: FolderFileDescriptor(
                                documentUri = treeUri,
                                name = validated.displayName,
                                mimeType = null,
                                size = 0L,
                                lastModified = 0L,
                            )
                    val issueId = ImportIdentity.scanIssueId(batchId, issue)
                    repository.recordScanFailure(
                        source =
                            DiscoveredSource(
                                id = issueId,
                                jobId = "job-$issueId",
                                batchId = batchId,
                                originalName = descriptor.name,
                                extension =
                                    ScoreSourceType.normalizedExtension(descriptor.name)
                                        .ifBlank { "scan" },
                                mimeType = descriptor.mimeType,
                                sourceType = ScoreSourceType.fromFileName(descriptor.name),
                                sourceTreeUri = treeUri,
                                documentUri = descriptor.documentUri,
                                fileSize = descriptor.size,
                                lastModified = descriptor.lastModified,
                            ),
                        errorCode = issue.code,
                        errorMessage = issue.message,
                    )
                    processed += 1
                    setProgress(WorkerProgressMapperData.scan(processed * 100 / total))
                }
                for (candidate in scanResult.candidates) {
                    currentCoroutineContext().ensureActive()
                    if (repository.currentAuthorizedFolder()?.uri != treeUri) {
                        return Result.success()
                    }
                    val sourceId =
                        ImportIdentity.sourceId(
                            treeUri = treeUri,
                            descriptor = candidate.descriptor,
                            scanGeneration = batchId,
                        )
                    val converter =
                        services.scoreConverterRegistry.converterFor(candidate.sourceType)
                    val jobId =
                        ImportIdentity.jobId(
                            sourceId,
                            converter.name,
                            converter.version,
                        )
                    val created =
                        repository.createPendingImport(
                            DiscoveredSource(
                                id = sourceId,
                                jobId = jobId,
                                batchId = batchId,
                                originalName = candidate.descriptor.name,
                                extension = candidate.extension,
                                mimeType = candidate.descriptor.mimeType,
                                sourceType = candidate.sourceType,
                                sourceTreeUri = treeUri,
                                documentUri = candidate.descriptor.documentUri,
                                fileSize = candidate.descriptor.size,
                                lastModified = candidate.descriptor.lastModified,
                            )
                        )
                    if (created) {
                        services.importCoordinator.enqueueImport(jobId, batchId)
                    }
                    processed += 1
                    setProgress(WorkerProgressMapperData.scan(processed * 100 / total))
                }
                if (repository.currentAuthorizedFolder()?.uri == treeUri) {
                    repository.saveAuthorizedFolder(
                        validated.copy(
                            lastScannedAt = System.currentTimeMillis(),
                            accessible = true,
                            problem = null,
                        )
                    )
                }
                setProgress(WorkerProgressMapperData.scan(100))
                Result.success(
                    WorkerProgressMapperData.scanResult(
                        queued = scanResult.candidates.size,
                        ignored = scanResult.ignoredCount,
                        issues = scanResult.issues.size,
                    )
                )
            }
        }
    }

    private suspend fun recordFolderFailure(
        batchId: String,
        treeUri: String,
        message: String,
    ) {
        val descriptor =
            FolderFileDescriptor(
                documentUri = treeUri,
                name = "Score folder",
                mimeType = null,
                size = 0,
                lastModified = 0,
            )
        val sourceId =
            ImportIdentity.sourceId(
                treeUri = treeUri,
                descriptor = descriptor,
                scanGeneration = batchId,
            )
        applicationContext.appServices.libraryRepository.recordScanFailure(
            source =
                DiscoveredSource(
                    id = sourceId,
                    jobId = "job-$sourceId",
                    batchId = batchId,
                    originalName = descriptor.name,
                    extension = "scan",
                    mimeType = null,
                    sourceType = ScoreSourceType.UNKNOWN,
                    sourceTreeUri = treeUri,
                    documentUri = treeUri,
                    fileSize = 0,
                    lastModified = 0,
                ),
            errorCode = "FOLDER_PERMISSION_LOST",
            errorMessage = message,
        )
    }

    companion object {
        const val KEY_BATCH_ID = "batch_id"
        const val KEY_TREE_URI = "tree_uri"
    }
}

private object WorkerProgressMapperData {
    fun scan(progress: Int) =
        androidx.work.Data.Builder()
            .putString(WorkerProgressMapper.KEY_STATUS, "SCANNING")
            .putInt(WorkerProgressMapper.KEY_PROGRESS, progress.coerceIn(0, 100))
            .build()

    fun scanResult(
        queued: Int,
        ignored: Int,
        issues: Int,
    ) =
        androidx.work.Data.Builder()
            .putInt("queued_count", queued)
            .putInt("ignored_count", ignored)
            .putInt("issue_count", issues)
            .build()
}
