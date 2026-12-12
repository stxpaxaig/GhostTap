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
