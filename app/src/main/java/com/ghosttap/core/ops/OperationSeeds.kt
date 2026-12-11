package com.ghosttap.core.ops

import com.ghosttap.core.OpResult

/**
 * Seed registrations (Package 0): the six existing function screens as
 * open-screen operations, so the "pick what you want to do" screen is
 * real on day one. Each operation only opens its screen — the screens
 * themselves are untouched. Area packages (1–7) register the rest.
 *
 * Registration is idempotent: calling this again keeps the same six
 * definitions. The plain-words titles here are NEW labels for the
 * entry screen; the six main-screen buttons keep their original
 * wording, and each description still names the original screen so
 * the user recognises where they are going.
 */
fun registerSeedOperations() {
    registerShizukuOperations()
    OperationRegistry.register(
        screenOperation(
            id = "screen.usb_uart",
            title = "Talk to a wired board",
            description = "Opens USB UART / ESP32 — talk to a board plugged into the phone by USB cable.",
            area = OperationArea.USB,
            route = "usb_uart"
        )
    )
    OperationRegistry.register(
        screenOperation(
            id = "screen.vesp32",
            title = "Use the practice board",
            description = "Opens VIRTUAL ESP32 — the pretend board, no real board needed.",
            area = OperationArea.USB,
            route = "vesp32"
        )
    )
    OperationRegistry.register(
        screenOperation(
            id = "screen.network_tools",
            title = "Check what's on my Wi-Fi",
            description = "Opens NETWORK TOOLS — find devices on your Wi-Fi and talk to them.",
            area = OperationArea.NETWORK,
            route = "network_tools"
        )
    )
    OperationRegistry.register(
        screenOperation(
            id = "screen.nfc_tools",
            title = "Read or write a tap card",
            description = "Opens NFC TOOLS — read, write, copy, and pretend to be tap cards.",
            area = OperationArea.NFC,
            route = "nfc_tools"
        )
    )
    OperationRegistry.register(
        screenOperation(
            id = "screen.visual_intel",
            title = "Point the camera at something",
            description = "Opens VISUAL INTEL — read words and barcodes from boards, chips, labels, and devices.",
            area = OperationArea.VISUAL,
            route = "visual_intel"
        )
    )
    OperationRegistry.register(
        screenOperation(
            id = "screen.investigations",
            title = "Look into something",
            description = "Opens INVESTIGATIONS — step-by-step checks of things Ghost Tap found.",
            area = OperationArea.INVESTIGATIONS,
            route = "investigations"
        )
    )
    registerNativeAndroidOperations()
}

/**
 * One screen-first operation: no prerequisites, no preparation — the
 * execution opens the route through the shared context, and the
 * verification is the default one (the navigation call returned
 * without failing). Opening a screen changes nothing on any device,
 * so this is READ risk and not hardware-verified.
 */
private fun screenOperation(
    id: String,
    title: String,
    description: String,
    area: OperationArea,
    route: String
): Operation = Operation(
    id = id,
    title = title,
    description = description,
    area = area,
    execute = { context ->
        context.navigate(route)
        OpResult(true, "Opened $title.", route)
    },
    riskLevel = "READ",
    verified = false,
    route = route
)


