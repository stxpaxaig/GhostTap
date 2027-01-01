package com.ghosttap.termuxhost

import com.ghosttap.core.CapabilityCompositionContract
import com.ghosttap.core.CapabilityCompositionAuditor
import com.ghosttap.core.CapabilityDescriptor
import com.ghosttap.core.CapabilityEnvironmentSnapshot
import com.ghosttap.core.CapabilityPathRequest
import com.ghosttap.core.vnic.*
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Loopback-only authenticated API and the authoritative Termux-hosted VNIC
 * process. Android provider adapters attach through this API in the next
 * bridge stage; unsupported remote providers fail honestly until attached.
 */
class TermuxVnicHostServer(
    private val port: Int,
    private val token: String,
    stateDirectory: Path,
    private val repositoryWorkspace: GhostTapRepositoryWorkspace,
    private val masterDirective: MasterOperatingDirective
) : AutoCloseable {
    companion object {
        const val API_VERSION = 1
        private const val MAX_BODY_BYTES = 1_048_576
        private const val MAX_OUTPUT_CHARS = 64 * 1024
        private const val COMMAND_TIMEOUT_SECONDS = 60L
    }

    private val memory = JdbcVnicMemoryStore(stateDirectory.resolve("vnic-memory"))
    private val repositoryResearch = GhostTapRepositoryResearchProvider(repositoryWorkspace)
    private val core = VnicCore(
        memory = memory,
        researcher = VnicResearcher(
            providersOverride = listOf(
                repositoryResearch,
                DuckDuckGoProvider(),
                WikipediaProvider()
            )
        ),
        evidenceSink = VnicEvidenceSink.NONE
    )
    private val capabilities = LinkedHashMap<String, VnicCapabilityInfo>()
    private val androidProviderBridge = AndroidProviderBridge()
    private val lock = Any()
    private val server = HttpServer.create(
        InetSocketAddress(InetAddress.getByName("127.0.0.1"), port),
        0
    ).apply {
        executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "ghosttap-vnic-http").apply { isDaemon = true }
        }
    }

    init {
        require(token.length >= 32) { "VNIC host token must contain at least 32 characters." }
        server.createContext("/v1/health") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "GET")
                json(
                    JSONObject()
                        .put("state", "CORE_READY")
                        .put("apiVersion", API_VERSION)
                        .put("runtime", "Termux JVM VNIC")
                        .put("core", "shared-vnic-core")
                        .put("providerBridge", androidProviderBridge.status().optString("state"))
                        .put("masterDirective", masterDirective.statusJson())
                        .put("capabilityCount", synchronized(lock) { capabilities.size })
                )
            }
        }
        server.createContext("/v1/directive/status") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "GET")
                json(masterDirective.statusJson())
            }
        }
        server.createContext("/v1/handshake") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "POST")
                val request = readJson(exchange)
                val requestedVersion = request.optInt("apiVersion", -1)
                if (requestedVersion != API_VERSION) {
                    return@handle json(
                        JSONObject()
                            .put("error", "API_VERSION_MISMATCH")
                            .put("supportedVersion", API_VERSION)
                            .put("receivedVersion", requestedVersion),
                        409
                    )
                }
                json(
                    JSONObject()
                        .put("accepted", true)
                        .put("apiVersion", API_VERSION)
                        .put("runtime", "Termux JVM VNIC")
                        .put("core", "shared-vnic-core")
                        .put("capabilityCount", synchronized(lock) { capabilities.size })
                        .put("memory", "H2_DURABLE")
                )
            }
        }
        server.createContext("/v1/capabilities") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "POST")
                val request = readJson(exchange)
                val list = request.optJSONArray("capabilities")
                    ?: return@handle json(JSONObject().put("error", "capabilities array required"), 400)
                val parsed = ArrayList<VnicCapabilityInfo>(list.length())
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    parsed += parseCapability(item)
                }
                synchronized(lock) {
                    parsed.forEach { capabilities[it.id] = it }
                }
                json(
                    JSONObject()
                        .put("accepted", parsed.size)
                        .put("total", synchronized(lock) { capabilities.size })
                        .put("registry", "android-canonical-descriptor-projection")
                )
            }
        }
        server.createContext("/v1/tasks") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "POST")
                val request = readJson(exchange)
                val subject = request.optString("subject").trim()
                val objective = request.optString("text").trim()
                if (subject.isBlank() || objective.isBlank()) {
                    return@handle json(JSONObject().put("error", "subject and text are required"), 400)
                }
                val available = synchronized(lock) { capabilities.values.toList() }
                val requiredOutputs = stringSet(request.optJSONArray("requiredOutputTypes"))
                val environmentObject = request.optJSONObject("environment") ?: JSONObject()
                val providerStates = stringMap(environmentObject.optJSONObject("providerStates"))
                    .toMutableMap()
                // This process is the actual Termux provider host. This state
                // comes from the live service process, not an Android guess.
                providerStates["termux.shell"] = "READY"
                val environment = CapabilityEnvironmentSnapshot(
                    providerStates = providerStates,
                    grantedPermissions = stringSet(environmentObject.optJSONArray("grantedPermissions")),
                    availableHardware = stringSet(environmentObject.optJSONArray("availableHardware")),
                    installedPackages = stringSet(environmentObject.optJSONArray("installedPackages")),
                    knownProtocols = stringSet(environmentObject.optJSONArray("knownProtocols")),
                    targetKind = environmentObject.optString("targetKind").takeIf { it.isNotBlank() },
                    targetId = environmentObject.optString("targetId").takeIf { it.isNotBlank() },
                    initialValues = stringMap(environmentObject.optJSONObject("initialValues"))
                )
                val pathwayRequest = if (requiredOutputs.isEmpty()) null else CapabilityPathRequest(
                    objective = objective,
                    requiredOutputTypes = requiredOutputs,
                    environment = environment
                )
                val result = runBlocking {
                    core.process(
                        observation = VnicObservation(
                            subject = subject,
                            text = objective,
                            source = "authenticated-android-client"
                        ),
                        capabilities = available,
                        executor = object : VnicExecutor {
                            override suspend fun execute(
                                capabilityId: String,
                                args: Map<String, String>
                            ): VnicExecutionOutcome {
                                val capability = synchronized(lock) { capabilities[capabilityId] }
                                    ?: return VnicExecutionOutcome(
                                        VnicExecutionState.FAILED,
                                        "Capability '$capabilityId' is not present in the synchronized canonical registry."
                                    )
                                return when (capability.composition.providerId) {
                                    "termux.shell" -> executeTermuxCapability(capabilityId, args)
                                    else -> androidProviderBridge.execute(
                                        capability.composition.providerId,
                                        capabilityId,
                                        args
                                    )
                                }
                            }
                        },
                        pathwayRequest = pathwayRequest
                    )
                }
                json(cycleToJson(result))
            }
        }
        server.createContext("/v1/plan") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "POST")
                val request = readJson(exchange)
                val objective = request.optString("text").trim()
                if (objective.isBlank()) {
                    return@handle json(JSONObject().put("error", "text is required"), 400)
                }
                val requestedIds = stringSet(request.optJSONArray("capabilityIds"))
                val available = synchronized(lock) {
                    capabilities.values.filter { requestedIds.isEmpty() || it.id in requestedIds }
                }
                if (available.isEmpty()) {
                    return@handle json(
                        JSONObject()
                            .put("accepted", false)
                            .put("error", "CAPABILITY_REGISTRY_NOT_READY")
                            .put("capabilityCount", 0),
                        409
                    )
                }
                val knownFacts = stringSet(request.optJSONArray("knownFacts")).toList()
                val rawFindings = request.optJSONArray("findings") ?: JSONArray()
                val findings = buildList {
                    for (index in 0 until rawFindings.length()) {
                        val item = rawFindings.optJSONObject(index) ?: continue
                        add(
                            VnicFinding(
                                query = objective,
                                title = item.optString("title"),
                                url = item.optString("url"),
                                snippet = item.optString("snippet"),
                                source = item.optString("source"),
                                confidence = item.optDouble("confidence", 0.0).coerceIn(0.0, 1.0),
                                verified = item.optBoolean("verified", false)
                            )
                        )
                    }
                }
                // Use the persistent Termux VNIC cognition core for every
                // planning request. This retains semantic/episodic memory,
                // concept graph, research, learning and result history.
                // No executor is supplied: this endpoint plans and learns only;
                // Android remains the owner of device/provider execution.
                val result = runBlocking {
                    knownFacts.forEach { fact ->
                        memory.remember(
                            VnicMemoryRecord(
                                type = VnicMemoryClass.SEMANTIC,
                                content = "Android-known context: $fact",
                                context = "source=authenticated-android-client",
                                confidence = 0.7
                            )
                        )
                    }
                    findings.forEach { finding ->
                        memory.remember(
                            VnicMemoryRecord(
                                type = VnicMemoryClass.SEMANTIC,
                                content = "Android research " + (if (finding.verified) "finding" else "lead") + ": ${finding.title}. ${finding.snippet}",
                                context = "source=${finding.source}; url=${finding.url}; verified=${finding.verified}",
                                confidence = if (finding.verified) finding.confidence else finding.confidence.coerceAtMost(0.5)
                            )
                        )
                    }
                    core.process(
                        observation = VnicObservation(
                            subject = request.optString("subject").ifBlank { "Ghost Tap task" },
                            text = objective,
                            source = "authenticated-android-client"
                        ),
                        capabilities = available,
                        executor = null
                    )
                }
                json(
                    JSONObject()
                        .put("accepted", true)
                        .put("reasoner", "termux-persistent-vnic-core")
                        .put("capabilityCount", available.size)
                        .put("hypotheses", JSONArray(result.hypotheses))
                        .put("plan", JSONArray(result.plan))
                        .put("findings", JSONArray(result.findings.map { it.title }))
                        .put("phases", JSONArray(result.phases))
                        .put("executionState", result.executionState.name)
                )
            }
        }
        server.createContext("/v1/status") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "GET")
                val memoryCounts = runBlocking { memory.counts() }
                val canonicalCapabilities = synchronized(lock) { capabilities.values.toList() }
                val compositionAudit = CapabilityCompositionAuditor.audit(
                    canonicalCapabilities.map { capability ->
                        CapabilityDescriptor(
                            id = capability.id,
                            title = capability.title,
                            detail = capability.description,
                            riskLevel = capability.riskLevel,
                            contract = capability.composition,
                            inputs = capability.inputs,
                            outputs = capability.outputs,
                            preconditions = capability.preconditions
                        )
                    }
                )
                json(
                    JSONObject()
                        .put("state", "READY")
                        .put("apiVersion", API_VERSION)
                        .put("coreCycles", core.cycles)
                        .put("capabilityCount", canonicalCapabilities.size)
                        .put("compositionAudit", JSONObject()
                            .put("totalCapabilities", compositionAudit.totalCapabilities)
                            .put("explicitlyComposable", compositionAudit.explicitlyComposable)
                            .put("fullyContracted", compositionAudit.fullyContracted)
                            .put("nonComposable", compositionAudit.nonComposable)
                            .put("missingSource", JSONArray(compositionAudit.missingSource))
                            .put("missingProvider", JSONArray(compositionAudit.missingProvider))
                            .put("missingProtocols", JSONArray(compositionAudit.missingProtocols))
                            .put("missingOutputs", JSONArray(compositionAudit.missingOutputs))
                            .put("missingEvidenceGrade", JSONArray(compositionAudit.missingEvidenceGrade)))
                        .put("memoryCounts", JSONObject(memoryCounts.mapKeys { it.key.name }))
                        .put("providerBridge", androidProviderBridge.status().optString("state"))
                        .put("masterDirective", masterDirective.statusJson())
                )
            }
        }
        server.createContext("/v1/repository/status") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "GET")
                json(repositoryWorkspace.statusJson())
            }
        }
        server.createContext("/v1/repository/sync") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "POST")
                json(repositoryWorkspace.sync())
            }
        }
        server.createContext("/v1/repository/publish") { exchange ->
            handle(exchange) {
                requireMethod(exchange, "POST")
                val request = readJson(exchange)
                val message = request.optString("message").trim()
                val requested = request.optJSONArray("paths")
                    ?: return@handle json(JSONObject().put("error", "Explicit paths array is required."), 400)
                val paths = (0 until requested.length()).map { requested.optString(it).trim() }
                json(repositoryWorkspace.publishChanges(message, paths))
            }
        }
        installAndroidProviderBridgeRoutes(server, token, androidProviderBridge)
    }

    fun start() = server.start()

    private fun executeTermuxCapability(
        capabilityId: String,
        args: Map<String, String>
    ): VnicExecutionOutcome {
        return when (capabilityId) {
            "termux.check-installed" -> {
                val prefix = System.getenv("PREFIX").orEmpty()
                val home = System.getenv("HOME").orEmpty()
                VnicExecutionOutcome(
                    VnicExecutionState.VERIFIED,
                    "Running inside Termux. PREFIX=$prefix HOME=$home JAVA=${System.getProperty("java.version")}"
                )
            }
            "termux.run-command" -> {
                val command = args["command"].orEmpty()
                if (command.isBlank()) {
                    return VnicExecutionOutcome(
                        VnicExecutionState.FAILED,
                        "No explicit command was resolved from the user's request; nothing was executed."
                    )
                }
                val process = try {
                    ProcessBuilder("bash", "-lc", command)
                        .redirectErrorStream(true)
                        .start()
                } catch (e: Exception) {
                    return VnicExecutionOutcome(
                        VnicExecutionState.FAILED,
                        "Termux could not start the requested command: ${e.message ?: "process launch failed"}"
                    )
                }
                val outputFuture = CompletableFuture.supplyAsync {
                    process.inputStream.bufferedReader().use { reader ->
                        val out = StringBuilder()
                        val buffer = CharArray(4096)
                        while (out.length < MAX_OUTPUT_CHARS) {
                            val count = reader.read(buffer, 0, minOf(buffer.size, MAX_OUTPUT_CHARS - out.length))
                            if (count < 0) break
                            out.append(buffer, 0, count)
                        }
                        out.toString()
                    }
                }
                val finished = try {
                    process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    false
                }
                if (!finished) {
                    process.destroyForcibly()
                    outputFuture.cancel(true)
                    return VnicExecutionOutcome(
                        VnicExecutionState.FAILED,
                        "Termux command exceeded the bounded $COMMAND_TIMEOUT_SECONDS-second execution window and was terminated."
                    )
                }
                val output = runCatching { outputFuture.get(3, TimeUnit.SECONDS) }.getOrDefault("")
                val exit = process.exitValue()
                val evidence = "Termux process exit=$exit; command completed locally. This confirms shell execution, not a physical target response."
                if (exit == 0) {
                    VnicExecutionOutcome(VnicExecutionState.VERIFIED, evidence, output)
                } else {
                    VnicExecutionOutcome(
                        VnicExecutionState.FAILED,
                        "$evidence Output: ${output.take(4000)}",
                        output
                    )
                }
            }
            else -> VnicExecutionOutcome(
                VnicExecutionState.FAILED,
                "The Termux host has no local adapter for '$capabilityId'."
            )
        }
    }

    private fun parseCapability(item: JSONObject): VnicCapabilityInfo {
        val contractJson = item.optJSONObject("contract") ?: JSONObject()
        val contract = CapabilityCompositionContract(
            sourceId = contractJson.optString("sourceId"),
            providerId = contractJson.optString("providerId"),
            environment = contractJson.optString("environment"),
            protocols = stringSet(contractJson.optJSONArray("protocols")),
            requiresProtocols = stringSet(contractJson.optJSONArray("requiresProtocols")),
            targetKinds = stringSet(contractJson.optJSONArray("targetKinds")),
            inputTypes = stringMap(contractJson.optJSONObject("inputTypes")),
            outputTypes = stringMap(contractJson.optJSONObject("outputTypes")),
            dependsOn = stringSet(contractJson.optJSONArray("dependsOn")),
            requiresPermissions = stringSet(contractJson.optJSONArray("requiresPermissions")),
            requiresHardware = stringSet(contractJson.optJSONArray("requiresHardware")),
            requiresPackages = stringSet(contractJson.optJSONArray("requiresPackages")),
            targetAffinity = contractJson.optString("targetAffinity", "same-target"),
            composable = contractJson.optBoolean("composable", false),
            evidenceGrade = contractJson.optString("evidenceGrade", "UNKNOWN")
        )
        return VnicCapabilityInfo(
            id = item.optString("id"),
            title = item.optString("title"),
            description = item.optString("detail"),
            riskLevel = item.optString("riskLevel", "READ"),
            verified = item.optBoolean("verified", false),
            category = item.optString("category"),
            inputs = stringSet(item.optJSONArray("inputs")).toList(),
            outputs = stringSet(item.optJSONArray("outputs")).toList(),
            preconditions = stringSet(item.optJSONArray("preconditions")).toList(),
            composition = contract
        )
    }

    private fun cycleToJson(result: VnicCycleResult): JSONObject {
        val phases = JSONArray()
        result.phases.forEach(phases::put)
        val plan = JSONArray()
        result.plan.forEach(plan::put)
        val hypotheses = JSONArray()
        result.hypotheses.forEach(hypotheses::put)
        val learned = JSONArray()
        result.learned.forEach(learned::put)
        val resultEvaluation = JSONArray()
        result.resultEvaluation.forEach(resultEvaluation::put)
        val controlsMapped = JSONArray()
        result.controlsMapped.forEach(controlsMapped::put)
        val findings = JSONArray()
        result.findings.forEach { finding ->
            findings.put(
                JSONObject()
                    .put("title", finding.title)
                    .put("url", finding.url)
                    .put("snippet", finding.snippet)
                    .put("source", finding.source)
                    .put("confidence", finding.confidence)
                    .put("verified", finding.verified)
            )
        }
        val pathway = result.pathway?.let { path ->
            val steps = JSONArray()
            path.steps.forEach { step ->
                steps.put(
                    JSONObject()
                        .put("capabilityId", step.capabilityId)
                        .put("providerId", step.providerId)
                        .put("inputsFrom", JSONObject(step.inputsFrom))
                        .put("outputs", JSONObject(step.outputs))
                        .put("targetId", step.targetId)
                        .put("riskLevel", step.riskLevel)
                )
            }
            JSONObject()
                .put("complete", path.complete)
                .put("executable", path.executable)
                .put("satisfiedOutputTypes", JSONArray(path.satisfiedOutputTypes.toList()))
                .put("missingOutputTypes", JSONArray(path.missingOutputTypes.toList()))
                .put("blockers", JSONArray(path.blockers))
                .put("steps", steps)
                .put("exploredStates", path.exploredStates)
        }
        return JSONObject()
            .put("subject", result.subject)
            .put("action", result.action)
            .put("confidence", result.confidence)
            .put("executionState", result.executionState.name)
            .put("executionEvidence", result.executionEvidence)
            .put("plan", plan)
            .put("hypotheses", hypotheses)
            .put("learned", learned)
            .put("resultEvaluation", resultEvaluation)
            .put("controlsMapped", controlsMapped)
            .put("phases", phases)
            .put("findings", findings)
            .put("durationMs", result.durationMs)
            .put("pathway", pathway ?: JSONObject.NULL)
    }

    private fun handle(exchange: HttpExchange, action: () -> Unit) {
        try {
            if (!authorized(exchange)) {
                json(JSONObject().put("error", "UNAUTHORIZED"), 401)
                return
            }
            action()
        } catch (e: ResponseSignal) {
            writeJson(exchange, e.body, e.status)
        } catch (e: MethodException) {
            writeJson(exchange, JSONObject().put("error", e.message), 405)
        } catch (e: BodyTooLargeException) {
            writeJson(exchange, JSONObject().put("error", e.message), 413)
        } catch (e: Exception) {
            writeJson(
                exchange,
                JSONObject()
                    .put("error", "HOST_ERROR")
                    .put("message", (e.message ?: e.javaClass.simpleName).take(500)),
                500
            )
        } finally {
            exchange.close()
        }
    }

    private fun authorized(exchange: HttpExchange): Boolean {
        val header = exchange.requestHeaders.getFirst("Authorization") ?: return false
        val supplied = header.removePrefix("Bearer ").toByteArray(StandardCharsets.UTF_8)
        val expected = token.toByteArray(StandardCharsets.UTF_8)
        return header.startsWith("Bearer ") && MessageDigest.isEqual(expected, supplied)
    }

    private fun requireMethod(exchange: HttpExchange, method: String) {
        if (!exchange.requestMethod.equals(method, ignoreCase = true)) {
            throw MethodException("Only $method is accepted on this endpoint.")
        }
    }

    private fun readJson(exchange: HttpExchange): JSONObject {
        val bytes = exchange.requestBody.use { it.readNBytes(MAX_BODY_BYTES + 1) }
        if (bytes.size > MAX_BODY_BYTES) throw BodyTooLargeException("Request body exceeds $MAX_BODY_BYTES bytes.")
        return JSONObject(String(bytes, StandardCharsets.UTF_8))
    }

    private fun stringSet(array: JSONArray?): Set<String> =
        if (array == null) emptySet() else buildSet {
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotBlank()) add(value)
            }
        }

    private fun stringMap(objectValue: JSONObject?): Map<String, String> {
        if (objectValue == null) return emptyMap()
        return buildMap {
            val keys = objectValue.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = objectValue.optString(key)
                if (key.isNotBlank() && value.isNotBlank()) put(key, value)
            }
        }
    }

    private fun json(body: JSONObject, status: Int = 200): Nothing =
        throw ResponseSignal(body, status)

    private fun writeJson(exchange: HttpExchange, body: JSONObject, status: Int) {
        val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        exchange.responseHeaders.set("Cache-Control", "no-store")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private inner class ResponseSignal(val body: JSONObject, val status: Int) : RuntimeException()
    private class MethodException(message: String) : RuntimeException(message)
    private class BodyTooLargeException(message: String) : RuntimeException(message)

    override fun close() {
        server.stop(1)
        repositoryWorkspace.close()
        memory.close()
    }
}
