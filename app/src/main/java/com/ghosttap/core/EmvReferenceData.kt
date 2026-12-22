package com.ghosttap.core

/**
 * Small, local EMV reference-data enrichment layer.
 *
 * The Unleashed firmware demonstrates that raw EMV objects become much
 * more useful when AIDs and ISO numeric country/currency codes are
 * resolved into names. This is an independent Kotlin implementation:
 * it does not import or copy Unleashed source or data files.
 *
 * Unknown values remain explicitly unknown; this is a deliberately
 * curated starter table, not a complete ISO registry.
 */
object EmvReferenceData {
    private val aidSchemes = listOf(
        "A000000003" to "Visa",
        "A000000004" to "Mastercard",
        "A000000025" to "American Express",
        "A000000065" to "JCB",
        "A000000152" to "Discover",
        "A000000333" to "UnionPay"
    )

    private val currencies = mapOf(
        36 to "Australian dollar (AUD)",
        124 to "Canadian dollar (CAD)",
        156 to "Chinese yuan (CNY)",
        203 to "Czech koruna (CZK)",
        208 to "Danish krone (DKK)",
        344 to "Hong Kong dollar (HKD)",
        356 to "Indian rupee (INR)",
        392 to "Japanese yen (JPY)",
        410 to "South Korean won (KRW)",
        484 to "Mexican peso (MXN)",
        578 to "Norwegian krone (NOK)",
        643 to "Russian ruble (RUB)",
        702 to "Singapore dollar (SGD)",
        710 to "South African rand (ZAR)",
        752 to "Swedish krona (SEK)",
        756 to "Swiss franc (CHF)",
        826 to "Pound sterling (GBP)",
        840 to "US dollar (USD)",
        949 to "Turkish lira (TRY)",
        978 to "Euro (EUR)",
        986 to "Brazilian real (BRL)"
    )

    private val countries = mapOf(
        36 to "Australia",
        76 to "Brazil",
        124 to "Canada",
        156 to "China",
        250 to "France",
        276 to "Germany",
        344 to "Hong Kong",
        356 to "India",
        380 to "Italy",
        392 to "Japan",
        410 to "South Korea",
        484 to "Mexico",
        554 to "New Zealand",
        702 to "Singapore",
        724 to "Spain",
        756 to "Switzerland",
        826 to "United Kingdom",
        840 to "United States"
    )

    /** Resolves the registered application scheme from the AID RID prefix. */
    fun applicationName(aid: String): String? {
        val normalized = aid.filter { it.isLetterOrDigit() }.uppercase()
        if (normalized.length < 10) return null
        return aidSchemes.firstOrNull { normalized.startsWith(it.first) }?.second
    }

    /** EMV numeric codes are packed BCD in two bytes (for example 08 40 = 840). */
    fun numericCode(bytes: ByteArray?): Int? {
        if (bytes == null || bytes.isEmpty()) return null
        val digits = buildString {
            for (byte in bytes) {
                val value = byte.toInt() and 0xFF
                val high = value ushr 4
                val low = value and 0x0F
                if (high > 9 || low > 9) return null
                append(high)
                append(low)
            }
        }.trimStart('0')
        if (digits.isEmpty()) return 0
        return digits.toIntOrNull()
    }

    fun currencyName(bytes: ByteArray?): String? =
        numericCode(bytes)?.let { currencies[it] }

    fun countryName(bytes: ByteArray?): String? =
        numericCode(bytes)?.let { countries[it] }

    /** Formats EMV YYMMDD BCD as MM/YY, rejecting invalid month/day values. */
    fun formatDate(bytes: ByteArray?): String? {
        if (bytes == null || bytes.size < 3) return null
        val digits = buildString {
            for (byte in bytes.take(3)) {
                val value = byte.toInt() and 0xFF
                val high = value ushr 4
                val low = value and 0x0F
                if (high > 9 || low > 9) return null
                append(high)
                append(low)
            }
        }
        val year = digits.substring(0, 2)
        val month = digits.substring(2, 4).toIntOrNull() ?: return null
        val day = digits.substring(4, 6).toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        return "%02d/%s".format(month, year)
    }

    /** PIN Try Counter (9F17) is meaningful only when the card exposes a nibble value 0–15. */
    fun pinTriesRemaining(bytes: ByteArray?): Int? {
        if (bytes == null || bytes.size != 1) return null
        val value = bytes[0].toInt() and 0xFF
        return value.takeIf { it in 0..15 }
    }
}
