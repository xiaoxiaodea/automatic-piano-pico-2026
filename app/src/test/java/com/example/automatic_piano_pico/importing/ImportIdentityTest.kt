package com.example.automatic_piano_pico.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ImportIdentityTest {
    @Test
    fun pieceIdentityUsesContentHashAndConverterVersionInsteadOfFileName() {
        assertEquals(
            ImportIdentity.pieceId("sha256", "converter", "1.0.0"),
            ImportIdentity.pieceId("sha256", "converter", "1.0.0"),
        )
        assertNotEquals(
            ImportIdentity.pieceId("sha256", "converter", "1.0.0"),
            ImportIdentity.pieceId("sha256", "converter", "2.0.0"),
        )
    }

    @Test
    fun upgradedConverterGetsANewUniqueJobForTheSameSource() {
        val sourceId = "source-stable"

        assertNotEquals(
            ImportIdentity.jobId(sourceId, "converter", "1.0.0"),
            ImportIdentity.jobId(sourceId, "converter", "2.0.0"),
        )
    }

    @Test
    fun unavailableLastModifiedForcesContentVerificationOnEveryScan() {
        val descriptor =
            FolderFileDescriptor(
                documentUri = "content://provider/document/score",
                name = "score.performance.json",
                mimeType = "application/json",
                size = 128,
                lastModified = 0,
            )

        assertNotEquals(
            ImportIdentity.sourceId("content://provider/tree", descriptor, "scan-a"),
            ImportIdentity.sourceId("content://provider/tree", descriptor, "scan-b"),
        )
    }

    @Test
    fun reliableMetadataKeepsIdentityStableAcrossScans() {
        val descriptor =
            FolderFileDescriptor(
                documentUri = "content://provider/document/score",
                name = "score.performance.json",
                mimeType = "application/json",
                size = 128,
                lastModified = 42,
            )

        assertEquals(
            ImportIdentity.sourceId("content://provider/tree", descriptor, "scan-a"),
            ImportIdentity.sourceId("content://provider/tree", descriptor, "scan-b"),
        )
    }
}
