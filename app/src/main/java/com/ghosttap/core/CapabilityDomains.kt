package com.ghosttap.core

/**
 * Extensible capability taxonomy. A domain is a first-class workspace, not
 * a fixed slot inside an older menu. New plugins may register new domains.
 */
enum class CapabilityDomainKind {
    NFC, ISO7816_EMV, NFC_FILE_FORMATS, LF_RFID, HF_RFID, SUB_GHZ, SUB_GHZ_PROTOCOLS, INFRARED, IR_PROTOCOLS, BLE, BLE_HID, BLUETOOTH_CLASSIC,
    WIFI, ETHERNET, USB, USB_HID, UART, GPIO, I2C, SPI, ONE_WIRE, IBUTTON,
    AUDIO, CAMERA, OPTICAL, SENSORS, STORAGE, USB_STORAGE, FILE_FORMATS, RFID_FORMATS, FIRMWARE,
    DEBUGGING, RPC, SCRIPTING, AUTOMATION, NETWORK_DIAGNOSTICS, UNKNOWN
}

enum class CapabilityAvailability {
    NATIVE_API,
    TERMUX_BACKEND,
    EXTERNAL_ADAPTER,
    SOFTWARE_ONLY,
    NOT_PRESENT,
    NOT_YET_IMPLEMENTED,
    UNKNOWN
}

enum class CapabilityEvidenceLevel {
    HARDWARE_PROBED,
    OS_API_CONFIRMED,
    SOURCE_IMPLEMENTED,
    TEST_FIXTURE_ONLY,
    DOCUMENTED_REFERENCE,
    UNVERIFIED
}

data class CapabilityDomain(
    val id: String,
    val title: String,
    val kind: CapabilityDomainKind,
    val description: String,
    val availability: CapabilityAvailability,
    val evidence: CapabilityEvidenceLevel,
    val transports: Set<String> = emptySet(),
    val requiredHardware: Set<String> = emptySet(),
    val supportedProtocols: Set<String> = emptySet(),
    val workspaceRoute: String? = null,
    val parentId: String? = null,
    val tags: Set<String> = emptySet()
) {
    init {
        require(id.isNotBlank())
        require(title.isNotBlank())
        require(description.isNotBlank())
        require(transports.none { it.isBlank() })
        require(requiredHardware.none { it.isBlank() })
        require(supportedProtocols.none { it.isBlank() })
        require(workspaceRoute == null || workspaceRoute.isNotBlank())
        require(parentId == null || parentId.isNotBlank())
    }
}

/**
 * Registry for independent tool families. It intentionally does not depend
 * on IntelCapability or OperationArea: domains can exist before an executable
 * operation exists, and new domains do not require editing an old enum.
 */
class CapabilityDomainRegistry(initial: Iterable<CapabilityDomain> = emptyList()) {
    private val domains = linkedMapOf<String, CapabilityDomain>()

    init {
        initial.forEach(::register)
    }

    @Synchronized
    fun register(domain: CapabilityDomain) {
        require(domain.id !in domains) { "Capability domain already registered: ${domain.id}" }
        require(domain.parentId == null || domain.parentId != domain.id)
        domains[domain.id] = domain
    }

    @Synchronized
    fun replace(domain: CapabilityDomain) {
        require(domain.id in domains) { "Cannot replace an unknown capability domain: ${domain.id}" }
        domains[domain.id] = domain
    }

    @Synchronized
    fun get(id: String): CapabilityDomain? = domains[id]

    @Synchronized
    fun all(): List<CapabilityDomain> = domains.values.toList()

    @Synchronized
    fun byKind(kind: CapabilityDomainKind): List<CapabilityDomain> =
        domains.values.filter { it.kind == kind }

    @Synchronized
    fun byAvailability(availability: CapabilityAvailability): List<CapabilityDomain> =
        domains.values.filter { it.availability == availability }

    @Synchronized
    fun childrenOf(parentId: String): List<CapabilityDomain> =
        domains.values.filter { it.parentId == parentId }

