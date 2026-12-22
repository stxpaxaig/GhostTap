package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class ProtocolParserRegistryTest {
    private class TestParser(
        override val id: String,
        private val score: Int,
        private val prefix: Byte
    ) : ProtocolParser {
        override val protocolId = "test-protocol"
        override val safetyClass = ParserSafetyClass.PASSIVE_DECODE

        override fun matchScore(evidence: Set<String>) =
            if ("test-protocol" in evidence) score else 0

        override fun verify(payload: ByteArray) = ParserVerification(
            accepted = payload.firstOrNull() == prefix,
            confidence = 0.9f,
            reason = "Test prefix check"
        )

        override fun parse(payload: ByteArray): ProtocolParseResult? {
            if (!verify(payload).accepted) return null
            return ProtocolParseResult(
                parserId = id,
                protocolId = protocolId,
                fields = listOf(ParsedField("length", payload.size.toString(), "test")),
                confidence = 1.0f
            )
        }
    }

    @Test fun candidatesAreRankedByEvidenceScore() {
        val registry = ProtocolParserRegistry(
            listOf(TestParser("lower", 20, 0x01), TestParser("higher", 90, 0x01))
        )
        assertEquals(listOf("higher", "lower"),
            registry.candidates(setOf("test-protocol")).map { it.id })
    }

    @Test fun unknownEvidenceProducesNoCandidates() {
        val registry = ProtocolParserRegistry(listOf(TestParser("one", 50, 0x01)))
        assertTrue(registry.candidates(setOf("unknown")).isEmpty())
    }

    @Test fun parserMustVerifyBeforeParsing() {
        val registry = ProtocolParserRegistry(
            listOf(TestParser("one", 50, 0x01))
        )
        assertNull(registry.parseBest(setOf("test-protocol"), byteArrayOf(0x02)))
        assertNotNull(registry.parseBest(setOf("test-protocol"), byteArrayOf(0x01, 0x02)))
    }

    @Test fun duplicateParserIdsAreRejected() {
        val registry = ProtocolParserRegistry()
        registry.register(TestParser("same", 50, 0x01))
        try {
            registry.register(TestParser("same", 60, 0x01))
            fail("Expected duplicate registration to fail")
        } catch (_: IllegalArgumentException) {
            // Expected: registry IDs must be stable and unique.
        }
    }

    @Test fun readRequestBoundsAreEnforced() {
        try {
            ReadOnlyReadRequest("read", maxResponseBytes = 100000)
            fail("Expected response limit to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
