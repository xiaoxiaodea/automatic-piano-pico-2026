package com.example.automatic_piano_pico.platform

import android.content.Intent
import android.os.Bundle
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class LaunchActivity : SpatialLaunchActivity() {
    private val folderPicker
        get() = applicationContext.appServices.folderPicker

    override fun onCreate(savedInstanceState: Bundle?) {
        configureBuildVariantAutomation(this, intent)
        super.onCreate(savedInstanceState)
        folderPicker.attach(this)
    }

    @Deprecated("Activity result bridge for the PICO Spatial launch stub")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        if (!folderPicker.onActivityResult(requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onDestroy() {
        folderPicker.detach(this)
        super.onDestroy()
    }
}
