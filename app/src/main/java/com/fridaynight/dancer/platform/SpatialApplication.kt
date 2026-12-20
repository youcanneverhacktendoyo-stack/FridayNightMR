package com.fridaynight.dancer.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.fridaynight.dancer.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
