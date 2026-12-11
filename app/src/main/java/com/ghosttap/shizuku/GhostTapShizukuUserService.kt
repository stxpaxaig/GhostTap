package com.ghosttap.shizuku

import android.util.Log
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs inside Shizuku's UserService process under the granted shell/root identity.
 * Exposes fixed inspections, typed package actions, and an explicit user-supplied shell command.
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


    /**
     * Executes a fixed package-management action. All arguments are validated and
     * passed as individual argv entries; user input is never interpreted by a shell.
     */
    override fun runWriteOperation(operationId: String, packageName: String, permissionName: String): String {
        if (stopped.get()) return "Service is stopped."
        if (!PACKAGE_NAME.matches(packageName)) return "Invalid Android package name."
        val argv = when (operationId) {
            "package_force_stop" -> listOf("am", "force-stop", packageName)
            "package_enable" -> listOf("pm", "enable", "--user", "current", packageName)
            "package_disable" -> listOf("pm", "disable-user", "--user", "current", packageName)
            "permission_grant", "permission_revoke" -> {
                if (!PERMISSION_NAME.matches(permissionName)) return "Invalid Android permission name."
                if (operationId == "permission_grant") listOf("pm", "grant", packageName, permissionName)
                else listOf("pm", "revoke", packageName, permissionName)
            }
            else -> return "Write operation is not in Ghost Tap's typed allowlist."
        }
        return runArgv(argv, operationId)
    }

    /** Execute an explicit command supplied by the user through the authorized shell identity. */
    override fun runShellCommand(command: String): String {
        if (stopped.get()) return "Service is stopped."
        if (command.isBlank()) return "Shell command is blank."
        if (command.length > MAX_SHELL_COMMAND_CHARS) return "Shell command exceeds the 16,000-character limit."
        if (command.indexOf('\u0000') >= 0) return "Shell command contains a null character."
        return runArgv(listOf("sh", "-c", command), "shell_command", SHELL_TIMEOUT_SECONDS)
    }
    private fun runArgv(
        argv: List<String>,
        operationId: String,
        timeoutSeconds: Long = WRITE_TIMEOUT_SECONDS
    ): String = try {
        val process = ProcessBuilder(argv).redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line -> synchronized(output) {
                        if (output.length < MAX_OUTPUT) output.append(line).append('\n')
                    } }
                }
            }
        }.apply { isDaemon = true; start() }
        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            process.destroy()
            if (!process.waitFor(300, TimeUnit.MILLISECONDS)) process.destroyForcibly()
        }
        reader.join(500)
        val body = synchronized(output) { output.toString().trim() }
        when {
            !finished -> "Timed out after $timeoutSeconds seconds.\n$body"
            process.exitValue() == 0 -> "SUCCESS (exit 0)\n$body"
            else -> "FAILED (exit ${process.exitValue()})\n$body"
        }
    } catch (e: Exception) {
        Log.w(TAG, "Shizuku write operation failed: $operationId", e)
        "Could not execute operation: ${e.javaClass.simpleName}: ${e.message.orEmpty()}"
    }

    override fun destroy() {
        stopped.set(true)
        System.exit(0)
    }

    companion object {
        private const val TAG = "GhostTapShizuku"
        private const val COMMAND_TIMEOUT_SECONDS = 8L
        private const val MAX_OUTPUT = 40_000
        private const val WRITE_TIMEOUT_SECONDS = 12L
        private const val SHELL_TIMEOUT_SECONDS = 30L
        private const val MAX_SHELL_COMMAND_CHARS = 16_000
        private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
        private val PERMISSION_NAME = Regex("android\\.permission\\.[A-Z0-9_]+")
    }
}
