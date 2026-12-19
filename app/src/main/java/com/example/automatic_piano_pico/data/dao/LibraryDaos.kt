package com.example.automatic_piano_pico.data.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.example.automatic_piano_pico.data.entities.ConversionJobEntity
import com.example.automatic_piano_pico.data.entities.FolderGrantEntity
import com.example.automatic_piano_pico.data.entities.PieceEntity
import com.example.automatic_piano_pico.data.entities.SourceEntity
import kotlinx.coroutines.flow.Flow

data class JobWithSourceRow(
    val id: String,
    val batchId: String,
    val sourceId: String,
    val originalName: String,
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
)

data class JobAndSourceRow(
    val jobId: String,
    val jobBatchId: String,
    val jobStatus: String,
    val jobProgress: Int,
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
    val sourceId: String,
    val sourceBatchId: String,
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

data class ReadyPieceRow(
    @Embedded val piece: PieceEntity,
    val documentUri: String,
)

data class ReadyPieceMatchRow(
    val pieceId: String,
    val sourceRelativePath: String,
)

@Dao
interface SourceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(source: SourceEntity): Long

    @Update
    suspend fun update(source: SourceEntity)

    @Query("SELECT * FROM sources WHERE id = :id")
    suspend fun get(id: String): SourceEntity?

    @Query("SELECT * FROM sources")
    suspend fun getAll(): List<SourceEntity>

    @Query(
        """
        SELECT id FROM sources
        WHERE sourceHash = :sourceHash AND sourceType = :sourceType
        """
    )
    suspend fun idsForContent(
        sourceHash: String,
        sourceType: String,
    ): List<String>

    @Query("SELECT id FROM sources WHERE sourceTreeUri IS NULL AND documentUri = :uri")
    suspend fun builtInIds(uri: String): List<String>

    @Query(
        """
        SELECT sourceId FROM conversion_jobs
        WHERE resultPieceId = :pieceId AND sourceId != :owner AND status = 'READY'
        ORDER BY createdAt LIMIT 1
        """
    )
    suspend fun otherOwner(pieceId: String, owner: String): String?

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun delete(id: String): Int

    @Query("DELETE FROM sources WHERE id IN (:ids)")
    suspend fun delete(ids: List<String>): Int
}

@Dao
interface ConversionJobDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(job: ConversionJobEntity): Long

    @Update
    suspend fun update(job: ConversionJobEntity)

    @Query("SELECT * FROM conversion_jobs WHERE id = :id")
    suspend fun get(id: String): ConversionJobEntity?

    @Query(
        """
        SELECT * FROM conversion_jobs
        WHERE sourceId = :sourceId
          AND converterName = :converterName
          AND converterVersion = :converterVersion
        LIMIT 1
        """
    )
    suspend fun getForConverter(
        sourceId: String,
        converterName: String,
        converterVersion: String,
    ): ConversionJobEntity?

    @Query(
        """
        SELECT
            j.id AS id,
            j.batchId AS batchId,
            j.sourceId AS sourceId,
            s.originalName AS originalName,
            j.status AS status,
            j.progress AS progress,
            j.converterName AS converterName,
            j.converterVersion AS converterVersion,
            j.attemptCount AS attemptCount,
            j.errorCode AS errorCode,
            j.errorMessage AS errorMessage,
            j.resultPieceId AS resultPieceId,
            j.createdAt AS createdAt,
            j.startedAt AS startedAt,
            j.finishedAt AS finishedAt
        FROM conversion_jobs j
        JOIN sources s ON s.id = j.sourceId
        ORDER BY j.createdAt DESC
        """
    )
    fun observeWithSources(): Flow<List<JobWithSourceRow>>

    @Query(
        """
        SELECT
            j.id AS jobId,
            j.batchId AS jobBatchId,
            j.status AS jobStatus,
            j.progress AS jobProgress,
            j.converterName AS converterName,
            j.converterVersion AS converterVersion,
            j.attemptCount AS attemptCount,
            j.errorCode AS errorCode,
            j.errorMessage AS errorMessage,
            j.resultPieceId AS resultPieceId,
            j.createdAt AS createdAt,
            j.startedAt AS startedAt,
            j.finishedAt AS finishedAt,
            j.workRequestId AS workRequestId,
            s.id AS sourceId,
            s.batchId AS sourceBatchId,
            s.originalName AS originalName,
            s.extension AS extension,
            s.mimeType AS mimeType,
            s.sourceType AS sourceType,
            s.sourceHash AS sourceHash,
            s.sourceTreeUri AS sourceTreeUri,
            s.documentUri AS documentUri,
            s.localRelativePath AS localRelativePath,
            s.fileSize AS fileSize,
            s.lastModified AS lastModified,
            s.importedAt AS importedAt
        FROM conversion_jobs j
        JOIN sources s ON s.id = j.sourceId
        WHERE j.id = :jobId
        """
    )
    suspend fun getWithSource(jobId: String): JobAndSourceRow?

    @Query(
        """
        SELECT
            j.id AS jobId,
            j.batchId AS jobBatchId,
            j.status AS jobStatus,
            j.progress AS jobProgress,
            j.converterName AS converterName,
            j.converterVersion AS converterVersion,
            j.attemptCount AS attemptCount,
            j.errorCode AS errorCode,
            j.errorMessage AS errorMessage,
            j.resultPieceId AS resultPieceId,
            j.createdAt AS createdAt,
            j.startedAt AS startedAt,
            j.finishedAt AS finishedAt,
            j.workRequestId AS workRequestId,
            s.id AS sourceId,
            s.batchId AS sourceBatchId,
            s.originalName AS originalName,
            s.extension AS extension,
            s.mimeType AS mimeType,
            s.sourceType AS sourceType,
            s.sourceHash AS sourceHash,
            s.sourceTreeUri AS sourceTreeUri,
            s.documentUri AS documentUri,
            s.localRelativePath AS localRelativePath,
            s.fileSize AS fileSize,
            s.lastModified AS lastModified,
            s.importedAt AS importedAt
        FROM conversion_jobs j
        JOIN sources s ON s.id = j.sourceId
        WHERE j.status IN ('DISCOVERED', 'QUEUED', 'COPYING', 'CONVERTING', 'VALIDATING')
        ORDER BY j.createdAt ASC
        """
    )
    suspend fun getRecoverableWithSources(): List<JobAndSourceRow>

    @Query(
        """
        UPDATE conversion_jobs
        SET status = :status,
            progress = :progress,
            converterName = :converterName,
            converterVersion = :converterVersion,
            attemptCount = :attemptCount,
            errorCode = :errorCode,
            errorMessage = :errorMessage,
            resultPieceId = :resultPieceId,
            startedAt = :startedAt,
            finishedAt = :finishedAt,
            workRequestId = :workRequestId
        WHERE id = :jobId
        """
    )
    suspend fun updateState(
        jobId: String,
        status: String,
        progress: Int,
        converterName: String?,
        converterVersion: String?,
        attemptCount: Int,
        errorCode: String?,
        errorMessage: String?,
        resultPieceId: String?,
        startedAt: Long?,
        finishedAt: Long?,
        workRequestId: String?,
    )

    @Query(
        """
        UPDATE conversion_jobs
        SET status = 'CANCELLED',
            errorCode = 'CANCELLED',
            errorMessage = :message,
            finishedAt = :finishedAt
        WHERE batchId = :batchId
          AND status NOT IN (
              'READY',
              'WAITING_FOR_CONVERTER',
              'FAILED',
              'CANCELLED',
              'OUTDATED'
          )
        """
    )
    suspend fun cancelBatch(
        batchId: String,
        message: String,
        finishedAt: Long,
    )

    @Query(
        """
        UPDATE conversion_jobs
        SET status = 'OUTDATED', finishedAt = :updatedAt
        WHERE status = 'READY'
          AND converterName = :converterName
          AND converterVersion != :currentConverterVersion
          AND sourceId IN (
              SELECT id FROM sources WHERE sourceHash = :sourceHash
          )
        """
    )
    suspend fun markOlderConverterVersionsOutdated(
        sourceHash: String,
        converterName: String,
        currentConverterVersion: String,
        updatedAt: Long,
    ): Int
}

