package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.Assert.*
import org.junit.Test

class InterceptKiwiSdrProviderTest {
    @Test fun parsesActiveReceiversAndRejectsOfflineOrMalformedEntries() {
        WorldEncounterRegistry.clear()
        try {
            val raw = """
                var kiwisdr_com = [
                  {"status":"active","offline":"no","name":"<b>Receiver One</b>","url":"http://radio.example:8073/","gps":"(37.9, -120.3)","loc":"California","antenna":"Dipole","users":"1","users_max":"4","bands":"100000-30000000"},
                  {"status":"active","offline":"yes","name":"Offline","url":"http://offline.example:8073"},
                  {"status":"inactive","name":"Inactive","url":"http://inactive.example:8073"},
                  {"status":"active","name":"Missing URL"}
                ];
            """.trimIndent()
            val receivers = InterceptKiwiSdrProvider.parseDirectory(raw)
            assertEquals(1, receivers.size)
            val receiver = receivers.single()
            assertEquals("Receiver One", receiver.name)
            assertEquals("radio.example", receiver.host)
            assertEquals(8073, receiver.port)
            assertEquals(100.0, receiver.frequencyLowKhz, 0.001)
            assertEquals(30_000.0, receiver.frequencyHighKhz, 0.001)
            assertEquals(37.9, receiver.latitude!!, 0.001)
            assertEquals(-120.3, receiver.longitude!!, 0.001)
            assertTrue(receiver.available)
            val encounter = InterceptKiwiSdrProvider.publishReceiver(receiver, 1_700_000_000_000L)
            assertEquals(WorldEvidenceGrade.REFERENCE, encounter.evidence.single().grade)
            assertEquals("https://rx.skywavelinux.com/kiwisdr_com.js", encounter.evidence.single().metadata["provenance.source_uri"])
            assertEquals("d1a655e41123ee25d5b2179d7706be90cbd568b7", encounter.evidence.single().metadata["provenance.source_revision"])
            assertFalse(encounter.evidence.single().isPhysicalWorldEvidence)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun parsesBareJsonArrayAndDefaultsInvalidBands() {
        val raw = """[{"status":"active","url":"radio.example","bands":"invalid"}]"""
        val receiver = InterceptKiwiSdrProvider.parseDirectory(raw).single()
        assertEquals("http://radio.example:8073", receiver.endpoint)
        assertEquals(0.0, receiver.frequencyLowKhz, 0.001)
        assertEquals(30_000.0, receiver.frequencyHighKhz, 0.001)
    }

    @Test fun rejectsOversizedAndMissingDirectoryPayloads() {
        assertNotNull(runCatching { InterceptKiwiSdrProvider.parseDirectory("too short") }.exceptionOrNull())
        assertNotNull(runCatching { InterceptKiwiSdrProvider.parseDirectory("x".repeat(5_000_001)) }.exceptionOrNull())
    }
}
