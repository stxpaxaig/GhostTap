package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class CapabilityDomainRegistryTest {
    @Test fun catalogExpandsBeyondLegacyOperationAreas() {
        val registry = BuiltInCapabilityDomains.createRegistry()
        assertNotNull(registry.get("radio.subghz"))
        assertNotNull(registry.get("radio.lf_rfid"))
        assertNotNull(registry.get("io.i2c"))
        assertNotNull(registry.get("usb.hid"))
        assertNotNull(registry.get("dev.protocols"))
        assertTrue(registry.all().size >= 15)
    }

    @Test fun searchFindsProtocolAndHardwareDomains() {
        val registry = BuiltInCapabilityDomains.createRegistry()
        assertEquals("radio.subghz", registry.search("cc1101").single().id)
        assertEquals("radio.emv", registry.search("BER-TLV").single().id)
        assertEquals("io.usb_serial", registry.search("cp210x").single().id)
    }

    @Test fun availabilityDoesNotClaimUnsupportedRadioIsNative() {
        val registry = BuiltInCapabilityDomains.createRegistry()
        assertEquals(CapabilityAvailability.EXTERNAL_ADAPTER, registry.get("radio.subghz")!!.availability)
        assertEquals(CapabilityAvailability.EXTERNAL_ADAPTER, registry.get("radio.lf_rfid")!!.availability)
        assertEquals(CapabilityAvailability.NATIVE_API, registry.get("radio.ble")!!.availability)
    }

    @Test fun nestedDomainsAreDiscoverable() {
        val registry = BuiltInCapabilityDomains.createRegistry()
        val children = registry.childrenOf("radio.nfc").map { it.id }
        assertTrue(children.contains("radio.emv"))
        assertTrue(children.contains("files.nfc"))
    }

    @Test fun protocolLibraryCatalogTracksUnleashedFamiliesWithoutClaimingTheyAreImplemented() {
        val registry = BuiltInCapabilityDomains.createRegistry()
        val ir = registry.get("radio.ir_protocols")!!
        assertTrue(ir.supportedProtocols.contains("RC5"))
        assertTrue(ir.supportedProtocols.contains("SIRC"))
        assertEquals(CapabilityEvidenceLevel.DOCUMENTED_REFERENCE, ir.evidence)
        assertEquals(CapabilityAvailability.SOFTWARE_ONLY, ir.availability)
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateDomainIdsAreRejected() {
        val domain = CapabilityDomain(
            "test.domain", "Test", CapabilityDomainKind.UNKNOWN, "test",
            CapabilityAvailability.UNKNOWN, CapabilityEvidenceLevel.UNVERIFIED
        )
        CapabilityDomainRegistry(listOf(domain, domain))
    }
}