/** Publish real Shizuku read-only tools into the shared operation picker. */
private fun registerShizukuOperations() {
    val tools = listOf(
        "identity" to "Check Android execution identity",
        "device" to "Read Android device information",
        "third_party_apps" to "List installed applications",
        "battery" to "Inspect battery state",
        "wifi_state" to "Inspect Wi-Fi state",
        "processes" to "Inspect running processes",
        "storage" to "Inspect device storage",
        "memory" to "Inspect system memory",
        "network_interfaces" to "Inspect network interfaces",
        "app_permissions" to "Inspect app permission declarations",
        "bluetooth_state" to "Inspect Bluetooth service state",
        "connectivity" to "Inspect connectivity and network routing",
        "wifi_detail" to "Inspect detailed Wi-Fi service state",
        "location" to "Inspect location service state",
        "sensors" to "Inspect registered sensors and sensor service",
        "usb" to "Inspect USB host and device state",
        "power" to "Inspect power-management state",
        "thermal" to "Inspect thermal status",
        "activity_services" to "Inspect Android services",
        "activity_processes" to "Inspect Android activity processes",
        "packages_all" to "Inventory installed packages",
        "package_features" to "Inventory device hardware and software features",
        "package_libraries" to "Inventory shared system libraries",
        "jobs" to "Inspect scheduled system jobs",
        "alarms" to "Inspect scheduled alarms",
        "notifications" to "Inspect notification service state",
        "device_idle" to "Inspect Doze and device-idle state",
        "netstats" to "Inspect network statistics",
        "mounts" to "Inspect mounted filesystems",
        "kernel" to "Read kernel and OS information",
        "properties" to "Read Android system properties",
        "selinux" to "Check SELinux enforcement state"
    )
    tools.forEach { (commandId, title) ->
        OperationRegistry.register(
            Operation(
                id = "system.shizuku.$commandId",
                title = title,
                description = "Runs a fixed read-only Android system inspection through Shizuku/Sui and returns its actual output.",
                area = OperationArea.SYSTEM,
                execute = { context ->
                    val backend = context.shizuku
                    if (backend == null) {
                        OpResult(false, "Shizuku/Sui backend is not attached to this session.")
                    } else {
                        backend.runReadOnlyDiagnostic(commandId)
                    }
                },
                riskLevel = "READ",
                verified = false,
                sourceMethods = listOf("ShizukuViewModel.runReadOnlyDiagnostic")
            )
        )
    }

    OperationRegistry.register(
        Operation(
            id = "system.shizuku.run-shell-command",
            title = "Run an Android shell command",
            description = "Executes the exact command supplied by the user through the Shizuku/Sui identity already authorized by Android and returns the real output and exit status.",
            area = OperationArea.SYSTEM,
            prerequisites = listOf("Shizuku/Sui must be running and Ghost Tap must have its permission."),
            inputs = listOf("command"),
            execute = { context ->
                val command = context.pendingArgs["command"]?.trim().orEmpty()
                if (command.isBlank()) {
                    OpResult(false, "No shell command was supplied.")
                } else {
                    val backend = context.shizuku
                    if (backend == null) OpResult(false, "Shizuku/Sui backend is not attached to this session.")
                    else backend.runShellCommand(command)
                }
            },
            riskLevel = "WRITE",
            verified = false,
            sourceMethods = listOf("ShizukuViewModel.runShellCommand")
        )
    )
}


/**
 * Native Android read-only diagnostics. These use Android framework APIs
 * directly; they do not require Termux, Shizuku, root, or a companion app.
 * Results describe the app-visible state only (not privileged kernel data).
 */
