package com.example.automatic_piano_pico.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.domain.PerformanceValidationException
import com.example.automatic_piano_pico.importing.ConversionResult
import com.example.automatic_piano_pico.importing.ImportIdentity
import com.example.automatic_piano_pico.importing.LocalScoreSource
import com.example.automatic_piano_pico.importing.ScoreConversionException
import com.example.automatic_piano_pico.library.CancellationProbe
import com.example.automatic_piano_pico.library.FinalPackageAlreadyExistsException
import com.example.automatic_piano_pico.library.ImportLimits
import com.example.automatic_piano_pico.library.ImportStatus
import com.example.automatic_piano_pico.library.InputLimitExceededException
import com.example.automatic_piano_pico.library.LibraryManifest
import com.example.automatic_piano_pico.library.LibraryPackageCoordinator
import com.example.automatic_piano_pico.library.LibraryPiece
import com.example.automatic_piano_pico.library.PieceStatus
import com.example.automatic_piano_pico.library.ScoreSourceType
import com.example.automatic_piano_pico.platform.appServices
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class ImportScoreWorker(
    appContext: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result =
        importSemaphore.withPermit {
            val jobId = inputData.getString(KEY_JOB_ID) ?: return@withPermit Result.failure()
            runImport(jobId)
        }

    private suspend fun runImport(jobId: String): Result {
        val services = applicationContext.appServices
        val repository = services.libraryRepository
        val fileStore = services.libraryFileStore
        val record = repository.getImportJob(jobId) ?: return Result.failure()
        val forceReconversion = record.job.errorCode == RECONVERT_REQUESTED
        val existingStatus = ImportStatus.fromStorage(record.job.status)
        if (existingStatus == ImportStatus.CANCELLED) return Result.failure()
        if (existingStatus == ImportStatus.READY || existingStatus == ImportStatus.WAITING_FOR_CONVERTER) {
            return Result.success()
        }
        val attempt = maxOf(runAttemptCount + 1, record.job.attemptCount + 1)
        val progress = WorkerProgressMapper(this, repository, jobId)
        val sourceType = ScoreSourceType.fromStorage(record.source.sourceType)
        if (sourceType == ScoreSourceType.UNKNOWN) {
            repository.updateJob(
                jobId,
                ImportStatus.FAILED,
                100,
                attempt,
                errorCode = "UNSUPPORTED_SOURCE",
                errorMessage = "The source type is unsupported.",
            )
            progress.updateWorkOnly(ImportStatus.FAILED, 100)
            return Result.failure()
        }

        val converter = services.scoreConverterRegistry.converterFor(sourceType)
        var stagingPrepared = false
        return try {
            progress.update(ImportStatus.COPYING, 5, attempt)
            val staging = fileStore.prepareImport(jobId)
            stagingPrepared = true
            val coroutineContext = currentCoroutineContext()
            val recoveredPackageId =
                record.source.sourceHash.takeIf { it.isNotBlank() }?.let { sourceHash ->
                    if (sourceType.isPlayableInput) {
                        ImportIdentity.pieceId(
                            sourceHash,
                            converter.name,
                            converter.version,
                        )
                    } else {
                        record.source.id
                    }
                }
            val recoveredSourcePath =
                recoveredPackageId?.let { packageId ->
                    fileStore.sourceRelativePath(packageId, record.source.extension)
                }
            val copied =
                (
                    if (
                        record.source.localRelativePath.isNotBlank() &&
                            fileStore.exists(record.source.localRelativePath)
                    ) {
                        fileStore.openSource(record.source.localRelativePath)
                    } else if (
                        recoveredSourcePath != null &&
                            fileStore.exists(recoveredSourcePath)
                    ) {
                        fileStore.openSource(recoveredSourcePath)
                    } else {
                        services.sourceInputOpener.open(record.source.documentUri)
                    }
                ).use { input ->
                    fileStore.copySource(
                        input = input,
                        stagingDirectory = staging,
                        extension = record.source.extension,
                        cancellationProbe =
                            CancellationProbe {
                                if (isStopped) throw CancellationException("Worker stopped")
                                coroutineContext.ensureActive()
                            },
                    )
                }
            progress.update(ImportStatus.COPYING, 35, attempt)
            repository.updateCopiedSource(
                sourceId = record.source.id,
                sourceHash = copied.sha256,
                fileSize = copied.byteCount,
                localRelativePath = record.source.localRelativePath,
            )
            val duplicate =
                if (forceReconversion) {
                    null
                } else {
                    repository.findReadyDuplicate(
                        copied.sha256,
                        converter.name,
                        converter.version,
                    )
                }
            val copiedSource =
                record.source.copy(
                    sourceHash = copied.sha256,
                    fileSize = copied.byteCount,
                    importedAt = System.currentTimeMillis(),
                )
            if (duplicate != null) {
                fileStore.discardImport(jobId)
                val published =
                    repository.markDuplicate(
                        source =
                            copiedSource.copy(localRelativePath = duplicate.sourceRelativePath),
                        jobId = jobId,
                        converterName = converter.name,
                        converterVersion = converter.version,
                        duplicate = duplicate,
                    )
                return if (published) {
                    progress.updateWorkOnly(ImportStatus.READY, 100)
                    Result.success()
                } else {
                    Result.failure()
                }
            }
            progress.update(
                ImportStatus.CONVERTING,
                40,
                attempt,
                converter.name,
                converter.version,
            )
            val result =
                converter.convert(
                    source =
                        LocalScoreSource(
                            id = record.source.id,
                            originalName = record.source.originalName,
                            sourceType = sourceType,
                            sourceHash = copied.sha256,
                            localFile = copied.file,
                        ),
                    outputDirectory = staging,
                    onProgress = { value ->
                        progress.update(
                            ImportStatus.CONVERTING,
                            value,
                            attempt,
                            converter.name,
                            converter.version,
                        )
                    },
                )
            currentCoroutineContext().ensureActive()

            return when (result) {
                is ConversionResult.Ready -> LibraryPackageCoordinator.mutex.withLock {
                    progress.update(
                        ImportStatus.VALIDATING,
                        94,
                        attempt,
                        converter.name,
                        converter.version,
                    )
                    val normalizedJson = result.normalizedPerformanceFile.readText(Charsets.UTF_8)
                    val stagedPerformance =
                        PerformanceParser().parse(
                            result.normalizedPerformanceFile.name,
                            normalizedJson,
                            ImportLimits.MAX_PERFORMANCE_NOTES,
                            ImportLimits.MAX_PERFORMANCE_EVENTS,
                        )
                    val lateDuplicate =
                        if (forceReconversion) {
                            null
                        } else {
                            repository.findReadyDuplicate(
                                copied.sha256,
                                converter.name,
                                converter.version,
                            )
                        }
                    if (lateDuplicate != null) {
                        fileStore.discardImport(jobId)
                        stagingPrepared = false
                        val published =
                            repository.markDuplicate(
                                source =
                                    copiedSource.copy(
                                        localRelativePath = lateDuplicate.sourceRelativePath
                                    ),
                                jobId = jobId,
                                converterName = converter.name,
                                converterVersion = converter.version,
                                duplicate = lateDuplicate,
                            )
                        return@withLock if (published) {
                            progress.updateWorkOnly(ImportStatus.READY, 100)
                            Result.success()
                        } else {
                            Result.failure()
                        }
                    }
                    val pieceId =
                        ImportIdentity.pieceId(
                            copied.sha256,
                            converter.name,
                            converter.version,
                        )
                    val performancePath =
                        fileStore.performanceRelativePath(pieceId, stagedPerformance.version)
                    val performanceFileName =
                        "performance.v${stagedPerformance.version}.json"
                    val manifestPerformancePath = "performance/$performanceFileName"
                    val committedSourcePath =
                        fileStore.sourceRelativePath(
                            pieceId,
                            record.source.extension,
                        )
                    val packageExistedBeforeCommit = fileStore.packageExists(pieceId)
                    return@withLock withContext(NonCancellable) {
                        val validated =
                            if (packageExistedBeforeCommit && !forceReconversion) {
                                val existingPerformance =
                                    runCatching {
                                        check(fileStore.exists(committedSourcePath)) {
                                            "Committed package source is missing"
                                        }
                                        PerformanceParser().parse(
                                            performanceFileName,
                                            fileStore.readText(performancePath),
                                            ImportLimits.MAX_PERFORMANCE_NOTES,
                                            ImportLimits.MAX_PERFORMANCE_EVENTS,
                                        )
                                    }.getOrNull()
                                if (existingPerformance != null) {
                                    fileStore.discardImport(jobId)
                                    stagingPrepared = false
                                    existingPerformance
                                } else {
                                    fileStore.writeManifest(
                                        staging,
                                        LibraryManifest(
                                            pieceId = pieceId,
                                            title = stagedPerformance.title,
                                            sourceHash = copied.sha256,
                                            sourceType = sourceType.storageValue,
                                            converterName = converter.name,
                                            converterVersion = converter.version,
                                            performanceSchema = stagedPerformance.schema,
                                            performanceVersion = stagedPerformance.version,
                                            performancePath = manifestPerformancePath,
                                        ),
                                    )
                                    fileStore.commitPackage(staging, pieceId)
                                    stagingPrepared = false
                                    stagedPerformance
                                }
                            } else {
                                fileStore.writeManifest(
                                    staging,
                                    LibraryManifest(
                                        pieceId = pieceId,
                                        title = stagedPerformance.title,
                                        sourceHash = copied.sha256,
                                        sourceType = sourceType.storageValue,
                                        converterName = converter.name,
                                        converterVersion = converter.version,
                                        performanceSchema = stagedPerformance.schema,
                                        performanceVersion = stagedPerformance.version,
                                        performancePath = manifestPerformancePath,
                                    ),
                                )
                                fileStore.commitPackage(staging, pieceId)
                                stagingPrepared = false
                                stagedPerformance
                            }
                        val now = System.currentTimeMillis()
                        val published =
                            repository.markReady(
                                source =
                                    copiedSource.copy(
                                        localRelativePath = committedSourcePath
                                    ),
                                piece =
                                    LibraryPiece(
                                        id = pieceId,
                                        sourceId = record.source.id,
                                        title = validated.title,
                                        composer = null,
                                        duration = validated.duration,
                                        noteCount = validated.notes.size,
                                        schemaVersion = validated.version,
                                        performanceRelativePath = performancePath,
                                        coverRelativePath = null,
                                        status = PieceStatus.READY,
                                        createdAt = now,
                                        updatedAt = now,
                                    ),
                                jobId = jobId,
                                converterName = converter.name,
                                converterVersion = converter.version,
                            )
                        if (published) {
                            if (
                                record.source.id != pieceId &&
                                    fileStore.packageExists(record.source.id)
                            ) {
                                runCatching { fileStore.deletePackage(record.source.id) }
                            }
                            progress.updateWorkOnly(ImportStatus.READY, 100)
                            Result.success()
                        } else {
                            if (!packageExistedBeforeCommit) {
                                runCatching { fileStore.deletePackage(pieceId) }
                            }
                            Result.failure()
                        }
                    }
                }

                is ConversionResult.WaitingForConverter -> {
                    fileStore.writeWaitingDiagnostics(
                        staging,
                        converter.name,
                        result.message,
                    )
                    LibraryPackageCoordinator.mutex.withLock {
                        withContext(NonCancellable) {
                            val packageId = record.source.id
                            val sourcePath =
                                fileStore.sourceRelativePath(
                                    packageId,
                                    record.source.extension,
                                )
                            if (fileStore.packageExists(packageId) && fileStore.exists(sourcePath)) {
                                fileStore.discardImport(jobId)
                                stagingPrepared = false
                            } else {
                                fileStore.commitPackage(staging, packageId)
                                stagingPrepared = false
                            }
                            val published =
                                repository.markWaiting(
                                    source =
                                        copiedSource.copy(
                                            localRelativePath = sourcePath
                                        ),
                                    jobId = jobId,
                                    converterName = converter.name,
                                    converterVersion = converter.version,
                                    message = result.message,
                                )
                            if (published) {
                                progress.updateWorkOnly(
                                    ImportStatus.WAITING_FOR_CONVERTER,
                                    100,
                                )
                                Result.success()
                            } else {
                                runCatching { fileStore.deletePackage(packageId) }
                                Result.failure()
                            }
                        }
                    }
                }
            }
        } catch (error: CancellationException) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            withContext(NonCancellable) {
                val currentStatus =
                    repository.getImportJob(jobId)?.job?.status?.let {
                        ImportStatus.fromStorage(it)
                    }
                if (currentStatus != ImportStatus.CANCELLED) {
                    repository.updateJob(
                        jobId = jobId,
                        status = ImportStatus.QUEUED,
                        progress = 0,
                        attemptCount = attempt,
                        errorCode = "INTERRUPTED",
                        errorMessage = "Import was interrupted and will resume.",
                    )
                }
            }
            throw error
        } catch (error: PerformanceValidationException) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            repository.updateJob(
                jobId = jobId,
                status = ImportStatus.FAILED,
                progress = 100,
                attemptCount = attempt,
                errorCode = "INVALID_PERFORMANCE_JSON",
                errorMessage = error.message ?: "Performance JSON validation failed.",
            )
            progress.updateWorkOnly(ImportStatus.FAILED, 100)
            Result.failure()
        } catch (error: InputLimitExceededException) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            repository.updateJob(
                jobId,
                ImportStatus.FAILED,
                100,
                attempt,
                errorCode = "FILE_TOO_LARGE",
                errorMessage = error.message,
            )
            progress.updateWorkOnly(ImportStatus.FAILED, 100)
            Result.failure()
        } catch (error: ScoreConversionException) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            repository.updateJob(
                jobId,
                ImportStatus.FAILED,
                100,
                attempt,
                errorCode = error.code,
                errorMessage = error.message ?: "Score conversion failed.",
            )
            progress.updateWorkOnly(ImportStatus.FAILED, 100)
            Result.failure()
        } catch (error: IllegalArgumentException) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            repository.updateJob(
                jobId,
                ImportStatus.FAILED,
                100,
                attempt,
                errorCode = "INVALID_INPUT",
                errorMessage = error.message ?: "The score input is invalid.",
            )
            progress.updateWorkOnly(ImportStatus.FAILED, 100)
            Result.failure()
        } catch (error: SecurityException) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            markSourceFolderUnavailable(
                repository = repository,
                source = record.source,
                message = "Folder permission expired. Select the folder again.",
            )
            repository.updateJob(
                jobId,
                ImportStatus.FAILED,
                100,
                attempt,
                errorCode = "SOURCE_PERMISSION_DENIED",
                errorMessage = "Source permission is unavailable: ${error.message}",
            )
            progress.updateWorkOnly(ImportStatus.FAILED, 100)
            Result.failure()
        } catch (error: FileNotFoundException) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            markSourceFolderUnavailable(
                repository = repository,
                source = record.source,
                message = "The authorized folder or source file was removed.",
            )
            repository.updateJob(
                jobId,
                ImportStatus.FAILED,
                100,
                attempt,
                errorCode = "SOURCE_UNAVAILABLE",
                errorMessage = "Source file was removed or is unavailable.",
            )
            progress.updateWorkOnly(ImportStatus.FAILED, 100)
            Result.failure()
        } catch (error: IOException) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            if (attempt < ImportLimits.MAX_RETRY_ATTEMPTS) {
                repository.updateJob(
                    jobId,
                    ImportStatus.QUEUED,
                    0,
                    attempt,
                    errorCode = "TEMPORARY_IO",
                    errorMessage = "Temporary I/O failure; WorkManager will retry: ${error.message}",
                )
                progress.updateWorkOnly(ImportStatus.QUEUED, 0)
                Result.retry()
            } else {
                repository.updateJob(
                    jobId,
                    ImportStatus.FAILED,
                    100,
                    attempt,
                    errorCode = "IO_FAILED",
                    errorMessage = error.message ?: "Source I/O failed.",
                )
                progress.updateWorkOnly(ImportStatus.FAILED, 100)
                Result.failure()
            }
        } catch (error: FinalPackageAlreadyExistsException) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            repository.updateJob(
                jobId,
                ImportStatus.FAILED,
                100,
                attempt,
                errorCode = "PACKAGE_CONFLICT",
                errorMessage = error.message,
            )
            progress.updateWorkOnly(ImportStatus.FAILED, 100)
            Result.failure()
        } catch (error: Exception) {
            if (stagingPrepared) fileStore.discardImport(jobId)
            repository.updateJob(
                jobId,
                ImportStatus.FAILED,
                100,
                attempt,
                errorCode = "IMPORT_FAILED",
                errorMessage = error.message ?: error.javaClass.simpleName,
            )
            progress.updateWorkOnly(ImportStatus.FAILED, 100)
            Result.failure()
        } finally {
            withContext(NonCancellable) {
                runCatching { repository.reconcilePrivateStorage() }
            }
        }
    }

    private suspend fun markSourceFolderUnavailable(
        repository: com.example.automatic_piano_pico.library.LibraryRepository,
        source: com.example.automatic_piano_pico.data.entities.SourceEntity,
        message: String,
    ) {
        val treeUri = source.sourceTreeUri ?: return
        val folder = repository.currentAuthorizedFolder() ?: return
        if (folder.uri == treeUri) {
            repository.saveAuthorizedFolder(
                folder.copy(
                    accessible = false,
                    problem = message,
                )
            )
        }
    }

    companion object {
        const val KEY_JOB_ID = "job_id"
        const val RECONVERT_REQUESTED = "RECONVERT_REQUESTED"
        private val importSemaphore = Semaphore(ImportLimits.MAX_CONCURRENT_IMPORTS)
    }
}
