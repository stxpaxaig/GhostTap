package com.ghosttap.core.esp32

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import org.json.JSONObject
import com.ghosttap.core.IntelEvent
import com.ghosttap.core.IntelEventBus

/** Client for Ghost Tap's embedded Classic Xtensa/QEMU ESP32 runtime.
 *
 * Commands travel through the app-private Intent/broadcast bridge and are
 * executed by the embedded QEMU firmware runtime. UART/GPIO behavior here
 * belongs to the emulated ESP32 guest: it is useful for firmware and protocol
 * testing, but it is not a physical ESP32 board, a real GPIO pin, or external
 * radio hardware. Physical adapters have separate transport/session owners. */
class VirtualEsp32Client(private val context: Context) {

    companion object {
        const val PKG = "dev.virtualesp32"
        const val SVC = "dev.virtualesp32.VirtualEsp32BridgeService"
        const val ACTION_START_GUEST = "dev.virtualesp32.action.START_GUEST"
        const val ACTION_STOP_GUEST = "dev.virtualesp32.action.STOP_GUEST"
        const val ACTION_RESET_GUEST = "dev.virtualesp32.action.RESET_GUEST"
        const val ACTION_SEND_UART = "dev.virtualesp32.action.SEND_UART"
        const val ACTION_WRITE_GPIO = "dev.virtualesp32.action.WRITE_GPIO"
        const val ACTION_QUERY_STATUS = "dev.virtualesp32.action.QUERY_STATUS"
        const val ACTION_READ_GPIO = "dev.virtualesp32.action.READ_GPIO"
        const val ACTION_LOAD_FIRMWARE = "dev.virtualesp32.action.LOAD_FIRMWARE"
        const val ACTION_EJECT_FIRMWARE = "dev.virtualesp32.action.EJECT_FIRMWARE"
        const val ACTION_USE_BUILTIN_FIRMWARE = "dev.virtualesp32.action.USE_BUILTIN_FIRMWARE"
        const val EVENT_GUEST_STARTED = "dev.virtualesp32.event.GUEST_STARTED"
        const val EVENT_GUEST_STOPPED = "dev.virtualesp32.event.GUEST_STOPPED"
        const val EVENT_GUEST_RESET = "dev.virtualesp32.event.GUEST_RESET"
        const val EVENT_UART_RX = "dev.virtualesp32.event.UART_RX"
        const val EVENT_GPIO_CHANGED = "dev.virtualesp32.event.GPIO_CHANGED"
        const val EVENT_ERROR = "dev.virtualesp32.event.ERROR"
        const val EVENT_STATUS = "dev.virtualesp32.event.STATUS"
        const val ACTION_C6_START = "dev.virtualesp32.action.C6_START"
        const val ACTION_C6_RUN = "dev.virtualesp32.action.C6_RUN"
        const val ACTION_C6_ADVANCE = "dev.virtualesp32.action.C6_ADVANCE"
        const val ACTION_C6_QUERY = "dev.virtualesp32.action.C6_QUERY"
        const val ACTION_C6_STOP = "dev.virtualesp32.action.C6_STOP"
        const val ACTION_C6_CREATE = "dev.virtualesp32.action.C6_CREATE"
        const val ACTION_C6_ADD_NODE = "dev.virtualesp32.action.C6_ADD_NODE"
        const val ACTION_C6_LOAD_IMAGE = "dev.virtualesp32.action.C6_LOAD_IMAGE"
        const val ACTION_C6_BOOT = "dev.virtualesp32.action.C6_BOOT"
        const val ACTION_C6_GPIO = "dev.virtualesp32.action.C6_GPIO"
        const val ACTION_C6_CONSOLE = "dev.virtualesp32.action.C6_CONSOLE"
        const val EVENT_C6_STATUS = "dev.virtualesp32.event.C6_STATUS"
        const val EVENT_C6_CONSOLE = "dev.virtualesp32.event.C6_CONSOLE"
        const val EVENT_GPIO_VALUE = "dev.virtualesp32.event.GPIO_VALUE"
        const val EVENT_FIRMWARE_LOADED = "dev.virtualesp32.event.FIRMWARE_LOADED"
        const val EVENT_FIRMWARE_EJECTED = "dev.virtualesp32.event.FIRMWARE_EJECTED"
    }

    data class TargetInfo(
        val status: String,
        val cpu: String,
        val backend: String,
        val firmware: String,
        /** Time of the latest real STATUS reply. */
        val receivedAtMs: Long = System.currentTimeMillis()
    )

