package com.fridaynight.dancer.platform

import android.content.pm.PackageManager
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class LaunchActivity : SpatialLaunchActivity() {

    /** Invoked once after the SPATIAL_DATA runtime permission dialog resolves. */
    var spatialDataCallback: ((Boolean) -> Unit)? = null

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_SPATIAL_DATA) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            spatialDataCallback?.invoke(granted)
            spatialDataCallback = null
        }
    }

    companion object {
        const val REQ_SPATIAL_DATA = 4201
    }
}
