package com.example.automatic_piano_pico.library

import java.io.ByteArrayInputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryFileStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun packageUsesRelativePathsAndContainsManifestSourceAndPerformance() {
        val files = temporaryFolder.newFolder("files")
        val cache = temporaryFolder.newFolder("cache")
        val store = DefaultLibraryFileStore(files, cache)
        val staging = store.prepareImport("job-1")
        val copied =
            store.copySource(
                ByteArrayInputStream("score".toByteArray()),
                staging,
                "json",
            )
        store.writePerformance(staging, """{"schema":"automatic-piano-performance"}""")
        store.writeManifest(
            staging,
            LibraryManifest(
                pieceId = "piece-1",
                title = "Title",
                sourceHash = copied.sha256,
                sourceType = "performance-json",
                converterName = "performance-json-importer",
                converterVersion = "1.0.0",
                performanceSchema = "automatic-piano-performance",
                performanceVersion = 1,
                performancePath = "performance/performance.v1.json",
            ),
        )

        store.commitPackage(staging, "piece-1")

        assertEquals("library/piece-1/source/original.json", store.sourceRelativePath("piece-1", "json"))
        assertEquals(
            "library/piece-1/performance/performance.v1.json",
            store.performanceRelativePath("piece-1"),
        )
        val manifest = store.readText("library/piece-1/manifest.json")
        assertTrue(manifest.contains("\"format\": \"automatic-piano-library-piece\""))
        assertTrue(manifest.contains("\"version\": 2"))
        assertTrue(manifest.contains("\"pieceId\": \"piece-1\""))
        assertTrue(manifest.contains("\"sourceHash\": \"${copied.sha256}\""))
        assertTrue(manifest.contains("\"name\": \"performance-json-importer\""))
        assertTrue(manifest.contains("\"path\": \"performance/performance.v1.json\""))
        assertEquals(
            "library/piece-1/performance/performance.v2.json",
            store.performanceRelativePath("piece-1", version = 2),
        )
        assertEquals(
            "score",
            store.readText("library/piece-1/source/original.json"),
        )
    }

    @Test
    fun identifiersAndRelativeReadsCannotEscapeThePrivateRoot() {
        val store =
            DefaultLibraryFileStore(
                temporaryFolder.newFolder("safe-files"),
                temporaryFolder.newFolder("safe-cache"),
            )

        assertTrue(runCatching { store.prepareImport("../escape") }.isFailure)
        assertTrue(runCatching { store.readText("../outside") }.isFailure)
        assertTrue(runCatching { store.sourceRelativePath("piece", "../json") }.isFailure)
    }

    @Test
    fun committedDatabaseFilePathsMustBeNonBlankSafeRelativePaths() {
        assertTrue(FilePathRules.isAbsoluteOrUnsafe(""))
        assertTrue(FilePathRules.isAbsoluteOrUnsafe("/data/user/0/private.json"))
        assertTrue(FilePathRules.isAbsoluteOrUnsafe("library/../outside.json"))
        assertTrue(FilePathRules.isAbsoluteOrUnsafe("library\\..\\outside.json"))
        assertFalse(
            FilePathRules.isAbsoluteOrUnsafe(
                "library/piece-1/performance/performance.v1.json"
            )
        )
    }

    @Test
    fun cancellationLeavesNoCommittedPieceAndCanBeCleaned() {
        val files = temporaryFolder.newFolder("cancel-files")
        val cache = temporaryFolder.newFolder("cancel-cache")
        val store = DefaultLibraryFileStore(files, cache)
        val staging = store.prepareImport("cancel-job")
        var probes = 0

        val result =
            runCatching {
                store.copySource(
                    ByteArrayInputStream(ByteArray(200_000)),
                    staging,
                    "json",
                    CancellationProbe {
                        probes += 1
                        if (probes > 1) throw CancellationException("cancel")
                    },
                )
            }

        assertTrue(result.exceptionOrNull() is CancellationException)
        store.discardImport("cancel-job")
        assertFalse(staging.exists())
        assertFalse(java.io.File(files, "library/cancel-job").exists())
    }

    @Test
    fun staleImportsAreRemovedAndDeletingPrivatePackageKeepsOriginalFile() {
        val files = temporaryFolder.newFolder("delete-files")
        val cache = temporaryFolder.newFolder("delete-cache")
        val external = temporaryFolder.newFile("user-original.json").apply { writeText("user") }
        val store = DefaultLibraryFileStore(files, cache)
        val stale = store.prepareImport("stale-job")
        stale.setLastModified(1L)
        assertEquals(1, store.cleanupStaleImports(nowMillis = 10_000, staleAfterMillis = 100))

        val staging = store.prepareImport("delete-job")
        store.copySource(external.inputStream(), staging, "json")
        store.commitPackage(staging, "piece-delete")
        store.deletePackage("piece-delete")

        assertEquals("user", external.readText())
        assertFalse(java.io.File(files, "library/piece-delete").exists())
    }

    @Test
    fun orphanCleanupKeepsReferencedPackagesAndRemovesUnreferencedPackages() {
        val files = temporaryFolder.newFolder("orphan-files")
        val cache = temporaryFolder.newFolder("orphan-cache")
        val store = DefaultLibraryFileStore(files, cache)
        listOf("piece-retained", "piece-orphan").forEach { packageId ->
            val staging = store.prepareImport("job-$packageId")
            store.copySource(
                ByteArrayInputStream(packageId.toByteArray()),
                staging,
                "json",
            )
            store.commitPackage(staging, packageId)
        }

        val result = store.cleanupOrphanPackages(setOf("piece-retained"))

        assertEquals(setOf("piece-orphan"), result.removedPackageIds)
        assertTrue(result.failedPackageIds.isEmpty())
        assertTrue(store.packageExists("piece-retained"))
        assertFalse(store.packageExists("piece-orphan"))
    }

    @Test
    fun committingReplacementSwapsWholePackageWithoutMixingOldAndNewFiles() {
        val files = temporaryFolder.newFolder("replace-files")
        val cache = temporaryFolder.newFolder("replace-cache")
        val store = DefaultLibraryFileStore(files, cache)
        val first = store.prepareImport("replace-first")
        store.copySource(ByteArrayInputStream("old-source".toByteArray()), first, "json")
        store.writePerformance(first, "old-performance", version = 2)
        store.commitPackage(first, "piece-replace")

        val second = store.prepareImport("replace-second")
        store.copySource(ByteArrayInputStream("new-source".toByteArray()), second, "json")
        store.writePerformance(second, "new-performance", version = 2)
        store.commitPackage(second, "piece-replace")

        assertEquals(
            "new-source",
            store.readText("library/piece-replace/source/original.json"),
        )
        assertEquals(
            "new-performance",
            store.readText("library/piece-replace/performance/performance.v2.json"),
        )
        assertEquals(
            listOf("piece-replace"),
            java.io.File(files, "library").listFiles().orEmpty().map { it.name },
        )
    }
}