    data class C6Status(
        val state: String, val simulatedSeconds: Double, val packetEdScans: Int,
        val packetPeakDbm: Int, val channel26Injections: Int, val overlapTicks: Int,
        val broadcasterTx: Int = 0, val broadcasterRx: Int = 0,
        val scannerEdScans: Int = 0, val rfInjections: Int = 0, val channel26Tx: Int = 0,
        val message: String = "", val receivedAtMs: Long = System.currentTimeMillis()
    )

    data class FirmwareInfo(
        val fileName: String,
        val filePath: String,
        val imageType: String,
        val fileSize: Long,
        val validationSummary: String,
        val isBuiltin: Boolean
    )

    sealed interface ConnectionState {
        data object Disconnected : ConnectionState
        /** Event receiver is registered; no response has confirmed IPC yet. */
        data object Listening : ConnectionState
        /** A fresh STATUS event has answered the IPC probe. */
        data object Connected : ConnectionState
    }

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _targetInfo = MutableStateFlow<TargetInfo?>(null)
    val targetInfo: StateFlow<TargetInfo?> = _targetInfo

    private val _uartLog = MutableStateFlow<List<String>>(emptyList())
    val uartLog: StateFlow<List<String>> = _uartLog

    private val _gpio2State = MutableStateFlow<Boolean?>(null)
    val gpio2State: StateFlow<Boolean?> = _gpio2State

    private val _gpio4State = MutableStateFlow<Boolean?>(null)
    val gpio4State: StateFlow<Boolean?> = _gpio4State

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError

    private val _firmwareInfo = MutableStateFlow<FirmwareInfo?>(null)
    private val _c6Status = MutableStateFlow<C6Status?>(null)
    val c6Status: StateFlow<C6Status?> = _c6Status
    val firmwareInfo: StateFlow<FirmwareInfo?> = _firmwareInfo

    // Autonomous-investigation support (additive, no existing behavior
    // changed): true once the practice-board app has actually answered a
    // command over UART in this session. Only real UART_RX broadcasts
    // from the board set this — Ghost Tap's own log lines do not. Reset
    // on disconnect so a new session never inherits old proof.
    private val _answeredCommand = MutableStateFlow(false)
    val answeredCommand: StateFlow<Boolean> = _answeredCommand

