package com.ghosttap

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ghosttap.shizuku.ShizukuClient
import com.ghosttap.core.vnic.ProviderRuntimeRegistry
import com.ghosttap.core.vnic.ProviderRuntimeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class ShizukuViewModel(application: Application) : AndroidViewModel(application) {
    private val client = ShizukuClient(application.applicationContext)

    var managerInstalled by mutableStateOf(false)
        private set
    var binderConnected by mutableStateOf(false)
        private set
    var permissionGranted by mutableStateOf(false)
        private set
    var serviceConnected by mutableStateOf(false)
        private set
    var privilege by mutableStateOf("UNKNOWN")
        private set
    var status by mutableStateOf("Checking for Shizuku or Sui…")
        private set
    var busy by mutableStateOf(false)
        private set
    var result by mutableStateOf("")
        private set

    private var automaticPermissionRequestAttempted = false
    private val binderReceived = Shizuku.OnBinderReceivedListener { requestAccessIfNeeded() }
    private val binderDead = Shizuku.OnBinderDeadListener {
        binderConnected = false
        permissionGranted = false
        serviceConnected = false
        status = "Shizuku service stopped. Start it in Shizuku or Sui, then check again."
    }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == ShizukuClient.REQUEST_PERMISSION_CODE) {
            permissionGranted = grantResult == PackageManager.PERMISSION_GRANTED
            status = if (permissionGranted) "Permission granted. Connecting Ghost Tap's execution service…" else "Permission was not granted."
            if (permissionGranted) connect()
        }
    }

    init {
        client.onConnectionChanged = { refreshServiceState() }
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceived)
            Shizuku.addBinderDeadListener(binderDead)
            Shizuku.addRequestPermissionResultListener(permissionResult)
        }
        requestAccessIfNeeded()
    }

    fun refresh() {
        managerInstalled = client.isManagerInstalled()
        binderConnected = client.binderAlive()
        permissionGranted = client.hasPermission()
        privilege = if (binderConnected) client.privilegeLabel() else "UNKNOWN"
        serviceConnected = client.isServiceConnected()
        status = when {
            binderConnected && permissionGranted && serviceConnected -> "Connected. System inspections, typed actions and authorized shell commands are available."
            binderConnected && permissionGranted -> "Shizuku is running and permission is granted. Connecting the execution service…"
            binderConnected -> "Shizuku is running. Ghost Tap still needs your permission."
            managerInstalled -> "Shizuku is installed but its service is not running. Start it in Shizuku."
            else -> "Shizuku/Sui was not detected. Install Shizuku or configure Sui."
        }
        publishProviderRuntime()
        if (binderConnected && permissionGranted && !serviceConnected) connect()
    }

    /** Automatically opens the Android authorization prompt when this screen is entered. */
    fun requestAccessIfNeeded() {
        refresh()
        when {
            binderConnected && !permissionGranted && !automaticPermissionRequestAttempted -> {
                automaticPermissionRequestAttempted = true
                status = "Shizuku is running. Android will ask you to authorize Ghost Tap."
                client.requestPermission()
            }
        }
    }

    fun requestAccess() {
        if (!client.binderAlive()) {
            refresh()
            return
        }
        client.requestPermission()
        refresh()
    }

    fun connect() {
        if (!client.binderAlive() || !client.hasPermission()) {
            refresh()
            return
        }
        val started = client.bindIfAllowed()
        status = if (started) "Connecting to the authorized Shizuku service…" else "Could not start the Shizuku service. Check permission and service state."
        refreshServiceState()
    }

    private fun refreshServiceState() {
        serviceConnected = client.isServiceConnected()
        if (serviceConnected) status = "Connected. System inspections, typed actions and authorized shell commands are available."
        publishProviderRuntime()
    }

    private fun publishProviderRuntime() {
        runCatching {
            val state = when {
                serviceConnected -> ProviderRuntimeState.CONNECTED
                binderConnected && !permissionGranted -> ProviderRuntimeState.PERMISSION_REQUIRED
                binderConnected && permissionGranted -> ProviderRuntimeState.INITIALIZED
                managerInstalled -> ProviderRuntimeState.DEGRADED
                else -> ProviderRuntimeState.DEGRADED
            }
            ProviderRuntimeRegistry.transition("android.peer.shizuku", state, status)
        }
    }

    suspend fun runReadOnlyDiagnostic(commandId: String): com.ghosttap.core.OpResult {
        if (!client.hasPermission()) {
            refresh()
            return com.ghosttap.core.OpResult(false, "Shizuku is not authorized for Ghost Tap.")
        }
        if (!client.isServiceConnected()) {
            connect()
            return com.ghosttap.core.OpResult(false, "Shizuku execution service is still connecting. Retry after it connects.")
        }
        val execution = withContext(Dispatchers.IO) {
            runCatching { client.runReadOnly(commandId) }
        }
        return execution.fold(
            onSuccess = { output ->
                val parsed = com.ghosttap.core.parseShizukuCommandResult(output)
                result = output
                status = if (parsed.ok) {
                    "Diagnostic finished. No device settings or data were changed."
                } else {
                    "Diagnostic did not complete successfully: ${parsed.summary}"
                }
                com.ghosttap.core.OpResult(parsed.ok, parsed.summary, output)
            },
            onFailure = { error ->
                com.ghosttap.core.OpResult(false, "Diagnostic failed: ${error.javaClass.simpleName}: ${error.message.orEmpty()}")
            }
        )
    }
    fun runDiagnostic(commandId: String, title: String) {
        busy = true
        result = ""
        viewModelScope.launch {
            val outcome = runReadOnlyDiagnostic(commandId)
            result = title + "\n" + if (outcome.ok) outcome.data else outcome.summary
            busy = false
        }
    }

    suspend fun runWriteOperation(operationId: String, packageName: String, permissionName: String = ""): com.ghosttap.core.OpResult {
        if (!client.hasPermission()) {
            refresh()
            return com.ghosttap.core.OpResult(false, "Shizuku is not authorized for Ghost Tap.")
        }
        if (!client.isServiceConnected()) {
            connect()
            return com.ghosttap.core.OpResult(false, "Shizuku execution service is still connecting.")
        }
        val execution = withContext(Dispatchers.IO) {
            runCatching { client.runWriteOperation(operationId, packageName.trim(), permissionName.trim()) }
        }
        return execution.fold(
            onSuccess = { output ->
                result = output
                val ok = output.startsWith("SUCCESS (exit 0)")
                status = if (ok) "Action command completed. Verify the resulting package or permission state." else "Action failed or was blocked by Android: ${output.take(300)}"
                com.ghosttap.core.OpResult(ok, if (ok) "Action command completed; state verification is still required." else output.take(500), output)
            },
            onFailure = { error ->
                com.ghosttap.core.OpResult(false, "Action failed: ${error.javaClass.simpleName}: ${error.message.orEmpty()}")
            }
        )
    }

    /** Run the exact command supplied by the user under Shizuku's granted execution identity. */
    suspend fun runShellCommand(command: String): com.ghosttap.core.OpResult {
        val normalized = command.trim()
        if (normalized.isBlank()) return com.ghosttap.core.OpResult(false, "Type a shell command first.")
        if (normalized.length > 16_000) return com.ghosttap.core.OpResult(false, "The shell command exceeds the 16,000-character limit.")
        if (!client.hasPermission()) {
            refresh()
            return com.ghosttap.core.OpResult(false, "Shizuku is not authorized for Ghost Tap.")
        }
        if (!client.isServiceConnected()) {
            connect()
            return com.ghosttap.core.OpResult(false, "Shizuku execution service is still connecting.")
        }
        val execution = withContext(Dispatchers.IO) { runCatching { client.runShellCommand(normalized) } }
        return execution.fold(
            onSuccess = { output ->
                result = output
                val parsed = com.ghosttap.core.parseShizukuCommandResult(output)
                status = if (parsed.ok) "Shell command completed with exit code 0."
                    else "Shell command failed or timed out: ${parsed.summary}"
                com.ghosttap.core.OpResult(parsed.ok, parsed.summary, output)
            },
            onFailure = { error ->
                com.ghosttap.core.OpResult(false, "Shell command failed: ${error.javaClass.simpleName}: ${error.message.orEmpty()}")
            }
        )
    }
    suspend fun healthCheck(): com.ghosttap.core.OpResult {
        refresh()
        return when {
            !binderConnected -> com.ghosttap.core.OpResult(false, "Shizuku/Sui binder is not running.")
            !permissionGranted -> com.ghosttap.core.OpResult(false, "Ghost Tap has not been granted Shizuku permission.")
            serviceConnected -> com.ghosttap.core.OpResult(true, "Shizuku UserService is connected.", privilege)
            else -> com.ghosttap.core.OpResult(false, "Shizuku is available but the Ghost Tap UserService is not connected.")
        }
    }
    fun openShizuku() {
        val app = getApplication<Application>()
        val opened = runCatching {
            val intent = app.packageManager.getLaunchIntentForPackage(ShizukuClient.SHIZUKU_PACKAGE)
                ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!opened) status = "Could not open Shizuku."
    }

    override fun onCleared() {
        runCatching { Shizuku.removeBinderReceivedListener(binderReceived) }
        runCatching { Shizuku.removeBinderDeadListener(binderDead) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionResult) }
        client.onConnectionChanged = null
        client.unbind()
        super.onCleared()
    }
}
