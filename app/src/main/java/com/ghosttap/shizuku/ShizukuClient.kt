package com.ghosttap.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.RemoteException
import rikka.shizuku.Shizuku

/**
 * Official Shizuku/Sui API adapter.
 *
 * The UserService exposes fixed inspections and typed package writes. Arbitrary shell text is never accepted.
 */
class ShizukuClient(private val context: Context) {
    companion object {
        const val REQUEST_PERMISSION_CODE = 0x4754
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val SERVICE_TAG = "ghosttap.readonly.diagnostics"
        private const val SERVICE_VERSION = 1
        private val ALLOWED_DIAGNOSTICS = setOf("identity", "device", "third_party_apps", "battery", "wifi_state", "processes", "storage", "memory", "network_interfaces", "app_permissions", "bluetooth_state", "connectivity", "wifi_detail", "location", "sensors", "usb", "power", "thermal", "activity_services", "activity_processes", "packages_all", "package_features", "package_libraries", "jobs", "alarms", "notifications", "device_idle", "netstats", "mounts", "kernel", "properties", "selinux")
    }

    @Volatile private var remote: IShizukuShellService? = null
    @Volatile private var bindRequested = false
    @Volatile var onConnectionChanged: (() -> Unit)? = null

    private val args by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context, GhostTapShizukuUserService::class.java)
        )
            .daemon(false)
            .processNameSuffix("ghosttap_shizuku")
            .tag(SERVICE_TAG)
            .version(SERVICE_VERSION)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            remote = IShizukuShellService.Stub.asInterface(service)
            bindRequested = true
            onConnectionChanged?.invoke()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
            bindRequested = false
            onConnectionChanged?.invoke()
        }
    }

    fun isManagerInstalled(): Boolean = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }

    fun binderAlive(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean = try {
        binderAlive() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun privilegeLabel(): String = try {
        when (Shizuku.getUid()) {
            0 -> "ROOT"
            2000 -> "ADB / SHELL"
            else -> "UID ${Shizuku.getUid()}"
        }
    } catch (_: Throwable) {
        "UNKNOWN"
    }

    fun requestPermission() {
        if (!binderAlive()) return
        if (Shizuku.isPreV11()) return
        if (!hasPermission()) Shizuku.requestPermission(REQUEST_PERMISSION_CODE)
    }

    fun bindIfAllowed(): Boolean {
        if (!binderAlive() || !hasPermission()) return false
        if (remote != null || bindRequested) return true
        return try {
            bindRequested = true
            Shizuku.bindUserService(args, connection)
            true
        } catch (_: Throwable) {
            bindRequested = false
            remote = null
            false
        }
    }

    @Throws(RemoteException::class)
    fun runReadOnly(commandId: String): String {
        require(commandId in ALLOWED_DIAGNOSTICS) { "Diagnostic is not allowlisted" }
        val service = remote ?: throw IllegalStateException("Shizuku execution service is not connected")
        return service.runReadOnly(commandId)
    }

    @Throws(RemoteException::class)
    fun runWriteOperation(operationId: String, packageName: String, permissionName: String = ""): String {
        require(operationId in setOf("package_force_stop", "package_enable", "package_disable", "permission_grant", "permission_revoke")) {
            "Write operation is not allowlisted"
        }
        require(Regex("[A-Za-z0-9_]+(\\\\.[A-Za-z0-9_]+)+").matches(packageName)) {
            "Invalid Android package name"
        }
        if (operationId.startsWith("permission_")) {
            require(Regex("android\\\\.permission\\\\.[A-Z0-9_]+").matches(permissionName)) {
                "Invalid Android permission name"
            }
        }
        val service = remote ?: throw IllegalStateException("Shizuku execution service is not connected")
        return service.runWriteOperation(operationId, packageName, permissionName)
    }

    fun unbind() {
        remote = null
        if (bindRequested) {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
        bindRequested = false
    }

    fun isServiceConnected(): Boolean = remote != null

}
