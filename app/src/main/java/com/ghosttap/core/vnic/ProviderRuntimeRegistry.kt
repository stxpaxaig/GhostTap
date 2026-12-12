package com.ghosttap.core.vnic

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Runtime-health projection for already-registered providers.
 *
 * This is deliberately not a capability registry: executable capabilities
 * remain exclusively in CapabilityRegistry. The ledger records whether each
 * existing source is registered, initialized, waiting on Android/user
 * prerequisites, actively discovering, connected, degraded, stopped or failed.
 */
enum class ProviderRuntimeState {
    REGISTERED,
    INITIALIZED,
    READY,
    PERMISSION_REQUIRED,
    HARDWARE_REQUIRED,
    DISCOVERING,
    CONNECTED,
    DEGRADED,
    STOPPED,
    FAILED
}

data class ProviderRuntimeRecord(
    val id: String,
    val label: String,
    val state: ProviderRuntimeState,
    val detail: String,
    val capabilityIds: Set<String> = emptySet(),
    val worldChannels: Set<WorldChannel> = emptySet(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

object ProviderRuntimeRegistry {
    private val records = ConcurrentHashMap<String, ProviderRuntimeRecord>()
    private val mutableSnapshot = MutableStateFlow<List<ProviderRuntimeRecord>>(emptyList())
    val snapshot: StateFlow<List<ProviderRuntimeRecord>> = mutableSnapshot.asStateFlow()

    @Synchronized
    fun register(
        id: String,
        label: String,
        detail: String,
        capabilityIds: Set<String> = emptySet(),
        worldChannels: Set<WorldChannel> = emptySet(),
        initialState: ProviderRuntimeState = ProviderRuntimeState.REGISTERED
    ): ProviderRuntimeRecord {
        require(id.matches(Regex("[a-z0-9._:-]{1,128}")))
        require(label.isNotBlank() && detail.isNotBlank())
        val previous = records[id]
        val next = ProviderRuntimeRecord(
            id = id,
            label = label,
            state = previous?.state ?: initialState,
            detail = previous?.detail ?: detail,
            capabilityIds = previous?.capabilityIds.orEmpty() + capabilityIds,
            worldChannels = previous?.worldChannels.orEmpty() + worldChannels
        )
        records[id] = next
        publish()
        return next
    }

    @Synchronized
    fun transition(
        id: String,
        state: ProviderRuntimeState,
        detail: String,
        capabilityIds: Set<String> = emptySet()
    ): ProviderRuntimeRecord {
        require(detail.isNotBlank())
        val previous = records[id] ?: error("Provider '$id' has not been registered.")
        val next = previous.copy(
            state = state,
            detail = detail.take(1000),
            capabilityIds = previous.capabilityIds + capabilityIds,
            updatedAtMs = System.currentTimeMillis()
        )
        records[id] = next
        publish()
        return next
    }

    /**
     * Evidence providers update their lifecycle automatically at the shared
     * ingestion boundary. This avoids per-provider status wrappers and ensures
     * every existing adapter/reference source reports its real last activity.
     */
    fun noteEvidence(
        sourceFamily: String,
        grade: WorldEvidenceGrade,
        summary: String,
        sourceId: String? = null,
        metadata: Map<String, String> = emptyMap()
    ) {
        val source = sourceFamily.lowercase()
        val evidenceSource = sourceId.orEmpty().lowercase()
        val providerId = when {
            evidenceSource.contains("termux.flipperemu.") -> "termux.flipperzeroemu"
            evidenceSource.contains("termux.infrared.transmit-raw") -> "android.infrared.consumer-ir"
            evidenceSource.contains("nfc.emulation") -> "android.nfc.card-emulation"
            evidenceSource.contains("visual.see_and_tap") -> "android.accessibility.screen-control"
            evidenceSource.contains("visual.capture") || evidenceSource.contains("visual.analyze") -> "android.visual.analysis"
            evidenceSource.contains("vesp32.") -> "ghosttap.esp32.classic.qemu"
            evidenceSource.contains("esp32c6.") -> "ghosttap.esp32.c6.simulator"
            evidenceSource.contains("correlate-world-evidence") -> "reference.evidence-correlation"
            evidenceSource.contains("predict-satellite-passes") -> "reference.orbit-prediction"
            evidenceSource.contains("identify-signal") -> "reference.signal-guess"
            evidenceSource.contains("propose_capability") -> "ghosttap.dynamic-capability"
            evidenceSource.contains("propose_script") -> "ghosttap.script-runtime"
            source.contains("sgp4-prediction") -> "reference.orbit-prediction"
            source.startsWith("adsb.lol") -> "reference.adsb"
            source.contains("remote-kiwisdr") || source.contains("kiwisdr") -> "reference.kiwisdr"
            source.startsWith("satnogs.") -> "reference.satnogs"
            source.startsWith("sigidwiki.") -> "reference.sigidwiki"
            source.contains("space-weather") -> "reference.space-weather"
            source.contains("celestrak.tle") || source.contains("tle.sg") -> "reference.tle"
            source.contains("remote-id") -> "reference.remote-id"
            source.contains("signal-guess") -> "reference.signal-guess"
            source.contains("signal-analysis") -> "reference.signal-capture"
            source.contains("tscm.baseline") -> "reference.tscm-baseline"
            source.startsWith("android.nfc.card-emulation") -> "android.nfc.card-emulation"
            source.startsWith("android.accessibility") -> "android.accessibility.screen-control"
            source.startsWith("ghosttap.investigation.visual") -> "android.visual.analysis"
            source.startsWith("ghosttap.investigation.ble") -> "android.bluetooth.ble"
            source.startsWith("ghosttap.investigation.usb") -> "android.usb.serial"
            source.startsWith("ghosttap.investigation.nfc") -> "android.nfc.reader"
            source.startsWith("ghosttap.investigation.network") -> "android.wifi.scan"
            source.startsWith("ghosttap.investigation.virtual_esp32") -> "ghosttap.esp32.classic.qemu"
            source.startsWith("android-native.wifi") -> "android.wifi.scan"
            source.startsWith("android.discovery.ble") || source.startsWith("android.connection.ble") ->
                "android.bluetooth.ble"
            source.startsWith("android.discovery.bluetooth_classic") ||
                source.startsWith("android.connection.bluetooth_classic") ->
                "android.bluetooth.classic"
            source.startsWith("android.discovery.mdns_nsd") ||
                source.startsWith("android.connection.mdns_nsd") -> "android.mdns.nsd"
            source.startsWith("android.discovery.usb") || source.startsWith("android.connection.usb") ->
                "android.usb.serial"
            source.startsWith("android.discovery.nfc") || source.startsWith("android.connection.nfc") ->
                "android.nfc.reader"
            source.startsWith("android.discovery.android_api") -> "android.sensors"
            source.startsWith("embedded.esp32c6") -> "ghosttap.esp32.c6.simulator"
            else -> null
        } ?: return
        if (get(providerId) == null) return
        val executionResult = metadata["execution.result"]
        val state = when {
            executionResult == "failed" -> ProviderRuntimeState.DEGRADED
            executionResult == "needs-user-action" || executionResult == "needs-user-choice" ->
                ProviderRuntimeState.INITIALIZED
            executionResult == "done" || executionResult == "returned" -> ProviderRuntimeState.READY
            grade == WorldEvidenceGrade.CONNECTED -> ProviderRuntimeState.CONNECTED
            else -> ProviderRuntimeState.READY
        }
        val existing = get(providerId) ?: return
        // Avoid turning high-rate sensor/packet evidence into a high-rate
        // provider-status stream. Only meaningful lifecycle transitions emit.
        if (existing.state == ProviderRuntimeState.CONNECTED && state != ProviderRuntimeState.CONNECTED) return
        if (existing.state == state) return
        runCatching {
            transition(providerId, state, "Latest evidence [${grade.name}] from $sourceFamily: ${summary.take(700)}")
        }
    }

    fun get(id: String): ProviderRuntimeRecord? = records[id]

    fun all(): List<ProviderRuntimeRecord> =
        records.values.sortedBy { it.id }

    @Synchronized
    fun clearForTests() {
        records.clear()
        publish()
    }

    private fun publish() {
        mutableSnapshot.value = all()
    }
}
