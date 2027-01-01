package com.ghosttap.core.vnic

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TermuxHostedVnicCycleAdapterTest {
    @Test
    fun mapsAuthoritativeHostExecutionResultWithoutUpgradingItsState() {
        val response = JSONObject()
            .put("subject", "board-123")
            .put("action", "execute")
            .put("confidence", 0.82)
            .put("executionState", "ATTEMPTED")
            .put("executionEvidence", "USB operation was attempted.")
            .put("phases", JSONArray().put("interpret").put("execute"))
            .put("hypotheses", JSONArray().put("USB serial adapter"))
            .put("plan", JSONArray().put("usb.inspect"))
            .put("learned", JSONArray().put("board uses serial transport"))
            .put("resultEvaluation", JSONArray().put("Await device response"))
            .put("controlsMapped", JSONArray().put("usb.inspect"))
            .put("durationMs", 41L)
        val result = response.toTermuxHostedVnicCycleResult("fallback")
        assertEquals("board-123", result.subject)
        assertEquals(VnicExecutionState.ATTEMPTED, result.executionState)
        assertEquals(listOf("interpret", "execute"), result.phases)
        assertEquals(listOf("USB serial adapter"), result.hypotheses)
        assertEquals(listOf("usb.inspect"), result.plan)
        assertEquals(listOf("board uses serial transport"), result.learned)
        assertEquals(41L, result.durationMs)
    }

    @Test
    fun unknownHostExecutionStateFailsClosed() {
        val result = JSONObject().put("executionState", "CONNECTED_BUT_MAYBE")
            .toTermuxHostedVnicCycleResult("subject")
        assertEquals(VnicExecutionState.FAILED, result.executionState)
    }
}
