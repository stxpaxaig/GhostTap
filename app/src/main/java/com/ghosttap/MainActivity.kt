package com.ghosttap

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.ghosttap.core.IntelEngine
import com.ghosttap.core.esp32.VirtualEsp32Client
import com.ghosttap.termux.TermuxClient
import com.ghosttap.data.IntelDb
import com.ghosttap.ui.GhostTapApp
import com.ghosttap.core.vnic.ProviderRuntimeRegistry
import com.ghosttap.core.vnic.ProviderRuntimeState

class MainActivity : ComponentActivity() {
    // Framework-managed ViewModel: survives rotation, onCleared() actually runs.
    private val vm: GhostTapViewModel by viewModels()
    private val usbVm: UsbUartViewModel by viewModels()
    private val netVm: NetworkToolsViewModel by viewModels()
    private val visualIntelVm: VisualIntelViewModel by viewModels()
    // Termux (additive 2026-11-15): same by-viewModels pattern as the others.
    private val termuxVm: TermuxViewModel by viewModels()
    private val shizukuVm: ShizukuViewModel by viewModels()
    // IntelViewModel takes constructor args, so it needs a small factory.
    // Built after the other VMs exist; the engine registers every capability once.
    private val intelVm: IntelViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val engine = IntelEngine(
                    vm, netVm, usbVm, visualIntelVm, IntelDb.get(application),
                    shizuku = shizukuVm,
                    additionalViewModels = listOf(termuxVm, shizukuVm)
                )
                return IntelViewModel(application, engine) as T
            }
        }
    }
    private var nfcAdapter: NfcAdapter? = null
    // Queue scan taps until Android has returned the runtime permission result.
    private var pendingBluetoothAction: (() -> Unit)? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        // v3.1 — the Termux permission is asked for here too, but a
        // "no" to it must never block the Bluetooth scan: the Termux
        // screen owns that permission's state and says what's missing
        // itself. Only the core permissions gate the scan.
        // Optional camera/microphone/Termux/notification denials must not
        // suppress the independent native radio discovery lifecycle.
        val discoveryPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            setOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val discoveryDenied = discoveryPermissions.filter { grants[it] == false }
        val pending = pendingBluetoothAction
        if (pending != null) pendingBluetoothAction = null
        val scanGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
        val queuedDiscovery = pending?.takeIf { discoveryDenied.isEmpty() && scanGranted }

        val wifiPermissionsGranted =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        GhostTapBootstrap.onRuntimePermissionsResult(
            ble = vm,
            network = netVm,
            bluetoothDenied = discoveryDenied,
            wifiPermissionGranted = wifiPermissionsGranted,
            queuedBluetoothDiscovery = queuedDiscovery
        )
    }

    // Firmware file picker for USB UART / ESP32 flashing.
    // Uses the Activity-level API (same pattern as permissionLauncher above),
    // not the Compose rememberLauncherForActivityResult (which broke the build).
    private val firmwarePickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            var name = "firmware.bin"
            var size = 0L
            try {
                contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                        if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                    }
                }
            } catch (_: Exception) {}
            // Package 5 (A-30) — keep the picked file usable across
            // sessions for the home-screen shortcut. GetContent URIs may
            // not support it, so a refusal is swallowed, never fatal.
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            usbVm.selectFirmware(uri, name, size)
        }
    }

    // Gallery picker for Visual Intel photo analysis.
    // Activity-level launcher (same pattern as firmwarePickerLauncher above),
    // not the Compose rememberLauncherForActivityResult (which broke the build).
    private val galleryPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            visualIntelVm.analyzeGalleryImage(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        vm.handleNfcIntent(intent)

        val vesp32Client = VirtualEsp32Client(applicationContext)
        // Attach the existing embedded runtime before publishing operations so
        // the canonical operation context sees the same client as VNIC/Intel.
        vesp32Client.connect()
        intelVm.attachVesp32(vesp32Client)

        // Complete catalog + capability publication before Compose.
        // The bootstrap owns the one canonical OperationContext and rebinds it
        // to these retained ViewModels on Activity recreation.
        GhostTapBootstrap.initialize(
            appContext = applicationContext,
            ble = vm,
            usb = usbVm,
            network = netVm,
            visual = visualIntelVm,
            intel = intelVm,
            vesp32 = vesp32Client,
            termux = termuxVm,
            shizuku = shizukuVm
        )

        // Bind user-facing VNIC task submission to the authenticated Termux host.
        // If Termux is unavailable, the task is blocked rather than run through Android fallback.
        intelVm.attachTermuxHost(termuxVm)

        // Attach and probe the peer providers as part of the same startup
        // sequence, before the first screen is composed. Each provider keeps
        // its own real permission/service checks and reports unavailable
        // prerequisites rather than fabricating readiness.
        GhostTapBootstrap.startProviders(termuxVm, shizukuVm, vesp32Client)

        setContent {
            GhostTapApp(
                viewModel = vm,
                usbViewModel = usbVm,
                netViewModel = netVm,
                visualIntelVm = visualIntelVm,
                vesp32Client = vesp32Client,
                onNeedPermissions = { requestRuntimePermissions() },
                onBluetoothScanRequested = {
                    requestBluetoothPermissionsThen { vm.discoverBluetooth() }
                },
                onSelectFirmware = { firmwarePickerLauncher.launch("application/octet-stream") },
                onPickImage = { galleryPickerLauncher.launch("image/*") },
                intelVm = intelVm,
                termuxViewModel = termuxVm,
                shizukuViewModel = shizukuVm
            )
        }

        requestRuntimePermissions()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.handleNfcIntent(intent)
    }

    /**
     * While GHOST TAP is open it owns the NFC reader outright (reader mode).
     * Taps go straight to the app — no system popup, no "Open link?" dialog,
     * no other app stealing the tag. Released when the app goes to background.
     */
    override fun onResume() {
        super.onResume()
        val adapter = nfcAdapter
        if (adapter != null && adapter.isEnabled) {
            adapter.enableReaderMode(
                this,
                { tag: Tag -> runOnUiThread { vm.handleNfcTag(tag) } },
                NfcAdapter.FLAG_READER_NFC_A or
                    NfcAdapter.FLAG_READER_NFC_B or
                    NfcAdapter.FLAG_READER_NFC_F or
                    NfcAdapter.FLAG_READER_NFC_V or
                    NfcAdapter.FLAG_READER_NFC_BARCODE,
                null
            )
            runCatching {
                ProviderRuntimeRegistry.transition(
                    "android.nfc.reader",
                    ProviderRuntimeState.INITIALIZED,
                    "NFC reader mode is active; waiting for a physical tag."
                )
            }
        }
    }

    override fun onPause() {
        nfcAdapter?.disableReaderMode(this)
        runCatching {
            ProviderRuntimeRegistry.transition(
                "android.nfc.reader",
                ProviderRuntimeState.STOPPED,
                "NFC reader mode paused with the Activity lifecycle."
            )
        }
        super.onPause()
    }

    /** Execute a Bluetooth scan only after Android grants its runtime permissions. */
    private fun requestBluetoothPermissionsThen(action: () -> Unit) {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
            return
        }
        pendingBluetoothAction = action
        permissionLauncher.launch(missing.toTypedArray())
    }

    private fun requestRuntimePermissions() {
        val required = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.CAMERA)
            // v3.1 — ask for the Termux permission like the others, so
            // a fresh install is offered it instead of the home Termux
            // button silently doing nothing (the permission is wiped
            // by an uninstall and the app never asked for it before).
            add(TermuxClient.PERMISSION_RUN_COMMAND)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            GhostTapBootstrap.onRuntimePermissionsResult(
                ble = vm,
                network = netVm,
                bluetoothDenied = emptyList(),
                wifiPermissionGranted = true
            )
        }
    }
}
