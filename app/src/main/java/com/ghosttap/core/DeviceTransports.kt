package com.ghosttap.core

/**
 * Pluggable hardware/software transport contract. Implementations own the
 * platform API and physical I/O. Protocol parsers remain transport-agnostic.
 */
enum class DeviceTransportKind {
    ANDROID_NFC, ANDROID_BLE, ANDROID_WIFI, ANDROID_USB_HOST,
    TERMUX, ESP32_BRIDGE, USB_SERIAL, USB_HID, EXTERNAL_RF, EXTERNAL_IR,
    EXTERNAL_RFID, EXTERNAL_BUS, NETWORK_SOCKET, IMPORTED_FILE, UNKNOWN
}

data class TransportDescriptor(
    val id: String,
    val title: String,
    val kind: DeviceTransportKind,
    val supportedDomains: Set<String>,
    val requiredHardware: Set<String> = emptySet(),
    val supportedActions: Set<String> = emptySet(),
    val evidence: CapabilityEvidenceLevel = CapabilityEvidenceLevel.UNVERIFIED,
    val requiresUserPermission: Boolean = true
) {
    init {
        require(id.isNotBlank())
        require(title.isNotBlank())
        require(supportedDomains.isNotEmpty())
        require(supportedDomains.none { it.isBlank() })
    }
}

data class TransportTarget(
    val id: String,
    val displayName: String,
    val address: String? = null,
    val metadata: Map<String, String> = emptyMap()
) {
    init {
        require(id.isNotBlank())
        require(displayName.isNotBlank())
    }
}

data class TransportProbeResult(
    val available: Boolean,
    val detail: String,
    val targets: List<TransportTarget> = emptyList(),
    val evidence: CapabilityEvidenceLevel = CapabilityEvidenceLevel.UNVERIFIED
) {
    init { require(detail.isNotBlank()) }
}

interface DeviceTransport {
    val descriptor: TransportDescriptor
    suspend fun probe(): TransportProbeResult
    suspend fun connect(target: TransportTarget): TransportConnectionResult
    suspend fun disconnect(sessionId: String): Boolean
}

/** Opaque connection handle returned only after the transport confirms open. */
data class TransportConnectionResult(
    val connected: Boolean,
    val sessionId: String?,
    val target: TransportTarget,
    val detail: String
) {
    init {
        require(detail.isNotBlank())
        require(connected == (sessionId != null))
    }
}

class DeviceTransportRegistry(initial: Iterable<DeviceTransport> = emptyList()) {
    private val transports = linkedMapOf<String, DeviceTransport>()

    init { initial.forEach(::register) }

    @Synchronized
    fun register(transport: DeviceTransport) {
        val id = transport.descriptor.id
        require(id !in transports) { "Transport already registered: $id" }
        transports[id] = transport
    }

    @Synchronized
    fun unregister(id: String): Boolean = transports.remove(id) != null

    @Synchronized
    fun get(id: String): DeviceTransport? = transports[id]

    @Synchronized
    fun all(): List<DeviceTransport> = transports.values.toList()

    @Synchronized
    fun supportingDomain(domainId: String): List<DeviceTransport> =
        transports.values.filter { domainId in it.descriptor.supportedDomains }
}

enum class DeviceSessionState {
    UNAVAILABLE, DISCOVERED, CONNECTING, CONNECTED, DEGRADED, DISCONNECTING, DISCONNECTED, ERROR
}

/**
 * Pure state machine for truthful device-session reporting. A caller must
 * provide transport evidence for CONNECTED; a planned connection is not one.
 */
class DeviceSessionStateMachine(initial: DeviceSessionState = DeviceSessionState.UNAVAILABLE) {
    var state: DeviceSessionState = initial
        private set

    @Synchronized
    fun transition(next: DeviceSessionState) {
        require(next in allowed[state].orEmpty()) {
            "Invalid device-session transition: $state -> $next"
        }
        state = next
    }

    companion object {
        private val allowed = mapOf(
            DeviceSessionState.UNAVAILABLE to setOf(DeviceSessionState.DISCOVERED, DeviceSessionState.ERROR),
            DeviceSessionState.DISCOVERED to setOf(DeviceSessionState.CONNECTING, DeviceSessionState.UNAVAILABLE, DeviceSessionState.ERROR),
            DeviceSessionState.CONNECTING to setOf(DeviceSessionState.CONNECTED, DeviceSessionState.DISCOVERED, DeviceSessionState.ERROR),
            DeviceSessionState.CONNECTED to setOf(DeviceSessionState.DEGRADED, DeviceSessionState.DISCONNECTING, DeviceSessionState.ERROR),
            DeviceSessionState.DEGRADED to setOf(DeviceSessionState.CONNECTED, DeviceSessionState.DISCONNECTING, DeviceSessionState.ERROR),
            DeviceSessionState.DISCONNECTING to setOf(DeviceSessionState.DISCONNECTED, DeviceSessionState.ERROR),
            DeviceSessionState.DISCONNECTED to setOf(DeviceSessionState.DISCOVERED, DeviceSessionState.UNAVAILABLE),
            DeviceSessionState.ERROR to setOf(DeviceSessionState.DISCOVERED, DeviceSessionState.DISCONNECTED, DeviceSessionState.UNAVAILABLE)
        )
    }
}
