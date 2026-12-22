# Unleashed Firmware Research Map for Ghost Tap

Reference repository: https://github.com/DarkFlippers/unleashed-firmware (dev branch)
Developer documentation: https://wiki.unleashedflip.com/dev/
License: GPL-3.0. Ghost Tap uses the repository as a behavioral/architecture reference and independently implements compatible concepts. Any future direct source reuse requires a separate license-compatibility review.

## Subsystem map

| Unleashed subsystem | Reference locations | Ghost Tap expansion target |
|---|---|---|
| NFC discovery and pollers | `applications/main/nfc`, especially CLI APDU protocol handlers and NFC API | Technology evidence graph, tag-family pollers where Android exposes them, capture history, parser plug-ins, import/export |
| NFC file format | `applications/debug/unit_tests/resources/unit_tests/nfc/*.nfc` | Safe .nfc parser for metadata and raw records, schema/version validation, provenance, sensitive-field handling |
| APDU / ISO7816 | `applications/main/nfc/cli/commands/apdu` | APDU transcript workspace, status-word dictionary, raw TX/RX, bounded read-only diagnostics |
| Sub-GHz | `applications/main/subghz`, `applications/drivers/subghz/cc1101_ext` | External CC1101 bridge negotiation, raw pulse acquisition, frequency/preset metadata, decoder plug-ins, regional limits |
| Sub-GHz file format | `applications/debug/unit_tests/resources/unit_tests/subghz/*.sub` | Implemented passive RAW .sub importer; later add safe protocol metadata parsing and round-trip tests |
| Infrared | `applications/main/infrared`, `applications/debug/unit_tests/resources/unit_tests/infrared` | Raw timing capture, protocol decoders, remote-library importer, explicit transmitter backend and verified result |
| LF RFID | `applications/main/lfrfid`, `applications/debug/unit_tests/tests/lfrfid`, `applications/main/lfrfid/helpers` | Adapter-driven LF reader, EM4100/HID/Indala-style format identification where lawful, raw evidence, no credential cloning |
| iButton / 1-Wire | `applications/main/ibutton` | Adapter-driven ROM/family identification, read-only inspection, Dallas/1-Wire bus abstraction |
| GPIO / UART | `applications/main/gpio`, `applications/main/gpio/usb_uart_bridge.c` | Expand existing USB-UART/ESP32 bridge with pin map, voltage metadata, session health, and safe bus operations |
| BadUSB / HID | `applications/main/bad_usb`, `applications/main/bad_usb/helpers/ducky_script.c` | New HID workspace for device inspection, script parsing/preview, explicit target confirmation; no stealth or unapproved keystroke execution |
| BLE HID / beacon | `applications/main/bad_usb/helpers/ble_hid_ext_profile.c`, `applications/examples/example_ble_beacon` | BLE HID peripheral compatibility, beacon inspection and controlled test advertising where supported |
| I2C / SPI / scripting | `applications/main/extra_resources/resources/apps/Scripts/js_examples/{i2c,spi,gpio,uart_echo,subghz,infrared-send}.js` | Bus adapters, scriptable device workflows, capability discovery, typed parameter validation |
| USB storage | `applications/main/extra_resources/resources/apps/Scripts/js_examples/usbdisk.js` | Android USB host/storage discovery and safe file inspection |
| RPC | `applications/debug/rpc_debug_app` | Versioned RPC transport, request/response framing, error taxonomy, device capability negotiation |
| Debug/test harnesses | `applications/debug/*`, `applications/debug/unit_tests` | Fixture-driven parser tests, transport simulators, hardware-in-loop acceptance tests |

## Confirmed format observations

- Flipper Sub-GHz RAW files declare `Filetype: Flipper SubGhz RAW File`, `Version`, `Frequency`, `Preset`, `Protocol: RAW`, and one or more `RAW_Data` lines. Timing values are signed: positive and negative durations encode alternating signal phases. Ghost Tap's importer retains signed values and metadata without interpreting or replaying them.
- Flipper Sub-GHz key files are a distinct format. The RAW importer rejects them; it does not expose key payloads or create replay actions.
- Flipper NFC device dumps use a versioned text format with fields such as device type, UID, ATQA, SAK, and technology-specific data/pages. A future importer must retain provenance, validate lengths and types, and avoid importing secret key dictionaries or exposing protected credentials.
- Flipper IR test fixtures distinguish raw timing inputs from parsed expected protocol arrays. Ghost Tap should preserve the raw timing trace even when protocol decoding fails.
- The Unleashed test fixture collection demonstrates protocol families beyond NEC, including NEC variants, RC5/RC5x, RC6, SIRC, Samsung32, RCA, Kaseikyo, Pioneer and numerous Sub-GHz families. Presence in the reference is a research target, not a claim that Ghost Tap currently implements them.

## Expansion rules

1. Treat each application family as a potential first-class Ghost Tap workspace.
2. Do not force new domains into the old OperationArea enum; register them through CapabilityDomainRegistry and DeviceTransportRegistry.
3. Separate capture, parsing, transport, session, and operation policy.
4. Keep hardware-dependent features visible as adapter-dependent, not phone-native.
5. Make passive inspection useful even when no decoder exists: preserve exact raw data and export it.
6. Every decoder requires positive fixtures, malformed/truncated fixtures, and explicit confidence/evidence reporting.
7. Do not copy GPL source or bundled data into Ghost Tap without an explicit compatibility decision.
8. No rolling-code bypass, unauthorized credential recovery, stealth HID behavior, or unattended state-changing radio actions.
