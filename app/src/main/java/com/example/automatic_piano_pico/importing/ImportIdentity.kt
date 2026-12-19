package com.example.automatic_piano_pico.importing

import java.security.MessageDigest

object ImportIdentity {
    fun sourceId(
        treeUri: String?,
        descriptor: FolderFileDescriptor,
        scanGeneration: String? = null,
    ): String =
        "source-" +
            digest(
                listOf(
                    treeUri.orEmpty(),
                    descriptor.documentUri,
                    descriptor.size.toString(),
                    if (descriptor.lastModified > 0L) {
                        "modified:${descriptor.lastModified}"
                    } else {
                        "unreliable:${requireNotNull(scanGeneration) {
                            "A scan generation is required when lastModified is unavailable"
                        }}"
                    },
                ).joinToString("\u0000")
            ).take(40)

    fun jobId(
        sourceId: String,
        converterName: String,
        converterVersion: String,
    ): String =
        "job-${digest("$sourceId\u0000$converterName\u0000$converterVersion").take(40)}"

    fun pieceId(
        sourceHash: String,
        converterName: String,
        converterVersion: String,
    ): String =
        "piece-${digest("$sourceHash\u0000$converterName\u0000$converterVersion").take(40)}"

    fun scanIssueId(
        batchId: String,
        issue: ScoreScanIssue,
    ): String =
        "scan-${digest("$batchId\u0000${issue.code}\u0000${issue.descriptor?.documentUri}").take(40)}"

    fun stableKey(value: String): String = digest(value).take(40)

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
