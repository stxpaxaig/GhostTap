package com.ghosttap.core.connection

import android.content.Context
import com.ghosttap.core.vnic.EvidenceProvenance
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.WorldEvidenceIngestion
import com.ghosttap.core.vnic.ProviderRuntimeRegistry
import com.ghosttap.core.vnic.ProviderRuntimeState
import java.util.concurrent.ConcurrentHashMap

/** Live connection inventory. A session is live only while its transport owns a usable native handle. */
enum class ConnectionState {
    CONNECTING, CONNECTED, DEGRADED, RECONNECTING, DISCONNECTED, CLOSED, RESTORE_REQUIRED
}

data class ConnectionSnapshot(
    val id: String,
    val transport: String,
    val state: ConnectionState,
    val startedAtMs: Long,
    val lastStateChangeAtMs: Long,
    val lastInboundAtMs: Long? = null,
    val lastOutboundAtMs: Long? = null,
    val lastHealthCheckAtMs: Long? = null,
    val reconnectAttempts: Int = 0,
    val subscriptions: Set<String> = emptySet(),
    val rememberedSubscriptions: Set<String> = emptySet(),
    val capabilities: Set<String> = emptySet(),
    val detail: String = ""
) {
}

/**
 * Shared lifecycle ledger for native transport owners (BLE GATT, RFCOMM,
 * network sockets, USB sessions, and future providers). It never fabricates
 * a handle or restores a historical session as live.
 */
