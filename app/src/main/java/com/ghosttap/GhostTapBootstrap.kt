package com.ghosttap

import com.ghosttap.core.TermuxPlanSelection
import com.ghosttap.core.engines.EngineRegistry
import com.ghosttap.core.engines.ShizukuEngine
import com.ghosttap.core.engines.TermuxEngine
import com.ghosttap.core.ops.OperationRegistry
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

/**
 * Owns process-start registration for Ghost Tap's existing operation catalog
 * and execution peers. This does not create a second registry or executor:
 * every operation is still published to OperationRegistry and then bridged
 * into the canonical CapabilityRegistry using the live OperationContext.
 *
 * UI composition is not the authority for whether Ghost Tap's capabilities
 * have been registered. The Activity calls this before rendering the app.
 */
object GhostTapBootstrap {
    private val lock = Any()
    @Volatile private var initialized = false

    /**
     * Register every existing operation area once and wire the existing
     * Termux/Shizuku peers. Safe to call again after Activity recreation.
     */
    fun initialize(
        termux: TermuxViewModel,
        shizuku: ShizukuViewModel,
        network: NetworkToolsViewModel
    ): Int = synchronized(lock) {
        if (!initialized) {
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
            initialized = true
        }

        // Keep these bindings fresh even if Activity/ViewModels are recreated.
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
        OperationRegistry.all().size
    }
}
