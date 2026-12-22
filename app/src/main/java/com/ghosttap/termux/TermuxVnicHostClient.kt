package com.ghosttap.termux

import com.ghosttap.core.CapabilityRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Android-side client for the Termux-hosted authoritative VNIC RPC endpoint.
 *
 * This transport never executes Android work itself. The caller supplies a
 * typed provider handler and returns its result through completeRequest(),
 * keeping native handles and permission checks in their owning Android
 * providers.
 */
class TermuxVnicHostClient(
    private val token: String,
    private val port: Int = DEFAULT_PORT,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()
) {
    companion object {
        const val API_VERSION = 1
        const val DEFAULT_PORT = 18765
        const val MASTER_DIRECTIVE_SHA256 = "c4d9f2e126a250a02278536af91c5e66ba783efd8ac4848ff13c7e2a0ccf26ce"
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }

    val sessionId: String = UUID.randomUUID().toString()
    private val baseUrl = "http://127.0.0.1:$port"

    data class ProviderRequest(
        val requestId: String,
        val providerId: String,
        val capabilityId: String,
        val arguments: Map<String, String>,
        val deadlineAtMs: Long
    )

    data class ProviderResult(
        val ok: Boolean,
        val evidence: String,
        val output: String = "",
        val error: String = ""
    )

    /** Verify the Termux host loaded the exact operator-approved master directive before attaching providers. */
    suspend fun directiveStatus(): JSONObject = get("/v1/directive/status").also { response ->
        require(response.optString("state") == "LOADED_AND_VALIDATED") {
            "Termux host has not validated the master operating directive."
        }
        require(response.optString("sha256") == MASTER_DIRECTIVE_SHA256) {
            "Termux host master directive fingerprint does not match the approved directive."
        }
    }

    /** Synchronize the canonical Android capability descriptors; executable lambdas never leave Android. */
    suspend fun syncCapabilities(): JSONObject {
        val descriptors = JSONArray()
        CapabilityRegistry.all().forEach { capability ->
            val contract = capability.composition
            val contractJson = JSONObject()
                .put("sourceId", contract.sourceId)
                .put("providerId", contract.providerId)
                .put("environment", contract.environment)
                .put("protocols", JSONArray(contract.protocols.toList()))
                .put("requiresProtocols", JSONArray(contract.requiresProtocols.toList()))
                .put("targetKinds", JSONArray(contract.targetKinds.toList()))
                .put("inputTypes", JSONObject(contract.inputTypes))
                .put("outputTypes", JSONObject(contract.outputTypes))
                .put("dependsOn", JSONArray(contract.dependsOn.toList()))
                .put("requiresPermissions", JSONArray(contract.requiresPermissions.toList()))
                .put("requiresHardware", JSONArray(contract.requiresHardware.toList()))
                .put("requiresPackages", JSONArray(contract.requiresPackages.toList()))
                .put("targetAffinity", contract.targetAffinity)
                .put("composable", contract.composable)
                .put("evidenceGrade", contract.evidenceGrade)
            descriptors.put(
                JSONObject()
                    .put("id", capability.id)
                    .put("title", capability.title)
                    .put("detail", capability.detail)
                    .put("riskLevel", capability.riskLevel)
                    .put("verified", capability.verified)
                    .put("category", capability.category)
                    .put("inputs", JSONArray(capability.inputs))
                    .put("outputs", JSONArray(capability.outputs))
                    .put("preconditions", JSONArray(capability.preconditions))
                    .put("contract", contractJson)
            )
        }
        return post("/v1/capabilities", JSONObject().put("capabilities", descriptors))
    }

    suspend fun attach(providerIds: Set<String>): JSONObject = post(
        "/v1/android/attach",
        JSONObject()
            .put("apiVersion", API_VERSION)
            .put("sessionId", sessionId)
            .put("providers", JSONArray(providerIds.toList()))
    )

    suspend fun heartbeat(): Boolean {
        val response = post(
            "/v1/android/heartbeat",
            JSONObject().put("sessionId", sessionId)
        )
        return response.optBoolean("accepted", false)
    }

    suspend fun nextRequests(limit: Int = 8): List<ProviderRequest> {
        val response = post(
            "/v1/android/requests/next",
            JSONObject().put("sessionId", sessionId).put("limit", limit)
        )
        val requests = response.optJSONArray("requests") ?: JSONArray()
        return buildList {
            for (index in 0 until requests.length()) {
                val item = requests.optJSONObject(index) ?: continue
                val args = item.optJSONObject("arguments") ?: JSONObject()
                val arguments = buildMap {
                    val keys = args.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        put(key, args.optString(key))
                    }
                }
                add(
                    ProviderRequest(
                        requestId = item.optString("requestId"),
                        providerId = item.optString("providerId"),
                        capabilityId = item.optString("capabilityId"),
                        arguments = arguments,
                        deadlineAtMs = item.optLong("deadlineAtMs")
                    )
                )
            }
        }
    }

    suspend fun completeRequest(requestId: String, result: ProviderResult): Boolean {
        val response = post(
            "/v1/android/results",
            JSONObject()
                .put("sessionId", sessionId)
                .put("requestId", requestId)
                .put("ok", result.ok)
                .put("evidence", result.evidence)
                .put("output", result.output)
                .put("error", result.error)
        )
        return response.optBoolean("accepted", false)
    }

    suspend fun status(): JSONObject = get("/v1/android/status")

    /** Synchronous core health probe for the VNIC reasoner path. */
    fun coreStatusNow(): JSONObject = requestNow("/v1/status", null)

    /** Ask the Termux-local reasoner for a plan; device execution stays in Ghost Tap. */
    fun planTaskNow(
        goal: String,
        capabilityIds: List<String>,
        knownFacts: List<String>,
        findings: List<com.ghosttap.core.vnic.VnicFinding>
    ): JSONObject {
        val payload = JSONObject()
            .put("subject", "Ghost Tap task")
            .put("text", goal)
            .put("capabilityIds", JSONArray(capabilityIds))
            .put("knownFacts", JSONArray(knownFacts))
            .put("findings", JSONArray().apply {
                findings.forEach { finding ->
                    put(
                        JSONObject()
                            .put("title", finding.title)
                            .put("url", finding.url)
                            .put("snippet", finding.snippet)
                            .put("source", finding.source)
                            .put("confidence", finding.confidence)
                            .put("verified", finding.verified)
                    )
                }
            })
        return requestNow("/v1/plan", payload.toString())
    }

    private fun requestNow(path: String, body: String?): JSONObject {
        require(token.length >= 32) { "VNIC host token must contain at least 32 characters." }
        val builder = Request.Builder()
            .url("$baseUrl$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
        if (body == null) builder.get() else builder.post(body.toRequestBody(JSON))
        http.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Termux VNIC host returned HTTP ${response.code}: ${raw.take(500)}")
            }
            return JSONObject(raw)
        }
    }

    /** Status of the authoritative Termux VNIC core and its synchronized registry. */
    suspend fun coreStatus(): JSONObject = get("/v1/status")

    /** Submit a user objective to the Termux-hosted VNIC for local planning and provider execution. */
    suspend fun submitTask(subject: String, text: String): JSONObject {
        require(subject.isNotBlank()) { "Task subject is required." }
        require(text.isNotBlank()) { "Task text is required." }
        return post(
            "/v1/tasks",
            JSONObject().put("subject", subject).put("text", text)
        )
    }

    private suspend fun post(path: String, payload: JSONObject): JSONObject =
        request(path, payload.toString())

    private suspend fun get(path: String): JSONObject = request(path, null)

    private suspend fun request(path: String, body: String?): JSONObject = withContext(Dispatchers.IO) {
        require(token.length >= 32) { "VNIC host token must contain at least 32 characters." }
        val builder = Request.Builder()
            .url("$baseUrl$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
        if (body == null) builder.get()
        else builder.post(body.toRequestBody(JSON))
        http.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Termux VNIC host returned HTTP ${response.code}: ${raw.take(500)}")
            }
            JSONObject(raw)
        }
    }
}
