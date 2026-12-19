package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.library.ImportLimits
import com.example.automatic_piano_pico.library.ScoreSourceType
import java.util.Locale

data class FolderFileDescriptor(
    val documentUri: String,
    val name: String,
    val mimeType: String?,
    val size: Long,
    val lastModified: Long,
)

sealed interface FolderListingResult {
    data class Success(val files: List<FolderFileDescriptor>) : FolderListingResult

    data class AccessDenied(val message: String) : FolderListingResult
}

data class ScoreScanCandidate(
    val descriptor: FolderFileDescriptor,
    val sourceType: ScoreSourceType,
    val extension: String,
)

data class ScoreScanIssue(
    val descriptor: FolderFileDescriptor?,
    val code: String,
    val message: String,
)

data class ScoreScanResult(
    val candidates: List<ScoreScanCandidate>,
    val issues: List<ScoreScanIssue>,
    val ignoredCount: Int,
)

class ScoreFileScanner(
    private val maxFileBytes: Long = ImportLimits.MAX_INPUT_FILE_BYTES,
    private val maxFiles: Int = ImportLimits.MAX_FILES_PER_SCAN,
) {
    fun scan(files: List<FolderFileDescriptor>): ScoreScanResult {
        val candidates = mutableListOf<ScoreScanCandidate>()
        val issues = mutableListOf<ScoreScanIssue>()
        var ignored = 0
        var supportedSeen = 0

        files.sortedBy { it.name.lowercase(Locale.US) }.forEach { descriptor ->
            if (descriptor.name.startsWith(".")) {
                ignored += 1
                return@forEach
            }
            val sourceType = ScoreSourceType.fromFileName(descriptor.name)
            if (sourceType == ScoreSourceType.UNKNOWN) {
                ignored += 1
                return@forEach
            }
            if (supportedSeen >= maxFiles) {
                if (issues.none { it.code == "SCAN_FILE_LIMIT" }) {
                    issues +=
                        ScoreScanIssue(
                            descriptor = null,
                            code = "SCAN_FILE_LIMIT",
                            message = "Only the first $maxFiles supported files were scanned.",
                        )
                }
                return@forEach
            }
            supportedSeen += 1
            if (descriptor.size > maxFileBytes) {
                issues +=
                    ScoreScanIssue(
                        descriptor = descriptor,
                        code = "FILE_TOO_LARGE",
                        message =
                            "${descriptor.name} exceeds the ${maxFileBytes / (1024 * 1024)} MB input limit.",
                    )
                return@forEach
            }
            candidates +=
                ScoreScanCandidate(
                    descriptor = descriptor,
                    sourceType = sourceType,
                    extension = ScoreSourceType.normalizedExtension(descriptor.name),
                )
        }

        return ScoreScanResult(
            candidates = candidates,
            issues = issues,
            ignoredCount = ignored,
        )
    }
}
