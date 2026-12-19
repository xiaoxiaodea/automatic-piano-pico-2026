package com.example.automatic_piano_pico.data.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sources",
    indices = [
        Index("sourceHash"),
        Index(value = ["documentUri", "fileSize", "lastModified"]),
        Index("batchId"),
    ],
)
data class SourceEntity(
    @PrimaryKey val id: String,
    val batchId: String,
    val originalName: String,
    val extension: String,
    val mimeType: String?,
    val sourceType: String,
    val sourceHash: String,
    val sourceTreeUri: String?,
    val documentUri: String,
    val localRelativePath: String,
    val fileSize: Long,
    val lastModified: Long,
    val importedAt: Long,
)

@Entity(
    tableName = "conversion_jobs",
    foreignKeys = [
        ForeignKey(
            entity = SourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("sourceId"),
        Index("batchId"),
        Index("status"),
        Index(
            value = ["sourceId", "converterName", "converterVersion"],
            unique = true,
        ),
    ],
)
data class ConversionJobEntity(
    @PrimaryKey val id: String,
    val batchId: String,
    val sourceId: String,
    val status: String,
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
    val workRequestId: String?,
)

@Entity(
    tableName = "pieces",
    foreignKeys = [
        ForeignKey(
            entity = SourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index("sourceId"),
        Index("status"),
    ],
)
data class PieceEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val title: String,
    val composer: String?,
    val duration: Double,
    val noteCount: Int,
    val schemaVersion: Int,
    val performanceRelativePath: String,
    val coverRelativePath: String?,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "folder_grants")
data class FolderGrantEntity(
    @PrimaryKey val id: String = CURRENT_ID,
    val treeUri: String,
    val displayName: String,
    val grantedAt: Long,
    val lastScannedAt: Long?,
    val accessible: Boolean,
    val problem: String?,
) {
    companion object {
        const val CURRENT_ID = "current"
    }
}
