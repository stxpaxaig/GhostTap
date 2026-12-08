package com.ghosttap.core.connection

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists connection knowledge, never native handles or live-state claims.
 * On the next process start every saved relationship is RESTORE_REQUIRED.
 */
class ConnectionSessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ghosttap_connection_sessions", Context.MODE_PRIVATE)

    @Synchronized
    fun save(snapshot: ConnectionSnapshot) {
        runCatching {
            val all = readRaw()
            val item = JSONObject()
                .put("id", snapshot.id)
                .put("transport", snapshot.transport)
                .put("startedAtMs", snapshot.startedAtMs)
                .put("lastInboundAtMs", snapshot.lastInboundAtMs ?: JSONObject.NULL)
                .put("lastOutboundAtMs", snapshot.lastOutboundAtMs ?: JSONObject.NULL)
                .put("reconnectAttempts", snapshot.reconnectAttempts)
                .put("capabilities", JSONArray(snapshot.capabilities.toList()))
            all.put(snapshot.id, item)
            prefs.edit().putString("sessions", all.toString()).apply()
        }
    }

    @Synchronized
    fun load(): List<ConnectionSnapshot> = runCatching {
        val all = readRaw()
        buildList {
            val keys = all.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val item = all.optJSONObject(id) ?: continue
                val capabilities = item.optJSONArray("capabilities") ?: JSONArray()
                val caps = buildSet {
                    for (i in 0 until capabilities.length()) {
                        capabilities.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
                add(
                    ConnectionSnapshot(
                        id = id,
                        transport = item.optString("transport", "UNKNOWN"),
                        state = ConnectionState.RESTORE_REQUIRED,
                        startedAtMs = item.optLong("startedAtMs", System.currentTimeMillis()),
                        lastStateChangeAtMs = System.currentTimeMillis(),
                        lastInboundAtMs = item.optLongOrNull("lastInboundAtMs"),
                        lastOutboundAtMs = item.optLongOrNull("lastOutboundAtMs"),
                        reconnectAttempts = item.optInt("reconnectAttempts", 0),
                        capabilities = caps,
                        detail = "Previous process ended; native handle is gone. Reconnect and verify before use."
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun readRaw(): JSONObject =
        runCatching { JSONObject(prefs.getString("sessions", "{}") ?: "{}") }.getOrDefault(JSONObject())

    private fun JSONObject.optLongOrNull(key: String): Long? {
        val value = opt(key)
        return if (value == null || value == JSONObject.NULL) null else (value as? Number)?.toLong()
    }
}