private fun registerNativeAndroidOperations() {
    OperationRegistry.register(
        Operation(
            id = "native.android.device-summary",
            title = "Read phone and Android details",
            description = "Reads the phone model, manufacturer, Android release, SDK level, and app package directly through Android.",
            area = OperationArea.SYSTEM,
            execute = { context ->
                val app = context.appContext
                    ?: return@Operation OpResult(false, "Android app context is unavailable.")
                val evidence = listOf(
                    "Manufacturer: ${android.os.Build.MANUFACTURER}",
                    "Model: ${android.os.Build.MODEL}",
                    "Device: ${android.os.Build.DEVICE}",
                    "Android: ${android.os.Build.VERSION.RELEASE}",
                    "SDK: ${android.os.Build.VERSION.SDK_INT}",
                    "Package: ${app.packageName}"
                ).joinToString("\\n")
                OpResult(true, "Ghost Tap read the device identity using native Android APIs.", evidence)
            },
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf("android.os.Build", "Context.packageName")
        )
    )

    OperationRegistry.register(
        Operation(
            id = "native.android.storage",
            title = "Check available phone storage",
            description = "Reads the app-visible data volume's total and available storage using Android's native filesystem statistics.",
            area = OperationArea.SYSTEM,
            execute = { context ->
                val app = context.appContext
                    ?: return@Operation OpResult(false, "Android app context is unavailable.")
                try {
                    val stats = android.os.StatFs(app.filesDir.absolutePath)
                    val total = stats.totalBytes
                    val free = stats.availableBytes
                    val used = (total - free).coerceAtLeast(0L)
                    fun gib(value: Long) = "%.2f GiB".format(java.util.Locale.US, value / (1024.0 * 1024.0 * 1024.0))
                    OpResult(
                        true,
                        "Ghost Tap read storage statistics for its app data volume.",
                        "Total: ${gib(total)}\\nAvailable: ${gib(free)}\\nUsed: ${gib(used)}"
                    )
                } catch (e: Exception) {
                    OpResult(false, "Android could not read storage statistics: ${e.message ?: e.javaClass.simpleName}")
                }
            },
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf("android.os.StatFs")
        )
    )

    OperationRegistry.register(
        Operation(
            id = "native.android.battery",
            title = "Read battery status",
            description = "Reads the Android battery status broadcast and reports charge level, charging state, and health when available.",
            area = OperationArea.SYSTEM,
            execute = { context ->
                val app = context.appContext
                    ?: return@Operation OpResult(false, "Android app context is unavailable.")
                try {
                    val intent = app.registerReceiver(
                        null,
                        android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)
                    ) ?: return@Operation OpResult(false, "Android did not provide a battery status snapshot.")
                    val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
                    val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
                    val status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
                    val health = intent.getIntExtra(android.os.BatteryManager.EXTRA_HEALTH, -1)
                    val charging = when (status) {
                        android.os.BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
                        android.os.BatteryManager.BATTERY_STATUS_FULL -> "full"
                        android.os.BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
                        android.os.BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not charging"
                        else -> "unknown"
                    }
                    val healthText = when (health) {
                        android.os.BatteryManager.BATTERY_HEALTH_GOOD -> "good"
                        android.os.BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
                        android.os.BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
                        android.os.BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over-voltage"
                        android.os.BatteryManager.BATTERY_HEALTH_COLD -> "cold"
                        else -> "unknown"
                    }
                    OpResult(
                        true,
                        "Ghost Tap read the current Android battery snapshot.",
                        "Charge: ${if (percent >= 0) "$percent%" else "unavailable"}\\nState: $charging\\nHealth: $healthText"
                    )
                } catch (e: Exception) {
                    OpResult(false, "Android could not provide battery status: ${e.message ?: e.javaClass.simpleName}")
                }
            },
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf("BatteryManager", "ACTION_BATTERY_CHANGED")
        )
    )

    OperationRegistry.register(
        Operation(
            id = "native.android.network-state",
            title = "Check the active network connection",
            description = "Reads Android's active network and validated/internet capability flags without scanning or changing the network.",
            area = OperationArea.NETWORK,
            execute = { context ->
                val app = context.appContext
                    ?: return@Operation OpResult(false, "Android app context is unavailable.")
                try {
                    val manager = app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                        as? android.net.ConnectivityManager
                        ?: return@Operation OpResult(false, "Android connectivity service is unavailable.")
                    val active = manager.activeNetwork
                        ?: return@Operation OpResult(true, "Android reports no active network.", "active_network=none")
                    val caps = manager.getNetworkCapabilities(active)
                        ?: return@Operation OpResult(true, "Android has an active network, but its capabilities are unavailable.", "active_network=present")
                    val transports = buildList {
                        if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) add("Wi-Fi")
                        if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) add("cellular")
                        if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) add("Ethernet")
                        if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_BLUETOOTH)) add("Bluetooth")
                        if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
                    }
                    val validated = caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    val internet = caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    OpResult(
                        true,
                        "Ghost Tap read the active network state through Android's ConnectivityManager.",
                        "Transport: ${transports.joinToString().ifBlank { "other/unknown" }}\\nInternet capability: $internet\\nValidated internet: $validated"
                    )
                } catch (e: Exception) {
                    OpResult(false, "Android could not read network state: ${e.message ?: e.javaClass.simpleName}")
                }
            },
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf("ConnectivityManager.activeNetwork", "NetworkCapabilities")
        )
    )
}
