package com.example.automatic_piano_pico.library

import java.util.Locale

enum class ImportStatus {
    DISCOVERED,
    QUEUED,
    COPYING,
    CONVERTING,
    VALIDATING,
    READY,
    WAITING_FOR_CONVERTER,
    FAILED,
    CANCELLED,
    OUTDATED,
    UNKNOWN;

    val isTerminal: Boolean
        get() =
            this == READY ||
                this == WAITING_FOR_CONVERTER ||
                this == FAILED ||
                this == CANCELLED ||
                this == OUTDATED ||
                this == UNKNOWN

    companion object {
        fun fromStorage(value: String): ImportStatus =
            entries.firstOrNull { it.name == value.uppercase(Locale.US) } ?: UNKNOWN
    }
}

enum class PieceStatus {
    READY,
    OUTDATED,
    UNKNOWN;

    companion object {
        fun fromStorage(value: String): PieceStatus =
            entries.firstOrNull { it.name == value.uppercase(Locale.US) } ?: UNKNOWN
    }
}

enum class ScoreSourceType(
    val storageValue: String,
) {
    PERFORMANCE_JSON("performance-json"),
    MUSIC_XML("musicxml"),
    MXL("mxl"),
    MIDI("midi"),
    UNKNOWN("unknown");

    val isPlayableInput: Boolean
        get() =
            this == PERFORMANCE_JSON ||
                this == MUSIC_XML ||
                this == MXL ||
                this == MIDI

    companion object {
        fun fromStorage(value: String): ScoreSourceType =
            entries.firstOrNull { it.storageValue == value } ?: UNKNOWN

        fun fromFileName(fileName: String): ScoreSourceType {
            val lower = fileName.lowercase(Locale.US)
            return when {
                lower.endsWith(".performance.json") -> PERFORMANCE_JSON
                lower.endsWith(".json") -> PERFORMANCE_JSON
                lower.endsWith(".musicxml") || lower.endsWith(".xml") -> MUSIC_XML
                lower.endsWith(".mxl") -> MXL
                lower.endsWith(".mid") || lower.endsWith(".midi") -> MIDI
                else -> UNKNOWN
            }
        }

        fun normalizedExtension(fileName: String): String {
            val lower = fileName.lowercase(Locale.US)
            return when {
                lower.endsWith(".performance.json") -> "performance.json"
                lower.endsWith(".musicxml") -> "musicxml"
                lower.endsWith(".json") -> "json"
                lower.endsWith(".xml") -> "xml"
                lower.endsWith(".mxl") -> "mxl"
                lower.endsWith(".midi") -> "midi"
                lower.endsWith(".mid") -> "mid"
                else -> ""
            }
        }
    }
}

data class AuthorizedFolder(
    val uri: String,
    val displayName: String,
    val grantedAt: Long,
    val lastScannedAt: Long?,
    val accessible: Boolean,
    val problem: String? = null,
)

data class LibraryTask(
    val id: String,
    val batchId: String,
    val sourceId: String,
    val originalName: String,
    val status: ImportStatus,
    val progress: Int,
    val converterName: String?,
    val converterVersion: String?,
    val attemptCount: Int,
    val errorCode: String?,
    val errorMessage: String?,
    val resultPieceId: String?,
    val createdAt: Long,
    val startedAt: Long?,
    val finishedAt: Long?,
)

data class LibraryPiece(
    val id: String,
    val sourceId: String,
    val title: String,
    val composer: String?,
    val duration: Double,
    val noteCount: Int,
    val schemaVersion: Int,
    val performanceRelativePath: String,
    val coverRelativePath: String?,
    val status: PieceStatus,
    val createdAt: Long,
    val updatedAt: Long,
    val programIndex: Int? = null,
)

data class PerformanceDocument(
    val piece: LibraryPiece,
    val fileName: String,
    val json: String,
)

object ImportLimits {
    const val MAX_INPUT_FILE_BYTES: Long = 50L * 1024L * 1024L
    const val MAX_FILES_PER_SCAN: Int = 1_000
    const val MAX_PERFORMANCE_NOTES: Int = 250_000
    const val MAX_PERFORMANCE_EVENTS: Int = 500_000
    const val STALE_IMPORT_MILLIS: Long = 24L * 60L * 60L * 1_000L
    const val MAX_RETRY_ATTEMPTS: Int = 3
    const val MAX_CONCURRENT_IMPORTS: Int = 2
}

object FilePathRules {
    private val packageIdPattern = Regex("[A-Za-z0-9_-]{1,128}")

    fun isAbsoluteOrUnsafe(path: String): Boolean =
        path.isBlank() ||
            path.startsWith("/") ||
            path.startsWith("\\") ||
            path.split('/', '\\').any { it == ".." }

    fun privatePackageId(path: String): String? {
        if (isAbsoluteOrUnsafe(path)) return null
        val parts = path.split('/')
        return parts
            .takeIf {
                it.size >= 3 &&
                    it[0] == "library" &&
                    packageIdPattern.matches(it[1])
            }
            ?.get(1)
    }
}
