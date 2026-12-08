package com.ghosttap.core.connection

import android.content.Context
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
        ).also { sessions[id] = it; onChanged(it) }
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
        onChanged(restored)
    }

    fun get(id: String): ConnectionSnapshot? = sessions[id]
    fun all(): List<ConnectionSnapshot> = sessions.values.sortedByDescending { it.lastStateChangeAtMs }

    fun restoreRequired(id: String, transport: String, startedAtMs: Long, detail: String): ConnectionSnapshot {
        val t = now()
        return ConnectionSnapshot(id, transport, ConnectionState.RESTORE_REQUIRED, startedAtMs, t, detail = detail)
            .also { sessions[id] = it; nativeHandles.remove(id); onChanged(it) }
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
                    onChanged(next)
                }
                return next
            }
        }
    }
}
