# Unleashed firmware integration

Ghost Tap uses DarkFlippers Unleashed as a capability and protocol reference across the whole product, not as an EMV-only reference.

- Upstream: https://github.com/DarkFlippers/unleashed-firmware
- Branch inspected: `dev`
- Commit inspected: `789ec24e18b20f4bba9fd0873ce5f668b832bcb0`
- Upstream license: GPL-3.0 (see upstream `LICENSE`)

## Integration rule

Unleashed is firmware for Flipper Zero hardware. Its C drivers, HAL, and UI cannot be compiled into the Android application as-is. Ghost Tap adapts portable protocol logic and file formats to Kotlin, and implements hardware operations through Android APIs, Termux, USB/UART, ESP32/VirtualESP32, or dedicated external adapters. Each capability must report its actual backend and evidence level. A catalog entry is a roadmap mapping, not proof that an operation is implemented.

## Cross-product capability map

| Unleashed subsystem | Ghost Tap destination | Adaptation path |
|---|---|---|
| NFC protocol stack and NFC app | NFC / EMV / NFC file lab | Kotlin protocol parsers; Android NFC or external NFC reader |
| LF RFID | LF RFID lab | Format parsers and external LF reader/writer |
| Sub-GHz protocol library and CC1101 driver | Sub-GHz lab | Kotlin passive decoders and raw capture formats; CC1101 adapter backend |
| Infrared encoders/decoders | IR lab | Kotlin timing decoders; USB or ESP32 IR receiver/transmitter |
| iButton / 1-Wire | 1-Wire lab | Identifier parsing; external electrical interface |
| BLE / BLE HID | BLE lab | Android Bluetooth APIs and explicit pairing |
| GPIO / UART | Hardware and USB serial labs | Android USB Host, existing USB-UART and ESP32 bridge |
| USB HID | USB lab | Android USB Host; user-confirmed test operations |
| I2C / SPI | Bus lab | USB or ESP32 bus bridge |

## Non-regression requirements

- Preserve existing EMV, NFC, BLE, Wi-Fi/network intelligence, Termux, USB/UART, ESP32, VirtualESP32, firmware, and raw-capture functions.
- Keep raw bytes and timing evidence lossless even when no decoder recognizes them.
- Never label a protocol as decoded without frame validation.
- Never label a hardware feature as available without its required adapter/backend.
- Keep receive/decode, read-only inspection, and transmit/mutate operations distinct.
- Keep user-selected scope and authorization checks around active operations.
- Track each feature as planned, implemented, test-fixture verified, adapter verified, or hardware verified.

## Licensing and provenance

The upstream repository is GPL-3.0. No upstream implementation files are copied by the initial capability catalog commit. Before importing or deriving code, preserve the relevant copyright notices, include the GPL-3.0 license text and source/provenance reference, and ensure the resulting distribution complies with GPL-3.0. Android-specific reimplementations should be independently authored from protocol specifications and documented behavior where practical; do not strip upstream notices from any code that is actually derived.

## Immediate implementation sequence

1. Expand the protocol parser catalog, starting with IR families and Sub-GHz passive decoders.
2. Expand NFC format/protocol coverage while retaining Ghost Tap's EMV path.
3. Expand LF RFID and iButton parsing with protocol-specific validation and fixture coverage before hardware-dependent acquisition.
4. Add adapter contracts for CC1101, IR, LF RFID, 1-Wire, I2C, and SPI.
5. Bind each workspace to live connection state, capture storage, verified operations, and plain-English command routing.
6. Run regression tests and build an APK after each coherent integration batch.

## Implemented protocol work in Ghost Tap

The following are now implemented in Ghost Tap source (the CI run for the current main revision is the verification gate):

- **Sony SIRC passive IR decoder:** validates 12-, 15-, and 20-bit timing frames, extracts command/address fields, and is registered in the built-in infrared parser registry.
- **Samsung32 passive IR decoder:** validates the 32-bit leader and pulse-distance data, checks the command complement byte, extracts address/command fields, and is registered in the same parser registry.
- **Princeton Sub-GHz passive decoder:** imports signed Flipper RAW timings, validates the sync mark/space and 24 pulse pairs, extracts the 24-bit value, and is registered in a dedicated extensible Sub-GHz raw parser registry.
- **NEC passive IR decoder:** existing inverse-byte validation remains registered alongside SIRC.
- **Lossless source evidence:** decoders consume copies of the timing arrays and do not mutate the original imported capture.

