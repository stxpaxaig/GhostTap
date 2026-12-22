package com.ghosttap.termuxhost

import com.ghosttap.core.vnic.VnicExecutionOutcome
import com.ghosttap.core.vnic.VnicExecutionState
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Authenticated Android-provider RPC rendezvous.
 *
 * The Termux process owns request correlation and deadlines. Android owns and
 * executes its native handles, then returns typed results. No Android object
 * or permission is represented as a Termux-owned resource.
 */
class AndroidProviderBridge(
    private val sessionTtlMs: Long = 20_000L,
    private val defaultRequestTimeoutMs: Long = 30_000L
) {
    data class Request(
        val sessionId: String,
        val requestId: String,
        val providerId: String,
        val capabilityId: String,
        val arguments: Map<String, String>,
        val createdAtMs: Long,
        val deadlineAtMs: Long
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("sessionId", sessionId)
            .put("requestId", requestId)
            .put("providerId", providerId)
            .put("capabilityId", capabilityId)
            .put("arguments", JSONObject(arguments))
            .put("createdAtMs", createdAtMs)
            .put("deadlineAtMs", deadlineAtMs)
    }

    private data class Session(
        val id: String,
        val providers: Set<String>,
        @Volatile var lastHeartbeatMs: Long
    )

    private val lock = Any()
    private val pending = ConcurrentHashMap<String, CompletableFuture<VnicExecutionOutcome>>()
    private val queue = LinkedBlockingQueue<Request>()
    @Volatile private var session: Session? = null
    private val sequence = AtomicLong()

    fun attach(sessionId: String, providers: Set<String>): JSONObject {
        require(sessionId.isNotBlank()) { "sessionId is required." }
        require(providers.isNotEmpty()) { "At least one Android provider is required." }
        synchronized(lock) {
            val previous = session
            if (previous != null && previous.id != sessionId) {
                val disconnected = VnicExecutionOutcome(
                    VnicExecutionState.FAILED,
                    "Android provider session was replaced before the request completed."
                )
                pending.values.forEach { it.complete(disconnected) }
                pending.clear()
                queue.clear()
            }
            session = Session(sessionId, providers, System.currentTimeMillis())
        }
        return status()
    }

    fun heartbeat(sessionId: String): Boolean {
        val current = session ?: return false
        if (current.id != sessionId) return false
        current.lastHeartbeatMs = System.currentTimeMillis()
        return true
    }

    fun isAttached(): Boolean {
        val current = session ?: return false
        return current.lastHeartbeatMs + sessionTtlMs > System.currentTimeMillis()
    }

    fun status(): JSONObject {
        val current = session
        val attached = current != null &&
            current.lastHeartbeatMs + sessionTtlMs > System.currentTimeMillis()
        return JSONObject()
            .put("state", if (attached) "CONNECTED" else "DISCONNECTED")
            .put("sessionId", if (attached) current!!.id else JSONObject.NULL)
            .put("providers", JSONArray(if (attached) current!!.providers.toList() else emptyList<String>()))
            .put("lastHeartbeatMs", if (attached) current!!.lastHeartbeatMs else JSONObject.NULL)
            .put("pendingRequests", pending.size)
            .put("queuedRequests", queue.size)
    }

    fun next(sessionId: String, limit: Int): JSONObject {
        require(limit in 1..32) { "limit must be between 1 and 32." }
        requireSession(sessionId)
        val items = JSONArray()
        repeat(limit) {
            val request = queue.poll() ?: return@repeat
            if (request.sessionId != sessionId) {
                pending.remove(request.requestId)?.complete(
                    VnicExecutionOutcome(VnicExecutionState.FAILED, "Android provider request belongs to an expired session.")
                )
            } else if (request.deadlineAtMs > System.currentTimeMillis()) items.put(request.toJson())
            else pending.remove(request.requestId)?.complete(
                VnicExecutionOutcome(VnicExecutionState.FAILED, "Android provider request expired before delivery.")
            )
        }
        return JSONObject().put("requests", items).put("session", status())
    }

    fun complete(sessionId: String, requestId: String, ok: Boolean, evidence: String, output: String, error: String): Boolean {
        requireSession(sessionId)
        val future = pending.remove(requestId) ?: return false
        val detail = if (ok) evidence else listOf(evidence, error).filter { it.isNotBlank() }.joinToString(" ")
        future.complete(
            if (ok) VnicExecutionOutcome(VnicExecutionState.VERIFIED, detail, output)
            else VnicExecutionOutcome(VnicExecutionState.FAILED, detail.ifBlank { "Android provider operation failed." }, output)
        )
        return true
    }

    fun execute(providerId: String, capabilityId: String, args: Map<String, String>): VnicExecutionOutcome {
        val current = session
        if (current == null || !isAttached()) {
            return VnicExecutionOutcome(VnicExecutionState.FAILED, "Android provider bridge is disconnected; no Android operation was dispatched.")
        }
        if (providerId !in current.providers) {
            return VnicExecutionOutcome(VnicExecutionState.FAILED, "Android provider '$providerId' is not registered in the attached session.")
        }
        val requestId = "android-rpc-${sequence.incrementAndGet()}-${UUID.randomUUID()}"
        val future = CompletableFuture<VnicExecutionOutcome>()
        pending[requestId] = future
        val now = System.currentTimeMillis()
        val request = Request(current.id, requestId, providerId, capabilityId, args, now, now + defaultRequestTimeoutMs)
        if (!queue.offer(request)) {
            pending.remove(requestId)
            return VnicExecutionOutcome(VnicExecutionState.FAILED, "Android provider request queue is unavailable.")
        }
        return try {
            future.get(defaultRequestTimeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            pending.remove(requestId)
            VnicExecutionOutcome(VnicExecutionState.FAILED, "Android provider '$providerId' did not return request '$requestId' before its deadline.")
        }
    }

    private fun requireSession(sessionId: String) {
        val current = session
        require(current != null && current.id == sessionId && isAttached()) {
            "Android provider session is not attached or its heartbeat lease expired."
        }
    }
}
