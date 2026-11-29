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
    val issuerCertificateRemainderPresent: Boolean,
    val iccCertificateMaterialPresent: Boolean,
    val iccCertificateRemainderPresent: Boolean,
    val staticAuthenticationDataPresent: Boolean,
    val signedDynamicDataPresent: Boolean,
    val cvmListPresent: Boolean,
    val cdol1Present: Boolean,
    val ddolPresent: Boolean,
    val missingObjects: List<String>,
    val verificationStatus: String
)

object EmvDiagnostics {

    private val tagNames = mapOf(
        "4F" to "Application Identifier",
        "50" to "Application Label",
        "57" to "Track 2 Equivalent Data",
        "5A" to "Application PAN",
        "5F20" to "Cardholder Name",
        "5F24" to "Application Expiration Date",
        "5F2A" to "Transaction Currency Code",
        "82" to "Application Interchange Profile",
        "8C" to "CDOL1",
        "8D" to "CDOL2",
        "8E" to "Cardholder Verification Method List",
        "8F" to "CA Public Key Index",
        "90" to "Issuer Public Key Certificate",
        "92" to "Issuer Public Key Remainder",
        "93" to "Signed Static Application Data",
        "94" to "Application File Locator",
        "95" to "Terminal Verification Results",
        "9A" to "Transaction Date",
        "9C" to "Transaction Type",
        "9F02" to "Amount Authorised",
        "9F03" to "Amount Other",
        "9F10" to "Issuer Application Data",
        "9F1A" to "Terminal Country Code",
        "9F26" to "Application Cryptogram",
        "9F27" to "Cryptogram Information Data",
        "9F32" to "Issuer Public Key Exponent",
        "9F34" to "CVM Results",
        "9F36" to "Application Transaction Counter",
        "9F37" to "Unpredictable Number",
        "9F46" to "ICC Public Key Certificate",
        "9F47" to "ICC Public Key Exponent",
        "9F48" to "ICC Public Key Remainder",
        "9F49" to "Dynamic Data Authentication Data Object List",
        "9F4A" to "Static Data Authentication Tag List",
        "9F4B" to "Signed Dynamic Application Data"
    )

    fun describeTagList(label: String, entries: List<Pair<String, Int>>?): String {
        if (entries.isNullOrEmpty()) return "$label: none requested."
        val description = entries.joinToString("; ") { (tag, length) ->
            "$tag ${tagNames[tag] ?: "unmapped EMV data object"} ($length byte(s))"
        }
        return "$label: $description."
    }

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
            issuerCertificateRemainderPresent = issuerRemainder,
            iccCertificateMaterialPresent = iccMaterial,
            iccCertificateRemainderPresent = iccRemainder,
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
            if (recordTags.isNotEmpty()) {
                val observed = recordTags.keys.sorted().take(32).joinToString("; ") { tag ->
                    "$tag ${tagNames[tag] ?: "unmapped EMV data object"}"
                }
                add("Observed EMV data objects (names only): $observed.")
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
                    "issuer certificate/exponent ${yesNo(assessment.issuerCertificateMaterialPresent)}, " +
                    "issuer remainder ${yesNo(assessment.issuerCertificateRemainderPresent)}, " +
                    "ICC certificate/exponent ${yesNo(assessment.iccCertificateMaterialPresent)}, " +
                    "ICC remainder ${yesNo(assessment.iccCertificateRemainderPresent)}, " +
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
