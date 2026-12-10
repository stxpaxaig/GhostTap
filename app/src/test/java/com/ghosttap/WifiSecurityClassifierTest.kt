package com.ghosttap

import org.junit.Assert.assertEquals
import org.junit.Test

class WifiSecurityClassifierTest {
    @Test fun onlyExplicitUnsecuredEssIsOpen() {
        assertEquals("OPEN", classifyWifiSecurityCapabilities("[ESS]"))
        assertEquals("OPEN", classifyWifiSecurityCapabilities("[ESS][WPS]"))
    }

    @Test fun recognizesCommonPersonalSecurityModes() {
        assertEquals("WPA3", classifyWifiSecurityCapabilities("[WPA3-SAE-CCMP][ESS]"))
        assertEquals("WPA3", classifyWifiSecurityCapabilities("[SAE][ESS]"))
        assertEquals("WPA2", classifyWifiSecurityCapabilities("[WPA2-PSK-CCMP][ESS]"))
        assertEquals("WPA", classifyWifiSecurityCapabilities("[WPA-PSK-TKIP][ESS]"))
        assertEquals("WEP", classifyWifiSecurityCapabilities("[WEP][ESS]"))
        assertEquals("OWE", classifyWifiSecurityCapabilities("[OWE][ESS]"))
    }

    @Test fun recognizesEnterpriseAndOtherSecuredModes() {
        assertEquals("ENTERPRISE", classifyWifiSecurityCapabilities("[WPA2-EAP-CCMP][ESS]"))
        assertEquals("ENTERPRISE", classifyWifiSecurityCapabilities("[EAP/SHA1][ESS]"))
        assertEquals("WAPI", classifyWifiSecurityCapabilities("[WAPI-PSK][ESS]"))
        assertEquals("SECURED", classifyWifiSecurityCapabilities("[DPP][ESS]"))
    }

    @Test fun unknownOrEmptyCapabilitiesNeverBecomeOpen() {
        assertEquals("UNKNOWN", classifyWifiSecurityCapabilities(""))
        assertEquals("UNKNOWN", classifyWifiSecurityCapabilities(" "))
        assertEquals("UNKNOWN", classifyWifiSecurityCapabilities("[ESS][FUTURE-AUTH-MODE]"))
        assertEquals("UNKNOWN", classifyWifiSecurityCapabilities("[IBSS]"))
    }
}
