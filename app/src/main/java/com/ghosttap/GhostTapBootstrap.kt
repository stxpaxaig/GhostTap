package com.ghosttap

import android.content.Context
import android.Manifest
import android.bluetooth.BluetoothManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.usb.UsbManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.ghosttap.core.CapabilityRegistry
import com.ghosttap.core.TermuxPlanSelection
import com.ghosttap.core.engines.EngineRegistry
import com.ghosttap.core.engines.ShizukuEngine
import com.ghosttap.core.engines.TermuxEngine
import com.ghosttap.core.ops.OperationContext
import com.ghosttap.core.ops.OperationRegistry
import com.ghosttap.core.vnic.ProviderRuntimeRegistry
import com.ghosttap.core.vnic.ProviderRuntimeState
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.ops.registerAreaAOperations
import com.ghosttap.core.ops.registerAreaBOperations
import com.ghosttap.core.ops.registerAreaHardwareOperations
import com.ghosttap.core.ops.registerAreaIntelOperations
import com.ghosttap.core.ops.registerAreaVnicOperations
import com.ghosttap.core.ops.registerInterceptSignalOperations
import com.ghosttap.core.ops.registerNfcOperations
import com.ghosttap.core.ops.registerPiece2Operations
import com.ghosttap.core.ops.registerSeedOperations
import com.ghosttap.core.ops.registerAreaTermuxOperations
import com.ghosttap.termux.TermuxCapabilityState
import com.ghosttap.accessibility.GhostTapAccessibilityService
import com.ghosttap.core.esp32.VirtualEsp32Client
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * UI actions are late-bound delegates. The canonical OperationContext can
 * therefore be created and published before Compose exists, while navigation,
 * Android permission and picker actions are attached once the UI is composed.
 */
object GhostTapRuntimeBindings {
    @Volatile private var navigateAction: (String) -> Unit = {}
    @Volatile private var permissionAction: () -> Unit = {}
    @Volatile private var firmwareAction: () -> Unit = {}
    @Volatile private var imageAction: () -> Unit = {}

    fun bindUi(
        navigate: (String) -> Unit,
        requestPermissions: () -> Unit,
        selectFirmware: () -> Unit,
        pickImage: () -> Unit
    ) {
        navigateAction = navigate
        permissionAction = requestPermissions
        firmwareAction = selectFirmware
        imageAction = pickImage
    }

    fun navigate(route: String) = navigateAction(route)
    fun requestPermissions() = permissionAction()
    fun selectFirmware() = firmwareAction()
    fun pickImage() = imageAction()
}

/**
 * Owns the process-start registration and publication of Ghost Tap's complete
 * existing operation catalog. It reuses the canonical registries, IntelEngine,
 * OperationRunner and live ViewModels; it creates no parallel execution path.
 */
object GhostTapBootstrap {
    private val lock = Any()
    @Volatile private var catalogInitialized = false
    @Volatile private var liveOperationContext: OperationContext? = null
    private val providerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var c6LifecycleClient: VirtualEsp32Client? = null
    @Volatile private var c6LifecycleJob: Job? = null

    fun requireOperationContext(): OperationContext =
        checkNotNull(liveOperationContext) {
            "Ghost Tap bootstrap has not created its canonical operation context."
        }