class ConnectionEngine(
    private val now: () -> Long = System::currentTimeMillis,
    private val onChanged: (ConnectionSnapshot) -> Unit = {}
) {
    companion object {
        @Volatile private var sharedInstance: ConnectionEngine? = null

        /** One process-wide engine shared by every Ghost Tap transport provider. */
        fun shared(context: Context): ConnectionEngine =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: run {
                    val store = ConnectionSessionStore(context.applicationContext)
                    ConnectionEngine(onChanged = { store.save(it) }).also { engine ->
                        store.load().forEach(engine::restore)
                        sharedInstance = engine
                    }
                }
            }
    }

    private val sessions = ConcurrentHashMap<String, ConnectionSnapshot>()
    /** Strong references to the actual platform handles while the session is owned. */
    private val nativeHandles = ConcurrentHashMap<String, Any>()

    fun attachHandle(id: String, handle: Any) { nativeHandles[id] = handle }
    fun hasHandle(id: String): Boolean = nativeHandles.containsKey(id)
    fun handle(id: String): Any? = nativeHandles[id]
    fun <T : Any> handleAs(id: String): T? = nativeHandles[id] as? T
    fun releaseHandle(id: String) { nativeHandles.remove(id) }
    fun isLive(id: String): Boolean = sessions[id]?.state?.let { it == ConnectionState.CONNECTED || it == ConnectionState.DEGRADED } == true && hasHandle(id)

    fun begin(id: String, transport: String, detail: String = "Opening transport session"): ConnectionSnapshot {
        require(id.isNotBlank() && transport.isNotBlank())
        val t = now()
        val previous = sessions[id]
        return ConnectionSnapshot(
            id = id,
            transport = transport,
            state = ConnectionState.CONNECTING,
            startedAtMs = previous?.startedAtMs ?: t,
            lastStateChangeAtMs = t,
            lastInboundAtMs = previous?.lastInboundAtMs,
            lastOutboundAtMs = previous?.lastOutboundAtMs,
            lastHealthCheckAtMs = previous?.lastHealthCheckAtMs,
            reconnectAttempts = previous?.reconnectAttempts ?: 0,
            rememberedSubscriptions = previous?.rememberedSubscriptions.orEmpty(),
            capabilities = previous?.capabilities.orEmpty(),
            detail = detail
        ).also { sessions[id] = it; emit(it) }
    }

    fun connected(id: String, detail: String = "Native transport reports connected"): ConnectionSnapshot? =
        update(id) { it.copy(state = ConnectionState.CONNECTED, lastStateChangeAtMs = now(), detail = detail) }

    fun inbound(id: String): ConnectionSnapshot? = update(id) {
        it.copy(lastInboundAtMs = now(), state = ConnectionState.CONNECTED, lastStateChangeAtMs = now())
    }

    fun outbound(id: String): ConnectionSnapshot? = update(id) { it.copy(lastOutboundAtMs = now()) }

    fun healthCheck(id: String, healthy: Boolean, detail: String): ConnectionSnapshot? = update(id) {
        it.copy(
            state = if (healthy) ConnectionState.CONNECTED else ConnectionState.DEGRADED,
            lastHealthCheckAtMs = now(), lastStateChangeAtMs = now(), detail = detail
        )
    }

    fun reconnecting(id: String, detail: String): ConnectionSnapshot? = update(id) {
        it.copy(state = ConnectionState.RECONNECTING, reconnectAttempts = it.reconnectAttempts + 1,
            lastStateChangeAtMs = now(), detail = detail)
    }

    fun disconnected(id: String, detail: String): ConnectionSnapshot? = update(id) {
        it.copy(state = ConnectionState.DISCONNECTED, lastStateChangeAtMs = now(),
            detail = detail, subscriptions = emptySet())
    }
        .also { nativeHandles.remove(id) }

    fun closed(id: String, detail: String = "Session closed by Ghost Tap"): ConnectionSnapshot? = update(id) {
        it.copy(state = ConnectionState.CLOSED, lastStateChangeAtMs = now(),
            detail = detail, subscriptions = emptySet())
    }
        .also { nativeHandles.remove(id) }

    fun setCapabilities(id: String, capabilities: Set<String>): ConnectionSnapshot? =
        update(id) { it.copy(capabilities = capabilities.toSet()) }

    fun subscriptionResult(id: String, channel: String, enabled: Boolean, confirmedByTransport: Boolean): ConnectionSnapshot? {
        if (!confirmedByTransport) return update(id) {
            it.copy(detail = "Subscription request pending transport confirmation: " + channel)
        }
        return update(id) {
            val next = if (enabled) it.subscriptions + channel else it.subscriptions - channel
            val remembered = if (enabled) it.rememberedSubscriptions + channel else it.rememberedSubscriptions - channel
            it.copy(
                subscriptions = next,
                rememberedSubscriptions = remembered,
                detail = "Transport confirmed subscription state: " + channel
            )
        }
    }

    /** Restore metadata as offline history; no native handle is restored. */
    fun restore(snapshot: ConnectionSnapshot) {
        val needsReconnect = snapshot.state in setOf(
            ConnectionState.CONNECTING, ConnectionState.CONNECTED,
            ConnectionState.DEGRADED, ConnectionState.RECONNECTING,
            ConnectionState.RESTORE_REQUIRED
        )
        val restored = snapshot.copy(
            state = if (needsReconnect) ConnectionState.RESTORE_REQUIRED else snapshot.state,
            lastStateChangeAtMs = now(),
            subscriptions = emptySet(),
            detail = if (needsReconnect)
                "Previous process ended; native handle is gone. Reconnect and verify before use."
            else "Last known state before process exit: " + snapshot.state.name
        )
        sessions[restored.id] = restored
        nativeHandles.remove(restored.id)
        emit(restored)
    }

    fun get(id: String): ConnectionSnapshot? = sessions[id]
    fun all(): List<ConnectionSnapshot> = sessions.values.sortedByDescending { it.lastStateChangeAtMs }

    fun restoreRequired(id: String, transport: String, startedAtMs: Long, detail: String): ConnectionSnapshot {
        val t = now()
        return ConnectionSnapshot(id, transport, ConnectionState.RESTORE_REQUIRED, startedAtMs, t, detail = detail)
            .also { sessions[id] = it; nativeHandles.remove(id); emit(it) }
    }

    /**
     * Connection lifecycle changes enter the same world model used by radio,
     * network, USB, research and operation evidence. CONNECTED is only emitted
     * when the transport owner has attached a live native handle.
     */
    private fun emit(snapshot: ConnectionSnapshot) {
        onChanged(snapshot)
        runCatching {
            val transport = snapshot.transport.uppercase()
            val providerId = when {
                transport.contains("KIWISDR") -> "reference.kiwisdr"
                transport.contains("BLE") -> "android.bluetooth.ble"
                transport.contains("BLUETOOTH") || transport.contains("RFCOMM") -> "android.bluetooth.classic"
                transport.contains("USB") || transport.contains("SERIAL") -> "android.usb.serial"
                transport.contains("TCP") || transport.contains("NETWORK") ||
                    transport.contains("HTTP") || transport.contains("WEBSOCKET") -> "android.network.sessions"
                else -> null
            }
            if (providerId != null && ProviderRuntimeRegistry.get(providerId) != null) {
                val live = snapshot.state == ConnectionState.CONNECTED && hasHandle(snapshot.id)
                val nextState = when {
                    live -> ProviderRuntimeState.CONNECTED
                    snapshot.state in setOf(ConnectionState.CONNECTING, ConnectionState.RECONNECTING) ->
                        ProviderRuntimeState.DISCOVERING
                    snapshot.state in setOf(ConnectionState.DISCONNECTED, ConnectionState.CLOSED) ->
                        ProviderRuntimeState.INITIALIZED
                    snapshot.state == ConnectionState.DEGRADED -> ProviderRuntimeState.DEGRADED
                    else -> ProviderRuntimeState.INITIALIZED
                }
                ProviderRuntimeRegistry.transition(
                    providerId,
                    nextState,
                    if (live) "A native transport handle is live for session ${snapshot.id}."
                    else "${snapshot.transport} session ${snapshot.state.name}: ${snapshot.detail}"
                )
            }
            val remoteReference = transport.startsWith("REMOTE_")
            val (domain, channel) = when {
                transport.contains("KIWISDR") -> WorldDomain.RADIO to WorldChannel.HTTP_API
                transport.contains("BLE") -> WorldDomain.RADIO to WorldChannel.BLE
                transport.contains("BLUETOOTH") || transport.contains("RFCOMM") ->
                    WorldDomain.RADIO to WorldChannel.BLUETOOTH_CLASSIC
                transport.contains("USB") || transport.contains("SERIAL") ->
                    WorldDomain.EMBEDDED to WorldChannel.USB
                transport.contains("TCP") || transport.contains("HTTP") ||
                    transport.contains("WEBSOCKET") || transport.contains("NETWORK") ->
                    WorldDomain.NETWORK to WorldChannel.TCP_UDP
                transport.contains("NFC") -> WorldDomain.RADIO to WorldChannel.NFC
                else -> WorldDomain.OTHER to WorldChannel.OTHER
            }
            val liveHandle = hasHandle(snapshot.id)
            val grade = when {
                remoteReference -> WorldEvidenceGrade.REFERENCE
                snapshot.state == ConnectionState.CONNECTED && liveHandle -> WorldEvidenceGrade.CONNECTED
                else -> WorldEvidenceGrade.OBSERVED
            }
            WorldEvidenceIngestion.publish(
                targetId = snapshot.id,
                domain = domain,
                evidence = WorldEvidence(
                    channel = channel,
                    grade = grade,
                    sourceId = "connection.engine.${transport.lowercase()}",
                    summary = "Native ${snapshot.transport} session is ${snapshot.state.name}: ${snapshot.detail.ifBlank { "no additional transport detail" }}",
                    fingerprint = "${snapshot.transport}|${snapshot.state.name}|${snapshot.detail}".take(1200),
                    confidence = if (grade == WorldEvidenceGrade.CONNECTED) 0.95 else 0.8,
                    metadata = mapOf(
                        "connection.transport" to snapshot.transport,
                        "connection.state" to snapshot.state.name,
                        "connection.native_handle" to liveHandle.toString(),
                        "connection.last_inbound_ms" to (snapshot.lastInboundAtMs?.toString() ?: ""),
                        "connection.last_outbound_ms" to (snapshot.lastOutboundAtMs?.toString() ?: "")
                    )
                ),
                provenance = EvidenceProvenance(
                    sourceFamily = "connection.engine",
                    acquisition = "native-session-lifecycle",
                    sourceObservedAtMs = snapshot.lastStateChangeAtMs
                )
            )
        }
    }

    private inline fun update(id: String, transform: (ConnectionSnapshot) -> ConnectionSnapshot): ConnectionSnapshot? {
        while (true) {
            val old = sessions[id] ?: return null
            val next = transform(old)
            if (sessions.replace(id, old, next)) {
                // Persist durable capability/state changes, not every high-rate packet timestamp.
                if (old.state != next.state ||
                    old.transport != next.transport ||
                    old.reconnectAttempts != next.reconnectAttempts ||
                    old.subscriptions != next.subscriptions ||
                    old.rememberedSubscriptions != next.rememberedSubscriptions ||
                    old.capabilities != next.capabilities ||
                    (old.lastInboundAtMs ?: 0L) / 60_000L != (next.lastInboundAtMs ?: 0L) / 60_000L ||
                    (old.lastOutboundAtMs ?: 0L) / 60_000L != (next.lastOutboundAtMs ?: 0L) / 60_000L) {
                    emit(next)
                }
                return next
            }
        }
    }
}