@Dao
interface PieceDao {
    @Upsert
    suspend fun upsert(piece: PieceEntity)

    @Query("SELECT * FROM pieces WHERE id = :id")
    suspend fun get(id: String): PieceEntity?

    @Query("SELECT * FROM pieces WHERE sourceId = :sourceId")
    suspend fun getBySource(sourceId: String): List<PieceEntity>

    @Query("SELECT * FROM pieces")
    suspend fun getAll(): List<PieceEntity>

    @Query(
        """
        SELECT p.*, s.documentUri FROM pieces p JOIN sources s ON s.id = p.sourceId
        WHERE p.status = 'READY' ORDER BY p.createdAt DESC
        """
    )
    fun observeReady(): Flow<List<ReadyPieceRow>>

    @Query(
        """
        SELECT
            p.id AS pieceId,
            s.localRelativePath AS sourceRelativePath
        FROM pieces p
        JOIN sources s ON s.id = p.sourceId
        JOIN conversion_jobs j ON j.sourceId = p.sourceId
        WHERE p.status = 'READY'
          AND j.resultPieceId = p.id
          AND s.sourceHash = :sourceHash
          AND j.converterName = :converterName
          AND j.converterVersion = :converterVersion
          AND j.status = 'READY'
        ORDER BY p.createdAt ASC
        LIMIT 1
        """
    )
    suspend fun findReadyMatch(
        sourceHash: String,
        converterName: String,
        converterVersion: String,
    ): ReadyPieceMatchRow?

    @Query(
        """
        UPDATE pieces
        SET status = 'OUTDATED', updatedAt = :updatedAt
        WHERE status = 'READY'
          AND sourceId IN (
              SELECT s.id
              FROM sources s
              JOIN conversion_jobs j ON j.sourceId = s.id
              WHERE s.sourceHash = :sourceHash
                AND j.converterName = :converterName
                AND j.converterVersion != :currentConverterVersion
                AND j.status = 'READY'
          )
        """
    )
    suspend fun markOlderConverterVersionsOutdated(
        sourceHash: String,
        converterName: String,
        currentConverterVersion: String,
        updatedAt: Long,
    ): Int

    @Query("DELETE FROM pieces WHERE id = :pieceId")
    suspend fun delete(pieceId: String): Int

    @Query("DELETE FROM pieces WHERE sourceId = :sourceId")
    suspend fun deleteBySource(sourceId: String): Int
}

@Dao
interface FolderGrantDao {
    @Upsert
    suspend fun upsert(folder: FolderGrantEntity)

    @Query("SELECT * FROM folder_grants WHERE id = 'current'")
    fun observeCurrent(): Flow<FolderGrantEntity?>

    @Query("SELECT * FROM folder_grants WHERE id = 'current'")
    suspend fun getCurrent(): FolderGrantEntity?
}
