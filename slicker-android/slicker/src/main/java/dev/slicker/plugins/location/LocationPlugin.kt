package dev.slicker.plugins.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONObject

/**
 * Desktop plugin id "Location". Fakes the device location for the app through Android's test
 * location providers (GPS, network and, on Android 12+, fused). The app must be allowed to mock
 * locations: the desktop runs `appops set <package> android:mock_location allow` for that.
 */
class LocationPlugin(context: Context) : SlickerPlugin {
    override val id = "Location"

    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val main = Handler(Looper.getMainLooper())
    private val providers = buildList {
        add(LocationManager.GPS_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
        if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
    }
    private val added = HashSet<String>()
    @Volatile private var current: Location? = null

    /** Some apps only listen for updates; keep re-sending the fake location every second. */
    private val repeater = object : Runnable {
        override fun run() {
            current?.let { push(it) }
            main.postDelayed(this, 1000)
        }
    }

    override fun onConnect(connection: SlickerConnection) {
        connection.receive("setLocation") { params, responder ->
            runCatching {
                val location = Location("slicker").apply {
                    latitude = params.getDouble("latitude")
                    longitude = params.getDouble("longitude")
                    accuracy = params.optDouble("accuracy", 5.0).toFloat()
                    if (params.has("altitude")) altitude = params.getDouble("altitude")
                    if (params.has("speed")) speed = params.getDouble("speed").toFloat()
                    if (params.has("bearing")) bearing = params.getDouble("bearing").toFloat()
                }
                addProviders()
                current = location
                push(location)
                main.removeCallbacks(repeater)
                main.postDelayed(repeater, 1000)
            }.fold({ responder.success(JSONObject().put("providers", added.joinToString())) }, { responder.error(message(it)) })
        }
        connection.receive("stop") { _, responder ->
            stop()
            responder.success(null)
        }
        connection.receive("status") { _, responder ->
            val status = JSONObject().put("mocking", current != null).put("providers", added.joinToString())
            // While faking, the providers return the fake fix, so the real one is only known when not faking.
            if (current == null) realLocation()?.let {
                status.put("device", JSONObject().put("latitude", it.latitude).put("longitude", it.longitude)
                    .put("accuracy", it.accuracy.toDouble()).put("ageMs", System.currentTimeMillis() - it.time))
            }
            responder.success(status)
        }
    }

    /** The fake location being pushed, or null when the app sees the real one (for Overview). */
    internal fun fakeLocation(): Location? = current

    override fun onDisconnect() {
        // Without the desktop there's no way to turn the fake location off, so stop it.
        stop()
    }

    /** Newest last-known fix from any provider, or null without location permission. */
    @SuppressLint("MissingPermission")
    private fun realLocation(): Location? = runCatching {
        manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
    }.getOrNull()

    @SuppressLint("WrongConstant")
    private fun addProviders() {
        for (provider in providers) {
            if (provider in added) continue
            if (Build.VERSION.SDK_INT >= 31) {
                manager.addTestProvider(
                    provider, false, false, false, false, true, true, true,
                    ProviderProperties.POWER_USAGE_LOW, ProviderProperties.ACCURACY_FINE,
                )
            } else {
                @Suppress("DEPRECATION")
                manager.addTestProvider(provider, false, false, false, false, true, true, true, Criteria.POWER_LOW, Criteria.ACCURACY_FINE)
            }
            manager.setTestProviderEnabled(provider, true)
            added.add(provider)
        }
    }

    private fun push(location: Location) {
        for (provider in added) {
            runCatching {
                manager.setTestProviderLocation(
                    provider,
                    Location(location).apply {
                        this.provider = provider
                        time = System.currentTimeMillis()
                        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                    },
                )
            }
        }
    }

    private fun stop() {
        main.removeCallbacks(repeater)
        current = null
        added.toList().forEach { provider ->
            runCatching { manager.removeTestProvider(provider) }
            added.remove(provider)
        }
    }

    private fun message(t: Throwable) = if (t is SecurityException) {
        "The app isn't allowed to mock locations. Press \"Allow mock locations\" in the desktop, or run: " +
            "adb shell appops set <package> android:mock_location allow"
    } else {
        t.message ?: t.javaClass.simpleName
    }
}
