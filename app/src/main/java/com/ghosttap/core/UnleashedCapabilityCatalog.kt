package com.ghosttap.core

/**
 * Traceable map from DarkFlippers Unleashed firmware subsystems to Ghost Tap.
 *
 * This catalog is an integration worklist, not a claim that every feature is
 * already executable on Android. Each entry names the upstream source family,
 * the Ghost Tap workspace it feeds, and the backend required to implement it.
 */
enum class UnleashedIntegrationMode {
    ANDROID_NATIVE,
    PORTABLE_PROTOCOL_LOGIC,
    EXTERNAL_ADAPTER_BACKEND,
    TERMUX_TOOL_BACKEND,
    REFERENCE_ONLY
}

data class UnleashedCapabilityMapping(
    val id: String,
    val title: String,
    val upstreamPaths: List<String>,
    val ghostDomainId: String,
    val integrationMode: UnleashedIntegrationMode,
    val protocols: Set<String> = emptySet(),
    val hardwareRequirements: Set<String> = emptySet(),
    val implementationNotes: String
) {
    init {
        require(id.isNotBlank())
        require(title.isNotBlank())
        require(upstreamPaths.isNotEmpty() && upstreamPaths.all { it.isNotBlank() })
        require(ghostDomainId.isNotBlank())
        require(implementationNotes.isNotBlank())
    }
}

object UnleashedCapabilityCatalog {
    const val UPSTREAM_REPOSITORY = "https://github.com/DarkFlippers/unleashed-firmware"
    const val UPSTREAM_BRANCH = "dev"
    const val UPSTREAM_COMMIT = "789ec24e18b20f4bba9fd0873ce5f668b832bcb0"
    const val UPSTREAM_LICENSE = "GPL-3.0"

    val mappings: List<UnleashedCapabilityMapping> = listOf(
        UnleashedCapabilityMapping(
            "nfc", "NFC and contactless protocols",
            listOf("lib/nfc", "applications/main/nfc"),
            "radio.nfc", UnleashedIntegrationMode.PORTABLE_PROTOCOL_LOGIC,
            setOf("ISO14443-A", "ISO14443-B", "ISO-DEP", "ISO15693", "FeliCa", "MIFARE", "DESFire", "Ultralight", "EMV"),
            setOf("Android NFC API or USB NFC reader"),
            "Port protocol parsing and file formats; route live RF operations through Android NFC or an explicitly supported external reader. Keep EMV diagnostics separate."
        ),
        UnleashedCapabilityMapping(
            "lf-rfid", "Low-frequency RFID",
            listOf("applications/main/lfrfid", "lib/lfrfid"),
            "radio.lf_rfid", UnleashedIntegrationMode.EXTERNAL_ADAPTER_BACKEND,
            setOf("EM4100", "HID Prox", "Indala", "FDX-B", "T5577"),
            setOf("125/134 kHz reader/writer adapter"),
            "Adapt format decoders and capture-file handling; reader and writer operations require a compatible external LF front end."
        ),
        UnleashedCapabilityMapping(
            "sub-ghz", "Sub-GHz signal and protocol workbench",
            listOf("lib/subghz", "applications/main/subghz", "applications/drivers/subghz"),
            "radio.subghz", UnleashedIntegrationMode.PORTABLE_PROTOCOL_LOGIC,
            setOf("Princeton", "CAME", "Holtek", "Nice FLO", "Linear", "KeeLoq-family", "raw OOK/FSK"),
            setOf("CC1101-class transceiver with supported Android bridge"),
            "Port passive decoders, modulation metadata, raw capture import/export, and protocol validation. Do not infer replayability or bypass rolling-code protections."
        ),
        UnleashedCapabilityMapping(
            "infrared", "Infrared protocol library",
            listOf("lib/infrared/encoder_decoder", "applications/main/infrared"),
            "radio.infrared", UnleashedIntegrationMode.PORTABLE_PROTOCOL_LOGIC,
            setOf("NEC", "NEC42", "NECext", "RC5", "RC5x", "RC6", "SIRC", "Samsung32", "RCA", "Kaseikyo", "Pioneer"),
            setOf("IR receiver/transmitter via USB or ESP32 bridge"),
            "Port decoders against lossless mark/space timing captures; add transmit only behind a detected and verified IR adapter."
        ),
        UnleashedCapabilityMapping(
            "ibutton-onewire", "iButton and 1-Wire",
            listOf("applications/main/ibutton", "applications/main/onewire", "lib/ibutton"),
            "io.one_wire", UnleashedIntegrationMode.EXTERNAL_ADAPTER_BACKEND,
            setOf("Dallas 1-Wire ROM identifiers"),
            setOf("1-Wire electrical interface adapter"),
            "Adapt identifier parsing and session evidence; phone hardware alone cannot provide the 1-Wire electrical bus."
        ),
        UnleashedCapabilityMapping(
            "ble", "Bluetooth LE and HID",
            listOf("applications/services/bt", "applications/system/hid_app", "applications/main/bad_usb/helpers/ble_hid_ext_profile.c"),
            "radio.ble", UnleashedIntegrationMode.ANDROID_NATIVE,
            setOf("GAP", "GATT", "ATT", "HID over GATT"),
            setOf("Android Bluetooth permissions and compatible peripheral"),
            "Map device discovery, GATT service/characteristic inspection, notifications, and explicit HID pairing to Android Bluetooth APIs."
        ),
        UnleashedCapabilityMapping(
            "gpio-uart", "GPIO, UART, and serial bridge",
            listOf("applications/main/gpio", "applications/debug/uart_echo", "applications/drivers/subghz/cc1101_ext"),
            "io.usb_serial", UnleashedIntegrationMode.EXTERNAL_ADAPTER_BACKEND,
            setOf("UART", "GPIO"),
            setOf("USB-UART or MCU bridge; ESP32 bridge where appropriate"),
            "Reuse transport concepts and protocol framing; preserve Ghost Tap's existing USB serial and VirtualESP32 paths."
        ),
        UnleashedCapabilityMapping(
            "usb-hid", "USB HID and device interface",
            listOf("applications/main/bad_usb", "applications/main/gpio/usb_uart_bridge.c"),
            "usb.hid", UnleashedIntegrationMode.ANDROID_NATIVE,
            setOf("USB HID", "USB serial"),
            setOf("Android USB Host and user-selected USB device"),
            "Port device inspection and safe test workflows only; require explicit user confirmation before any HID output."
        ),
        UnleashedCapabilityMapping(
            "i2c-spi", "I2C and SPI peripheral buses",
            listOf("applications/main/gpio", "targets/f7/furi_hal"),
            "io.i2c", UnleashedIntegrationMode.EXTERNAL_ADAPTER_BACKEND,
            setOf("I2C", "SPI"),
            setOf("USB or ESP32 bus bridge"),
            "Create adapter-neutral bus sessions and device descriptors; do not advertise bus access until a real bridge is detected."
        )
    )

    fun find(id: String): UnleashedCapabilityMapping? = mappings.firstOrNull { it.id == id }

    fun forGhostDomain(domainId: String): List<UnleashedCapabilityMapping> =
        mappings.filter { it.ghostDomainId == domainId }

    fun allUpstreamPaths(): Set<String> = mappings.flatMap { it.upstreamPaths }.toSet()
}
