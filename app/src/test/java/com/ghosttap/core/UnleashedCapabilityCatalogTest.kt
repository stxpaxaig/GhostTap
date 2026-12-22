package com.ghosttap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnleashedCapabilityCatalogTest {
    @Test
    fun mapsEveryMajorUnleashedHardwareFamilyIntoGhostTap() {
        val ids = UnleashedCapabilityCatalog.mappings.map { it.id }.toSet()
        assertTrue(ids.containsAll(setOf(
            "nfc", "lf-rfid", "sub-ghz", "infrared", "ibutton-onewire",
            "ble", "gpio-uart", "usb-hid", "i2c-spi"
        )))
    }

    @Test
    fun everyMappingHasAnUpstreamPathAndGhostDomain() {
        UnleashedCapabilityCatalog.mappings.forEach {
            assertTrue(it.upstreamPaths.isNotEmpty())
            assertFalse(it.ghostDomainId.isBlank())
            assertNotNull(it.implementationNotes)
        }
    }

    @Test
    fun hardwareDependentFamiliesAreNotMisreportedAsPhoneNative() {
        assertEquals(
            UnleashedIntegrationMode.EXTERNAL_ADAPTER_BACKEND,
            UnleashedCapabilityCatalog.find("lf-rfid")?.integrationMode
        )
        assertEquals(
            UnleashedIntegrationMode.PORTABLE_PROTOCOL_LOGIC,
            UnleashedCapabilityCatalog.find("sub-ghz")?.integrationMode
        )
        assertTrue(UnleashedCapabilityCatalog.find("sub-ghz")!!.hardwareRequirements.any { it.contains("CC1101") })
        assertEquals(
            UnleashedIntegrationMode.ANDROID_NATIVE,
            UnleashedCapabilityCatalog.find("ble")?.integrationMode
        )
    }

    @Test
    fun upstreamProvenanceIsPinned() {
        assertEquals("GPL-3.0", UnleashedCapabilityCatalog.UPSTREAM_LICENSE)
        assertEquals(40, UnleashedCapabilityCatalog.UPSTREAM_COMMIT.length)
        assertTrue(UnleashedCapabilityCatalog.UPSTREAM_REPOSITORY.contains("DarkFlippers"))
    }
}
