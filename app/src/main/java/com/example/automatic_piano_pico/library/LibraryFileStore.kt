package com.example.automatic_piano_pico.library

import java.io.File
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.sync.Mutex

data class CopiedSource(
    val file: File,
    val sha256: String,
    val byteCount: Long,
)

data class OrphanCleanupResult(
    val removedPackageIds: Set<String> = emptySet(),
    val failedPackageIds: Set<String> = emptySet(),
)

internal object LibraryPackageCoordinator {
    val mutex = Mutex()
}

fun interface CancellationProbe {
    fun ensureActive()
}

interface LibraryFileStore {
    fun prepareImport(jobId: String): File

    fun copySource(
        input: InputStream,
        stagingDirectory: File,
        extension: String,
        cancellationProbe: CancellationProbe = CancellationProbe {},
    ): CopiedSource

    fun writePerformance(
        stagingDirectory: File,
        json: String,
        version: Int = 1,
    ): File

    fun writeManifest(
        stagingDirectory: File,
        manifest: LibraryManifest,
    ): File

    fun writeWaitingDiagnostics(
        stagingDirectory: File,
        converterName: String,
        message: String,
    )

    fun commitPackage(
        stagingDirectory: File,
        packageId: String,
    ): File

    fun sourceRelativePath(
        packageId: String,
        extension: String,
    ): String

    fun performanceRelativePath(
        packageId: String,
        version: Int = 1,
    ): String

    fun readText(relativePath: String): String

    fun openSource(relativePath: String): InputStream

    fun exists(relativePath: String): Boolean

    fun packageExists(packageId: String): Boolean

    fun deletePackage(packageId: String)

    fun discardImport(jobId: String)

    fun cleanupStaleImports(
        nowMillis: Long,
        staleAfterMillis: Long = ImportLimits.STALE_IMPORT_MILLIS,
    ): Int

    fun cleanupOrphanPackages(retainedPackageIds: Set<String>): OrphanCleanupResult
}

