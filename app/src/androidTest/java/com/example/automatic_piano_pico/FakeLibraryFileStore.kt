package com.example.automatic_piano_pico

import com.example.automatic_piano_pico.library.CancellationProbe
import com.example.automatic_piano_pico.library.CopiedSource
import com.example.automatic_piano_pico.library.LibraryFileStore
import com.example.automatic_piano_pico.library.LibraryManifest
import com.example.automatic_piano_pico.library.OrphanCleanupResult
import java.io.File
import java.io.InputStream

class FakeLibraryFileStore : LibraryFileStore {
    val packages = mutableSetOf<String>()
    val deletedPackageIds = mutableListOf<String>()
    val undeletablePackageIds = mutableSetOf<String>()
    val textByRelativePath = mutableMapOf<String, String>()
    var cleanupCallCount = 0

    override fun prepareImport(jobId: String): File = unsupported()

    override fun copySource(
        input: InputStream,
        stagingDirectory: File,
        extension: String,
        cancellationProbe: CancellationProbe,
    ): CopiedSource = unsupported()

    override fun writePerformance(
        stagingDirectory: File,
        json: String,
        version: Int,
    ): File = unsupported()

    override fun writeManifest(
        stagingDirectory: File,
        manifest: LibraryManifest,
    ): File = unsupported()

    override fun writeWaitingDiagnostics(
        stagingDirectory: File,
        converterName: String,
        message: String,
    ) = unsupported<Unit>()

    override fun commitPackage(
        stagingDirectory: File,
        packageId: String,
    ): File = unsupported()

    override fun sourceRelativePath(
        packageId: String,
        extension: String,
    ): String = "library/$packageId/source/original.$extension"

    override fun performanceRelativePath(
        packageId: String,
        version: Int,
    ): String = "library/$packageId/performance/performance.v$version.json"

    override fun readText(relativePath: String): String =
        requireNotNull(textByRelativePath[relativePath]) {
            "No fake text registered for $relativePath"
        }

    override fun openSource(relativePath: String): InputStream = unsupported()

    override fun exists(relativePath: String): Boolean = relativePath in textByRelativePath

    override fun packageExists(packageId: String): Boolean = packageId in packages

    override fun deletePackage(packageId: String) {
        if (packageId in undeletablePackageIds) {
            throw IllegalStateException("Fake package deletion failed for $packageId")
        }
        deletedPackageIds += packageId
        packages -= packageId
    }

    override fun discardImport(jobId: String) = Unit

    override fun cleanupStaleImports(
        nowMillis: Long,
        staleAfterMillis: Long,
    ): Int = 0

    override fun cleanupOrphanPackages(
        retainedPackageIds: Set<String>
    ): OrphanCleanupResult {
        cleanupCallCount += 1
        val removed = mutableSetOf<String>()
        val failed = mutableSetOf<String>()
        (packages - retainedPackageIds).toList().forEach { packageId ->
            runCatching { deletePackage(packageId) }
                .onSuccess { removed += packageId }
                .onFailure { failed += packageId }
        }
        return OrphanCleanupResult(removed, failed)
    }

    private fun <T> unsupported(): T =
        throw UnsupportedOperationException("Not required by this repository test")
}