These decoders are software-only protocol analysis. They do not establish a live radio connection or transmit RF/IR. Live acquisition and transmission remain dependent on a compatible, detected adapter and a separately implemented transport workflow.

### Regression and fixture coverage

New tests cover SIRC 12/15/20-bit frames, malformed leader rejection, registry routing, Princeton 24-bit extraction, sync/polarity rejection, incomplete captures, and frequency metadata independence. The Unleashed mapping tests also distinguish portable decoder logic from hardware-dependent acquisition.


### LF RFID and iButton file-format integration

Ghost Tap now includes a read-only Flipper credential-file importer based on the pinned Unleashed file-format documentation:

- **LF RFID .rfid:** validates the Flipper file header/version, recognizes documented protocol identifiers including EM4100, H10301, Indala26, HIDProx and FDX-B, and validates hexadecimal data structure and size.
- **iButton .ibtn:** recognizes current version-2 protocol-specific files (DS1990, DS1992, DS1996, DS1971, DS1420, DSGeneric, Cyfral and Metakom) and legacy version-1 files. Dallas ROM fields are checked for the documented eight-byte size; optional SRAM/EEPROM fields are bounded and validated.
- **Protocol registry integration:** FlipperCredentialFileProtocolParser is available through BuiltInProtocolParsers.createRegistry(), so file evidence can be routed through the shared protocol parser contract.
- **Credential handling:** generic investigation results contain protocol and structural metadata only. Raw credential values are deliberately withheld from generic logs and summaries. This importer validates file structure; it does not write, emulate, or replay credentials.

Tests cover LF RFID and iButton formats, current and legacy versions, malformed hex, unsupported protocols, duplicate fields, invalid Dallas ROM lengths, and built-in registry routing. This is file-import/format support only; it does not mean a physical LF RFID or 1-Wire reader is connected.


### NFC NDEF message parsing

Ghost Tap now includes a bounded, passive NFC Data Exchange Format (NDEF) decoder and registers it in the built-in protocol parser set.

- Validates NDEF message boundaries (MB/ME), record framing, short and long payload-length encodings, optional record IDs, TNF constraints, and truncation/size limits.
- Supports multiple records in one message and rejects unsupported chunked records rather than misinterpreting them.
- Interprets well-known URI records, including URI prefix compression, and well-known Text records with language metadata and UTF-8/UTF-16 payload decoding.
- Reports record type, TNF, optional ID, payload length, and recognized text/URI values while retaining the original raw capture unchanged.
- Binary payloads are summarized by length rather than dumped into generic investigation output.

Tests cover URI and Text records, prefix compression, multiple records, optional IDs, long payload lengths, malformed/truncated messages, unsupported chunking, registry routing, and end-to-end raw-capture preservation. This is passive parsing of supplied NDEF bytes; it does not claim automatic NFC tag discovery or physical NFC hardware validation.


### NFC Forum Type 2 tag memory TLV integration

A second NFC parser now bridges raw Type 2 tag memory images into the NDEF decoder:

- Recognizes NULL, Lock Control, Memory Control, NDEF Message, Proprietary, and Terminator TLVs.
- Handles short and extended two-byte length encodings.
- Bounds all reads against the supplied memory image, validates Lock/Memory Control TLV lengths, rejects duplicate NDEF Message TLVs, and preserves source bytes unchanged.
- Extracts the NDEF message and passes it to the NDEF parser for URI/Text interpretation.
- Routes `nfc-type2`, `nfc-type2-memory`, and `ntag-memory` evidence through the built-in protocol registry.

Tests cover URI extraction from tag memory, extended lengths, control TLVs, truncation, duplicate NDEF TLVs, terminator behavior, registry matching, and the complete raw-capture → Type 2 TLV → NDEF decoding chain. This is passive memory-image parsing; acquisition still depends on a separate NFC transport/session.