class DefaultLibraryFileStore(
    private val filesDirectory: File,
    private val cacheDirectory: File,
) : LibraryFileStore {
    private val libraryRoot = File(filesDirectory, LIBRARY_DIRECTORY)
    private val importRoot = File(cacheDirectory, IMPORT_DIRECTORY)

    override fun prepareImport(jobId: String): File {
        val directory = safeChild(importRoot, jobId)
        if (directory.exists()) {
            directory.deleteRecursively()
        }
        check(directory.mkdirs()) { "Unable to create import directory for $jobId" }
        return directory
    }

    override fun copySource(
        input: InputStream,
        stagingDirectory: File,
        extension: String,
        cancellationProbe: CancellationProbe,
    ): CopiedSource {
        ensureInside(importRoot, stagingDirectory)
        val safeExtension = sanitizeExtension(extension)
        val sourceDirectory = File(stagingDirectory, "source")
        check(sourceDirectory.mkdirs() || sourceDirectory.isDirectory) {
            "Unable to create source staging directory"
        }
        val target = File(sourceDirectory, "original.$safeExtension")
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        input.use { source ->
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                while (true) {
                    cancellationProbe.ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    copied += count
                    if (copied > ImportLimits.MAX_INPUT_FILE_BYTES) {
                        throw InputLimitExceededException(
                            "File exceeds the ${ImportLimits.MAX_INPUT_FILE_BYTES / (1024 * 1024)} MB limit"
                        )
                    }
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
        }
        return CopiedSource(
            file = target,
            sha256 = digest.digest().joinToString("") { "%02x".format(it) },
            byteCount = copied,
        )
    }

    override fun writePerformance(
        stagingDirectory: File,
        json: String,
        version: Int,
    ): File {
        ensureInside(importRoot, stagingDirectory)
        val directory = File(stagingDirectory, "performance")
        check(directory.mkdirs() || directory.isDirectory) {
            "Unable to create performance staging directory"
        }
        return File(directory, performanceFileName(version)).also {
            it.writeText(json, Charsets.UTF_8)
        }
    }

    override fun writeManifest(
        stagingDirectory: File,
        manifest: LibraryManifest,
    ): File {
        ensureInside(importRoot, stagingDirectory)
        return File(stagingDirectory, MANIFEST_FILE).also {
            it.writeText(manifest.toJson(), Charsets.UTF_8)
        }
    }

    override fun writeWaitingDiagnostics(
        stagingDirectory: File,
        converterName: String,
        message: String,
    ) {
        ensureInside(importRoot, stagingDirectory)
        val directory = File(stagingDirectory, "diagnostics")
        check(directory.mkdirs() || directory.isDirectory) {
            "Unable to create diagnostics directory"
        }
        File(directory, "conversion.json").writeText(
            """
            {
              "status": "WAITING_FOR_CONVERTER",
              "converter": "${converterName.jsonEscaped()}",
              "message": "${message.jsonEscaped()}"
            }
            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )
    }

    override fun commitPackage(
        stagingDirectory: File,
        packageId: String,
    ): File {
        ensureInside(importRoot, stagingDirectory)
        check(stagingDirectory.isDirectory) { "Import staging directory is missing" }
        check(libraryRoot.mkdirs() || libraryRoot.isDirectory) {
            "Unable to create the private library directory"
        }
        val target = safeChild(libraryRoot, packageId)
        val backup =
            if (target.exists()) {
                safeChild(
                    libraryRoot,
                    "${packageId}_previous_${System.nanoTime()}",
                )
            } else {
                null
            }
        try {
            backup?.let { moveDirectory(target, it) }
            moveDirectory(stagingDirectory, target)
        } catch (replacementError: Exception) {
            runCatching {
                if (target.exists()) target.deleteRecursively()
                if (backup?.exists() == true) moveDirectory(backup, target)
            }.exceptionOrNull()?.let(replacementError::addSuppressed)
            throw replacementError
        }
        backup?.let { previous ->
            if (previous.exists()) previous.deleteRecursively()
        }
        return target
    }

    private fun moveDirectory(
        source: File,
        target: File,
    ) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath())
        }
    }

    override fun sourceRelativePath(
        packageId: String,
        extension: String,
    ): String {
        validateId(packageId)
        return "$LIBRARY_DIRECTORY/$packageId/source/original.${sanitizeExtension(extension)}"
    }

    override fun performanceRelativePath(
        packageId: String,
        version: Int,
    ): String {
        validateId(packageId)
        return "$LIBRARY_DIRECTORY/$packageId/performance/${performanceFileName(version)}"
    }

    override fun readText(relativePath: String): String {
        val file = safeRelativeFile(relativePath)
        check(file.isFile) { "Library file is missing: $relativePath" }
        return file.readText(Charsets.UTF_8)
    }

    override fun openSource(relativePath: String): InputStream {
        val file = safeRelativeFile(relativePath)
        check(file.isFile) { "Private source file is missing: $relativePath" }
        return file.inputStream().buffered()
    }

    override fun exists(relativePath: String): Boolean = safeRelativeFile(relativePath).isFile

    override fun packageExists(packageId: String): Boolean =
        safeChild(libraryRoot, packageId).isDirectory

    override fun deletePackage(packageId: String) {
        val directory = safeChild(libraryRoot, packageId)
        if (directory.exists() && !directory.deleteRecursively()) {
            throw IllegalStateException("Unable to delete private library package $packageId")
        }
    }

    override fun discardImport(jobId: String) {
        val directory = safeChild(importRoot, jobId)
        if (directory.exists()) {
            directory.deleteRecursively()
        }
    }

    override fun cleanupStaleImports(
        nowMillis: Long,
        staleAfterMillis: Long,
    ): Int {
        if (!importRoot.isDirectory) return 0
        var removed = 0
        importRoot.listFiles().orEmpty().forEach { child ->
            ensureInside(importRoot, child)
            if (nowMillis - child.lastModified() >= staleAfterMillis && child.deleteRecursively()) {
                removed += 1
            }
        }
        return removed
    }

    override fun cleanupOrphanPackages(
        retainedPackageIds: Set<String>
    ): OrphanCleanupResult {
        if (!libraryRoot.isDirectory) return OrphanCleanupResult()
        val removed = mutableSetOf<String>()
        val failed = mutableSetOf<String>()
        libraryRoot.listFiles().orEmpty().forEach { child ->
            ensureInside(libraryRoot, child)
            val packageId = child.name
            if (
                child.isDirectory &&
                    ID_PATTERN.matches(packageId) &&
                    packageId !in retainedPackageIds
            ) {
                if (child.deleteRecursively()) {
                    removed += packageId
                } else {
                    failed += packageId
                }
            }
        }
        return OrphanCleanupResult(
            removedPackageIds = removed,
            failedPackageIds = failed,
        )
    }

    private fun safeRelativeFile(relativePath: String): File {
        require(!File(relativePath).isAbsolute) { "Library paths must be relative" }
        require(relativePath.split('/').none { it == ".." || it.isBlank() }) {
            "Unsafe library path"
        }
        return File(filesDirectory, relativePath).also { ensureInside(filesDirectory, it) }
    }

    private fun safeChild(
        parent: File,
        id: String,
    ): File {
        validateId(id)
        return File(parent, id).also { ensureInside(parent, it) }
    }

    private fun validateId(id: String) {
        require(ID_PATTERN.matches(id)) { "Unsafe library identifier" }
    }

    private fun sanitizeExtension(extension: String): String {
        val normalized = extension.lowercase(Locale.US)
        require(EXTENSION_PATTERN.matches(normalized)) { "Unsafe source extension" }
        return normalized
    }

    private fun performanceFileName(version: Int): String =
        when (version) {
            1 -> PERFORMANCE_FILE_V1
            2 -> PERFORMANCE_FILE_V2
            else -> throw IllegalArgumentException("Unsupported Performance version $version")
        }

    private fun ensureInside(
        parent: File,
        child: File,
    ) {
        val parentPath = parent.canonicalFile.toPath()
        val childPath = child.canonicalFile.toPath()
        require(childPath.startsWith(parentPath)) { "Path escapes the private library root" }
    }

    companion object {
        private const val LIBRARY_DIRECTORY = "library"
        private const val IMPORT_DIRECTORY = "imports"
        private const val PERFORMANCE_FILE_V1 = "performance.v1.json"
        private const val PERFORMANCE_FILE_V2 = "performance.v2.json"
        private const val MANIFEST_FILE = "manifest.json"
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")
        private val EXTENSION_PATTERN = Regex("[a-z0-9.]{1,32}")
    }
}

class InputLimitExceededException(message: String) : IllegalArgumentException(message)

class FinalPackageAlreadyExistsException(message: String) : IllegalStateException(message)