    /** Event bus: VirtualESP32 results flow to the intelligence engine. */
    private fun pubVesp(id: String, ok: Boolean, summary: String) {
        try {
            IntelEventBus.publish(IntelEvent.ToolOpResult(id, ok, summary.take(1200)))
        } catch (_: Exception) {
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                EVENT_GUEST_STARTED -> {
                    queryStatus()
                    pubVesp("vesp32.guest", true, "VirtualESP32 guest firmware started.")
                }
                EVENT_GUEST_STOPPED -> {
                    queryStatus()
                    pubVesp("vesp32.guest", true, "VirtualESP32 guest firmware stopped.")
                }
                EVENT_GUEST_RESET -> { /* no-op */ }
                EVENT_UART_RX -> {
                    val data = intent.getStringExtra("data") ?: return
                    _answeredCommand.value = true
                    appendUart("RX: $data")
                }
                EVENT_GPIO_CHANGED -> {
                    val pin = intent.getIntExtra("pin", -1)
                    val high = intent.getBooleanExtra("high", false)
                    val isOutput = intent.getBooleanExtra("isOutput", true)
                    if (pin == 2 && isOutput) _gpio2State.value = high
                    if (pin == 4 && !isOutput) _gpio4State.value = high
                }
                EVENT_ERROR -> {
                    val msg = intent.getStringExtra("message") ?: "unknown error"
                    _lastError.value = msg
                    appendUart("RX: ERROR - $msg")
                    // A load failure means the board is done with our file
                    // (or never got it) — drop the read grant. Narrow match
                    // so an unrelated error never revokes a load still in
                    // flight.
                    if (pendingFirmwareGrantUri != null &&
                        (msg.contains("LOAD_FIRMWARE") || msg.contains("No content provider"))
                    ) {
                        revokeFirmwareGrant()
                    }
                    try {
                        IntelEventBus.publish(IntelEvent.IntelError("VirtualESP32", msg.take(500)))
                    } catch (_: Exception) {
                    }
                }
                EVENT_C6_CONSOLE -> {
                    val node = intent.getIntExtra("node", -1)
                    val data = intent.getStringExtra("data").orEmpty()
                    if (data.isNotBlank()) appendUart("C6[$node]: $data")
                }
                EVENT_C6_STATUS -> {
                    val json = intent.getStringExtra("data") ?: return
                    try {
                        val j = JSONObject(json)
                        _c6Status.value = C6Status(
                            state = j.optString("state", "UNKNOWN"),
                            simulatedSeconds = j.optDouble("simulatedSeconds", 0.0),
                            packetEdScans = j.optInt("packetEdScans", 0),
                            packetPeakDbm = j.optInt("packetPeakDbm", -127),
                            channel26Injections = j.optInt("channel26Injections", 0),
                            overlapTicks = j.optInt("overlapTicks", 0),
                            broadcasterTx = j.optInt("broadcaster0Tx", 0) + j.optInt("broadcaster1Tx", 0),
                            broadcasterRx = j.optInt("broadcaster0Rx", 0) + j.optInt("broadcaster1Rx", 0),
                            scannerEdScans = j.optInt("scannerEdScans", 0),
                            rfInjections = j.optInt("rfInjections", 0),
                            channel26Tx = j.optInt("channel26Tx", 0),
                            message = j.optString("message", ""),
                            receivedAtMs = System.currentTimeMillis()
                        )
                    } catch (_: Exception) {}
                }
                EVENT_STATUS -> {
                    val json = intent.getStringExtra("data") ?: return
                    try {
                        val j = JSONObject(json)
                        _targetInfo.value = TargetInfo(
                            status = j.optString("status", "?"),
                            cpu = j.optString("cpu", "?"),
                            backend = j.optString("backend", "?"),
                            firmware = j.optString("firmware", "?"),
                            receivedAtMs = System.currentTimeMillis()
                        )
                        if (receiverRegistered) {
                            _connectionState.value = ConnectionState.Connected
                            _lastError.value = null
                        }
                        pubVesp(
                            "vesp32.status", true,
                            "VirtualESP32: status=${j.optString("status", "?")}, " +
                                "firmware=${j.optString("firmware", "?")}."
                        )
                    } catch (_: Exception) {}
                }
                EVENT_GPIO_VALUE -> {
                    val pin = intent.getIntExtra("pin", -1)
                    val value = intent.getIntExtra("value", -1)
                    if (pin == 2 && value >= 0) _gpio2State.value = value == 1
                }
                EVENT_FIRMWARE_LOADED -> {
                    val name = intent.getStringExtra("fileName") ?: "firmware.bin"
                    val path = intent.getStringExtra("filePath") ?: ""
                    val type = intent.getStringExtra("imageType") ?: "Unknown"
                    val size = intent.getLongExtra("fileSize", 0)
                    val summary = intent.getStringExtra("validationSummary") ?: ""
                    val builtin = intent.getBooleanExtra("isBuiltin", false)
                    _firmwareInfo.value = FirmwareInfo(name, path, type, size, summary, builtin)
                    // The board has copied the file into its own storage;
                    // our read grant is no longer needed.
                    revokeFirmwareGrant()
                    appendUart("RX: Firmware loaded: $name ($type)")
                    pubVesp("vesp32.firmware", true, "Firmware loaded: $name ($type, $size bytes).")
                }
                EVENT_FIRMWARE_EJECTED -> {
                    _firmwareInfo.value = null
                    appendUart("RX: Firmware ejected")
                    pubVesp("vesp32.firmware", true, "Firmware ejected.")
                }
            }
        }
    }

    private var receiverRegistered = false
    private var heartbeatJob: Job? = null

    /**
     * Receiver registration proves only that IPC listening is available.
     * A live guest requires a recent STATUS reply explicitly indicating
     * running; stale replies and "not running" never count.
     */
    fun guestResponsive(maxAgeMs: Long = 15_000L): Boolean {
        val info = _targetInfo.value ?: return false
        val state = info.status.trim().lowercase()
        val running = state in setOf("running", "run", "started", "active", "guest running") ||
            state.startsWith("running ")
        val age = System.currentTimeMillis() - info.receivedAtMs
        return running && age in 0..maxAgeMs && receiverRegistered
    }

    // LOAD_FIRMWARE fix (2026-11-07): Android does NOT honour
    // FLAG_GRANT_READ_URI_PERMISSION on a broadcast Intent — the flag only
    // grants when starting an activity or returning a result to one
    // (Android docs, "Give access on a per-URI basis"). Ghost Tap's
    // FileProvider is non-exported, so without an explicit grant the
    // receiver's ContentResolver cannot acquire it at all and
    // openInputStream() throws "No content provider:
    // content://com.ghosttap.fileprovider/firmware/..." — exactly the
    // field-test failure. Grant explicitly to VirtualESP32 before
    // sending, and revoke once the board has the file: the receiver
    // copies it into its own private storage during LOAD_FIRMWARE, so
    // revoking on FIRMWARE_LOADED (or on a load error) is safe.
    private var pendingFirmwareGrantUri: android.net.Uri? = null

    private fun revokeFirmwareGrant() {
        val uri = pendingFirmwareGrantUri ?: return
        pendingFirmwareGrantUri = null
        try {
            context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
    }

    /** The Classic ESP32/QEMU backend is compiled into this Ghost Tap APK. */
    fun isInstalled(): Boolean = true

    fun connect() {
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(EVENT_GUEST_STARTED)
                addAction(EVENT_GUEST_STOPPED)
                addAction(EVENT_GUEST_RESET)
                addAction(EVENT_UART_RX)
                addAction(EVENT_GPIO_CHANGED)
                addAction(EVENT_ERROR)
                addAction(EVENT_STATUS)
                addAction(EVENT_C6_STATUS)
                addAction(EVENT_C6_CONSOLE)
                addAction(EVENT_GPIO_VALUE)
                addAction(EVENT_FIRMWARE_LOADED)
                addAction(EVENT_FIRMWARE_EJECTED)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                // Both engines now run under Ghost Tap's UID; keep their event
                // channel private instead of accepting spoofed cross-app broadcasts.
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            receiverRegistered = true
        }
        _connectionState.value = ConnectionState.Listening
        // Ghost Tap owns the embedded C6 runtime as a core startup provider.
        // Bring it up as soon as the launcher Activity attaches this client;
        // it is not a discovery target and must not wait for a user task.
        // The C6 service reports INITIALIZING/READY/ERROR asynchronously.
        startC6Simulation()
        // Classic Xtensa/QEMU remains an embedded execution backend. Its guest
        // firmware is selected/started by the relevant operation, not by a scan.
        queryStatus()
        queryC6Simulation()
        if (heartbeatJob?.isActive != true) {
            heartbeatJob = scope.launch {
                while (receiverRegistered) {
                    delay(5_000)
                    if (receiverRegistered) {
                        if (_c6Status.value?.state !in setOf("STOPPED", "ERROR")) queryC6Simulation()
                        if (isInstalled()) queryStatus()
                    }
                }
            }
        }
    }

    fun disconnect() {
        revokeFirmwareGrant()
        heartbeatJob?.cancel()
        heartbeatJob = null
        if (receiverRegistered) {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
            receiverRegistered = false
        }
        _connectionState.value = ConnectionState.Disconnected
        _targetInfo.value = null
        _answeredCommand.value = false
    }

    private fun sendCommand(action: String, build: (Intent) -> Unit = {}) {
        val intent = Intent(action).apply { build(this) }
        val c6Actions = setOf(ACTION_C6_START, ACTION_C6_RUN, ACTION_C6_ADVANCE, ACTION_C6_QUERY, ACTION_C6_STOP, ACTION_C6_CREATE, ACTION_C6_ADD_NODE, ACTION_C6_LOAD_IMAGE, ACTION_C6_BOOT, ACTION_C6_GPIO, ACTION_C6_CONSOLE)
        try {
            if (action in c6Actions) {
                // C6 is an embedded Ghost Tap service in its own app process;
                // no companion package, manual app launch, or user configuration is required.
                intent.setClassName(context, "dev.virtualesp32.C6SimulationService")
                if (action == ACTION_C6_STOP || action == ACTION_C6_QUERY) context.startService(intent)
                else ContextCompat.startForegroundService(context, intent)
                return
            }
            // A status probe is a receiver operation, not a service operation.
            // Starting a background service just to read status is rejected by
            // modern Android and previously surfaced as a false ESP32 failure.
            // Deliver it directly to the private receiver in the :classic process.
            if (action == ACTION_QUERY_STATUS) {
                intent.setClassName(context, "dev.virtualesp32.BridgeCommandReceiver")
                context.sendBroadcast(intent)
                return
            }
            // Classic Xtensa/QEMU runs in Ghost Tap's isolated :classic process.
            // Runtime-changing commands use its declared foreground service.
            intent.setClassName(context, "dev.virtualesp32.ClassicEsp32RuntimeService")
            if (action == ACTION_STOP_GUEST) {
                context.startService(intent)
            } else {
                ContextCompat.startForegroundService(context, intent)
            }
        } catch (e: Exception) {
            _lastError.value = "ESP32 command failed: ${e.message ?: "unknown error"}"
        }
    }

    fun startGuest() {
        appendUart("TX: START command sent")
        sendCommand(ACTION_START_GUEST)
        scope.launch {
            delay(2500)
            // If the service never responded, say so plainly instead of silence.
            if (_targetInfo.value == null && lastError.value == null) {
                appendUart("RX: ERROR - embedded Classic ESP32 runtime did not reply. Check the QEMU runtime status and firmware validation.")
            }
            queryStatus()
            readGpio2()
        }
    }
    fun stopGuest() = sendCommand(ACTION_STOP_GUEST)
    fun resetGuest() = sendCommand(ACTION_RESET_GUEST)

    fun sendUart(data: String) {
        appendUart("TX: $data")
        sendCommand(ACTION_SEND_UART) { it.putExtra("data", data) }
    }

    fun setGpio4(high: Boolean) {
        sendCommand(ACTION_WRITE_GPIO) {
            it.putExtra("pin", 4)
            it.putExtra("high", high)
        }
        _gpio4State.value = high
    }

    fun queryStatus() = sendCommand(ACTION_QUERY_STATUS)

    fun startC6Simulation() = sendCommand(ACTION_C6_START)
    fun runC6Simulation(seconds: Double = 600.0) =
        sendCommand(ACTION_C6_RUN) { it.putExtra("seconds", seconds) }
    fun advanceC6Simulation(seconds: Double = 10.0) =
        sendCommand(ACTION_C6_ADVANCE) { it.putExtra("seconds", seconds) }
    fun queryC6Simulation() = sendCommand(ACTION_C6_QUERY)
    fun stopC6Simulation() = sendCommand(ACTION_C6_STOP)

    /** Wait for a fresh service result so sequential VNIC operations cannot race. */
    suspend fun awaitC6Update(sinceMs: Long, timeoutMs: Long = 30_000L): C6Status? =
        withTimeoutOrNull(timeoutMs) {
            c6Status.first { status -> status != null && status.receivedAtMs >= sinceMs && status.state !in setOf("INITIALIZING", "CONFIGURING") }
        }

    /** Start a clean general-purpose C6 network for custom firmware/protocol work. */
    fun createC6Network() = sendCommand(ACTION_C6_CREATE)

    /** Add a simulated C6 node before booting the network. */
    fun addC6Node(mac: ByteArray, flashMb: Int = 4, startNs: Double = 0.0,
                  x: Double = 0.0, y: Double = 0.0, board: String = "esp32-c6") =
        sendCommand(ACTION_C6_ADD_NODE) {
            it.putExtra("mac", mac); it.putExtra("flashMb", flashMb)
            it.putExtra("startNs", startNs); it.putExtra("x", x); it.putExtra("y", y)
            it.putExtra("board", board)
        }

    /** Load ROM/bootloader/partition/app/symbol/flash image into a node (kind 0..5). */
    fun loadC6Image(node: Int, kind: Int, uri: android.net.Uri) =
        sendCommand(ACTION_C6_LOAD_IMAGE) {
            it.putExtra("node", node); it.putExtra("kind", kind); it.putExtra("uri", uri.toString())
        }

    fun bootC6Network() = sendCommand(ACTION_C6_BOOT)
    fun setC6GpioInput(node: Int, pin: Int, high: Boolean) =
        sendCommand(ACTION_C6_GPIO) {
            it.putExtra("node", node); it.putExtra("pin", pin); it.putExtra("high", high)
        }
    fun readC6Console(node: Int) = sendCommand(ACTION_C6_CONSOLE) { it.putExtra("node", node) }

    fun readGpio2() = sendCommand(ACTION_READ_GPIO) { it.putExtra("pin", 2) }

    fun loadFirmware(uri: android.net.Uri) {
        appendUart("TX: LOAD_FIRMWARE $uri")
        // The firmware receiver shares Ghost Tap's UID, so it can open the
        // selected document URI directly using the permission already granted
        // to this app by Android's document picker.
        revokeFirmwareGrant()
        sendCommand(ACTION_LOAD_FIRMWARE) {
            it.data = uri
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            it.putExtra("uri", uri.toString())
        }
    }

    fun ejectFirmware() {
        appendUart("TX: EJECT_FIRMWARE")
        sendCommand(ACTION_EJECT_FIRMWARE)
    }

    fun useBuiltinFirmware() {
        appendUart("TX: USE_BUILTIN_FIRMWARE")
        sendCommand(ACTION_USE_BUILTIN_FIRMWARE)
    }

    private fun appendUart(line: String) {
        val cur = _uartLog.value
        _uartLog.value = (cur + line).takeLast(200)
    }

    fun clearUartLog() {
        _uartLog.value = emptyList()
    }
}
