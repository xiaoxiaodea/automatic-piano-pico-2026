package com.example.automatic_piano_pico.platform

import android.content.Context
import androidx.work.WorkManager
import com.example.automatic_piano_pico.data.db.LibraryDatabase
import com.example.automatic_piano_pico.importing.ActivityFolderPicker
import com.example.automatic_piano_pico.importing.AndroidFolderAccessManager
import com.example.automatic_piano_pico.importing.BuiltInScoreProvider
import com.example.automatic_piano_pico.importing.ImportCoordinator
import com.example.automatic_piano_pico.importing.MidiScoreConverter
import com.example.automatic_piano_pico.importing.MusicXmlScoreConverter
import com.example.automatic_piano_pico.importing.PerformanceJsonImporter
import com.example.automatic_piano_pico.importing.ScoreConverterRegistry
import com.example.automatic_piano_pico.importing.ScoreFileScanner
import com.example.automatic_piano_pico.importing.SourceInputOpener
import com.example.automatic_piano_pico.library.DefaultLibraryFileStore
import com.example.automatic_piano_pico.library.ImportLimits
import com.example.automatic_piano_pico.library.LibraryFileStore
import com.example.automatic_piano_pico.library.LibraryRepository
import com.example.automatic_piano_pico.library.PreferencesSelectedPieceStore
import com.example.automatic_piano_pico.library.PreferencesPlaybackPreferencesStore
import com.example.automatic_piano_pico.library.PlaybackPreferencesStore
import com.example.automatic_piano_pico.library.RoomLibraryRepository
import com.example.automatic_piano_pico.library.SelectedPieceStore
import com.example.automatic_piano_pico.presentation.fullspace.DefaultFullSpacePlaybackSession
import com.example.automatic_piano_pico.presentation.fullspace.FullSpacePlaybackSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface AppServicesOwner {
    val appServices: AppServices
}

class AppServices private constructor(context: Context) {
    private val applicationContext = context.applicationContext
    private val maintenanceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val libraryDatabase: LibraryDatabase = LibraryDatabase.create(applicationContext)
    val libraryFileStore: LibraryFileStore =
        DefaultLibraryFileStore(
            filesDirectory = applicationContext.filesDir,
            cacheDirectory = applicationContext.cacheDir,
        )
    val libraryRepository: LibraryRepository =
        RoomLibraryRepository(
            database = libraryDatabase,
            fileStore = libraryFileStore,
        )
    val folderAccessManager = AndroidFolderAccessManager(applicationContext)
    val sourceInputOpener: SourceInputOpener = folderAccessManager
    val scoreFileScanner = ScoreFileScanner()
    val scoreConverterRegistry =
        ScoreConverterRegistry(
            listOf(
                PerformanceJsonImporter(),
                MidiScoreConverter(),
                MusicXmlScoreConverter(),
            )
        )
    val selectedPieceStore: SelectedPieceStore =
        PreferencesSelectedPieceStore(applicationContext)
    val playbackPreferencesStore: PlaybackPreferencesStore =
        PreferencesPlaybackPreferencesStore(applicationContext)
    val fullSpacePlaybackSession: FullSpacePlaybackSession =
        DefaultFullSpacePlaybackSession()
    val folderPicker = ActivityFolderPicker()
    val importCoordinator =
        ImportCoordinator(
            workManager = WorkManager.getInstance(applicationContext),
            repository = libraryRepository,
            converterRegistry = scoreConverterRegistry,
            builtInScoreProvider =
                BuiltInScoreProvider { assetName ->
                    withContext(Dispatchers.IO) {
                        applicationContext.assets.open(assetName).use { input ->
                            val buffer = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                            }
                            total
                        }
                    }
                },
        )

    fun startMaintenance() {
        maintenanceScope.launch {
            libraryFileStore.cleanupStaleImports(
                nowMillis = System.currentTimeMillis(),
                staleAfterMillis = ImportLimits.STALE_IMPORT_MILLIS,
            )
            libraryRepository.reconcilePrivateStorage()
            libraryRepository.recoverableJobs().forEach { record ->
                importCoordinator.enqueueImport(
                    jobId = record.job.id,
                    batchId = record.job.batchId,
                )
            }
        }
    }

    companion object {
        fun create(context: Context): AppServices = AppServices(context)
    }
}

val Context.appServices: AppServices
    get() =
        (applicationContext as? AppServicesOwner)?.appServices
            ?: error("Application does not expose Automatic Piano services")
