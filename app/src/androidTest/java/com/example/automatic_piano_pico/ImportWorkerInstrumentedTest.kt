package com.example.automatic_piano_pico

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.workDataOf
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.automatic_piano_pico.importing.AndroidFolderAccessManager
import com.example.automatic_piano_pico.importing.FolderFileDescriptor
import com.example.automatic_piano_pico.importing.ImportIdentity
import com.example.automatic_piano_pico.importing.LocalScoreSource
import com.example.automatic_piano_pico.importing.MidiScoreConverter
import com.example.automatic_piano_pico.importing.PerformanceJsonImporter
import com.example.automatic_piano_pico.library.AuthorizedFolder
import com.example.automatic_piano_pico.library.DiscoveredSource
import com.example.automatic_piano_pico.library.ImportStatus
import com.example.automatic_piano_pico.library.LibraryTask
import com.example.automatic_piano_pico.library.ScoreSourceType
import com.example.automatic_piano_pico.platform.appServices
import com.example.automatic_piano_pico.workers.ImportScoreWorker
import java.io.File
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImportWorkerInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun coroutineWorkerImportsPerformanceIntoRoomAndPrivateStorage() = runBlocking {
        val services = context.appServices
        val suffix = UUID.randomUUID().toString()
        val sourceId = "instrumented-$suffix"
        val jobId = "job-$suffix"
        val title = "Instrumented $suffix"
        val sourceFile =
            File(context.cacheDir, "instrumented-$suffix.performance.json").apply {
                writeText(validPerformanceJson(title), Charsets.UTF_8)
            }
        val duplicateFile =
            File(context.cacheDir, "renamed-$suffix.performance.json").apply {
                writeText(sourceFile.readText(Charsets.UTF_8), Charsets.UTF_8)
            }
        services.libraryRepository.createPendingImport(
            source(
                sourceId = sourceId,
                jobId = jobId,
                batchId = "batch-$suffix",
                file = sourceFile,
                sourceType = ScoreSourceType.PERFORMANCE_JSON,
            )
        )
        val worker =
            TestListenableWorkerBuilder<ImportScoreWorker>(
                context = context,
                inputData = workDataOf(ImportScoreWorker.KEY_JOB_ID to jobId),
                runAttemptCount = 0,
            ).build()

        var importedPieceId: String? = null
        try {
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val task =
                services.libraryRepository.tasks.first { tasks ->
                    tasks.any { it.id == jobId }
                }.first { it.id == jobId }
            importedPieceId = requireNotNull(task.resultPieceId)
            val document =
                services.libraryRepository.performanceDocument(requireNotNull(importedPieceId))
            assertEquals(title, document.piece.title)
            assertEquals(1, document.piece.noteCount)
            assertTrue(document.json.contains("\"schema\": \"automatic-piano-performance\""))
            val manifest =
                File(context.filesDir, "library/${requireNotNull(importedPieceId)}/manifest.json")
            assertTrue(manifest.isFile)
            assertTrue(manifest.readText().contains("\"sourceHash\""))
            assertEquals(ImportStatus.READY, task.status)

            val sameTaskWasCreatedAgain =
                services.libraryRepository.createPendingImport(
                    source(
                        sourceId = sourceId,
                        jobId = jobId,
                        batchId = "another-batch",
                        file = sourceFile,
                        sourceType = ScoreSourceType.PERFORMANCE_JSON,
                    )
                )
            assertFalse("The same source task must not be created twice", sameTaskWasCreatedAgain)

            val duplicateSourceId = "duplicate-$suffix"
            val duplicateJobId = "duplicate-job-$suffix"
            services.libraryRepository.createPendingImport(
                source(
                    sourceId = duplicateSourceId,
                    jobId = duplicateJobId,
                    batchId = "duplicate-batch-$suffix",
                    file = duplicateFile,
                    sourceType = ScoreSourceType.PERFORMANCE_JSON,
                )
            )
            val duplicateWorker =
                TestListenableWorkerBuilder<ImportScoreWorker>(
                    context = context,
                    inputData = workDataOf(ImportScoreWorker.KEY_JOB_ID to duplicateJobId),
                    runAttemptCount = 0,
                ).build()
            assertEquals(ListenableWorker.Result.success(), duplicateWorker.doWork())
            val duplicateTask =
                services.libraryRepository.tasks.first { tasks ->
                    tasks.any { it.id == duplicateJobId }
                }.first { it.id == duplicateJobId }
            assertEquals("DUPLICATE", duplicateTask.errorCode)
            assertEquals(importedPieceId, duplicateTask.resultPieceId)
            assertEquals(
                1,
                services.libraryRepository.readyPieces.first()
                    .count { it.id == importedPieceId },
            )
            assertFalse(File(context.filesDir, "library/$duplicateSourceId").exists())
        } finally {
            importedPieceId?.let { services.libraryRepository.deletePiece(it) }
            sourceFile.delete()
            duplicateFile.delete()
        }
    }

    @Test
    fun invalidPerformanceFailsWithoutAPieceAndRetryCanRecover() = runBlocking {
        val services = context.appServices
        val suffix = UUID.randomUUID().toString()
        val input =
            File(context.cacheDir, "retry-$suffix.performance.json").apply {
                writeText(invalidPerformanceJson("Invalid $suffix"), Charsets.UTF_8)
            }
        val sourceId = "retry-source-$suffix"
        val jobId = "retry-job-$suffix"
        services.libraryRepository.createPendingImport(
            source(
                sourceId = sourceId,
                jobId = jobId,
                batchId = "retry-batch-$suffix",
                file = input,
                sourceType = ScoreSourceType.PERFORMANCE_JSON,
            )
        )

        var pieceId: String? = null
        try {
            val failedWorker =
                worker(
                    jobId = jobId,
                    runAttemptCount = 0,
                )
            assertEquals(ListenableWorker.Result.failure(), failedWorker.doWork())

            val failedTask = task(jobId)
            assertEquals(ImportStatus.FAILED, failedTask.status)
            assertEquals("INVALID_PERFORMANCE_JSON", failedTask.errorCode)
            assertTrue(failedTask.errorMessage.orEmpty().contains("notes[0].midi"))
            assertNull(failedTask.resultPieceId)
            assertTrue(
                services.libraryRepository.readyPieces.first().none {
                    it.sourceId == sourceId
                }
            )
            assertFalse(File(context.cacheDir, "imports/$jobId").exists())

            input.writeText(validPerformanceJson("Recovered $suffix"), Charsets.UTF_8)
            assertTrue(services.libraryRepository.prepareRetry(jobId))
            val retryWorker =
                worker(
                    jobId = jobId,
                    runAttemptCount = 1,
                )
            assertEquals(ListenableWorker.Result.success(), retryWorker.doWork())

            val recoveredTask = task(jobId)
            assertEquals(ImportStatus.READY, recoveredTask.status)
            pieceId = requireNotNull(recoveredTask.resultPieceId)
            assertEquals(
                "Recovered $suffix",
                services.libraryRepository.performanceDocument(requireNotNull(pieceId)).piece.title,
            )
        } finally {
            pieceId?.let { services.libraryRepository.deletePiece(it) }
            input.delete()
            if (pieceId == null) {
                services.libraryDatabase.sourceDao().delete(sourceId)
            }
        }
    }

    @Test
    fun midiMusicXmlAndMxlBecomeReadyAndRemainPlayableFromPrivateStorage() = runBlocking {
        val services = context.appServices
        val suffix = UUID.randomUUID().toString()
        val midi =
            File(context.cacheDir, "converted-$suffix.mid").apply {
                writeBytes(generatedMidi())
            }
        val musicXml =
            File(context.cacheDir, "converted-$suffix.musicxml").apply {
                writeText(generatedMusicXml("Device MusicXML $suffix"))
            }
        val mxl =
            File(context.cacheDir, "converted-$suffix.mxl").apply {
                writeGeneratedMxl(generatedMusicXml("Device MXL $suffix"))
            }
        val cases =
            listOf(
                ScoreSourceType.MIDI to midi,
                ScoreSourceType.MUSIC_XML to musicXml,
                ScoreSourceType.MXL to mxl,
            )
        val sourceIds = mutableListOf<String>()
        val pieceIds = mutableListOf<String>()
        try {
            cases.forEachIndexed { index, (sourceType, input) ->
                val sourceId = "converted-source-$suffix-$index"
                val jobId = "converted-job-$suffix-$index"
                sourceIds += sourceId
                services.libraryRepository.createPendingImport(
                    source(
                        sourceId = sourceId,
                        jobId = jobId,
                        batchId = "converted-batch-$suffix",
                        file = input,
                        sourceType = sourceType,
                    )
                )

                assertEquals(ListenableWorker.Result.success(), worker(jobId).doWork())
                val readyTask = task(jobId)
                assertEquals(ImportStatus.READY, readyTask.status)
                val pieceId = requireNotNull(readyTask.resultPieceId)
                pieceIds += pieceId
                assertTrue(services.libraryFileStore.packageExists(pieceId))
                val document = services.libraryRepository.performanceDocument(pieceId)
                assertTrue(
                    services.libraryFileStore.exists(
                        document.piece.performanceRelativePath
                    )
                )
                assertEquals(1, document.piece.noteCount)
                assertEquals(2, document.piece.schemaVersion)
                assertTrue(input.delete())
                assertTrue(
                    services.libraryRepository.performanceDocument(pieceId).json
                        .contains("\"automatic-piano-performance\"")
                )
            }
        } finally {
            pieceIds.distinct().forEach { services.libraryRepository.deletePiece(it) }
            sourceIds.forEach { services.libraryDatabase.sourceDao().delete(it) }
            cases.forEach { it.second.delete() }
        }
    }

    @Test
    fun cancellingARealMidiConversionBeforeNormalizationLeavesNoOutputResources() = runBlocking {
        val suffix = UUID.randomUUID().toString()
        val source =
            File(context.cacheDir, "cancel-real-$suffix.mid").apply {
                writeBytes(generatedMidi())
            }
        val output = File(context.cacheDir, "cancel-real-output-$suffix").apply { mkdirs() }
        try {
            val failure =
                runCatching {
                    MidiScoreConverter().convert(
                        source =
                            LocalScoreSource(
                                id = "cancel-real-$suffix",
                                originalName = source.name,
                                sourceType = ScoreSourceType.MIDI,
                                sourceHash = "0".repeat(64),
                                localFile = source,
                            ),
                        outputDirectory = output,
                        onProgress = { progress ->
                            if (progress >= 86) {
                                throw CancellationException("instrumented cancellation")
                            }
                        },
                    )
                }.exceptionOrNull()

            assertTrue(failure is CancellationException)
            assertFalse(File(output, "performance/performance.v2.json").exists())
            assertFalse(File(output, "diagnostics/conversion.json").exists())
        } finally {
            source.delete()
            output.deleteRecursively()
        }
    }

    @Test
    fun malformedMidiPersistsAStableStructuredFailureWithoutPublishingAPiece() = runBlocking {
        val services = context.appServices
        val suffix = UUID.randomUUID().toString()
        val input =
            File(context.cacheDir, "malformed-$suffix.mid").apply {
                writeBytes("MThd".toByteArray(Charsets.US_ASCII))
            }
        val sourceId = "malformed-source-$suffix"
        val jobId = "malformed-job-$suffix"
        services.libraryRepository.createPendingImport(
            source(
                sourceId = sourceId,
                jobId = jobId,
                batchId = "malformed-batch-$suffix",
                file = input,
                sourceType = ScoreSourceType.MIDI,
            )
        )
        try {
            assertEquals(ListenableWorker.Result.failure(), worker(jobId).doWork())
            val failed = task(jobId)
            assertEquals(ImportStatus.FAILED, failed.status)
            assertEquals("MIDI_TRUNCATED", failed.errorCode)
            assertTrue(failed.errorMessage.orEmpty().contains(input.name))
            assertNull(failed.resultPieceId)
            assertTrue(
                services.libraryRepository.readyPieces.first().none {
                    it.sourceId == sourceId
                }
            )
            assertFalse(File(context.cacheDir, "imports/$jobId").exists())
        } finally {
            services.libraryDatabase.sourceDao().delete(sourceId)
            input.delete()
        }
    }

    @Test
    fun readyPieceUsesPrivateCopyAndDeletingItKeepsTheOriginalFile() = runBlocking {
        val services = context.appServices
        val suffix = UUID.randomUUID().toString()
        val original =
            File(context.cacheDir, "original-$suffix.performance.json").apply {
                writeText(validPerformanceJson("Private Copy $suffix"), Charsets.UTF_8)
            }
        val sourceId = "private-source-$suffix"
        val jobId = "private-job-$suffix"
        services.libraryRepository.createPendingImport(
            source(
                sourceId = sourceId,
                jobId = jobId,
                batchId = "private-batch-$suffix",
                file = original,
                sourceType = ScoreSourceType.PERFORMANCE_JSON,
            )
        )

        var pieceId: String? = null
        try {
            assertEquals(ListenableWorker.Result.success(), worker(jobId).doWork())
            val importedPieceId = requireNotNull(task(jobId).resultPieceId)
            pieceId = importedPieceId
            assertTrue(original.isFile)

            services.libraryRepository.deletePiece(importedPieceId)
            pieceId = null

            assertTrue("Deleting a library piece must not delete its original", original.isFile)
            assertFalse(services.libraryFileStore.packageExists(importedPieceId))
        } finally {
            pieceId?.let { services.libraryRepository.deletePiece(it) }
            original.delete()
        }

        val removableOriginal =
            File(context.cacheDir, "removed-$suffix.performance.json").apply {
                writeText(validPerformanceJson("Offline Ready $suffix"), Charsets.UTF_8)
            }
        val removableSourceId = "offline-source-$suffix"
        val removableJobId = "offline-job-$suffix"
        services.libraryRepository.createPendingImport(
            source(
                sourceId = removableSourceId,
                jobId = removableJobId,
                batchId = "offline-batch-$suffix",
                file = removableOriginal,
                sourceType = ScoreSourceType.PERFORMANCE_JSON,
            )
        )
        var offlinePieceId: String? = null
        try {
            assertEquals(ListenableWorker.Result.success(), worker(removableJobId).doWork())
            offlinePieceId = requireNotNull(task(removableJobId).resultPieceId)
            assertTrue(removableOriginal.delete())

            val document =
                services.libraryRepository.performanceDocument(requireNotNull(offlinePieceId))
            assertEquals("Offline Ready $suffix", document.piece.title)
            assertTrue(document.json.contains("\"automatic-piano-performance\""))
        } finally {
            offlinePieceId?.let { services.libraryRepository.deletePiece(it) }
            removableOriginal.delete()
        }
    }

    @Test
    fun concurrentEqualContentImportsCommitOnlyOneReadyPiece() = runBlocking {
        val services = context.appServices
        val suffix = UUID.randomUUID().toString()
        val json = validPerformanceJson("Concurrent $suffix")
        val sources =
            (0..1).map { index ->
                val file =
                    File(context.cacheDir, "concurrent-$suffix-$index.performance.json").apply {
                        writeText(json, Charsets.UTF_8)
                    }
                val sourceId = "concurrent-source-$suffix-$index"
                val jobId = "concurrent-job-$suffix-$index"
                services.libraryRepository.createPendingImport(
                    source(
                        sourceId = sourceId,
                        jobId = jobId,
                        batchId = "concurrent-batch-$suffix",
                        file = file,
                        sourceType = ScoreSourceType.PERFORMANCE_JSON,
                    )
                )
                ConcurrentSource(sourceId, jobId, file)
            }

        var pieceId: String? = null
        try {
            val results =
                coroutineScope {
                    sources.map { item ->
                        async(Dispatchers.Default) {
                            worker(item.jobId).doWork()
                        }
                    }.awaitAll()
                }
            assertTrue(results.all { it == ListenableWorker.Result.success() })

            val tasks = sources.map { task(it.jobId) }
            val resultIds = tasks.map { requireNotNull(it.resultPieceId) }.distinct()
            assertEquals(1, resultIds.size)
            pieceId = resultIds.single()
            assertEquals(1, tasks.count { it.errorCode == "DUPLICATE" })
            assertEquals(
                1,
                services.libraryRepository.readyPieces.first()
                    .count { it.id == pieceId },
            )
        } finally {
            pieceId?.let { services.libraryRepository.deletePiece(it) }
            sources.forEach { it.file.delete() }
        }
    }

    @Test
    fun cancelledTerminalStateCannotBeOverwrittenByAStaleWorker() = runBlocking {
        val services = context.appServices
        val suffix = UUID.randomUUID().toString()
        val input =
            File(context.cacheDir, "cancelled-$suffix.performance.json").apply {
                writeText(validPerformanceJson("Cancelled $suffix"), Charsets.UTF_8)
            }
        val sourceId = "cancelled-source-$suffix"
        val jobId = "cancelled-job-$suffix"
        services.libraryRepository.createPendingImport(
            source(
                sourceId = sourceId,
                jobId = jobId,
                batchId = "cancelled-batch-$suffix",
                file = input,
                sourceType = ScoreSourceType.PERFORMANCE_JSON,
            )
        )

        try {
            services.libraryRepository.markCancelled(jobId)
            services.libraryRepository.updateJob(
                jobId = jobId,
                status = ImportStatus.CONVERTING,
                progress = 70,
            )

            assertEquals(ImportStatus.CANCELLED, task(jobId).status)
            assertEquals(ListenableWorker.Result.failure(), worker(jobId).doWork())
            assertEquals(ImportStatus.CANCELLED, task(jobId).status)
            assertTrue(
                services.libraryRepository.readyPieces.first().none {
                    it.sourceId == sourceId
                }
            )
            assertFalse(File(context.cacheDir, "imports/$jobId").exists())
        } finally {
            services.libraryDatabase.sourceDao().delete(sourceId)
            input.delete()
        }
    }

    @Test
    fun missingPersistedFolderPermissionReturnsAnAccessibleErrorState() = runBlocking {
        val manager = AndroidFolderAccessManager(context)
        val checked =
            manager.validate(
                AuthorizedFolder(
                    uri = "content://automatic-piano/not-authorized",
                    displayName = "Missing",
                    grantedAt = 1,
                    lastScannedAt = null,
                    accessible = true,
                )
            )

        assertFalse(checked.accessible)
        assertTrue(checked.problem.orEmpty().contains("权限"))
    }

    @Test
    fun unreliableSafMetadataReimportsSameSizeContentAfterRescan() = runBlocking {
        val services = context.appServices
        val suffix = UUID.randomUUID().toString()
        val input =
            File(context.cacheDir, "unstable-provider-$suffix.performance.json").apply {
                writeText(validPerformanceJson("Revision A $suffix"), Charsets.UTF_8)
            }
        val descriptor =
            FolderFileDescriptor(
                documentUri = Uri.fromFile(input).toString(),
                name = input.name,
                mimeType = "application/json",
                size = input.length(),
                lastModified = 0,
            )
        val pieceIds = mutableListOf<String>()
        try {
            suspend fun importRevision(
                scanGeneration: String,
                title: String,
            ) {
                input.writeText(validPerformanceJson(title), Charsets.UTF_8)
                assertEquals(descriptor.size, input.length())
                val sourceId =
                    ImportIdentity.sourceId(
                        treeUri = "content://unstable-provider/tree",
                        descriptor = descriptor,
                        scanGeneration = scanGeneration,
                    )
                val jobId =
                    ImportIdentity.jobId(
                        sourceId,
                        PerformanceJsonImporter.NAME,
                        PerformanceJsonImporter.VERSION,
                    )
                assertTrue(
                    services.libraryRepository.createPendingImport(
                        DiscoveredSource(
                            id = sourceId,
                            jobId = jobId,
                            batchId = scanGeneration,
                            originalName = descriptor.name,
                            extension = "performance.json",
                            mimeType = descriptor.mimeType,
                            sourceType = ScoreSourceType.PERFORMANCE_JSON,
                            sourceTreeUri = "content://unstable-provider/tree",
                            documentUri = descriptor.documentUri,
                            fileSize = descriptor.size,
                            lastModified = 0,
                        )
                    )
                )
                assertEquals(ListenableWorker.Result.success(), worker(jobId).doWork())
                val pieceId = requireNotNull(task(jobId).resultPieceId)
                pieceIds += pieceId
                assertEquals(
                    title,
                    services.libraryRepository.performanceDocument(pieceId).piece.title,
                )
            }

            importRevision("scan-a-$suffix", "Revision A $suffix")
            importRevision("scan-b-$suffix", "Revision B $suffix")

            assertEquals(2, pieceIds.distinct().size)
        } finally {
            pieceIds.distinct().forEach { services.libraryRepository.deletePiece(it) }
            input.delete()
        }
    }

    @Test
    fun failedTargetedReconversionKeepsLastGoodPackageAndCanRetry() = runBlocking {
        val services = context.appServices
        val suffix = UUID.randomUUID().toString()
        val title = "Repairable $suffix"
        val originalJson = validPerformanceJson(title)
        val input =
            File(context.cacheDir, "repair-$suffix.performance.json").apply {
                writeText(originalJson, Charsets.UTF_8)
            }
        val sourceId = "repair-source-$suffix"
        val firstJobId = "repair-first-job-$suffix"
        var pieceId: String? = null
        try {
            assertTrue(
                services.libraryRepository.createPendingImport(
                    source(
                        sourceId = sourceId,
                        jobId = firstJobId,
                        batchId = "repair-batch-$suffix",
                        file = input,
                        sourceType = ScoreSourceType.PERFORMANCE_JSON,
                    )
                )
            )
            assertEquals(ListenableWorker.Result.success(), worker(firstJobId).doWork())
            pieceId = requireNotNull(task(firstJobId).resultPieceId)
            val readyJson =
                services.libraryRepository.performanceDocument(requireNotNull(pieceId)).json
            val privateSource =
                requireNotNull(
                    services.libraryRepository.sourceForPiece(requireNotNull(pieceId))
                ).localRelativePath.let { relativePath ->
                    File(context.filesDir, relativePath)
                }
            assertTrue(privateSource.isFile)

            privateSource.writeText(invalidPerformanceJson(title), Charsets.UTF_8)
            val failedRepair =
                requireNotNull(
                    services.libraryRepository.prepareReconversion(
                        pieceId = requireNotNull(pieceId),
                        converterName = PerformanceJsonImporter.NAME,
                        converterVersion = PerformanceJsonImporter.VERSION,
                    )
                )
            assertEquals(
                ListenableWorker.Result.failure(),
                worker(failedRepair.job.id).doWork(),
            )
            assertEquals(ImportStatus.FAILED, task(failedRepair.job.id).status)
            assertEquals(
                readyJson,
                services.libraryRepository.performanceDocument(requireNotNull(pieceId)).json,
            )

            privateSource.writeText(originalJson, Charsets.UTF_8)
            val successfulRepair =
                requireNotNull(
                    services.libraryRepository.prepareReconversion(
                        pieceId = requireNotNull(pieceId),
                        converterName = PerformanceJsonImporter.NAME,
                        converterVersion = PerformanceJsonImporter.VERSION,
                    )
                )
            assertEquals(
                ListenableWorker.Result.success(),
                worker(successfulRepair.job.id, runAttemptCount = 1).doWork(),
            )
            assertEquals(ImportStatus.READY, task(successfulRepair.job.id).status)
            assertEquals(
                title,
                services.libraryRepository.performanceDocument(requireNotNull(pieceId)).piece.title,
            )
        } finally {
            pieceId?.let { services.libraryRepository.deletePiece(it) }
            input.delete()
            if (pieceId == null) {
                services.libraryDatabase.sourceDao().delete(sourceId)
            }
        }
    }

    private fun worker(
        jobId: String,
        runAttemptCount: Int = 0,
    ): ImportScoreWorker =
        TestListenableWorkerBuilder<ImportScoreWorker>(
            context = context,
            inputData = workDataOf(ImportScoreWorker.KEY_JOB_ID to jobId),
            runAttemptCount = runAttemptCount,
        ).build()

    private suspend fun task(jobId: String): LibraryTask =
        context.appServices.libraryRepository.tasks
            .first { tasks -> tasks.any { it.id == jobId } }
            .first { it.id == jobId }

    private fun source(
        sourceId: String,
        jobId: String,
        batchId: String,
        file: File,
        sourceType: ScoreSourceType,
    ): DiscoveredSource =
        DiscoveredSource(
            id = sourceId,
            jobId = jobId,
            batchId = batchId,
            originalName = file.name,
            extension = ScoreSourceType.normalizedExtension(file.name),
            mimeType = null,
            sourceType = sourceType,
            sourceTreeUri = null,
            documentUri = Uri.fromFile(file).toString(),
            fileSize = file.length(),
            lastModified = file.lastModified(),
        )

    private fun validPerformanceJson(title: String): String =
        """
        {
          "schema": "automatic-piano-performance",
          "version": 1,
          "title": "$title",
          "duration": 1.0,
          "notes": [
            {
              "id": 0,
              "start": 0.0,
              "duration": 0.5,
              "midi": 60,
              "velocity": 96,
              "hand": "right",
              "finger": 1
            }
          ]
        }
        """.trimIndent()

    private fun invalidPerformanceJson(title: String): String =
        validPerformanceJson(title).replace("\"midi\": 60", "\"midi\": 200")

    private fun generatedMidi(): ByteArray =
        (
            "4d546864000000060000000101e0" +
                "4d54726b0000001c" +
                "00ff030b446576696365204d494449" +
                "00903c64" +
                "8360803c00" +
                "00ff2f00"
        ).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun generatedMusicXml(title: String): String =
        """
        |<?xml version="1.0" encoding="UTF-8"?>
        |<score-partwise version="4.0">
        |  <work><work-title>$title</work-title></work>
        |  <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
        |  <part id="P1">
        |    <measure number="1">
        |      <attributes><divisions>1</divisions></attributes>
        |      <direction><sound tempo="120"/></direction>
        |      <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
        |    </measure>
        |  </part>
        |</score-partwise>
        """.trimMargin()

    private fun File.writeGeneratedMxl(score: String) {
        ZipOutputStream(outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("META-INF/container.xml"))
            zip.write(
                """
                |<?xml version="1.0"?>
                |<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                |  <rootfiles><rootfile full-path="score.musicxml"/></rootfiles>
                |</container>
                """.trimMargin().toByteArray()
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("score.musicxml"))
            zip.write(score.toByteArray())
            zip.closeEntry()
        }
    }

    private data class ConcurrentSource(
        val sourceId: String,
        val jobId: String,
        val file: File,
    )
}
