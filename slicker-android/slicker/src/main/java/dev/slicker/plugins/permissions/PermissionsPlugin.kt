package dev.slicker.plugins.permissions

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject

/**
 * Desktop plugin id "Permissions". Lists the permissions the app requests, whether each is granted,
 * whether it's a runtime ("dangerous") permission and its group. The desktop grants and revokes
 * them over adb (`pm grant` / `pm revoke`).
 */
class PermissionsPlugin(context: Context) : SlickerPlugin {
    override val id = "Permissions"

    private val app = context.applicationContext

    override fun onConnect(connection: SlickerConnection) {
        connection.receive("permissions") { _, responder ->
            runCatching { permissions() }.fold({ responder.success(JSONObject().put("permissions", it)) }, { responder.error(it.message ?: "$it") })
        }
    }

    override fun onDisconnect() = Unit

    private fun permissions(): JSONArray {
        val pm = app.packageManager
        @Suppress("DEPRECATION")
        val info: PackageInfo = pm.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        val out = JSONArray()
        info.requestedPermissions?.forEachIndexed { i, name ->
            val granted = (info.requestedPermissionsFlags?.getOrNull(i) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            val permission = runCatching { pm.getPermissionInfo(name, 0) }.getOrNull()
            val base = permission?.let { if (Build.VERSION.SDK_INT >= 28) it.protection else @Suppress("DEPRECATION") it.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE }
            out.put(
                JSONObject()
                    .put("name", name)
                    .put("granted", granted)
                    .put("runtime", base == PermissionInfo.PROTECTION_DANGEROUS)
                    .put("protection", when (base) {
                        PermissionInfo.PROTECTION_DANGEROUS -> "runtime"
                        PermissionInfo.PROTECTION_SIGNATURE -> "signature"
                        PermissionInfo.PROTECTION_NORMAL -> "normal"
                        null -> "unknown"
                        else -> "special"
                    })
                    .put("label", permission?.loadLabel(pm)?.toString() ?: JSONObject.NULL)
                    .put("group", permission?.group ?: JSONObject.NULL),
            )
        }
        return out
    }
}
