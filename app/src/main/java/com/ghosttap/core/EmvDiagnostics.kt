package com.ghosttap.core

/** AIP flags advertised by an EMV application (byte 1; byte 2 is RFU here). */
data class EmvAipCapabilities(
    val sda: Boolean,
    val dda: Boolean,
    val cardholderVerification: Boolean,
    val terminalRiskManagement: Boolean,
    val issuerAuthentication: Boolean,
    val cda: Boolean
) {
    val advertisesOfflineDataAuthentication: Boolean get() = sda || dda || cda
}

/**
 * Evidence-only assessment of offline-authentication data exposed by the card.
 *
 * Presence of certificate objects is not cryptographic verification. Ghost
 * Tap deliberately reports the distinction and never claims issuer approval.
 */
data class EmvOfflineAuthAssessment(
    val capabilities: EmvAipCapabilities?,
    val caPublicKeyIndex: String?,
    val issuerCertificateMaterialPresent: Boolean,
    val iccCertificateMaterialPresent: Boolean,
    val staticAuthenticationDataPresent: Boolean,
    val signedDynamicDataPresent: Boolean,
    val cvmListPresent: Boolean,
    val cdol1Present: Boolean,
    val ddolPresent: Boolean,
    val missingObjects: List<String>,
    val verificationStatus: String
)

object EmvDiagnostics {

    fun decodeAip(aip: ByteArray?): EmvAipCapabilities? {
        if (aip == null || aip.isEmpty()) return null
        val flags = aip[0].toInt() and 0xFF
        return EmvAipCapabilities(
            sda = flags and 0x40 != 0,
            dda = flags and 0x20 != 0,
            cardholderVerification = flags and 0x10 != 0,
            terminalRiskManagement = flags and 0x08 != 0,
            issuerAuthentication = flags and 0x04 != 0,
            cda = flags and 0x01 != 0
        )
    }

    fun assessOfflineAuthentication(
        aip: ByteArray?,
        recordTags: Map<String, ByteArray>,
        signedDynamicData: ByteArray? = null
    ): EmvOfflineAuthAssessment {
        val capabilities = decodeAip(aip)
        val caIndex = recordTags["8F"]?.firstOrNull()?.let { "%02X".format(it) }
        val issuerCert = recordTags.containsKey("90")
        val issuerExponent = recordTags.containsKey("9F32")
        val issuerRemainder = recordTags.containsKey("92")
        val iccCert = recordTags.containsKey("9F46")
        val iccExponent = recordTags.containsKey("9F47")
        val iccRemainder = recordTags.containsKey("9F48")
        val staticData = recordTags.containsKey("93")
        val signedDynamic = signedDynamicData != null || recordTags.containsKey("9F4B")
        val issuerMaterial = caIndex != null && issuerCert && issuerExponent
        val iccMaterial = issuerMaterial && iccCert && iccExponent
        val missing = buildList {
            if (capabilities?.advertisesOfflineDataAuthentication == true) {
                if (caIndex == null) add("CA public-key index (8F)")
                if (!issuerCert) add("Issuer public-key certificate (90)")
                if (!issuerExponent) add("Issuer public-key exponent (9F32)")
                if (capabilities.dda || capabilities.cda) {
                    if (!iccCert) add("ICC public-key certificate (9F46)")
                    if (!iccExponent) add("ICC public-key exponent (9F47)")
                }
                if (capabilities.sda && !staticData) add("Static authentication data (93)")
            }
        }
        val status = when {
            capabilities == null -> "AIP unavailable; offline-authentication support is unknown."
            !capabilities.advertisesOfflineDataAuthentication ->
                "The AIP does not advertise SDA, DDA, or CDA."
            missing.isNotEmpty() ->
                "Offline authentication is advertised, but some required public data objects were not observed."
            else ->
                "Public-key certificate material appears present. Cryptographic signature verification has NOT been performed."
        }
        return EmvOfflineAuthAssessment(
            capabilities = capabilities,
            caPublicKeyIndex = caIndex,
            issuerCertificateMaterialPresent = issuerMaterial,
            iccCertificateMaterialPresent = iccMaterial,
            staticAuthenticationDataPresent = staticData,
            signedDynamicDataPresent = signedDynamic,
            cvmListPresent = recordTags.containsKey("8E"),
            cdol1Present = recordTags.containsKey("8C"),
            ddolPresent = recordTags.containsKey("9F49"),
            missingObjects = missing,
            verificationStatus = status
        )
    }

    fun describe(
        aip: ByteArray?,
        afl: List<EmvRecordRef>,
        recordTags: Map<String, ByteArray>,
        signedDynamicData: ByteArray? = null
    ): List<String> {
        val assessment = assessOfflineAuthentication(aip, recordTags, signedDynamicData)
        val caps = assessment.capabilities
        return buildList {
            if (caps == null) {
                add("AIP capabilities: unavailable.")
            } else {
                add(
                    "AIP capabilities: SDA ${yesNo(caps.sda)}, DDA ${yesNo(caps.dda)}, " +
                        "CDA ${yesNo(caps.cda)}, cardholder verification ${yesNo(caps.cardholderVerification)}, " +
                        "terminal risk management ${yesNo(caps.terminalRiskManagement)}, " +
                        "issuer authentication ${yesNo(caps.issuerAuthentication)}."
                )
            }
            if (afl.isNotEmpty()) {
                add(
                    "AFL records: " + afl.joinToString("; ") {
                        "SFI ${it.sfi} records ${it.first}–${it.last} " +
                            "(${it.offlineAuthenticationRecords} offline-auth record(s))"
                    } + "."
                )
            } else {
                add("AFL: no valid record locations were returned.")
            }
            add(
                "Offline-authentication objects: CA index ${assessment.caPublicKeyIndex ?: "missing"}, " +
                    "issuer certificate ${yesNo(assessment.issuerCertificateMaterialPresent)}, " +
                    "ICC certificate ${yesNo(assessment.iccCertificateMaterialPresent)}, " +
                    "static data ${yesNo(assessment.staticAuthenticationDataPresent)}, " +
                    "signed dynamic data ${yesNo(assessment.signedDynamicDataPresent)}."
            )
            add(
                "Other EMV data: CVM list ${yesNo(assessment.cvmListPresent)}, " +
                    "CDOL1 ${yesNo(assessment.cdol1Present)}, DDOL ${yesNo(assessment.ddolPresent)}."
            )
            if (assessment.missingObjects.isNotEmpty()) {
                add("Offline-authentication data not observed: ${assessment.missingObjects.joinToString(", ")}.")
            }
            add("Offline-authentication result: ${assessment.verificationStatus}")
            add("No INTERNAL AUTHENTICATE or GENERATE AC command was sent for this diagnostic.")
        }
    }

    private fun yesNo(value: Boolean): String = if (value) "yes" else "no"
}