    @Synchronized
    fun search(query: String): List<CapabilityDomain> {
        val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return emptyList()
        return domains.values.filter { domain ->
            val haystack = listOf(
                domain.id, domain.title, domain.description, domain.kind.name,
                domain.tags.joinToString(" "), domain.supportedProtocols.joinToString(" "),
                domain.requiredHardware.joinToString(" "), domain.transports.joinToString(" ")
            ).joinToString(" ").lowercase()
            terms.all { it in haystack }
        }
    }
}

/** Seed catalog for major tool families; availability is deliberately honest. */
object BuiltInCapabilityDomains {
    fun createRegistry(): CapabilityDomainRegistry = CapabilityDomainRegistry(listOf(
        CapabilityDomain("radio.nfc", "NFC Lab", CapabilityDomainKind.NFC,
            "Discover Android-exposed NFC technologies, preserve raw metadata, and run supported tag diagnostics.",
            CapabilityAvailability.NATIVE_API, CapabilityEvidenceLevel.OS_API_CONFIRMED,
            setOf("Android NFC"), supportedProtocols = setOf("ISO14443-A", "ISO14443-B", "ISO-DEP", "NFC-V", "FeliCa", "NDEF"),
            workspaceRoute = "nfc_tools", tags = setOf("contactless", "tag", "reader")),
        CapabilityDomain("radio.emv", "EMV and Smart Card Lab", CapabilityDomainKind.ISO7816_EMV,
            "Inspect exposed payment-application metadata and passively decode captured ISO7816/EMV responses.",
            CapabilityAvailability.NATIVE_API, CapabilityEvidenceLevel.SOURCE_IMPLEMENTED,
            setOf("Android NFC IsoDep"), supportedProtocols = setOf("ISO7816-4", "EMV", "BER-TLV"),
            workspaceRoute = "emv_lab", parentId = "radio.nfc", tags = setOf("apdu", "smart card", "payment")),
        CapabilityDomain("radio.ble", "Bluetooth LE Lab", CapabilityDomainKind.BLE,
            "Discover BLE devices and inspect services, characteristics, and permitted notifications.",
            CapabilityAvailability.NATIVE_API, CapabilityEvidenceLevel.OS_API_CONFIRMED,
            setOf("Android Bluetooth LE"), supportedProtocols = setOf("GATT", "ATT", "GAP"),
            workspaceRoute = null, tags = setOf("bluetooth", "gatt")),
        CapabilityDomain("radio.subghz", "Sub-GHz Radio Lab", CapabilityDomainKind.SUB_GHZ,
            "Capture and analyze supported sub-GHz signals through a compatible external radio adapter.",
            CapabilityAvailability.EXTERNAL_ADAPTER, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("USB OTG adapter bridge"), setOf("CC1101-class transceiver"),
            workspaceRoute = null, tags = setOf("rf", "radio", "ook", "fsk")),
        CapabilityDomain("radio.infrared", "Infrared Lab", CapabilityDomainKind.INFRARED,
            "Preserve pulse timings, decode supported protocols, and use a verified IR receiver/transmitter.",
            CapabilityAvailability.EXTERNAL_ADAPTER, CapabilityEvidenceLevel.SOURCE_IMPLEMENTED,
            setOf("USB OTG IR adapter", "ESP32 IR bridge", "Termux:API TX when hardware exists"),
            setOf("IR receiver and/or emitter"), supportedProtocols = setOf("NEC"),
            tags = setOf("ir", "remote", "consumer electronics")),
        CapabilityDomain("radio.lf_rfid", "Low-Frequency RFID Lab", CapabilityDomainKind.LF_RFID,
            "Identify and inspect LF RFID tags using a compatible external reader.",
            CapabilityAvailability.EXTERNAL_ADAPTER, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("USB OTG RFID adapter"), setOf("125/134 kHz reader"),
            tags = setOf("125khz", "134khz", "proximity")),
        CapabilityDomain("radio.hf_rfid", "High-Frequency RFID Lab", CapabilityDomainKind.HF_RFID,
            "Extend NFC workflows to supported HF RFID adapters and protocol-specific parsers.",
            CapabilityAvailability.EXTERNAL_ADAPTER, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("USB OTG HF reader"), setOf("13.56 MHz reader"),
            tags = setOf("13.56mhz", "mifare", "iso15693")),
        CapabilityDomain("io.usb_serial", "USB and Serial Lab", CapabilityDomainKind.UART,
            "Detect supported USB serial bridges, maintain live sessions, and capture raw RX/TX data.",
            CapabilityAvailability.NATIVE_API, CapabilityEvidenceLevel.SOURCE_IMPLEMENTED,
            setOf("Android USB Host"), setOf("USB-UART adapter"),
            supportedProtocols = setOf("UART"), workspaceRoute = "usb_uart",
            tags = setOf("usb", "serial", "ch340", "cp210x")),
        CapabilityDomain("io.gpio", "GPIO and Board Lab", CapabilityDomainKind.GPIO,
            "Control GPIO through supported ESP32 or MCU bridge firmware with pin and voltage metadata.",
            CapabilityAvailability.EXTERNAL_ADAPTER, CapabilityEvidenceLevel.SOURCE_IMPLEMENTED,
            setOf("ESP32 bridge", "USB MCU bridge"), setOf("GPIO-capable MCU"),
            tags = setOf("esp32", "digital io", "pins")),
        CapabilityDomain("io.i2c", "I2C Bus Lab", CapabilityDomainKind.I2C,
            "Probe and inspect I2C devices through a supported bridge; no direct phone GPIO is assumed.",
            CapabilityAvailability.EXTERNAL_ADAPTER, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("USB or ESP32 bus bridge"), setOf("I2C adapter"),
            tags = setOf("bus", "peripheral")),
        CapabilityDomain("io.spi", "SPI Bus Lab", CapabilityDomainKind.SPI,
            "Inspect SPI peripherals through a supported external bus bridge.",
            CapabilityAvailability.EXTERNAL_ADAPTER, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("USB or ESP32 bus bridge"), setOf("SPI adapter"),
            tags = setOf("bus", "flash", "peripheral")),
        CapabilityDomain("io.one_wire", "1-Wire and iButton Lab", CapabilityDomainKind.ONE_WIRE,
            "Read supported 1-Wire device identifiers through a compatible adapter.",
            CapabilityAvailability.EXTERNAL_ADAPTER, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("USB OTG 1-Wire bridge"), setOf("1-Wire reader"),
            tags = setOf("ibutton", "onewire", "rom id")),
        CapabilityDomain("usb.hid", "USB HID Lab", CapabilityDomainKind.USB_HID,
            "Inspect and interact with explicitly selected HID devices using Android USB host APIs.",
            CapabilityAvailability.NATIVE_API, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("Android USB Host"), tags = setOf("keyboard", "mouse", "hid")),
        CapabilityDomain("network.wifi", "Wi-Fi and Network Lab", CapabilityDomainKind.WIFI,
            "Discover and diagnose reachable network services using Android and Termux-supported tools.",
            CapabilityAvailability.NATIVE_API, CapabilityEvidenceLevel.SOURCE_IMPLEMENTED,
            setOf("Android network APIs", "Termux"), tags = setOf("tcp", "udp", "dns", "network")),
        CapabilityDomain("device.firmware", "Firmware and Device Lab", CapabilityDomainKind.FIRMWARE,
            "Inspect firmware images, validate metadata, and flash only through a compatible verified transport.",
            CapabilityAvailability.SOFTWARE_ONLY, CapabilityEvidenceLevel.SOURCE_IMPLEMENTED,
            setOf("File provider", "USB serial", "ESP32 bridge"),
            tags = setOf("bin", "flash", "firmware", "validation")),
        CapabilityDomain("radio.ir_protocols", "Infrared Protocol Library", CapabilityDomainKind.IR_PROTOCOLS,
            "Recognize supported IR protocols from imported or hardware-captured timing traces; each decoder must validate its frame structure.",
            CapabilityAvailability.SOFTWARE_ONLY, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("Raw signal capture"), supportedProtocols = setOf("NEC", "NEC42", "NECext", "RC5", "RC5x", "RC6", "SIRC", "Samsung32", "RCA", "Kaseikyo", "Pioneer"),
            parentId = "radio.infrared", tags = setOf("decoder", "protocol library", "remote")),
        CapabilityDomain("radio.subghz_protocols", "Sub-GHz Protocol Library", CapabilityDomainKind.SUB_GHZ_PROTOCOLS,
            "Decode imported or captured raw pulse streams using validated protocol-specific parsers; rolling-code systems remain non-replayable and unsupported for bypass.",
            CapabilityAvailability.SOFTWARE_ONLY, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("Raw signal capture"), supportedProtocols = setOf("Princeton", "CAME", "KeeLoq-family metadata", "Holtek", "Nice FLO", "Linear", "Somfy"),
            parentId = "radio.subghz", tags = setOf("decoder", "protocol library", "raw")),
        CapabilityDomain("files.nfc", "NFC Capture File Lab", CapabilityDomainKind.NFC_FILE_FORMATS,
            "Validate and inspect compatible NFC dump files, preserving raw fields while excluding secret-key recovery and credential cloning workflows.",
            CapabilityAvailability.SOFTWARE_ONLY, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("Android document picker"), supportedProtocols = setOf("Flipper .nfc"),
            parentId = "radio.nfc", tags = setOf("import", "export", "file format")),
        CapabilityDomain("files.rfid", "RFID Capture File Lab", CapabilityDomainKind.RFID_FORMATS,
            "Inspect documented RFID capture metadata and raw evidence with provenance and strict size validation.",
            CapabilityAvailability.SOFTWARE_ONLY, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("Android document picker"), tags = setOf("import", "export", "file format")),
        CapabilityDomain("usb.storage", "USB Storage and File Systems", CapabilityDomainKind.USB_STORAGE,
            "Inspect supported USB mass-storage devices and imported firmware/capture files through Android document and USB host APIs.",
            CapabilityAvailability.NATIVE_API, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("Android USB Host", "Storage Access Framework"), setOf("USB mass-storage device"),
            tags = setOf("usb", "mass storage", "files")),
        CapabilityDomain("radio.ble_hid", "Bluetooth HID Lab", CapabilityDomainKind.BLE_HID,
            "Inspect and pair explicitly selected BLE HID peripherals with user-visible permission and connection state.",
            CapabilityAvailability.NATIVE_API, CapabilityEvidenceLevel.DOCUMENTED_REFERENCE,
            setOf("Android Bluetooth LE"), supportedProtocols = setOf("HID over GATT"),
            parentId = "radio.ble", tags = setOf("keyboard", "mouse", "human interface")),
        CapabilityDomain("dev.protocols", "Protocol Workbench", CapabilityDomainKind.DEBUGGING,
            "Inspect raw captures, run evidence-ranked parsers, compare frames, and export diagnostics.",
            CapabilityAvailability.SOFTWARE_ONLY, CapabilityEvidenceLevel.SOURCE_IMPLEMENTED,
            setOf("Capture store", "Parser registry"), tags = setOf("hex", "decoder", "parser", "trace")),
        CapabilityDomain("dev.rpc", "RPC and Automation Lab", CapabilityDomainKind.RPC,
            "Build bounded request/response integrations over supported USB, BLE, and network sessions.",
            CapabilityAvailability.SOFTWARE_ONLY, CapabilityEvidenceLevel.SOURCE_IMPLEMENTED,
            setOf("USB", "BLE", "Network"), tags = setOf("rpc", "automation", "integration")),
        CapabilityDomain("dev.scripting", "Scripting and Workflow Lab", CapabilityDomainKind.SCRIPTING,
            "Compose repeatable workflows across verified capabilities with explicit action policies.",
            CapabilityAvailability.TERMUX_BACKEND, CapabilityEvidenceLevel.SOURCE_IMPLEMENTED,
            setOf("Termux bridge", "Ghost Tap operation engine"), tags = setOf("scripts", "workflow", "termux"))
    ))
}
