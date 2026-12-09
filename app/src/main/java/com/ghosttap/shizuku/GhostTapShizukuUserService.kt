package com.ghosttap.shizuku

import android.util.Log
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs inside Shizuku's UserService process under the granted shell/root identity.
 * Only fixed, read-only system inspection commands are exposed; no shell-string input.
 */
class GhostTapShizukuUserService : IShizukuShellService.Stub() {
    private val stopped = AtomicBoolean(false)

    override fun runReadOnly(commandId: String): String {
        if (stopped.get()) return "Service is stopped."
        val argv = when (commandId) {
            "identity" -> listOf("id")
            "device" -> listOf("sh", "-c", "getprop ro.product.manufacturer; getprop ro.product.model; getprop ro.build.version.release")
            "third_party_apps" -> listOf("cmd", "package", "list", "packages", "-3")
            "battery" -> listOf("dumpsys", "battery")
            "wifi_state" -> listOf("cmd", "wifi", "status")
            "processes" -> listOf("sh", "-c", "ps -A -o USER,PID,PPID,NAME")
            "storage" -> listOf("df", "-h", "/data", "/sdcard")
            "memory" -> listOf("cat", "/proc/meminfo")
            "network_interfaces" -> listOf("ip", "addr")
            "app_permissions" -> listOf("cmd", "package", "list", "packages", "-g", "-f")
            "bluetooth_state" -> listOf("dumpsys", "bluetooth_manager")
            "connectivity" -> listOf("dumpsys", "connectivity")
            "wifi_detail" -> listOf("dumpsys", "wifi")
            "location" -> listOf("dumpsys", "location")
            "sensors" -> listOf("dumpsys", "sensorservice")
            "usb" -> listOf("dumpsys", "usb")
            "power" -> listOf("dumpsys", "power")
            "thermal" -> listOf("dumpsys", "thermalservice")
            "activity_services" -> listOf("dumpsys", "activity", "services")
            "activity_processes" -> listOf("dumpsys", "activity", "processes")
            "packages_all" -> listOf("cmd", "package", "list", "packages")
            "package_features" -> listOf("pm", "list", "features")
            "package_libraries" -> listOf("pm", "list", "libraries")
            "jobs" -> listOf("dumpsys", "jobscheduler")
            "alarms" -> listOf("dumpsys", "alarm")
            "notifications" -> listOf("dumpsys", "notification")
            "device_idle" -> listOf("dumpsys", "deviceidle")
            "netstats" -> listOf("dumpsys", "netstats")
            "mounts" -> listOf("mount")
            "kernel" -> listOf("uname", "-a")
            "properties" -> listOf("getprop")
            "selinux" -> listOf("getenforce")
            else -> return "This operation is not in Ghost Tap's fixed read-only allowlist."
        }

        return try {
            val process = ProcessBuilder(argv).redirectErrorStream(true).start()
            val output = StringBuilder()
            val reader = Thread {
                runCatching {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            synchronized(output) {
                                if (output.length < MAX_OUTPUT) output.append(line).append('\n')
                            }
                        }
                    }
                }
            }.apply { isDaemon = true; start() }

            val finished = process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroy()
                if (!process.waitFor(300, TimeUnit.MILLISECONDS)) process.destroyForcibly()
            }
            reader.join(500)
            val body = synchronized(output) { output.toString().trim() }
            when {
                !finished -> "Timed out after $COMMAND_TIMEOUT_SECONDS seconds.\n$body"
                body.isBlank() -> "Command exited with code ${process.exitValue()} and returned no output."
                else -> "Exit code: ${process.exitValue()}\n$body"
            }
        } catch (e: Exception) {
            Log.w(TAG, "Read-only Shizuku command failed: $commandId", e)
            "Could not run this diagnostic: ${e.javaClass.simpleName}: ${e.message.orEmpty()}"
        }
    }

    override fun destroy() {
        stopped.set(true)
        System.exit(0)
    }

    companion object {
        private const val TAG = "GhostTapShizuku"
        private const val COMMAND_TIMEOUT_SECONDS = 8L
        private const val MAX_OUTPUT = 40_000
    }
}
