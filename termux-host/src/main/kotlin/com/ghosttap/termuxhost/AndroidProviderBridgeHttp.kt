package com.ghosttap.termuxhost

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** Installs the authenticated, versioned Android-provider RPC endpoints. */
fun installAndroidProviderBridgeRoutes(
    server: HttpServer,
    token: String,
    bridge: AndroidProviderBridge
) {
    fun authorized(exchange: HttpExchange): Boolean {
        val header = exchange.requestHeaders.getFirst("Authorization") ?: return false
        if (!header.startsWith("Bearer ")) return false
        return MessageDigest.isEqual(
            token.toByteArray(StandardCharsets.UTF_8),
            header.removePrefix("Bearer ").toByteArray(StandardCharsets.UTF_8)
        )
    }

    fun respond(exchange: HttpExchange, status: Int, body: JSONObject) {
        val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        exchange.responseHeaders.set("Cache-Control", "no-store")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    fun route(path: String, method: String, action: (JSONObject) -> JSONObject) {
        server.createContext(path) { exchange ->
            try {
                if (!authorized(exchange)) {
                    respond(exchange, 401, JSONObject().put("error", "UNAUTHORIZED"))
                } else if (!exchange.requestMethod.equals(method, ignoreCase = true)) {
                    respond(exchange, 405, JSONObject().put("error", "METHOD_NOT_ALLOWED"))
                } else {
                    val request = if (method == "POST") {
                        val bytes = exchange.requestBody.use { it.readNBytes(1_048_577) }
                        require(bytes.size <= 1_048_576) { "Request body too large." }
                        JSONObject(String(bytes, StandardCharsets.UTF_8))
                    } else JSONObject()
                    respond(exchange, 200, action(request))
                }
            } catch (e: IllegalArgumentException) {
                respond(exchange, 400, JSONObject().put("error", "INVALID_REQUEST").put("message", e.message ?: "Invalid request"))
            } catch (e: Exception) {
                respond(exchange, 500, JSONObject().put("error", "BRIDGE_ERROR").put("message", e.message ?: "Bridge error"))
            } finally {
                exchange.close()
            }
        }
    }

    route("/v1/android/attach", "POST") { request ->
        require(request.optInt("apiVersion", -1) == 1) { "Unsupported Android provider bridge API version." }
        val providersArray = request.optJSONArray("providers") ?: JSONArray()
        val providers = buildSet {
            for (i in 0 until providersArray.length()) {
                val value = providersArray.optString(i).trim()
                if (value.isNotBlank()) add(value)
            }
        }
        bridge.attach(request.optString("sessionId"), providers)
            .put("apiVersion", 1)
            .put("accepted", true)
    }

    route("/v1/android/heartbeat", "POST") { request ->
        val accepted = bridge.heartbeat(request.optString("sessionId"))
        JSONObject().put("accepted", accepted).put("state", bridge.status())
    }

    route("/v1/android/requests/next", "POST") { request ->
        bridge.next(request.optString("sessionId"), request.optInt("limit", 8))
    }

    route("/v1/android/results", "POST") { request ->
        val accepted = bridge.complete(
            sessionId = request.optString("sessionId"),
            requestId = request.optString("requestId"),
            ok = request.optBoolean("ok", false),
            evidence = request.optString("evidence"),
            output = request.optString("output"),
            error = request.optString("error")
        )
        JSONObject().put("accepted", accepted)
    }

    route("/v1/android/status", "GET") { bridge.status() }
}
