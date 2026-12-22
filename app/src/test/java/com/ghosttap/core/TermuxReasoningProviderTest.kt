package com.ghosttap.core

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxReasoningProviderTest {
    @Test
    fun hostOrderingNeverRemovesLocallyAvailableInvestigationSteps() = runBlocking {
        val response = JSONObject()
            .put("accepted", true)
            .put("plan", JSONArray().put("cap.two"))
            .put("hypotheses", JSONArray().put("Termux found supporting context"))
            .put("phases", JSONArray().put("PLAN: completed"))
        val provider = TermuxReasoningProvider(RuleBasedReasoner()) { _, _, _ -> response }
        val steps = listOf(
            PlanStep("cap.one", why = "local candidate", auto = true),
            PlanStep("cap.two", why = "local candidate", auto = true)
        )

        val result = provider.refinePlan(
            IntelTarget("MANUAL", "target", "investigate network"),
            steps,
            "previous observations"
        )

        assertEquals(listOf("cap.two", "cap.one"), result.map { it.capabilityId })
        assertTrue(provider.hypotheses().any { it.text == "Termux found supporting context" })
    }

    @Test
    fun unavailableHostKeepsLocalReasoningAndReportsFallback() = runBlocking {
        val provider = TermuxReasoningProvider(RuleBasedReasoner()) { _, _, _ -> null }
        val steps = listOf(PlanStep("cap.one", why = "local candidate", auto = true))

        val result = provider.refinePlan(
            IntelTarget("MANUAL", "target", "investigate network"),
            steps,
            ""
        )

        assertEquals(listOf("cap.one"), result.map { it.capabilityId })
        assertTrue(provider.statusLine.contains("unavailable", ignoreCase = true))
    }
}
