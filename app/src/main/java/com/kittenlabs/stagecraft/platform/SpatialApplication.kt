package com.kittenlabs.stagecraft.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.kittenlabs.stagecraft.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
