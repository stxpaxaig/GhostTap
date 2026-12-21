package com.ghosttap.termux

import com.ghosttap.core.CapabilityRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps the authenticated Android provider session attached to the Termux
 * VNIC host and dispatches only capabilities already present in the canonical
 * Android CapabilityRegistry. Each capability's existing run lambda retains
 * its OperationRunner preparation/execution/verification path.
 */
class TermuxVnicProviderWorker(
    private val client: TermuxVnicHostClient,
    private val onState: (String) -> Unit = {}
) {
    private val stopping = AtomicBoolean(false)

    fun start(scope: CoroutineScope): Job = scope.launch(Dispatchers.IO) {
        val providerIds = CapabilityRegistry.all()
            .map { it.composition.providerId.trim() }
            .filter { it.isNotBlank() && it != "termux.shell" }
            .toSet()
        if (providerIds.isEmpty()) {
            onState("No Android provider contracts are currently published; host attachment is deferred.")
            return@launch
        }

        while (currentCoroutineContext().isActive && !stopping.get()) {
            try {
                val directive = client.directiveStatus()
                onState("DIRECTIVE VERIFIED: ${directive.optString("sha256")}")
                val sync = client.syncCapabilities()
                if (sync.optInt("accepted", -1) < 0) {
                    throw IllegalStateException("Termux host did not accept the canonical Android capability registry.")
                }
                val attached = client.attach(providerIds)
                if (!attached.optBoolean("accepted", false) ||
                    attached.optString("state") != "CONNECTED"
                ) {
                    throw IllegalStateException("Termux host did not accept the Android provider session.")
                }
                onState("CONNECTED: Android provider session attached to Termux VNIC (${providerIds.size} provider families).")

                coroutineScope {
                    val heartbeatLost = AtomicBoolean(false)
                    val heartbeat = launch {
                        while (isActive && !stopping.get()) {
                            delay(5_000L)
                            val healthy = runCatching { client.heartbeat() }.getOrDefault(false)
                            if (healthy) onState("CONNECTED — authenticated heartbeat accepted at ${System.currentTimeMillis()}")
                            if (!healthy) {
                                heartbeatLost.set(true)
                                break
                            }
                        }
                    }
                    try {
                        val concurrency = Semaphore(8)
                        while (isActive && !stopping.get()) {
                            if (heartbeatLost.get()) {
                                throw IllegalStateException("Termux host rejected or lost the Android provider heartbeat.")
                            }
                            val requests = client.nextRequests()
                            if (requests.isEmpty()) {
                                delay(250L)
                                continue
                            }
                            for (request in requests) {
                                if (!isActive || stopping.get()) break
                                concurrency.acquire()
                                launch {
                                    try {
                                        val result = try {
                                            val capability = CapabilityRegistry.get(request.capabilityId)
                                                ?: throw IllegalArgumentException(
                                                    "Android capability '${request.capabilityId}' is not registered."
                                                )
                                            require(capability.composition.providerId == request.providerId) {
                                                "Provider mismatch for capability '${request.capabilityId}'."
                                            }
                                            val outcome = capability.run(request.arguments)
                                            TermuxVnicHostClient.ProviderResult(
                                                ok = outcome.ok,
                                                evidence = outcome.summary,
                                                output = outcome.data,
                                                error = if (outcome.ok) "" else outcome.summary
                                            )
                                        } catch (e: Exception) {
                                            TermuxVnicHostClient.ProviderResult(
                                                ok = false,
                                                evidence = "Android provider execution did not complete.",
                                                error = e.message ?: e.javaClass.simpleName
                                            )
                                        }
                                        client.completeRequest(request.requestId, result)
                                    } finally {
                                        concurrency.release()
                                    }
                                }
                            }
                        }
                    } finally {
                        heartbeat.cancel()
                    }
                }
            } catch (e: Exception) {
                if (currentCoroutineContext().isActive && !stopping.get()) {
                    onState("RECOVERING: ${e.message ?: "Android provider bridge disconnected."}")
                    delay(1_500L)
                }
            }
        }
    }

    fun stop() {
        stopping.set(true)
    }
}
