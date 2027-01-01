package com.ghosttap.core.vnic

import org.json.JSONObject

/**
 * Converts the authoritative Termux VNIC task response into the existing
 * Android-facing result contract. Unknown execution states fail closed.
 */
internal fun JSONObject.toTermuxHostedVnicCycleResult(fallbackSubject: String): VnicCycleResult {
    fun strings(key: String): List<String> {
        val array = optJSONArray(key) ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val value = array.optString(index)
                if (value.isNotBlank()) add(value)
            }
        }
    }
    val subject = optString("subject").takeIf { it.isNotBlank() } ?: fallbackSubject
    val findingsJson = optJSONArray("findings")
    val findings = buildList {
        if (findingsJson != null) for (index in 0 until findingsJson.length()) {
            val item = findingsJson.optJSONObject(index) ?: continue
            add(VnicFinding(
                query = subject,
                title = item.optString("title"),
                url = item.optString("url"),
                snippet = item.optString("snippet"),
                source = item.optString("source"),
                confidence = item.optDouble("confidence", 0.0).coerceIn(0.0, 1.0),
                verified = item.optBoolean("verified", false)
            ))
        }
    }
    val executionState = runCatching {
        VnicExecutionState.valueOf(optString("executionState"))
    }.getOrDefault(VnicExecutionState.FAILED)
    return VnicCycleResult(
        subject = subject,
        phases = strings("phases"),
        action = optString("action", "termux_hosted_task"),
        confidence = optDouble("confidence", 0.0).coerceIn(0.0, 1.0),
        hypotheses = strings("hypotheses"),
        findings = findings,
        plan = strings("plan"),
        executionState = executionState,
        executionEvidence = optString("executionEvidence").ifBlank { "Termux VNIC returned no execution evidence." },
        neuralActivity = null,
        interpretation = null,
        learned = strings("learned"),
        resultEvaluation = strings("resultEvaluation"),
        durationMs = optLong("durationMs", 0L).coerceAtLeast(0L),
        controlsMapped = strings("controlsMapped")
    )
}
