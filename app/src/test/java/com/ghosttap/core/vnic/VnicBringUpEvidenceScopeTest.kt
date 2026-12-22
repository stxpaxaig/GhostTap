package com.ghosttap.core.vnic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VnicBringUpEvidenceScopeTest {
    @Test
    fun `verified source knowledge informs engineering but cannot invent a live target`() {
        val sourceFinding = VnicFinding(
            query = "LED controller",
            title = "Controller protocol implementation",
            url = "https://example.org/controller",
            snippet = "TCP controller endpoint 192.0.2.10",
            source = "authoritative-source",
            confidence = 0.99,
            evidence = "Pinned and reviewed source snapshot",
            verified = true,
            verificationScope = VnicVerificationScope.AUTHORITATIVE_SPECIFICATION
        )

        val sourceOnly = vnicDetectBringUpTargets(
            subject = "LED controller",
            text = "Investigate the controller",
            findings = listOf(sourceFinding)
        )
        assertTrue("A protocol source must not fabricate a live endpoint.", sourceOnly.isEmpty())

        val observedFinding = sourceFinding.copy(
            verificationScope = VnicVerificationScope.TARGET_OBSERVED
        )
        val observed = vnicDetectBringUpTargets(
            subject = "LED controller",
            text = "Investigate the controller",
            findings = listOf(observedFinding)
        )
        assertEquals("192.0.2.10", observed.single().id)
    }
}
