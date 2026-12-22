# Unleashed Capability Porting Plan

## Purpose

Use DarkFlippers Unleashed as a capability and workflow reference for Ghost Tap. Reimplement compatible behavior in Ghost Tap's Android/Kotlin architecture; do not copy GPL-3.0 firmware source, proprietary data, credential dictionaries, or hardware-specific code. Every feature must declare its transport, hardware requirements, safety class, evidence, and verification method.

## Capability coverage matrix

| Domain | Unleashed reference surface | Ghost Tap implementation path | Android-only reality | External hardware path | Initial acceptance evidence |
|---|---|---|---|---|---|
| NFC / ISO14443-A/B | hierarchical discovery, pollers, readers, raw captures, file formats | Android NFC adapter, NfcTech, NfcTagSession, RawProtocolCapture, parser registry | Android NFC controller/OS limits; only exposed technologies and permitted operations | supported USB NFC reader where driver/API exists | preserve UID/ATQA/SAK/ATS/historical bytes and exact APDU TX/RX; identify technology without overclaim |
| EMV / ISO7816 | PPSE/AID selection, GPO, records, TLV diagnostics | EmvEngine + BER-TLV parser + APDU diagnostics | contactless read-only paths exposed by Android; no issuer authorization or secret-key extraction | external smart-card reader where supported | raw APDU log, status words, parsed tags, masked sensitive fields, explicit non-authorization result |
| LF RFID | protocol families, detection, read/write apps | future LF adapter module and capture/parser interfaces | no native LF RFID radio | USB/OTG LF reader/writer with documented protocol/API | adapter capability probe, raw frame retention, supported protocol confidence |
| Sub-GHz | receiver/transmitter, protocol registry, raw .sub captures, modulation/frequency configuration | SubGHz transport plugin, raw pulse/sample capture, decoder registry | no native 300–928 MHz transceiver | CC1101-class USB/OTG bridge or ESP32/CC1101 adapter with verified firmware | frequency/band/region validation, raw timing capture, decoder confidence, receive-only default |
| Infrared | raw receive, decode, remote database, transmit | IR transport plugin and raw timing capture; Termux:API is optional TX backend only | phone IR blaster only if physically present and exposed; most phones cannot receive IR | USB IR receiver/transmitter or ESP32 IR bridge | raw timings retained, protocol decode confidence, TX loopback/verified response where available |
| BLE | scanner, GATT services/characteristics, beacon workflows | existing GattIntelligence + BLE transport/session manager | Android BLE APIs and permissions; OS restrictions apply | BLE USB adapter only if Android host stack supports it | discovery record, service/characteristic map, notification and connection state, no assumed write permission |
| GPIO / UART / I2C / SPI | GPIO app, UART tools, peripheral buses, debug | existing UsbUartViewModel + UsbSerialManager + ESP32 bridge; add adapter profiles | no exposed phone GPIO; USB host serial depends on device/driver | USB-UART bridges, ESP32/MCU adapter, supported USB peripheral bridge | VID/PID/driver identification, baud/framing, raw RX/TX, pin map and voltage warnings |
| iButton / 1-Wire | key detection and protocol handling | future 1-Wire transport plugin | no native reader | USB/OTG 1-Wire adapter | raw ROM bytes, family decode, safe read-only identification |
| USB HID / BadUSB-style automation | USB/BLE HID and scripting | separate explicitly permissioned HID adapter capability | Android is generally USB host, not arbitrary HID gadget; device role varies | supported HID-capable MCU/adapter | typed-script preview, target confirmation, bounded actions, audit log; no stealth execution |
| RPC / device integration | serial/RPC app workflows and CLI | shared device session + RPC transport plugin | USB/network endpoints exposed by Android | USB serial, BLE, Wi-Fi or vendor bridge | framed request/response logs, version/capability negotiation, verified state |
| File formats / libraries | .nfc, .sub, .ir, dictionaries and remote data | import/export layer with schema validators and provenance | app storage and Android document picker | same | round-trip tests, size limits, untrusted-file handling, raw data never discarded |
| Diagnostics / developer tools | debug apps, unit tests, protocol traces | shared diagnostics workspace and parser verification | app logs, Android transport events | adapter diagnostics | reproducible traces, bounded reads, test fixtures, confidence + provenance |

## Shared architecture requirements

1. **Transport adapters** own Android APIs, USB/OTG, Termux, network, and external bridge I/O. A parser must never silently open a radio or transmit.
2. **Device sessions** expose explicit states: unavailable, discovered, connecting, connected, degraded, disconnected, and error. A session is live only when the transport confirms it.
3. **Raw capture first**: retain exact bytes, pulse timings, frame boundaries, timestamps, transport, direction, and provenance before decoding. Unknown data remains exportable.
4. **Evidence-ranked parser registry**: parsers declare supported evidence, safety class, verification, confidence, and output. A failed parser never destroys the capture.
5. **Operation policy**: passive discovery and decoding are default. Bounded read-only operations require a declared request/response contract. Writes, transmissions, emulation, resets, and state changes require a user-visible preview and explicit approval.
6. **Capability negotiation**: show native, Termux-backed, USB/OTG-backed, network-backed, and unsupported capabilities separately. Never advertise a feature as available until hardware/API probing confirms it.
7. **Plain-English routing**: map a request to a capability, acquire/confirm the correct session, open that capability's workspace, and present verified next actions. Do not infer a successful connection from a planned action.
8. **Verification**: every operation reports requested action, actual transport result, response evidence, and whether the intended device state was independently confirmed.
9. **Privacy and safety**: mask payment identifiers and personal data by default; do not recover secret credentials, clone access credentials, bypass rolling-code protections, or perform unauthorized access.

## Implementation sequence

### Foundation already in flight
- EMV enrichment and Android NFC technology evidence.
- Evidence-ranked parser registry.
- Raw protocol capture inspector and passive BER-TLV parser.

### Next shared layers
1. APDU status-word dictionary and diagnostic transcript, wired to raw TX/RX capture.
2. Capture model extensions for timestamp, direction, transport identity, frame boundaries, pulse durations, modulation and frequency metadata.
3. Import/export validators for safe, non-sensitive .nfc/.sub/.ir-compatible captures; no key dictionaries.
4. USB adapter capability registry (VID/PID, interface, driver, supported operations) and persistent connection/session state.
5. Infrared raw timing parser and receive/transmit backend abstraction; Termux:API backend must report actual hardware availability and transmission result.
6. Sub-GHz raw capture/decoder plugin interfaces and CC1101 bridge capability negotiation; receive-only until region and device capability are confirmed.
7. LF RFID and iButton adapter interfaces, then protocol parsers backed by test fixtures.
8. BLE session/notification capture integration with the common raw evidence model.
9. Shared capability workspace UI with per-domain tools, connection state, captures, parsed results, and explicit next actions.

## Acceptance gate for every port

- Unit tests cover valid, malformed, truncated, unknown, and oversized inputs.
- Exact raw capture survives successful and failed parsing.
- No parser transmits; transport actions are separate and policy-gated.
- Hardware requirement and Android limitation are surfaced in the capability record.
- UI connection state is derived from transport evidence.
- Existing Ghost Tap capabilities and tests remain intact.
- License and data provenance are recorded before any source/data reuse.
