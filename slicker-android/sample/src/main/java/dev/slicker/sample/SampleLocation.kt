package dev.slicker.sample

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Looper
import android.util.Log

/** Logs GPS updates (tag SlickerSample) so the Location plugin's fake location can be seen in logcat. */
object SampleLocation {
    @SuppressLint("MissingPermission")
    fun listen(context: Context) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(LocationManager::class.java)
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, { location ->
            Log.d("SlickerSample", "Location ${location.latitude}, ${location.longitude} speed=${location.speed}")
        }, Looper.getMainLooper())
    }
}
