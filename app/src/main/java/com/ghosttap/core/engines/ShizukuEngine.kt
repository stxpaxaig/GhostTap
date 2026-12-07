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
            "Inspect app permission declarations"
        ) else emptyList()
}
