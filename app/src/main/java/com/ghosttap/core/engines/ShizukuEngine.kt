package com.ghosttap.core.engines

import com.ghosttap.ShizukuViewModel
import com.ghosttap.core.OpResult

/**
 * Shizuku/Sui as an optional Android system execution backend.
 * It is independent of Termux and is available only after the user grants
 * Ghost Tap access and the dedicated UserService has connected.
 */
class ShizukuEngine(private val viewModel: ShizukuViewModel) : Engine {
    override val descriptor = EngineDescriptor(
        id = "shizuku",
        name = "Shizuku / Sui",
        detail = "User-authorized Android shell/root execution through Shizuku's official UserService API.",
        version = "13.1.5"
    )

    override fun isInstalled(): Boolean = viewModel.managerInstalled || viewModel.binderConnected

    override suspend fun healthCheck(): OpResult = viewModel.healthCheck()

    override fun capabilityTitles(): List<String> =
        if (viewModel.serviceConnected) listOf(
            "Check execution identity",
            "Read device information",
            "List user-installed apps",
            "Read battery state",
            "Read Wi-Fi state",
            "Inspect running processes",
            "Inspect device storage",
            "Inspect system memory",
            "Inspect network interfaces",
            "Inspect app permission declarations",
            "Inspect Bluetooth service state",
            "Inspect connectivity and network routing",
            "Inspect detailed Wi-Fi service state",
            "Inspect location service state",
            "Inspect registered sensors and sensor service",
            "Inspect USB host and device state",
            "Inspect power-management state",
            "Inspect thermal status",
            "Inspect Android services",
            "Inspect Android activity processes",
            "Inventory installed packages",
            "Inventory device hardware and software features",
            "Inventory shared system libraries",
            "Inspect scheduled system jobs",
            "Inspect scheduled alarms",
            "Inspect notification service state",
            "Inspect Doze and device-idle state",
            "Inspect network statistics",
            "Inspect mounted filesystems",
            "Read kernel and OS information",
            "Read Android system properties",
            "Check SELinux enforcement state",
            "Run an authorized Android shell command"
        ) else emptyList()
}
