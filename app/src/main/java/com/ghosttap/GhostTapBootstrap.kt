package com.ghosttap

import android.content.Context
import com.ghosttap.core.TermuxPlanSelection
import com.ghosttap.core.engines.EngineRegistry
import com.ghosttap.core.engines.ShizukuEngine
import com.ghosttap.core.engines.TermuxEngine
import com.ghosttap.core.ops.OperationContext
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

    fun requireOperationContext(): OperationContext =
        checkNotNull(liveOperationContext) {
            "Ghost Tap bootstrap has not created its canonical operation context."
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
        OperationRegistry.all().size
    }
}
