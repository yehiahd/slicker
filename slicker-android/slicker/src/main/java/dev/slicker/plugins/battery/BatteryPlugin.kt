package dev.slicker.plugins.battery

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject

/**
 * Desktop plugin id "Battery". Reports how Android currently treats the app in the background:
 * battery, power save, Doze, standby bucket, background restriction and scheduled jobs. The desktop
 * changes these states over adb (dumpsys battery/deviceidle, am set-standby-bucket, ...).
 */
class BatteryPlugin(context: Context) : SlickerPlugin {
    override val id = "Battery"

    private val app = context.applicationContext
    private val power = app.getSystemService(PowerManager::class.java)
    private val activity = app.getSystemService(ActivityManager::class.java)
    private val usage = app.getSystemService(UsageStatsManager::class.java)
    private val jobs = app.getSystemService(JobScheduler::class.java)

    override fun onConnect(connection: SlickerConnection) {
        connection.receive("state") { _, responder ->
            runCatching { state() }.fold({ responder.success(it) }, { responder.error(it.message ?: "$it") })
        }
    }

    override fun onDisconnect() = Unit

    internal fun state(): JSONObject {
        val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return JSONObject()
            .put("batteryLevel", if (level >= 0) level * 100 / scale else JSONObject.NULL)
            .put("charging", plugged != 0)
            .put("plugged", pluggedName(plugged))
            .put("powerSaveMode", power.isPowerSaveMode)
            .put("deviceIdle", power.isDeviceIdleMode)
            .put("lightDeviceIdle", if (Build.VERSION.SDK_INT >= 33) power.isDeviceLightIdleMode else JSONObject.NULL)
            .put("interactive", power.isInteractive)
            .put("ignoringBatteryOptimizations", power.isIgnoringBatteryOptimizations(app.packageName))
            .put("backgroundRestricted", if (Build.VERSION.SDK_INT >= 28) activity.isBackgroundRestricted else JSONObject.NULL)
            .put("standbyBucket", if (Build.VERSION.SDK_INT >= 28) bucketName(usage.appStandbyBucket) else JSONObject.NULL)
            .put("jobs", JSONArray(jobs.allPendingJobs.map(::job)))
    }

    private fun job(info: JobInfo) = JSONObject()
        .put("id", info.id)
        .put("service", info.service.className)
        .put("periodic", info.isPeriodic)
        .put("intervalMs", info.intervalMillis)
        .put("network", info.requiredNetwork?.toString() ?: JSONObject.NULL)
        .put("requiresCharging", info.isRequireCharging)
        .put("requiresIdle", info.isRequireDeviceIdle)
        .put("persisted", info.isPersisted)

    private fun pluggedName(p: Int) = when (p) {
        BatteryManager.BATTERY_PLUGGED_AC -> "AC"
        BatteryManager.BATTERY_PLUGGED_USB -> "USB"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
        0 -> "Unplugged"
        else -> "Other ($p)"
    }

    private fun bucketName(b: Int) = when (b) {
        UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "active"
        UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "working_set"
        UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "frequent"
        UsageStatsManager.STANDBY_BUCKET_RARE -> "rare"
        45 -> "restricted"
        else -> "unknown ($b)"
    }
}