    /**
     * Start permission-independent peer providers and project the embedded
     * C6 runtime's actual service state into the canonical VNIC provider ledger.
     * StateFlow replays the latest status, so Activity recreation does not
     * require a fresh scan or lose the current simulator state.
     */
    fun startProviders(
        termux: TermuxViewModel,
        shizuku: ShizukuViewModel,
        vesp32: VirtualEsp32Client
    ) {
        termux.autoDiscoverOnce()
        shizuku.requestAccessIfNeeded()
        synchronized(lock) {
            if (c6LifecycleClient !== vesp32 || c6LifecycleJob?.isActive != true) {
                c6LifecycleJob?.cancel()
                c6LifecycleClient = vesp32
                c6LifecycleJob = providerScope.launch {
                    vesp32.c6Status.collect { status ->
                        if (status == null) return@collect
                        val state = when (status.state.trim().uppercase()) {
                            "READY" -> ProviderRuntimeState.READY
                            "ERROR" -> ProviderRuntimeState.FAILED
                            "STOPPED" -> ProviderRuntimeState.STOPPED
                            "INITIALIZING", "CONFIGURING" -> ProviderRuntimeState.INITIALIZED
                            else -> ProviderRuntimeState.DEGRADED
                        }
                        val detail = buildString {
                            append("Embedded ESP32-C6 simulator reported ")
                            append(status.state.take(64))
                            if (status.message.isNotBlank()) {
                                append(": ")
                                append(status.message.take(700))
                            }
                            append(" This is simulator state, not physical radio readiness.")
                        }
                        runCatching {
                            ProviderRuntimeRegistry.transition(
                                "ghosttap.esp32.c6.simulator",
                                state,
                                detail
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Route Android permission outcomes through one provider-start boundary.
     * A queued explicit Bluetooth discovery takes precedence over the generic
     * startup scan, while Wi-Fi retains its independent location permission.
     */
    fun onRuntimePermissionsResult(
        ble: GhostTapViewModel,
        network: NetworkToolsViewModel,
        bluetoothDenied: List<String>,
        wifiPermissionGranted: Boolean,
        queuedBluetoothDiscovery: (() -> Unit)? = null
    ) {
        if (queuedBluetoothDiscovery != null && bluetoothDenied.isEmpty()) {
            queuedBluetoothDiscovery()
        } else {
            ble.onPermissionsResult(bluetoothDenied)
        }
        if (wifiPermissionGranted) network.scanWifiNetworks()
    }

    fun initialize(
        appContext: Context,
        ble: GhostTapViewModel,
        usb: UsbUartViewModel,
        network: NetworkToolsViewModel,
        visual: VisualIntelViewModel,
        intel: IntelViewModel,
        vesp32: com.ghosttap.core.esp32.VirtualEsp32Client,
        termux: TermuxViewModel,
        shizuku: ShizukuViewModel
    ): Int = synchronized(lock) {
        if (!catalogInitialized) {
            registerSeedOperations()
            registerAreaAOperations()
            registerAreaBOperations()
            registerNfcOperations()
            registerAreaHardwareOperations()
            registerAreaIntelOperations()
            registerInterceptSignalOperations()
            registerAreaVnicOperations()
            registerAreaTermuxOperations()
            registerPiece2Operations()
            catalogInitialized = true
        }

        network.termuxCommandRunner = { command, timeout ->
            termux.runFreeCommandAndWait(command, timeout)
        }
        EngineRegistry.register(TermuxEngine(termux))
        EngineRegistry.register(ShizukuEngine(shizuku))
        TermuxPlanSelection.gateProvider = {
            TermuxPlanSelection.TermuxPlanGate(
                useTermuxInPlans = termux.useTermuxInPlans,
                termuxInstalled = termux.termuxInstalled,
                hasRunPermission = termux.hasRunPermission,
                availableCapabilities = termux.capabilities
                    .filter { it.state == TermuxCapabilityState.YES && it.enabled }
                    .map { it.id }
                    .toSet()
            )
        }

        // Rebind to the current Activity's retained ViewModels after recreation.
        // UI-only actions are delegates and can safely be attached later.
        val context = OperationContext(
            ble = ble,
            usb = usb,
            net = network,
            visual = visual,
            intel = intel,
            engine = intel.engine,
            vesp32 = vesp32,
            termux = termux,
            shizuku = shizuku,
            appContext = appContext.applicationContext,
            navigate = GhostTapRuntimeBindings::navigate,
            requestPermissions = GhostTapRuntimeBindings::requestPermissions,
            selectFirmware = GhostTapRuntimeBindings::selectFirmware,
            pickImage = GhostTapRuntimeBindings::pickImage
        )
        liveOperationContext = context

        // This was previously delayed until Compose LaunchedEffect. Publish
        // the complete catalog now, before first UI composition or command.
        OperationRegistry.publishToCapabilityRegistry(context)
        registerProviderRuntime(
            appContext = appContext.applicationContext,
            ble = ble,
            usb = usb,
            network = network,
            visual = visual,
            intel = intel,
            termux = termux,
            shizuku = shizuku
        )
        OperationRegistry.all().size
    }

    private fun registerProviderRuntime(
        appContext: Context,
        ble: GhostTapViewModel,
        usb: UsbUartViewModel,
        network: NetworkToolsViewModel,
        visual: VisualIntelViewModel,
        intel: IntelViewModel,
        termux: TermuxViewModel,
        shizuku: ShizukuViewModel
    ) {
        val capabilities = CapabilityRegistry.all()
        fun caps(vararg prefixes: String): Set<String> = capabilities
            .filter { cap -> prefixes.any { prefix -> cap.id.startsWith(prefix) } }
            .map { it.id }.toSet()
        fun register(
            id: String,
            label: String,
            detail: String,
            state: ProviderRuntimeState,
            channels: Set<WorldChannel> = emptySet(),
            vararg prefixes: String
        ) {
            ProviderRuntimeRegistry.register(
                id = id,
                label = label,
                detail = detail,
                capabilityIds = caps(*prefixes),
                worldChannels = channels
            )
            ProviderRuntimeRegistry.transition(id, state, detail, caps(*prefixes))
        }
        fun granted(permission: String): Boolean =
            ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btAdapter = btManager?.adapter
        val btPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(Manifest.permission.BLUETOOTH_SCAN) &&
                granted(Manifest.permission.BLUETOOTH_CONNECT)
        } else granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val btState = when {
            btAdapter == null -> ProviderRuntimeState.HARDWARE_REQUIRED
            !btPermissions -> ProviderRuntimeState.PERMISSION_REQUIRED
            !ble.isBluetoothEnabled() -> ProviderRuntimeState.DEGRADED
            else -> ProviderRuntimeState.INITIALIZED
        }
        val btDetail = when (btState) {
            ProviderRuntimeState.HARDWARE_REQUIRED -> "This Android device exposes no Bluetooth adapter."
            ProviderRuntimeState.PERMISSION_REQUIRED -> "Bluetooth scan/connect permissions are required before discovery can run."
            ProviderRuntimeState.DEGRADED -> "Bluetooth adapter is present but Bluetooth is switched off."
            else -> "Native BLE discovery and GATT connection/read/write paths are registered; startup scan is permission-gated."
        }
        register("android.bluetooth.ble", "Bluetooth LE / GATT", btDetail, btState,
            setOf(WorldChannel.BLE), "ble.", "scan.")
        register("android.bluetooth.classic", "Bluetooth Classic / RFCOMM",
            "Native Classic discovery and RFCOMM operations share the Android Bluetooth adapter and permission gate.",
            btState, setOf(WorldChannel.BLUETOOTH_CLASSIC), "spp.", "bluetooth.")

        val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiPermission = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val wifiState = when {
            wifi == null -> ProviderRuntimeState.HARDWARE_REQUIRED
            !wifiPermission -> ProviderRuntimeState.PERMISSION_REQUIRED
            !wifi.isWifiEnabled -> ProviderRuntimeState.DEGRADED
            else -> ProviderRuntimeState.INITIALIZED
        }
        register("android.wifi.scan", "Wi-Fi network discovery",
            when (wifiState) {
                ProviderRuntimeState.HARDWARE_REQUIRED -> "Android Wi-Fi service is unavailable."
                ProviderRuntimeState.PERMISSION_REQUIRED -> "Location and nearby Wi-Fi permissions are required for network discovery."
                ProviderRuntimeState.DEGRADED -> "Wi-Fi is switched off; cached scan results may still be available."
                else -> "Native Wi-Fi scan results are routed into WorldEvidenceIngestion."
            }, wifiState, setOf(WorldChannel.WIFI), "net.", "wifi.")
        register("android.network.sessions", "TCP / HTTP / WebSocket sessions",
            "Persistent network sockets and remote WebSocket sessions are tracked independently from Wi-Fi scan discovery. A session is CONNECTED only while its transport owns a live native handle.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.TCP_UDP), "net.", "intel.intercept.connect-remote-kiwisdr")
        register("android.mdns.nsd", "mDNS / DNS-SD discovery",
            "Android NSD discovery is started with the shared device-discovery session and its resolved services enter the same encounter registry.",
            ProviderRuntimeState.INITIALIZED,
            setOf(WorldChannel.MDNS_NSD), "net.", "nsd.")

        val usbManager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
        val usbState = when {
            usbManager == null -> ProviderRuntimeState.HARDWARE_REQUIRED
            usb.isConnected -> ProviderRuntimeState.CONNECTED
            usbManager.deviceList.isEmpty() -> ProviderRuntimeState.HARDWARE_REQUIRED
            else -> ProviderRuntimeState.INITIALIZED
        }
        register("android.usb.host", "Universal USB host / device interfaces",
            when (usbState) {
                ProviderRuntimeState.CONNECTED -> "A USB serial session is active. Generic USB host interfaces remain independently permission-gated."
                ProviderRuntimeState.HARDWARE_REQUIRED -> "No USB device is attached. Android USB host mode and a compatible OTG/data connection are required."
                else -> "All attached USB devices and interface/endpoint descriptors are enumerated. Serial drivers and generic interface transports remain distinct; protocol adapters determine device-specific communication."
            }, usbState, setOf(WorldChannel.USB, WorldChannel.UART), "usb.")

        val nfc = NfcAdapter.getDefaultAdapter(appContext)
        val nfcState = when {
            nfc == null -> ProviderRuntimeState.HARDWARE_REQUIRED
            !nfc.isEnabled -> ProviderRuntimeState.DEGRADED
            else -> ProviderRuntimeState.INITIALIZED
        }
        register("android.nfc.reader", "NFC reader",
            when (nfcState) {
                ProviderRuntimeState.HARDWARE_REQUIRED -> "This phone has no NFC reader."
                ProviderRuntimeState.DEGRADED -> "NFC hardware is present but NFC is switched off."
                else -> "Reader mode is enabled with Activity resume; a physical tag is required for observations."
            }, nfcState, setOf(WorldChannel.NFC), "nfc.")

        register("android.nfc.card-emulation", "NFC host card emulation",
            when (nfcState) {
                ProviderRuntimeState.HARDWARE_REQUIRED -> "This phone has no NFC controller for host card emulation."
                ProviderRuntimeState.DEGRADED -> "NFC is switched off; host card emulation cannot receive reader APDUs."
                else -> "Android HostApduService is registered. Reader interactions are recorded only when actual APDUs arrive."
            }, nfcState, setOf(WorldChannel.NFC), "nfc.emulation")

        val accessibilityEnabled = GhostTapAccessibilityService.isEnabled(appContext)
        val accessibilityState = when {
            !accessibilityEnabled -> ProviderRuntimeState.PERMISSION_REQUIRED
            GhostTapAccessibilityService.instance != null -> ProviderRuntimeState.CONNECTED
            else -> ProviderRuntimeState.INITIALIZED
        }
        register("android.accessibility.screen-control", "Android accessibility screen control",
            when (accessibilityState) {
                ProviderRuntimeState.PERMISSION_REQUIRED -> "Enable Ghost Tap Accessibility Service in Android Settings to use screen inspection and see-and-tap actions."
                ProviderRuntimeState.CONNECTED -> "Ghost Tap Accessibility Service is connected and can execute authorized screen actions."
                else -> "Accessibility service is enabled in Settings and will bind with the Android accessibility lifecycle."
            }, accessibilityState, setOf(WorldChannel.ANDROID_API), "visual.see_and_tap")

        val infraredState = if (termux.termuxInstalled && termux.hasRunPermission)
            ProviderRuntimeState.INITIALIZED else ProviderRuntimeState.DEGRADED
        register("android.infrared.consumer-ir", "Termux:API Consumer IR transmitter",
            if (infraredState == ProviderRuntimeState.DEGRADED)
                "Requires installed Termux with RUN_COMMAND permission; physical IR emitter and supported carrier range are checked before each one-shot transmission."
            else
                "One-shot raw IR operation is registered. Physical Consumer IR emitter, supported frequency and Termux:API are checked before transmission; target response is not inferred.",
            infraredState, setOf(WorldChannel.INFRARED), "termux.infrared.")

        val sensors = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensorState = if (sensors?.getSensorList(Sensor.TYPE_ALL).isNullOrEmpty())
            ProviderRuntimeState.HARDWARE_REQUIRED else ProviderRuntimeState.INITIALIZED
        register("android.sensors", "Android motion and magnetic sensors",
            if (sensorState == ProviderRuntimeState.HARDWARE_REQUIRED) "No supported Android sensors were reported."
            else "Sensor listener is activated by the shared discovery session; samples enter the bounded world-evidence registry.",
            sensorState, setOf(WorldChannel.ANDROID_API), "sensor.")

        val audioState = if (granted(Manifest.permission.RECORD_AUDIO))
            ProviderRuntimeState.INITIALIZED else ProviderRuntimeState.PERMISSION_REQUIRED
        register("android.audio", "Microphone / acoustic observation",
            if (audioState == ProviderRuntimeState.PERMISSION_REQUIRED) "Microphone permission is required; no audio is captured without it."
            else "Audio monitor is activated by the shared discovery session and permission gate.",
            audioState, setOf(WorldChannel.AUDIO), "audio.")

        val cameraState = if (granted(Manifest.permission.CAMERA))
            ProviderRuntimeState.INITIALIZED else ProviderRuntimeState.PERMISSION_REQUIRED
        register("android.camera.visual", "Camera / visual intelligence",
            if (cameraState == ProviderRuntimeState.PERMISSION_REQUIRED) "Camera permission is required; capture remains user/task initiated."
            else "Camera analysis capability is registered; capture remains user/task initiated.",
            cameraState, setOf(WorldChannel.CAMERA), "visual.")

        register("android.visual.analysis", "Visual image analysis",
            "OCR, barcode and visual investigation results from camera or user-supplied images enter the shared world model; gallery analysis does not require camera permission.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.CAMERA, WorldChannel.FILE_IMPORT), "visual.analyze", "visual.gallery")

        val termuxState = when {
            !termux.termuxInstalled -> ProviderRuntimeState.DEGRADED
            !termux.hasRunPermission -> ProviderRuntimeState.PERMISSION_REQUIRED
            else -> ProviderRuntimeState.INITIALIZED
        }
        register("android.peer.termux", "Termux execution backend",
            termux.statusLine, termuxState, setOf(WorldChannel.OTHER), "termux.")
        val shizukuState = when {
            !shizuku.binderConnected -> ProviderRuntimeState.DEGRADED
            !shizuku.permissionGranted -> ProviderRuntimeState.PERMISSION_REQUIRED
            !shizuku.serviceConnected -> ProviderRuntimeState.INITIALIZED
            else -> ProviderRuntimeState.CONNECTED
        }
        register("android.peer.shizuku", "Shizuku / Sui authorized backend",
            shizuku.status, shizukuState, setOf(WorldChannel.ANDROID_API), "system.shizuku.")

        register("ghosttap.vnic.core", "VNIC cognition and world model",
            "VNIC uses the shared encounter registry, canonical capability projection, and existing persistent memory store.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.OTHER), "vnic.")
        register("ghosttap.esp32.classic.qemu", "Embedded Classic ESP32 / QEMU",
            "Embedded firmware runtime is a simulator for protocol testing; it is not physical ESP32 hardware or external RF.",
            ProviderRuntimeState.REGISTERED, setOf(WorldChannel.SIMULATOR), "vesp32.")
        register("ghosttap.esp32.c6.simulator", "Embedded ESP32-C6 simulator",
            "C6 runtime is packaged and starts for simulator tasks; it is not a physical radio adapter.",
            ProviderRuntimeState.REGISTERED, setOf(WorldChannel.SIMULATOR), "esp32c6.")

        // Existing reference providers are registered into the same source
        // lifecycle. They are invoked by relevant investigations, not spammed
        // with unrelated network requests at every app launch.
        val referenceProviders = listOf(
            Triple("reference.adsb", "ADS-B public aircraft feed", "intel.intercept.find-public-aircraft"),
            Triple("reference.kiwisdr", "Public KiwiSDR receiver directory", "intel.intercept.find-remote-kiwisdr"),
            Triple("reference.satnogs", "SatNOGS public satellite observations", "intel.intercept.lookup-satellite-transmitters"),
            Triple("reference.sigidwiki", "SigIDWiki signal references", "intel.intercept.identify-signal"),
            Triple("reference.space-weather", "NOAA space-weather feed", "intel.intercept.space-weather-briefing"),
            Triple("reference.tle", "Satellite TLE catalog", "intel.intercept.predict-satellite-passes")
        )
        referenceProviders.forEach { (id, label, prefix) ->
            register(id, label,
                "Registered reference provider. Invoked by relevant world investigations; returned material remains REFERENCE evidence.",
                ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.REPOSITORY), prefix)
        }
        // KiwiSDR uses one reference directory plus a maintained remote
        // WebSocket session manager; all of its operations belong to this
        // same provider lifecycle entry.
        ProviderRuntimeRegistry.register(
            id = "reference.kiwisdr",
            label = "Public KiwiSDR receiver and live remote session",
            detail = "Directory lookup and remote receiver sessions share one provider.",
            capabilityIds = caps(
                "intel.intercept.find-remote-kiwisdr",
                "intel.intercept.connect-remote-kiwisdr",
                "intel.intercept.tune-remote-kiwisdr",
                "intel.intercept.disconnect-remote-kiwisdr",
                "intel.intercept.remote-kiwisdr-status"
            ),
            worldChannels = setOf(WorldChannel.REPOSITORY, WorldChannel.HTTP_API)
        )
        register("reference.remote-id", "Remote ID receiver / parser",
            "Remote ID messages are ingested only when received from an actual supported adapter or supplied capture.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.OTHER), "intel.intercept.remote-id")
        register("reference.signal-parsers", "Offline signal identification and protocol parsers",
            "Offline parsers are available to relevant signal investigations; parser output remains a candidate/reference until verified.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.SUB_GHZ, WorldChannel.IEEE_802154), "intercept.signal.")
        register("reference.signal-guess", "Signal classification heuristics",
            "Frequency/modulation heuristics produce HYPOTHESIS candidates and never confirm a transmitter identity.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.USER_SUPPLIED), "intel.intercept.identify-signal")
        register("reference.evidence-correlation", "Cross-source evidence correlation",
            "Correlates existing encounter evidence into unconfirmed links; does not merge identities or upgrade evidence.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.OTHER), "intel.intercept.correlate-world-evidence")
        register("reference.orbit-prediction", "Satellite orbit and pass prediction",
            "Uses reference TLE data and orbital propagation to calculate predicted passes; predictions are not observations.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.REPOSITORY), "intel.intercept.predict-satellite-passes")
        register("reference.tscm-baseline", "Anonymous environment baseline",
            "Compares aggregate channel/protocol/frequency signatures using existing VNIC episodic memory.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.OTHER), "intel.intercept.tscm.")

        register("reference.signal-capture", "Flipper RAW Sub-GHz / IR analysis",
            "Imported files remain HYPOTHESIS evidence; live adapter captures retain their actual OBSERVED provenance.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.SUB_GHZ, WorldChannel.INFRARED), "intel.intercept.analyze-signal-capture")
        register("termux.flipperzeroemu", "FlipperZeroEmu / Unleashed virtual firmware",
            "Runs in Termux/PRoot/QEMU. Its GPIO, UART, IR, Sub-GHz, NFC and BLE results are simulated and never physical radio evidence.",
            if (termux.termuxInstalled && termux.hasRunPermission) ProviderRuntimeState.INITIALIZED
            else ProviderRuntimeState.DEGRADED,
            setOf(WorldChannel.SIMULATOR), "termux.flipperemu.")
        register("ghosttap.dynamic-capability", "Dynamic capability runtime",
            "Validated extensions execute through the existing capability and operation registries; registration remains approval-gated.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.OTHER), "intel.propose_capability")
        register("ghosttap.script-runtime", "Constrained script runtime",
            "Scripts use the existing constrained runtime and only call registered Ghost Tap capabilities.",
            ProviderRuntimeState.INITIALIZED, setOf(WorldChannel.OTHER), "intel.propose_script")
    }
}
