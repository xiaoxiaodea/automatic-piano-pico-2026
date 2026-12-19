package com.example.automatic_piano_pico.workers

import androidx.work.Data
import androidx.work.CoroutineWorker
import com.example.automatic_piano_pico.library.ImportStatus
import com.example.automatic_piano_pico.library.LibraryRepository

class WorkerProgressMapper(
    private val worker: CoroutineWorker,
    private val repository: LibraryRepository,
    private val jobId: String,
) {
    suspend fun update(
        status: ImportStatus,
        progress: Int,
        attemptCount: Int,
        converterName: String? = null,
        converterVersion: String? = null,
        message: String? = null,
    ) {
        val safeProgress = progress.coerceIn(0, 100)
        repository.updateJob(
            jobId = jobId,
            status = status,
            progress = safeProgress,
            attemptCount = attemptCount,
            converterName = converterName,
            converterVersion = converterVersion,
            errorMessage = message,
            workRequestId = worker.id.toString(),
        )
        worker.setProgress(
            data(status, safeProgress)
        )
    }

    suspend fun updateWorkOnly(
        status: ImportStatus,
        progress: Int,
    ) {
        worker.setProgress(data(status, progress.coerceIn(0, 100)))
    }

    private fun data(
        status: ImportStatus,
        progress: Int,
    ): Data =
        Data.Builder()
            .putString(KEY_STATUS, status.name)
            .putInt(KEY_PROGRESS, progress)
            .build()

    companion object {
        const val KEY_STATUS = "status"
        const val KEY_PROGRESS = "progress"
    }
}
