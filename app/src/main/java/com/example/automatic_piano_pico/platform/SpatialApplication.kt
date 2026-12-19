package com.example.automatic_piano_pico.platform

import android.app.Application
import androidx.work.Configuration
import com.example.automatic_piano_pico.mainApp
import com.example.automatic_piano_pico.library.ImportLimits
import com.pico.spatial.ui.foundation.dsl.launch
import java.util.concurrent.Executors

class SpatialApplication : Application(), AppServicesOwner, Configuration.Provider {
    override val appServices: AppServices by lazy { AppServices.create(this) }
    private val workerConfiguration: Configuration by lazy {
        Configuration.Builder()
            .setExecutor(Executors.newFixedThreadPool(ImportLimits.MAX_CONCURRENT_IMPORTS))
            .build()
    }

    override val workManagerConfiguration: Configuration
        get() = workerConfiguration

    override fun onCreate() {
        super.onCreate()
        appServices.startMaintenance()
        launch(::mainApp)
    }
}
