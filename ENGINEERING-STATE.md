# Ghost Tap — Engineering State / Handoff Checkpoint

Checkpoint date: 2026-12-10 (America/Los_Angeles)
Canonical repository: https://github.com/stxpaxaig/GhostTap
Canonical branch: `main`
Current main head at checkpoint: `752c7e8a9ac6efa34c604beb3e76ab83587faa20` (documentation reconciled after the `3a250cfd` source commit).
Historical baseline: `5d53804987e663a871445acc3817abc08f5a5810` (2026-12-01); see Section 17 for current build and handoff state.

This file is the engineering handoff record. Update it whenever implementation, protocol references, verified behavior, or build status changes. Do not infer implementation from a capability catalog or roadmap.

## 1. Current repository and build state

- Repository: `stxpaxaig/GhostTap`, default branch `main`.
- Latest source commit at checkpoint: `5d53804987e663a871445acc3817abc08f5a5810` — “Register passive Flipper IR file parser”.
- GitHub Actions run: https://github.com/stxpaxaig/GhostTap/actions/runs/46798329586
- Run ID: `46798329586`; head SHA: `5d53804987e663a871445acc3817abc08f5a5810`.
- Verified CI result: **both jobs succeeded**:
  - Build and package Ghost Tap APK — success.
  - Compile and run JVM unit tests — success.
- APK artifact: workflow artifact named `ghosttap-debug`, artifact ID `15565122137`, approximately 52.7 MB, retained until 2027-03-02. Download from the Actions run above.
- JVM test report artifact: `ghosttap-jvm-test-reports`, artifact ID `15565410960`.
- This verifies source compilation, APK packaging, and JVM unit tests. It does **not** prove the new parser has been installed on the user's phone or that any external hardware has been tested.
- Latest source changes are already committed directly to `main`; no uncommitted local working tree is accessible from this GitHub connector, so this checkpoint records the remote state rather than claiming a local workspace was synchronized.

## 2. Product intent and non-regression rules

Ghost Tap is an Android-first device/network investigation and control platform. Its intended workflow is: discover unfamiliar devices/interfaces/signals; identify likely protocols and capabilities; choose a suitable backend/tool; connect; verify and maintain a live session; accept plain-English intent; route the user to the relevant capability workspace; report verified results.

Do not reduce it to a Termux command launcher, a static command list, a scanner-only app, or an AI demo. Preserve existing functions, including EMV/card reading, NFC, BLE, Wi-Fi/network investigation, USB/UART, ESP32/VirtualESP32, firmware workflows, raw capture handling, and Termux-backed operations. AI integration is not a verified product capability and must not be advertised as working without evidence.

User's target UI remains a lab-style command center with functional capability tiles and separate workspaces. A home command should route to the appropriate function page; that page must show actual connection state and relevant next actions. Do not revert to the old Muse-style command-list UI.

Scope rule: passive discovery and observation of nearby networks/devices may identify things not owned by the user. Active testing, credential access, replay, mutation, or control of third-party systems must remain within authorized scope.

## 3. Verified operational facts supplied by user (not independently hardware-tested in this checkpoint)

- Ghost Tap and VirtualESP32 are separate APKs.
- User previously confirmed bidirectional PING/PONG between Ghost Tap and VirtualESP32 and a GPIO4 switch working in both directions.
- User reported VirtualESP32 can respond without manually opening its app.
- User reported Ghost Tap can flash a physical ESP32 board through a phone-connected USB-UART path.
- Termux 0.118.3 is installed separately. User ran the Ghost Tap Tasker scripts/commands and confirmed all three checks passed and Termux responded. The Ghost Tap app is intended to use Termux as a backend without presenting a separate Termux screen.
- These are user-reported operational facts; distinguish them from CI-only evidence.

## 4. Current source implementation verified in repository

The following protocol/file-analysis work exists in source and is covered by JVM tests as applicable:

- Unleashed capability catalog: `UnleashedCapabilityCatalog.kt` and tests; maps major Flipper/Unleashed subsystem families. A catalog entry is not proof of hardware support.
- Passive IR decoders: NEC, Sony SIRC (12/15/20-bit), Samsung32; registered in the built-in IR parser registry.
- Passive Sub-GHz decoder: Princeton raw timing decoder with sync/pulse validation and a dedicated parser registry.
- Flipper credential-file importer: `FlipperCredentialFileParser.kt` handles read-only LF RFID `.rfid` and iButton `.ibtn` file structures, including documented protocol identifiers and validation. It does not acquire, write, emulate, or replay credentials.
- NFC NDEF parser: bounded passive NDEF record parser with URI/Text decoding, record validation, multi-record handling, raw-byte retention.
- NFC Type 2 TLV parser: parses supplied Type 2 memory images, extracts NDEF TLV and passes payload to NDEF parser. This is not a live NFC reader/acquisition implementation.
- Latest addition: `FlipperInfraredFileParser.kt` imports Flipper `.ir` text files, parsed protocol entries and raw timing captures, and routes through the built-in parser registry. Current imported protocol names include NEC, NECext, NEC42, Samsung32, RC5, RC5X, RC6, SIRC, Kaseikyo, RCA, and Pioneer.
- Raw capture evidence is retained; parsers are passive analysis. No live radio/IR acquisition or transmission is implied by these decoders/importers.

Key latest commits:
- `5a92d5dcb18dcf5f7afe60e73398bd0f041ec0e9` — Flipper IR file importer.
- `79d2d50785a57a19c4bc47f0ec6edef603a169c8` — Flipper IR importer tests.
- `5d53804987e663a871445acc3817abc08f5a5810` — register importer.
- NFC Type 2/NDEF chain: `24414ffb7c5194bf69e36e96e02fdddd034edd69`, `de83765330e2a4985eed66377610721958555c65`, `be5e4605f0e6384029da0099158f46d8b97fa743`, `cb6d9ee1c6ca3e7f2a9a51f8d0265302b1f7183b`, `e8879126f0b14aed5c15f522950ed64787f8d71c`.

## 5. Engineering references and repositories

### Primary protocol/capability reference
- DarkFlippers Unleashed firmware: https://github.com/DarkFlippers/unleashed-firmware
- Branch inspected: `dev`
- Pinned reference commit recorded in `UNLEASHED-INTEGRATION.md`: `789ec24e18b20f4bba9fd0873ce5f668b832bcb0`
- Upstream license: GPL-3.0. Preserve attribution and notices for any derived/copied code; check distribution compliance before importing upstream implementation files.
- Upstream developer wiki: https://wiki.unleashedflip.com/dev/
- Local integration map: `UNLEASHED-INTEGRATION.md`.
- Use Unleashed as an ongoing reference across NFC, LF RFID, Sub-GHz/CC1101, IR, iButton/1-Wire, BLE, GPIO/UART, USB HID, I2C/SPI, plugins, capture formats, and hardware workflows. It is not a single one-time lookup and not an Android hardware substitute.

### Other repositories reviewed as references (not evidence of integration)
- FlipperZeroEmu: https://github.com/KaraZajac/FlipperZeroEmu — reviewed as a related emulator project; not to be treated as Ghost Tap's hardware backend.
- termuxflipper: https://github.com/Bless419/termuxflipper — reviewed as a Termux/Flipper-related reference; no claim that its code is integrated.
- Termux-IRBlaster: https://github.com/7wp81x/Termux-IRBlaster — reviewed as an IR/Termux reference; no claim of integration.
- AndroidForge: https://github.com/stxpax/AndroidForge — user's build/source trail for generating installable Ghost Tap APK artifacts. Do not confuse it with the canonical Ghost Tap source repository.
- Ghost Tap canonical source remains https://github.com/stxpaxaig/GhostTap.

### Levoit purifier / ESP32 research references
- Device model: Levoit LAP-C201S-MUSW (user refers to it as the 201S purifier); board has ESP32 directly on it.
- Previously reviewed: https://github.com/esphome-levoit/esphome-levoit-air-purifier (Levoit ESPHome integration reference), https://github.com/vigue/me (conversion/reference work), https://github.com/mediarath/Levoit-Air-Purifier (local-control reference), and https://github.com/rospogrigio/Levoit-ESPHome (ESPHome project reference). Verify exact current repository URLs/availability before relying on them; repository references are research leads, not proof of stock OTA protocol.
- User previously used the VSync app to pair/control the purifier over its existing wireless connection and observed it online. Do not assume the app name, transport, or protocol until confirmed on-device.
- The original blocker was lack of a verified stock firmware image and/or documented stock firmware flashing/update protocol for this exact board/revision.

## 6. Levoit OTA/update-capture experiment — proposed, not yet performed

Hypothesis: the purifier's normal stock-app update flow may reveal useful update metadata and possibly the firmware transfer path. Ghost Tap can observe the phone's own network traffic and local discovery/connection events only to the extent Android permissions, routing, encryption, and network topology permit.

Important limits:
- If the phone app and purifier communicate over TLS/HTTPS, packet capture normally reveals endpoints, timing, sizes, and protocol metadata, not plaintext firmware or application messages.
- If the app transfers firmware locally over an unencrypted local protocol, a capture may reveal the request/response framing and perhaps the image bytes.
- If the purifier downloads firmware directly from a cloud server, the phone may only trigger or authorize the update; the actual firmware transfer may occur purifier-to-cloud and may not traverse the phone at all.
- A normal Android app cannot automatically sniff all Wi-Fi traffic merely by being open. A VPN-based capture sees traffic routed through the phone's VPN; it does not see independent purifier-to-router traffic. Monitor mode requires compatible Wi-Fi hardware/driver support and is not provided by ordinary Android Wi-Fi.
- Aircrack-ng is not a universal solution for this. It can assist with supported 802.11 capture/analysis when compatible hardware and authorized scope exist; it does not decrypt modern TLS or magically reveal firmware.
- Do not press Update until the exact purifier/app identity, firmware version, update source, and safe rollback/recovery situation are understood. An interrupted or failed update can brick the board.

Suggested evidence-first procedure when ready:
1. Record board markings/revision, purifier model, app exact name/version, current firmware version, and whether the purifier is connected to the same Wi-Fi network as the phone.
2. Capture a baseline with the purifier idle, then while opening the app and checking device status.
3. Identify whether the app talks to the purifier over BLE, local Wi-Fi, cloud, or a combination. Use Android app logs/connection metadata and router-side capture if available.
4. Inspect the app's update screen and record update metadata without initiating the update.
5. Only if the update source and recovery path are understood, initiate a controlled update while recording traffic at the correct observation point (phone, router/AP, or local interface).
6. Determine whether the image is transferred to the phone, directly to the purifier, or from cloud to purifier; determine encryption/signature/container format.
7. Preserve any legitimately obtained firmware image unchanged and hash it. Analyze image headers, partition layout, ESP32 image format, version/build metadata, and signature/secure-boot constraints before attempting any flash.
8. Do not flash until the exact board target, flash layout, bootloader/partition requirements, and recovery method are established.

Potential outcome: this may provide a stock firmware image or enough update protocol detail to implement a compatible update/flash path. It is not guaranteed. A captured OTA exchange may only provide encrypted transport metadata.

## 7. Physical hardware truth

Ghost Tap software can be designed and implemented here, but physical hardware cannot be manufactured, soldered, wired, or bench-tested by the assistant. Hardware must be acquired and assembled by a person/manufacturer, then physically validated. VirtualESP32 can test software messaging/logic but cannot reproduce physical RF/electrical behavior or substitute for real hardware.

## 8. Next engineering work (do not silently change priority)

1. Continue Unleashed-informed protocol/file importers and parser tests while preserving provenance and license compliance.
2. Inspect existing transport/backend code before adding another bridge; avoid duplicate architecture.
3. Keep a strict implementation state per feature: planned, source-implemented, fixture-tested, adapter-connected, hardware-tested.
4. For the Levoit experiment, first identify the exact VSync app and board revision and map the OTA topology. Do not assume a packet capture from the phone will include the purifier's firmware download.
5. Preserve the user's existing working functions; no removal or replacement without explicit instruction.


## 10. Shizuku / Sui backend (2026-12-06)

- Reviewed https://github.com/krishna3163/OmniShizuku, including its Shizuku Connectors guide, ADB startup state-machine documentation, and PorterShell UserService implementation.
- OmniShizuku is GPL-3.0. No OmniShizuku source code has been copied into Ghost Tap; its documented patterns were used as engineering reference only.
- Added the official MIT-licensed Shizuku API and provider dependencies at version 13.1.5, plus the required `ShizukuProvider` manifest entry.
- Added a Shizuku UserService AIDL contract and a dedicated service implementation. Its interface exposes five fixed read-only diagnostics only; arbitrary shell text is not accepted.
- Added ShizukuClient lifecycle/permission handling, ShizukuViewModel, and a dedicated Android privileged-backend workspace.
- Registered Shizuku/Sui as a peer engine alongside Termux and published its read-only diagnostics into the capability registry.
- Current diagnostics: execution identity, device properties, third-party package list, battery state, and Wi-Fi state.
- All Shizuku operations remain `verified=false` until exercised on a physical phone. CI compilation does not prove binder acquisition, permission grant, UserService startup, or command results.
- Full design, source links, allowlist, privilege boundaries and deferred work: `docs/SHIZUKU-INTEGRATION.md`.


## 11. Phone-only Shizuku execution expansion (2026-12-06)

- Commit `afabd19d57a0875ae6986c923cedfe8c3673f679` expands the fixed Shizuku UserService allowlist with five additional read-only operations: process table, storage usage, kernel memory snapshot, network interfaces, and package permission declarations.
- These operations use fixed argv definitions; no arbitrary user-provided shell strings are accepted.
- Commit `20172dbee8b30acb22d77cb5cfc22f6499e2e64b` attaches `ShizukuViewModel` to the shared `OperationContext` and publishes all ten Shizuku read-only tools into the same operation registry/picker used by other phone-only capabilities.
- The operations require Shizuku/Sui to be running, Ghost Tap permission to be granted, and the UserService to connect. They are source-implemented but remain `verified=false` until run on a physical phone.
- GitHub Actions build run 712 (commit `afabd19...`) and run 713 (commit `20172db...`) were queued/in progress at checkpoint update time; do not claim build success until terminal success is observed.
- This is a real expansion of phone-only system inspection and shared-operation routing. It is not yet a general Shizuku mutation executor; settings changes and other higher-impact actions still need structured allowlisted operations, permission/risk checks, and explicit confirmation.


## 12. Command-first BLE layout and truthful Termux result handling (2026-12-06)

- Commit `4ba6ed90187807cd733fcedd63d6e768045287a4` moves the passive BLE live-packet feed out of the GUIDE panel and places it after the BLE prepared/action panels (GATT control, map, raw, SPP and printer). Learned controls remain in GUIDE. This implements the requested command-first ordering; passive live readings no longer interrupt the path to hands-on controls.
- Commit `0fb103fac0b0f7bf5a48bd4d080511829a680a31` changes the Termux script-library refresh operation to await the actual Termux script execution result instead of reporting success immediately after fire-and-forget dispatch. The returned library contents still arrive asynchronously through the Termux bridge's library event.
- The same commit expands ShizukuEngine's advertised capability titles from five to all ten registered fixed read-only operations.
- CI run 714 (commit `4ba6ed9...`) and the follow-up run for `0fb103f...` must be checked before claiming build success. Neither UI order nor these source edits have been physically exercised on the user's phone in this checkpoint.

## 13. Shizuku execution truthfulness and full backend evidence (2026-12-07)

- Commit `00e277f50f08eb00bc8e292f8e93a7e2774f006f` added `ShizukuCommandResult.kt` and changed `ShizukuViewModel.runReadOnlyDiagnostic` to parse the UserService process status. A returned string is no longer treated as success by itself: only exit code 0 succeeds; non-zero exits, timeouts, and output without a verifiable exit code fail.
- Commit `bf932158b05f8247b3b770c0a5428285304e8482` completes the evidence path: both branches of shared `verifyContent` retain up to 3,000 characters. This preserves detailed Termux state, exit code, stdout, and stderr through the common operation runner instead of silently truncating evidence to 300 characters.
- Added JVM tests for Shizuku zero/non-zero exit codes, timeout and unstructured output, plus detailed evidence preservation and the 3,000-character cap.
- GitHub Actions run 722 for commit `bf932158b05f8247b3b770c0a5428285304e8482` completed successfully: Android APK build and JVM unit-test job both passed. Verified APK: 61,696,471 bytes; SHA-256 `6182b1b3a9b7038eab4b56de3cb9e09039d6d820d2681effbc4f5b05a8f9d1a3`.
- The shared operation registry publishes Termux, Shizuku, NFC/EMV, BLE, USB/UART, network, visual, and system operations into the common capability engine. This is software integration evidence, not proof of physical runtime on a particular phone or attached adapter.
- Shizuku, Termux, NFC/EMV and hardware-backed capabilities remain `verified=false` where no real-device or target-hardware test has been completed. Android build/test success does not substitute for phone-side permission, binder, NFC, Bluetooth, USB, or external-adapter validation.


## 14. Unified world intelligence foundation (2026-12-08)

- Architecture specification added: `GHOST-TAP-UNIFIED-INTELLIGENCE.md`. It defines Ghost Tap as one expandable world-discovery, understanding, communication and execution system; it explicitly prohibits a parallel planner, capability registry, or memory database.
- Unknown-first encounter model added: `app/src/main/java/com/ghosttap/core/vnic/WorldEncounter.kt`.
  - Every encounter begins with identity `UNKNOWN`.
  - Evidence grades are separate: HYPOTHESIS, REFERENCE, SIMULATED, OBSERVED, CONNECTED, VERIFIED.
  - Candidate identities must cite evidence from the same encounter.
  - Physical identity confirmation requires VERIFIED physical-world evidence, and the verification evidence must be explicitly cited by that candidate.
  - The world-capability surface reads the existing `CapabilityRegistry`; it is not a second registry.
  - Encounter evidence can be retained in the existing `VnicMemoryStore` / `vnic.db`.
  - `VnicCore.processEncounter` feeds the encounter into the existing VNIC cognition lifecycle rather than introducing a second brain.
- `GhostTapViewModel.upsertTarget` now feeds its live discovered ScanTargets into world encounters. Current source coverage through this path includes BLE, Bluetooth Classic, NFC, USB, NSD/network services, and Android sensors. Classifier output is recorded only as an unconfirmed candidate; a scan label does not become a confirmed identity.
- The VNIC "Ask the brain about this device" path now supplies the actual encounter evidence, candidate status, and explicit unknown-identity instruction.
- Added JVM tests for unknown-by-default, reference/simulation non-promotion, verified physical confirmation, and encounter-local evidence provenance.
- Commits:
  - `1c9ff7d570130663d5b6a6fe32817ade574551f7` — architecture specification.
  - `8e18bc46b93a35d12cf14b61aa72cdf5faf6fccc` — encounter model.
  - `eb4cf5850cdec863a484d44dda527fd824d9debb` — encounter tests.
  - `462baf053bde9b179225118b25905c0335dc7da6` — VNIC encounter adapter.
  - `55f4f221840ca289d36997749c05b084b5a8674b` — live discovery target ingestion.
  - `78c58e4f273000eceb25bdffa80d6ae610c543b1` — identity verification evidence binding.
  - `21125897806ec24f4e4848de5c7caa216fcc6d19` — test updated for strict verification evidence.
  - `a12405bb85e7fb7d1fe39c716e0ffefe7a2924c8` — VNIC investigation receives current encounter evidence.
- GitHub Actions run 745, ID `48066180640`, is the current validation run for commit `a12405bb85e7fb7d1fe39c716e0ffefe7a2924c8`. Do not claim success until both JVM tests and Android APK build complete successfully.
- Scope still in progress: Wi-Fi scan results are already routed into `WorldEncounterRegistry` as OBSERVED-grade WIFI evidence. Remaining discovery surfaces, persistent encounter retrieval, broader provider contracts, and domain coverage must be integrated incrementally. This foundation is not a claim that every protocol or physical radio is already supported.


## 15. Mainline promotion and maintained connection integration (2026-12-08)

- Pull request #15, "Ghost Tap: unified intelligence, maintained connections, and Bluetooth workspace", was merged into `main`.
- Merge commit: `82c9b6644b03409a9983c10ee7a45b79e8f8bddf`.
- Promoted development head: `0e875fad0cada4d02175d541873343ee3a9e5083`.
- The promotion contained 121 commits across 23 changed files (1,964 additions / 303 deletions).
- GitHub Actions run #939 on the promoted head passed both JVM unit tests and Android debug APK packaging. Artifact: `ghosttap-debug`, artifact ID `16234742601`, approximately 43.2 MB. Run: https://github.com/stxpaxaig/GhostTap/actions/runs/48195893464
- The artifact was produced from the development head immediately before merge. A separate main-branch build after merge should be checked before treating it as a main-built artifact.
- The latest implementation includes the shared maintained-connection engine/session store, BLE GATT lifecycle, Bluetooth Classic RFCOMM socket lifecycle, TCP retained-socket lifecycle, and a dedicated Bluetooth discovery workspace route.
- Bluetooth workspace navigation is source-implemented and passed CI compilation/tests. It remains unverified on the user's Revvl 8 until installed and tapped on-device.
- Wi-Fi scan results already feed `WorldEncounterRegistry.observe` in `NetworkToolsViewModel.processWifiScanResults`, with OBSERVED-grade WIFI evidence and metadata. The earlier statement that Wi-Fi scan results were not yet routed into the world encounter model is stale and must not be repeated.
- Remaining integration work includes stronger automated TCP recovery tests, USB/UART integration into the shared maintained-session engine, and validation of discovery/workspace click paths on actual hardware.
- Source/build success is not a claim of physical radio coverage, hardware identity, or successful device-side operation.


## 16. USB/UART maintained connection integration (2026-12-09)

- USB serial ViewModel now uses the process-wide `ConnectionEngine.shared(application)`.
- On successful driver open, it attaches the active `UsbSerialDriver` as the retained native transport handle, marks the session connected, and records serial RX/TX/configuration/DTR/RTS capabilities.
- Received serial bytes update inbound activity; successful writes update outbound activity.
- User disconnect closes the session and releases the native handle.
- USB device presence is checked after negative bulk reads; a normal bulk-transfer timeout is not treated as a cable disconnect. When the device is no longer in Android's USB device list, the session is marked disconnected and the driver is closed.
- The manager retains the actual `UsbDeviceConnection` alongside the serial driver and explicitly closes both on disconnect/replacement; this prevents leaving the Android USB host handle open after releasing the serial interface.
- The RX loop distinguishes coroutine cancellation from transport failure, checks the physical device list after negative reads (a normal bulk timeout is not a disconnect), and clears stale state if the driver handle disappears.
- ViewModel cleanup cancels the RX job, closes the session and USB driver/host connection, and unregisters the permission receiver.
- Added a JVM test for USB session handle ownership, bidirectional activity, and disconnect cleanup.
- Commits: `51ac0c72edba5a90857772dec563f96882f69fad`, `5183597244d69b945600d4cdbeae42335d5319c3`, `c2417482d49ebde398bb5bc116e079e458b798f8`, `141558a689dae143eae8f5952fc659c09aee3dab`, `6cff305a8dd504327dcd5a1c5792541500ebb984`, `637bbfdbe30a420f94ed47f17cb6148bd0bf3478`, `cff84c09388de57b74747494e2f2432f3be9b273`, `c3096d613be9ae10b46d8def81a66e30b723121e`.
- CI run #950 on main is validating the latest application/test tree at `c3096d613be9ae10b46d8def81a66e30b723121e`. Do not claim the changes are build-verified until both JVM tests and Android APK packaging pass. Run: https://github.com/stxpaxaig/GhostTap/actions/runs/48213390358.
- Remaining USB work: validate attach/remove/reconnect against physical USB-UART hardware, and consider automatic bounded recovery only after Android reports a new attached device and permission is granted. Do not blindly retry a detached USB transport.


## 17. Canonical build protocol and installed reference APK (2026-12-09)

- Added `BUILD-AND-INSTALL-PROTOCOL.md` on `main` at commit `de656d2f131410a98e0a5a90b2f086d95b227df3`.
- This is the mandatory persistent build/handoff procedure. At the start of every future build task, read it and this state file. It defines the canonical repo/branch, matching-SHA validation, required Actions jobs, artifact checks, installation steps, and what CI does and does not prove.
- Verified reference build before the documentation-only commit: source commit `51a7ff910b77afbfff5c3376e37f3aa91dccd593` on `main`; Actions run #968, ID `48394218728`: https://github.com/stxpaxaig/GhostTap/actions/runs/48394218728
- Both required jobs succeeded: `Compile and run JVM unit tests` and `Build and package Ghost Tap APK`. The APK job also built/staged the embedded ESP32-C6 runtime and verified embedded classes/native linkage.
- Artifact `ghosttap-debug`, ID `16331170380`, size 43,183,561 bytes, SHA-256 `8e8a79e9351c4ea0a6f17c24a1c10b51f10483b97ffad955d30f5a3286295f5e`, reported expiry 2027-03-09. JVM report artifact `ghosttap-jvm-test-reports`, ID `16330582037`.
- User explicitly confirmed on 2026-12-09 that this #968 APK has been installed. This is user-reported installation confirmation; it is not proof that every function or physical device path works.
- For future deliveries, never reuse this old run as the current build. Build from the then-current `main` head and verify that the successful run's head SHA exactly matches it. Provide the Actions run link and `ghosttap-debug` artifact steps; do not fabricate direct APK URLs or describe a debug APK as a Play Store release.


## 18. Governing cross-domain engineering and intelligence directive (2026-12-09)

- Clarified and strengthened `ENGINEERING-PROTOCOL.md` at commit `36f0ee704cf89aa6bc97fc4ae6c26c779b4c5fc9`.
- The protocol now explicitly makes unified cross-domain world intelligence the governing engineering objective, not Bluetooth or any other individual transport.
- It requires all existing and future discovery/communication providers to contribute evidence and provenance to the shared world model where applicable; conservative cross-source correlation; unknown-device/protocol investigation; planner selection from real registered capabilities; and a complete audit of every provider and UI action.
- It explicitly prohibits source-specific silos and parallel planners, registries, executors or memory stores, and prioritizes cross-cutting evidence, correlation, operation planning, maintained sessions, verification and persistent learning.
- Every engineering handoff must inspect current `main` and read `ENGINEERING-PROTOCOL.md`, `GHOST-TAP-UNIFIED-INTELLIGENCE.md`, and `ENGINEERING-STATE.md`. Build tasks additionally read `BUILD-AND-INSTALL-PROTOCOL.md`.
- The build/install procedure added in Section 17 remains in place as a separate operational supplement; it does not replace or redefine the governing intelligence/engineering protocol.
- This commit updates the governing contract only. It does not claim the full cross-domain architecture or source audit is already implemented; that work must be verified against source code and tests.



## 19. iNTERCEPT source acquisition and first native integration stage (2026-12-10)

- User supplied and directed full execution of `GhostTap_Intercept_Core_Integration_Directive.zip`. The archive was found in the Library, SHA-256 `5451f42ba33620a22521b5e7269fa85b4b769e8c083ebd6be3e7c97ba13f0ac0`, extracted and read in full. Its governing requirement is full source-level acquisition followed by tested integration into the existing Ghost Tap intelligence core.
- Inspected official site `https://www.intercept-sigint.com/` and upstream repository `https://github.com/smittix/intercept`, branch `main`, source commit `d1a655e41123ee25d5b2179d7706be90cbd568b7`, source version `2.33.89`, Apache-2.0. Recursive tree contained 730 entries (676 blobs, 54 directory entries).
- Source audit and initial integration map: `docs/INTERCEPT-INTEGRATION-AUDIT.md`. It inventories Flask/routes, signal and device data, SDR/DSP adapters, aircraft/maritime/satellite/weather, KiwiSDR, TSCM, Bluetooth/Wi-Fi, remote agents, observation pipeline, tests, dependencies and security/license constraints.
- First implementation stage imports a filtered 180-entry subset from upstream `data/signals.json` (594 source entries) into `app/src/main/assets/intercept/signals-public.json`. Filtering excludes military, cellular, trunked radio, numbers stations, utility, interference, scrambling/encryption, keyfob, SCADA and meter entries. Upstream Apache license and attribution/NOTICE are included.
- New `InterceptSignalReferenceIndex` performs offline frequency/modulation/text matching and publishes matches as REFERENCE-grade evidence through the existing `WorldEncounterRegistry`; reference candidates never confirm physical identity.
- New READ operation `intel.intercept.signal-reference-lookup` is registered in the existing `OperationRegistry`, published through the existing `CapabilityRegistry`, and exposed to VNIC by the existing registration flow. No new planner, registry, executor, memory database, or UI silo is introduced.
- JVM tests cover matching, range rejection, empty query, parser validation and non-promotion of reference evidence. CI and artifact validation for the implementation commit are pending until the run completes.
- Remaining upstream work is substantial: public space-weather APIs, TLE/orbit prediction, public ADS-B/AIS providers, KiwiSDR remote sessions, imported recording analysis, secure remote-agent architecture, and physical SDR adapter support. No claim is made that these are already integrated.
- Safety boundary: no deauthentication, credential capture, protected-communications decoding/decryption, authentication bypass, jamming, spoofing, or non-consensual tracker/person surveillance. Hardware-bound modes require actual radios or explicitly trusted remote sensors.


## 20. iNTERCEPT reference-index implementation build checkpoint (2026-12-10)

- Exact implementation commit on `main`: `8926abe1de888e0753311462020c9435451c1604` — `Integrate iNTERCEPT offline signal references into world intelligence`.
- Actions run #972, ID `48511959118`, source SHA exactly matches the implementation commit. Run URL: https://github.com/stxpaxaig/GhostTap/actions/runs/48511959118
- At this bookmark update, both required jobs are still running: JVM unit tests job ID `149032196426`; Android APK packaging job ID `149032196931`. No pass/fail conclusion is claimed yet.
- Main branch head was verified as `8926abe1de888e0753311462020c9435451c1604` before this documentation-only bookmark update.
- The current implementation adds a 180-entry filtered offline catalog, Apache license/NOTICE, Kotlin index/parser/matcher, REFERENCE-only encounter evidence, a canonical READ operation, app registration, tests, and the source audit.
- The docs-only bookmark update is intentionally outside the Android workflow path filters; it does not change app source or invalidate run #972's code validation.



## 21. NOAA SWPC software-only space-weather integration (2026-12-10)

- Added `InterceptSpaceWeatherProvider`, using five fixed public NOAA SWPC HTTPS JSON endpoints for planetary Kp, NOAA scales, active alerts, solar-wind plasma and IMF magnetic field. The implementation uses bounded timeouts and response size, parallel fetch, partial-source handling and a five-minute in-memory cache.
- Provider preserves the source URLs, source sample timestamps, retrieval timestamp, alert count and stale flag. It publishes to the existing `WorldEncounterRegistry` as HTTP_API / REFERENCE evidence; it does not claim phone-local RF observation.
- Registered READ operation `intel.intercept.space-weather-briefing` through the existing `OperationRegistry` and `CapabilityRegistry`, so VNIC can select it as part of a broader investigation.
- Tests added for Kp/scales/solar-wind/alert parsing, partial feeds, malformed feeds and REFERENCE provenance. CI result pending.
- Upstream source paths: `routes/space_weather.py`, `tests/test_space_weather_solar_wind.py`; public source: `https://services.swpc.noaa.gov` (NOAA SWPC).


## 22. First iNTERCEPT provider compile correction (2026-12-10)

- Actions run #972 / ID `48511959118` checked out source commit `8926abe1de888e0753311462020c9435451c1604` and the JVM unit-test job failed at Kotlin compilation: `InterceptSignalReferenceIndex.kt:83:62 Unresolved reference: toStringArray`.
- Root cause: the parser called a nonexistent extension name; the implemented helper is `stringValues()`. The correction changes the call to that existing helper. No functional behavior or evidence contract is changed.
- The Android APK job was still in progress at the first failure inspection; run #972 is not an approved build and must not be handed to the user.
- The correction is committed on main in the next source revision; a fresh matching CI run is required. The NOAA provider added after run #972 began is also included in that next validation scope.



## 23. Current master bookmark and validation state (2026-12-10)

- Current code commit: `222fe3db6e1d0a8db59a18c24f83a584d0cb7550` — fixes the signal-reference parser helper after run #972 caught the unresolved `toStringArray` call.
- Current Android validation run: #974, ID `48512511392`, exact head SHA `222fe3db6e1d0a8db59a18c24f83a584d0cb7550`, URL https://github.com/stxpaxaig/GhostTap/actions/runs/48512511392. Both jobs were in progress at checkpoint time: APK job `149034125044`, JVM job `149034125593`.
- Run #972 (ID `48511959118`) failed JVM compilation on its older source commit `8926abe1de888e0753311462020c9435451c1604`; the APK job was cancelled by the next push before artifact upload. It produced no approved artifact.
- Run #973 (ID `48512445616`) on commit `52ae9f5a40d7038fcd6558386691c1698363ea2a` was cancelled when the parser correction was pushed.
- Current main head at the time of this state update is `222fe3db6e1d0a8db59a18c24f83a584d0cb7550`; the master bookmark update below is documentation-only and outside Android workflow path filters.
- No APK for the iNTERCEPT integration is approved until run #974 completes both required jobs successfully and its `ghosttap-debug` artifact is verified.


## 24. NOAA test assertion correction (2026-12-10)

- Actions run #974 / ID `48512511392` failed the JVM unit-test job at `InterceptSpaceWeatherProviderTest.kt:87:66`: `WorldEncounter` has no `targetId` property. The registry stores target IDs as keys; the encounter model exposes its own `id` and `domain`.
- Production Kotlin sources compiled in the JVM test task; this failure is a test assertion contract mismatch. Corrected the test to assert `WorldDomain.ENERGY` and retained the existing assertions for REFERENCE grade, HTTP_API channel and NOAA source URL.
- APK build job was still in progress at failure inspection; run #974 is not an approved artifact. New source revision requires a new CI run.


## 25. Master pin after NOAA test fix (2026-12-10)

- Current implementation source: `47ec5f0ce6eefc5ed3153beae5ab8b8947c9f91e` on `main` (NOAA evidence test now checks `WorldDomain.ENERGY` rather than nonexistent `targetId`).
- Current validation run #975: ID `48513185355`, exact head SHA `47ec5f0ce6eefc5ed3153beae5ab8b8947c9f91e`, status `pending` at pin time. URL https://github.com/stxpaxaig/GhostTap/actions/runs/48513185355.
- Predecessor run #974: ID `48512511392`, source SHA `222fe3db6e1d0a8db59a18c24f83a584d0cb7550`. JVM tests failed only at the test assertion contract mismatch documented in section 24; APK job remained in progress at last check. It is not approved for installation.
- Run #972 on source SHA `8926abe1de888e0753311462020c9435451c1604` was cancelled after the parser failure was identified. Run #973 was cancelled by the parser correction.
- Main head at this checkpoint is the code commit above; this following update is documentation-only and does not alter app code.


## 26. Core iNTERCEPT signal-analysis implementation pushed (2026-12-10)

- Source change: the prior offline signal catalog operation has been replaced by `intel.intercept.analyze-signal-capture`, registered in the existing `OperationRegistry` and published through the existing `CapabilityRegistry` at app startup.
- New core engine: `SignalIntelligenceEngine` now imports Flipper RAW Sub-GHz and IR files, runs the existing Princeton and IR protocol decoder registries, extracts pulse timing features, computes a stable SHA-256 fingerprint, and publishes protocol/evidence/candidate data into `WorldEncounterRegistry` for VNIC and planner consumption.
- Real adapter entry points are provided for live Sub-GHz and IR captures; they publish OBSERVED evidence. Imported files remain HYPOTHESIS evidence and do not claim a live transmitter is present.
- Unknown signals still produce timing analysis and retained evidence; no protocol is fabricated when a decoder does not validate.
- The previous offline 594-record iNTERCEPT catalog and its bundled signal asset are removed from the Android package due to unresolved derived-database licensing. The old reference-only lookup is no longer the registered signal operation.
- NOAA SWPC space-weather briefing remains a separate active public-data operation.
- This code was committed directly to canonical `main`; CI is run on the mainline commit and any failures are corrected on main. See the next master pin for exact commit/run state.



## 27. Master pin — executable iNTERCEPT core signal intelligence (2026-12-10)

- Mainline implementation commit: `cba48ada882fa614e2dde08aa90fcc90eebee9a8`.
- Added `app/src/main/java/com/ghosttap/core/SignalIntelligenceEngine.kt`: executable Flipper IR/Sub-GHz capture import, built-in IR decoder registry, Princeton Sub-GHz decoder registry, timing feature extraction, SHA-256 fingerprinting, decoded-field provenance and shared encounter publication. Live adapter entry points publish OBSERVED evidence; imported files publish HYPOTHESIS evidence.
- Replaced the old catalog-only registered operation with `intel.intercept.analyze-signal-capture`, wired into the existing OperationRegistry/CapabilityRegistry at startup. NOAA SWPC remains a separate provider operation.
- Removed the offline iNTERCEPT derived signal catalog parser/test and packaged data/license/notice assets from the APK because the derived catalog's licensing was not safely established. No signal catalog is now represented as executable capability.
- Added `SignalIntelligenceEngineTest` covering a decoded Princeton fixture and unknown-capture feature extraction.
- Matching CI run #977 / ID `48514578385`, source SHA exactly `cba48ada882fa614e2dde08aa90fcc90eebee9a8`, URL https://github.com/stxpaxaig/GhostTap/actions/runs/48514578385. Both JVM test and APK jobs were in progress at pin time.
- Run #976 / ID `48514525420` on intermediate commit `652d942adc73e8523075a377e6e67a29f5dab345` was cancelled by the immediate fixture assertion correction; it is not a failed validation result and produced no approved artifact.
- Run #975 / ID `48513185355` passed both jobs, but it built earlier source `47ec5f0ce6eefc5ed3153beae5ab8b8947c9f91e` before executable signal analysis. It is not the artifact for this integration.
- Refresh run #977 and verify the `ghosttap-debug` artifact before offering an install link.


## 28. Unified iNTERCEPT evidence intake pushed to main (2026-12-10)

- New canonical intake: `app/src/main/java/com/ghosttap/core/vnic/WorldEvidenceIngestion.kt`.
- This is a shared ingestion gateway, not a second registry, planner, evidence store or memory system. It validates bounded source provenance and forwards enriched evidence into the existing `WorldEncounterRegistry`, which remains the common evidence surface for investigations, VNIC and persistent memory.
- `EvidenceProvenance` keeps source family, acquisition method, HTTPS provider/source URL, pinned source revision, source-observation timestamp and retrieval timestamp distinct. Remote feed freshness is therefore not confused with the time Ghost Tap fetched it.
- The iNTERCEPT-derived signal-analysis path and NOAA SWPC provider now publish through this same intake. File imports remain HYPOTHESIS, public provider data remains REFERENCE, simulator evidence remains SIMULATED, and physical observations/connections retain their real grades. The intake never upgrades evidence.
- Identity-proof evidence is rejected unless its grade is VERIFIED; the existing encounter confirmation requirements still apply.
- Added `WorldEvidenceIngestionTest` for provenance retention, source-vs-retrieval time, remote/reference non-promotion, identity-proof grade enforcement and HTTPS source validation.
- Code commit: `3467bd786a694be6cce36374ce3f0ece6a9a29da`. This commit is directly on canonical `main`; CI must be checked against this exact SHA before claiming the integration build is ready.
- This is the first cross-provider core-intake stage. It does NOT mean all 35 iNTERCEPT modes, every upstream utility, remote receiver, satellite/aircraft/maritime provider, SDR adapter or hardware tool has already been implemented. The source audit/inventory remains the extraction ledger; continue converting useful components into real providers/adapters that feed this same core.


## 29. Remote iNTERCEPT software-only providers added to the unified core (2026-12-10)

- Public KiwiSDR directory integration: `app/src/main/java/com/ghosttap/core/intel/InterceptKiwiSdrProvider.kt`, operation `intel.intercept.find-remote-kiwisdr`. It reads the fixed HTTPS directory endpoint, filters active receiver entries, parses frequency ranges, user capacity and GPS coordinates, supports optional frequency/location filtering, and publishes each receiver through `WorldEvidenceIngestion` as HTTP_API / REFERENCE evidence. It does not connect to a receiver or claim local RF reception.
- CelesTrak TLE integration: `app/src/main/java/com/ghosttap/core/intel/InterceptTleProvider.kt`, operation `intel.intercept.refresh-satellite-elements`. It fetches only allowlisted GP groups over a fixed HTTPS endpoint, parses NORAD IDs, TLE epoch and orbital elements, and publishes each catalog record through the same evidence intake as REFERENCE evidence. It does not claim satellite visibility and does not yet calculate passes; accurate pass prediction still requires a validated SGP4 propagator.
- Tests: `InterceptKiwiSdrProviderTest` and `InterceptTleProviderTest`, in addition to `WorldEvidenceIngestionTest`.
- Both providers use the existing OperationRegistry → CapabilityRegistry → VNIC route and the existing WorldEncounterRegistry/persistence path. No parallel provider registry, planner, executor or memory store was added.
- Source mapping: iNTERCEPT `routes/websdr.py` / `utils/kiwisdr.py`; `routes/satellite.py` / `utils/tle_store.py` / `utils/satellite_predict.py`; upstream source pin `d1a655e41123ee25d5b2179d7706be90cbd568b7`.
- Latest code commit: `fba6692bff15cead19ebaefe3f7a826eb928d8d3`. The next Actions run must be verified against the final documentation-updated main SHA before an APK is approved.
- Remaining related work: KiwiSDR WebSocket session lifecycle and audio pipeline; SGP4 pass prediction and ground tracks; more public APIs; secure trusted remote sensor agents; imported audio/IQ analysis; physical SDR adapter abstraction; remaining upstream module-by-module ports and test fixtures.


## 30. Unified provider intake expanded across native discovery and VNIC (2026-12-10)

- The shared `WorldEvidenceIngestion` now receives Android Wi-Fi scan observations, network reachability results, mDNS/NSD resolution, all InvestigationLedger reports, VNIC external research findings, VNIC execution outcomes and ESP32-C6 simulation status, in addition to signal capture analysis, NOAA SWPC, KiwiSDR directory and CelesTrak TLE providers.
- Each path carries a source-family and acquisition-method provenance marker. Remote research references include HTTPS source URLs where available. Simulation stays SIMULATED; remote research/catalogs stay REFERENCE; live Android observations remain OBSERVED; connection and execution grades remain CONNECTED/VERIFIED only as their real result supports.
- The shared intake has bounded source, target, metadata and candidate fields to prevent unbounded evidence payloads from entering persistent world memory.
- Natural-language planner mappings now select KiwiSDR directory, CelesTrak TLE and NOAA space-weather operations from user intent. Planner tests cover remote receiver frequency extraction, satellite group selection and space-weather routing.
- Full user directive is now preserved verbatim at `docs/GHOSTTAP-INTERCEPT-MASTER-DIRECTIVE.md`; archive SHA-256: `5451f42ba33620a22521b5e7269fa85b4b769e8c083ebd6be3e7c97ba13f0ac0`.
- Latest code commit before this bookmark update: `ee6839738d82712aaab1d6c354fa061899d2248a`. Matching CI run #985 / ID `48542537593` was in progress at the time of this note; do not treat it as a successful artifact until both jobs and artifact are verified.
- This remains staged integration, not completion of all 35 modes or every upstream utility. Next priorities: SGP4 pass prediction/ground tracks, KiwiSDR WebSocket session/audio, remaining software-only public data and remote-agent trust, imported DSP/audio paths, and hardware-specific SDR adapters.


## 32. iNTERCEPT signal intelligence expansion and verified simulator build (2026-12-10)

- The full directive archive is preserved at `docs/GHOSTTAP-INTERCEPT-MASTER-DIRECTIVE.md`; exact archive SHA-256 `5451f42ba33620a22521b5e7269fa85b4b769e8c083ebd6be3e7c97ba13f0ac0`. Its two named URLs are the official iNTERCEPT site and `smittix/intercept` repository (same project, not two separate codebases).
- Complete pinned source manifest: 676 files, 59 routes, 140 utility modules, 137 tests, revision `d1a655e41123ee25d5b2179d7706be90cbd568b7`.
- Source tool/dependency census and per-family integration status are documented in `docs/INTERCEPT-INTEGRATION-AUDIT.md`. Full Apache-2.0 license and selected-port attribution notice are under `licenses/`. No uncleared third-party dataset is bundled.
- New code prepared for canonical `main`: 20-entry frequency/modulation heuristic engine; SigID Wiki semantic API provider; combined READ operation and Planner route; tests for regional/frequency/modulation/bandwidth scoring, semantic metadata parsing/ranking, URL validation and evidence grades. These additions must pass their own CI before being called build-verified.
- Previous mainline build #1015 / run ID `48548118524` passed JVM unit tests and APK packaging at SHA `aeaa7bd679ed6f7783c96376ce6fce86b8a0878b`. ESP32sim native runtime build and embedded C6 class/native-link verification succeeded. Artifact `ghosttap-debug` ID `16407972098`, 43,317,794 bytes, SHA-256 `d1df82d23256d3cf105f83771e46ae1ed0a0c7afcfd6b190eead575dfaa81fe4`.
- Build #1015 includes public ADS-B with readsb seconds-to-ms conversion, `seen_pos` observation time and ADS-B/MLAT/TIS-B metadata; SGP4/SDP4 pass prediction and trajectory/ground-track generation; ASTM F3411 Remote ID BLE parser/ingestion; and provenance-aware native scan intake. It does not prove physical RF reception.
- Signal heuristic/SigID Wiki files are the next validation boundary. KiwiSDR live remote WebSocket/audio session code is now committed for validation; remaining work includes foreground persistence/reconnect and live receiver testing. Other protocol families and host/hardware tools remain open. Continue full source audit and implementation; the bookmark is a continuity record, never a scope limit.


## 33. KiwiSDR live remote session integration (2026-12-10)

- Added `KiwiSdrProtocol` and `KiwiSdrSessionManager`: fixed public-directory receiver selection, public-address validation with DNS pinning, Kiwi WebSocket handshake, supported AM/USB/LSB/CW tuning, SND header/S-meter parsing, bounded PCM16 audio frames, Android AudioTrack playback, keepalive, state reporting and teardown.
- Added connect/tune/disconnect/status operations, natural-language Planner routing, and a CONNECTED-grade remote-session record in the shared WorldEvidence store. Remote receiver operation is not represented as local phone RF hardware.
- Added OkHttp 4.12.0 as an Apache-2.0 WebSocket dependency. Full Kiwi protocol/session tests are included in this commit and must pass the next CI run before the live-session feature is called build-verified.
- Known limitations: no foreground media-playback service/notification, no automatic reconnect, no automatic last-known-location selection, and no real receiver/device validation yet.
- Last fully green build before this commit: #1018 / run `48551234097`, source SHA `512c943e83bfeb53ff534ab80ce36c2e3fe09c11`; JVM tests and APK build both passed, including ESP32sim native runtime build and C6 class/native-link verification. Artifact `ghosttap-debug` ID `16409185171`, 43,351,129 bytes, SHA-256 `719df28a89490c6c9d584a5cc6c83632b45c0fe79c50cd268dc504b24657386c`, run https://github.com/stxpaxaig/GhostTap/actions/runs/48551234097.


## 34. KiwiSDR foreground lifetime and shared connection lifecycle (2026-12-10)

- Added `KiwiSdrPlaybackService`, declared as an Android `mediaPlayback` foreground service with the required foreground-service permissions. A user-started remote receiver session now keeps a foreground notification while Ghost Tap is backgrounded; the notification reports receiver/tuning/audio status and provides a Disconnect action.
- Connect/tune/disconnect now register the live WebSocket handle and its `remote.audio.receive`, `remote.receiver.tune` and `session.disconnect` capabilities in `ConnectionEngine.shared`. Valid SND frames update inbound activity; tuning and keepalive sends update outbound activity; socket close/failure removes the native handle and records disconnection. Persistent metadata is not treated as a live handle after process restart.
- Added a ConnectionEngine lifecycle test for the remote KiwiSDR transport. Build #1023 / run `48576580157`, source SHA `8cdf1d3c5c7e2bb90dbb3a39d637a8b384c0919d`, passed JVM tests, Android debug APK assembly, embedded ESP32-C6 runtime build/stage, and embedded class/native-link verification. Artifact `ghosttap-debug` ID `16420820721`, 43,931,295 bytes compressed, SHA-256 `d89f29425b6dd6f887d83b54301aaf3dea0f1cbe9d076e34d5e005707d380ac5`.
- The APK extracted from that artifact is 62,541,310 bytes, SHA-256 `f654c118be6a2eca02df28b160218f7a8dd52e46a34136ec4bc5cc1b8791429a`. The artifact proves packaged service/classes and C6 linkage; it does not prove uninterrupted playback on a physical Revvl 8 or against a real receiver.
- Remaining KiwiSDR work: bounded automatic reconnect, automatic receiver selection based on last-known location, and real-device/receiver validation. CI's debug signing key is ephemeral per hosted runner; a stable user-owned signing key is needed for seamless updates across CI builds.

## 35. SatNOGS transmitter reference integration (2026-12-10)

- Added `InterceptSatnogsProvider` and READ operation `intel.intercept.lookup-satellite-transmitters`. It queries only the requested NORAD ID, normalizes frequency ranges, preserves transmitter modes/status/baud/service and publishes CC BY-SA 4.0 REFERENCE evidence into the existing CelesTrak satellite encounter.
- The provider uses bounded HTTPS fetches, a 2 MB response cap, 8-second timeouts and 24-hour per-NORAD caching with stale-cache fallback. The source attribution/license is included in both evidence metadata and `licenses/SATNOGS-DB-ATTRIBUTION.md`.
- Tests cover parsing, filtering, empty results, license attribution and shared-encounter evidence grading. The new commit's CI run must pass before this provider is considered build-verified.


## 36. SatNOGS Planner routing and bounded Android-compatible fetch (2026-12-10)

- Corrected the SatNOGS evidence test to verify the encounter through `WorldEncounterRegistry.get(targetId)`; `WorldEncounter` itself has a generated `id`, not a `targetId` property.
- Added Planner routing for ISS transmitter-frequency requests (NORAD 25544), explicit NORAD frequency requests, and a non-auto lookup step when the satellite ID is missing. Satellite-frequency requests no longer get misrouted to a generic CelesTrak TLE refresh.
- Replaced Java 9 `InputStream.readNBytes` with a bounded streaming reader for compatibility with the Android min-SDK, and renamed the URL builder to avoid a same-name default-argument ambiguity.
- Build #1024 / run `48578107109` exposed one test compile error: the test incorrectly expected a `targetId` property on `WorldEncounter`. The assertion has been corrected to query the registry by the target key. The next CI run is the validation boundary; no SatNOGS APK is declared ready until tests and APK packaging both pass.


## 37. KiwiSDR bounded automatic recovery (2026-12-10)

- Added a bounded three-attempt reconnect policy with exponential backoff (1s, 2s, 4s) for unexpected socket loss after a previously verified session. The manager retains the receiver/frequency/mode context, revalidates DNS on each retry, replays the KiwiSDR handshake, and re-registers the new WebSocket handle/capabilities only after the replacement audio stream is accepted.
- User disconnects and explicit receiver rejection/full responses suppress retries. Dead handles are removed immediately; exhausted recovery ends in ERROR with no live handle. The media foreground notification stays active and reports retry progress while recovery is underway.
- Added policy and ConnectionEngine lifecycle tests. This change is committed to main; CI and a real receiver/Revvl 8 test are the validation gates.


## 38. Build #1017 artifact review and current green baseline (2026-12-10)

- Build #1017 / run `48549830363`, source SHA `1a0102907d6c254c474ed83d88d6154b291ae9a3`: APK packaging **succeeded**, including ESP32sim checkout, Rust Android target setup, embedded ESP32-C6 runtime build/stage, debug APK assembly and embedded C6 class/native-link verification.
- Build #1017's JVM test job **failed**. The downloaded report archive records 612 tests, 1 failure and 1 ignored. The failing test was `InterceptSignalGuessEngineTest.unknownFrequencyIsNotClaimedAsUnused` at line 37. This is a test/implementation validation failure, not an APK packaging failure.
- Build #1017 artifact: `ghosttap-debug`, artifact ID `16406254649`, archive size 43,349,808 bytes. Extracted APK size 61,958,703 bytes; SHA-256 `f5c81a77975764808201ad3dc755ba7c18e67eb60cca395a538c06f1a90ceaf6`.
- Build #1017 JVM report artifact: `ghosttap-jvm-test-reports`, artifact ID `16408108637`.
- Later green baseline: build #1027 / run `48582299054`, source SHA `c7250fd0c3b64030efc92b3f58d2492cef142695`. Both JVM tests and APK packaging passed; the report records 629 tests, 0 failures and 1 ignored. The APK workflow also verified the embedded ESP32-C6 classes and native linkage.
- Build #1027 artifact: `ghosttap-debug`, artifact ID `16423631678`, archive size 43,947,225 bytes. Extracted APK size 62,557,694 bytes; SHA-256 `14214e6247cc3cbadf28cf4f02c403061c2898cc1d90a18d64770c4bfe090039`. Report artifact ID `16423281397`.
- Build #1027 proves the source state at `c7250fd`, not the subsequent correlation-engine commits. The current mainline correlation implementation has its own pending CI validation.

## 39. Shared-world evidence correlation implementation (2026-12-10)

- Added `InterceptEvidenceCorrelationEngine.kt` and six JVM tests.
- Added READ operation `intel.intercept.correlate-world-evidence` to the existing iNTERCEPT operation-registration function, using `WorldEncounterRegistry.all()`.
- Added Planner routing and a five-minute natural-language routing test. Minute/second window parsing is bounded to one hour.
- Latest source commit at this update: `3a250cfd0ad213e60eaa9c10e9c3cad3d8ab4f16`. CI for this exact head is the validation gate; do not use the older #1037 run as proof for this final head.
- The output uses encounter IDs, not registry target keys, because `WorldEncounterRegistry.all()` returns `WorldEncounter` values whose IDs are generated encounter identifiers. Relationships remain advisory and non-identifying.


## 40. iNTERCEPT TSCM environmental baseline integration — 2026-12-10

- Adapted the baseline-recording/comparison concept from iNTERCEPT `utils/tscm/baseline.py` at source revision `d1a655e41123ee25d5b2179d7706be90cbd568b7`.
- Added `InterceptTscmBaselineEngine`: captures fresh OBSERVED/CONNECTED/VERIFIED physical evidence, aggregates it into anonymous channel/protocol/100 kHz frequency signatures, and compares later observations against a named baseline.
- Baselines are stored as EPISODIC records in the existing `VnicMemoryStore` / `vnic.db`. No second database, per-device tracker, MAC/BSSID identity history, or location trail is introduced. Device addresses and raw fingerprints are excluded from the serialized baseline.
- A missing signature is only reported when its channel was observed during the current comparison; otherwise it is explicitly unassessed. RSSI shifts require at least two samples on each side and a 12 dB difference. Output is environmental difference analysis, not a threat score or device-identity claim.
- Added READ operations for capture and comparison, plus natural-language Planner routing. Both publish derived results as HYPOTHESIS evidence through `WorldEvidenceIngestion`.
- Added JVM tests for physical-evidence filtering, identifier exclusion, baseline persistence through the existing memory store, new/missing/unassessed channel handling, RSSI sample thresholds and Planner routing.
- Validation: pending GitHub Actions for the exact mainline commit. CI success will verify code/tests/package only; it will not prove physical sensor coverage or TSCM efficacy on a phone.


- Build #1042 / run `48628583275` exposed a Kotlin visibility error: the baseline signature label extension was private inside the engine object but called from the comparison data class. The JVM compile failed before tests executed; no test count or APK success is claimed for that run.
- Corrected the extension scope. Tightened baseline eligibility to local radio/proximity channels only, excluded remote HTTP/API sessions, and added native Wi-Fi frequency/RSSI metadata so actual Android scan observations can contribute useful baseline measurements.
- The existing VNIC fallback can be in-memory when Room is unavailable. Baseline capture now requires the Room-backed durable store; the in-memory fallback cannot falsely report a persistent baseline.
- Added regression tests for the visibility fix, remote-session exclusion, non-durable memory fallback, and Wi-Fi frequency/RSSI aggregation. Next exact-head CI run is the validation gate.


## 41. Build #1044 — TSCM baseline and evidence correlation validated (2026-12-10)

- Canonical main head validated: `4d6a14172359fb92a3cd9ee827d2d75b02076b7c`.
- GitHub Actions run: https://github.com/stxpaxaig/GhostTap/actions/runs/48629128310. Both jobs completed successfully: Android APK build/package and JVM compile/unit tests.
- JVM report artifact: `ghosttap-jvm-test-reports`, artifact ID `16447830792`. Downloaded report archive contains 90 HTML class reports and records **1,935 tests, 0 failures, 3 ignored**. Focused reports: `InterceptEvidenceCorrelationEngineTest` 6/0/0; `InterceptTscmBaselineEngineTest` 7/0/0; `InterceptPlannerIntegrationTest` 15/0/0 (tests/failures/ignored).
- APK artifact: `ghosttap-debug`, artifact ID `16448940547`; extracted `app-debug.apk` size **62,590,462 bytes**; SHA-256 `0d160b71f7f78f423ab84814c85cf1c281726eaf8bb50fa70a3d4d91af9b7ba7`.
- Android workflow steps verified ESP32-C6 runtime staging, debug APK build, embedded C6 classes/native linkage, and APK artifact upload.
- This validates the baseline/correlation source at the exact head and packages an installable debug APK. It does not prove live TSCM coverage, physical radio behavior, or runtime operation on the user's phone.
 
## 42. Automatic backend discovery and C6 process isolation — 2026-12-11

- Mainline commit `35d05c6ce11d19d00fa1ebd1754bc59237777b19` restores automatic embedded ESP32-C6 startup and places `C6SimulationService` in the dedicated Android process `:c6`. The external classic ESP32 VirtualESP32 IPC path remains intact; the client supports both the external `dev.virtualesp32.VirtualEsp32BridgeService` and the embedded C6 service.
- Build #1047 / run `48821602141` validated that exact source SHA. JVM report: 645 tests, 0 failures, 1 ignored. APK artifact `ghosttap-debug`, ID `16544022061`; extracted APK size 62,590,494 bytes; SHA-256 `5af7d2cb567a81631c51cfaae7d74e84f941d1da84e27b6800620df783880b72`. Workflow verified embedded C6 classes and native linkage. CI success does not prove the reported five-second crash is resolved on the owner's phone.
- Follow-on source change: GhostTap now runs Termux's install/permission/bridge/tool probe automatically at app startup through `TermuxViewModel.autoDiscoverOnce()`, then reads the resulting live capability state through the existing shared Termux gate. It also asks Shizuku for authorization automatically when its binder is already running, and binds the existing UserService when permission is granted. Missing Termux/Shizuku or denied permissions remain explicit unavailable states; no backend is fabricated as ready.
- Shizuku status wording now accurately reflects the existing typed write-operation surface rather than calling the service read-only.
 
## 43. Unified source ledger — 2026-12-11

- Added `docs/GHOSTTAP-UNIFIED-SOURCE-LEDGER.md` as the durable cross-source index for GhostTap, AndroidForge, VirtualESP32, ESP32sim, Espressif emulation/QEMU, Flipper Unleashed, FlipperZeroEmu, TermuxFlipper, Termux-IRBlaster, Flipper-IRDB, Termux, Shizuku/OmniShizuku, iNTERCEPT and Levoit.
- The ledger explicitly separates integrated code from research-only references, historical archives, hardware/host-dependent items and unported upstream features. It is not a claim of complete porting.
- The iNTERCEPT directive ZIP is already in the Library and has been inspected; do not request another upload.

## 44. Automatic backend discovery build validation — 2026-12-11

- Commit `c42a78f06bdfff65857236d7dd46468761109c3a` passed Android build #1048 / run `48823137588`.
- JVM suite: 645 tests, 0 failures, 1 ignored. Android APK package and embedded ESP32-C6 class/native-link verification passed.
- APK artifact ID `16543283343`; extracted APK `/mnt/data/ghosttap1048-app-debug.apk`; size 62,590,494 bytes; SHA-256 `e573d91d6bfedbf3f993deba289d8818d94e2f1acaa1d121caaf4039e91c9c68`.
- This build contains automatic Termux discovery and automatic Shizuku authorization request when the Shizuku binder is already active. It does not prove the five-second crash is resolved on the owner's device; phone runtime validation remains outstanding.


## 45. 2026-12-11 — unified engine checkpoint and build #1057

**Build #1057 application-source checkpoint:** `aeeb373be8e0492da1f487ec74da6ccc0d9d3532` (documentation-only commit `545fbac666cab809cc8084f3b7b52b1970c24a42` follows; no application source changed)  
**CI run:** #1057 / `48857695951`  
**Result:** Android APK packaging succeeded; embedded Classic ESP32/QEMU and ESP32-C6 libraries/firmware checks succeeded; VirtualESP32 protocol and firmware-image conformance checks succeeded; JVM suite: 661 tests, 0 failures, 1 ignored.  
**Installable APK SHA-256:** `69ed9f48d4d832b6a88cc675bf502a276314f28d59ed52ba896f5b6b54d92911`.

### Mainline changes included

- Raw Flipper `.ir` file parsing and validated one-shot Termux:API infrared transmission; explicit transmit operation, hardware emitter check, carrier/timing validation and no repeat loop.
- Cross-encounter evidence correlation and anonymous environmental TSCM baseline capture/compare; existing WorldEncounter/VNIC memory is reused and simulated/reference evidence is not treated as physical.
- Classic ESP32 QEMU runtime is embedded in GhostTap, isolated in process `:classic`, and started on demand. Status queries do not boot the guest or promote an idle query service to a foreground service.
- ESP32-C6 `esp32sim` runtime is embedded, isolated in process `:c6`, and started on demand. MainActivity no longer starts the C6 demo at app launch; idle status queries do not keep a foreground service alive.
- GhostTap is the single installer for both embedded ESP32 engines. The standalone VirtualESP32 APK remains an optional legacy/reference artifact only.
- Shizuku/Sui now has an explicit user-supplied shell-command path, exit-status parsing and automatic permission prompting when the Shizuku binder is already active. Shell UID is not misrepresented as root.
- Wi-Fi security `UNKNOWN` is no longer presented as a confirmed password requirement. GhostTap tries a password-free connection first and offers a password retry after Android rejects the attempt.
- The November complete-source ZIP, binaries ZIP, VirtualESP32 archive, AndroidForge history, iNTERCEPT directive, IR, Flipper, Unleashed, Levoit and UART hardware archives are being reconciled in `docs/UNIFIED-ENGINE-SOURCE-MATRIX.md`.

### Runtime verification boundary

Build #1057 is CI-verified, not yet proven on the user's Android device. In particular, the prior report that build #1044 exited to Android Home after several seconds is not declared fixed solely by a CI build. Build #1057 removes automatic Classic QEMU and C6 runtime startup from app launch; device launch and hardware behavior still need on-device validation.

### Current next engineering work

1. Complete the FlipperZeroEmu headless Termux/proot integration and validate it against the pinned upstream source.
2. Port Termux-IRBlaster protocol encoders and Flipper-IRDB lookup into the existing one-shot IR transport.
3. Finish the iNTERCEPT source-level route/utility/dataset/config/test disposition matrix.
4. Reconcile the UART KiCad project and manufacturing Gerbers; do not manufacture from the mismatched archives.
5. Validate Levoit protocol compatibility against the actual 201S hardware.
6. Replace remaining Termux helper-script dependency with a direct RUN_COMMAND adapter and automatic setup where Android/Termux permits it.

See `docs/UNIFIED-ENGINE-SOURCE-MATRIX.md` for source pins, current dispositions and remaining work.



## 46. Sensor evidence retention stability fix — 2026-12-11

- Exact root-cause path identified from the supplied crash log and current source: Android `SensorEventListener.onSensorChanged()` publishes repeated samples through `upsertTarget()` into `WorldEncounterRegistry.observeScanTarget()`. `WorldEvidenceIngestion` adds changing retrieval/source-observed timestamps to evidence metadata; the registry previously compared all metadata literally, so each sample became a new evidence object appended to the same encounter. This explains unbounded encounter evidence growth on the sensor callback path.
- Commit `069c076e1b46d6e5ba896025bb85ad34df7b0336` changes duplicate matching to ignore only the two volatile provenance timestamp fields, while refreshing those timestamps on the existing evidence record. The same evidence ID and candidate links remain intact; a timestamp-only refresh does not schedule another persistent-memory write.
- Commit `8c8da8246f819fd8953f5a8b653d93021f6f1a8d` adds a regression test that sends repeated samples for the same Android sensor target and asserts one evidence record remains, freshness advances, and identity remains UNKNOWN.
- No provider, protocol, capability, adapter, operation, source, or execution path was removed or disabled. No protected baseline file was edited.
- CI run `48917832172` targets the exact test commit above. Status at this checkpoint: queued; APK build and JVM tests are not yet claimed as passed. Passing CI will not replace a fresh on-device crash check.


## 18. Mainline architecture/startup audit — 2026-12-12

- Canonical mainline has advanced beyond the older checkpoint above. The detailed current source audit is now `docs/MAINLINE-ARCHITECTURE-BOOTSTRAP-AUDIT.md`; read it together with `ENGINEERING-PROTOCOL.md` and `GHOST-TAP-UNIFIED-INTELLIGENCE.md`.
- Audit commit: `6babb1dac4e46bc45768ef3c5afd749daa3f7079` — “Add mainline architecture and startup audit”.
- Current code fix immediately preceding the audit: `81adf781dcf54ca149241bb8838f11031879cead` — `VirtualEsp32Screen` now handles the new truthful `Listening` IPC state exhaustively. The prior `e5d96a5` build had failed both compile jobs on this missing sealed-state branch.
- Follow-up CI run `48948207211` is for exact source SHA `81adf781dcf54ca149241bb8838f11031879cead`; its final build/test/artifact result must be refreshed before an APK is offered.
- Startup audit finding: `MainActivity` constructs the ESP32 client and forces the VNIC attachment; `IntelEngine` registers its provider capabilities; however the complete OperationRegistry seed/area catalog, peer-engine registration, Termux runner/gate, and Termux/Shizuku discovery are still initialized inside `GhostTapApp`'s Compose `LaunchedEffect`. This is a real architectural split and the next cross-cutting implementation task is one idempotent startup/bootstrap owner, not another scanner screen.
- Source lifecycle distinctions and current provider coverage are recorded in the audit. Do not call every provider “running” at startup: BLE and NSD discovery are task/permission gated; NFC needs a physical tag; USB needs attached hardware and permission; Termux/Shizuku need installed/authorized peers; embedded simulators are not physical radios; remote research should be initialized and invoked when relevant, not indiscriminately queried at boot.
- No subsystem or protocol was removed or downgraded in these commits. No physical device communication is claimed from this work.


- Follow-on source-truth correction: `2786460040c7b3a436042b5d97655d4d5d191ef5` updates `VirtualEsp32Client.kt` documentation to state plainly that Classic Xtensa/QEMU UART/GPIO belongs to an embedded emulated guest, not a physical ESP32 board or external radio. No runtime behavior or capability was removed. This is required to keep simulator evidence distinct from physical-device proof.


- Build run `48948207211` (#1065) was cancelled by the subsequent source push while still building the embedded C6 runtime; it did not complete APK or JVM validation and must not be counted as a failure or success.
- Latest source-validation run is `48948383169` (#1066), triggered for code SHA `2786460040c7b3a436042b5d97655d4d5d191ef5`. It is the active validation run for the current code; docs-only state commits after that SHA do not change the app source.
- Current mainline state-document commit: `783b6586d2ceb975d03280c0b7d07a801abc8f39`.


## 19. Startup bootstrap integration — 2026-12-12

The previous startup audit identified that operation-area registration and execution-peer wiring were owned by a Compose `LaunchedEffect`. The following source changes move that responsibility into Activity startup on canonical `main`:

- `a751fde036202f0c63030451b556be2bff88c15d` — added `GhostTapBootstrap`, the idempotent startup owner for the existing seed/area operation catalog, Termux/Shizuku peer engines, Termux command runner, and live Termux plan gate.
- `2a725b87933a9f3c91292574c753f4beb3c7e8e3` — invoke bootstrap from `MainActivity.onCreate` before UI composition and before VNIC attachment.
- `286886dd4d61144f43159d1c897e699d52bd7f2b` and `9b38260f549dc5d8335788e000976c82b15b2dbc` — remove operation-area registration and peer-engine setup from the Compose effect; the effect now binds the already-registered operations to the existing canonical `CapabilityRegistry`.
- `8de394957434e1ea15c0e360f1f62022b1be4521` and `460ffdbc5efc5c13e47c6c51761ccea420524d3a` — move Termux auto-discovery and Shizuku access discovery from Compose into Activity startup after `setContent`.
- Audit refresh: `e48af973e048de12e5ad8844fdc7ca4c4440dbfa`.

This is an architecture change, not a UI-only repair. It preserves all existing operation areas and providers. The remaining gap is that publishing the operations into `CapabilityRegistry` still occurs after the UI constructs the live `OperationContext`; the next step is to decouple that publication from navigation/UI ownership without duplicating the canonical registry. A complete provider lifecycle/status registry is also still required.

CI runs `48948482987`, `48948493391`, and `48948517588` were cancelled by subsequent pushes while the workflow concurrency group was active. They are not build successes or code failures. The validation run for the latest app-source commit `460ffdbc5efc5c13e47c6c51761ccea420524d3a` is `48948524706` (#1072); refresh its final job results and artifacts before offering an APK.


- Governing contract update: `7c36a5764e99d2b2e187ab82c8d0a9684861d254` adds explicit startup/source-bootstrap invariants to `ENGINEERING-PROTOCOL.md`: provider/catalog registration is Activity/Application-owned, idempotent, independent of Compose; provider state must distinguish registered/initialized/permission-required/hardware-required/discovering/connected/degraded/stopped/failed; eligible sources initialize at startup without indiscriminate continuous scans or remote calls.


## 20. Canonical bootstrap and provider/world/execution integration — 2026-12-12

All source changes in this workstream were committed directly to `main`. The exact commit SHAs below were checked against the GitHub commit history.

### Canonical bootstrap
- `a751fde036202f0c63030451b556be2bff88c15d` — add idempotent `GhostTapBootstrap` for the complete existing operation catalog and Termux/Shizuku peer wiring.
- `2a725b87933a9f3c91292574c753f4beb3c7e8e3` — initialize the operation catalog from `MainActivity.onCreate` before UI composition.
- `286886dd4d61144f43159d1c897e699d52bd7f2b` and `9b38260f549dc5d8335788e000976c82b15b2dbc` — remove operation registration and peer wiring from the Compose lifecycle effect.
- `8de394957434e1ea15c0e360f1f62022b1be4521` and `460ffdbc5efc5c13e47c6c51761ccea420524d3a` — move Termux auto-discovery and Shizuku access discovery into Activity startup.
- `272b7f5bb3c25b8c768bb718b0e046c962308dbc` — extend bootstrap to create and retain the canonical `OperationContext`, bind UI-only actions through late-bound delegates, and publish operations into the existing `CapabilityRegistry` before Compose.
- `f9fb7954126a6665b913f04b5608eaebb16d2819` — make `GhostTapApp` consume the bootstrap-owned context instead of constructing a second one.
- `80ea45845ef566d48766278268f04c6cb3f500bf` — prevent queued explicit Bluetooth discovery from racing against a generic permission-result scan.

### Provider lifecycle and startup sources
- `f917d1cb942a456f92ee4365d50c3559c1527166` — add `ProviderRuntimeRegistry`, a lifecycle/status projection separate from the executable `CapabilityRegistry`.
- `488422b93ba988ef385126b8b0c304839dca13ad` — register native, peer, simulator and reference providers.
- `dd32aded13c149d1bd64daaeda53fe9d35420a93` and `8222fa640642e3d962ffa3b3d03d6dfb248d0996` — associate provider entries with actual registered operation IDs, including the KiwiSDR session operations.
- `85b328fbe74e033ce2a43e91be94830542915a4c`, `f4f95eaea6024acfdb6803b8a6bac48a018cbb80`, `62fd6572043cad43caa8e25f6138b2cb03b9ed02`, `97e7b225ce6f38c84b2d2f6fb601d8c15c26d790`, `c81bbcaba9fa6e4d5c89f3f191aacfc048da2097`, `783fdaa2f01f1efa2a3dcab41c8f1082b777cd8e`, `f26289eb7196d3d3eef92bf7f25bbbf683b87cb4`, `f6ffb45addddb6aa2e9dc0c1bb01f48d5d9b3ca8`, and `521098ac5da71ab4afbdd2c96865850a3fd123e2` — track the actual startup, permission, discovery, NFC, Termux and Shizuku lifecycle transitions.
- `6cd19e224ee2f177c06431ff0720a91bff072c8c` — initialize reference and analysis providers at startup without indiscriminate network polling.

### Shared world evidence and execution
- `578ce8f6610390376b95ce4d963abd57d96d1bc1`, `1396fdc09c2a1b97ed990570939d7d5fa029c3b7`, `aaf251ebc034dc4f1620f2a340ea06102ba757fd`, and `2ba8e4f5f989c3b08048d98786d82ebbc85801c6` — publish native connection lifecycle to shared world evidence; require a native handle for CONNECTED evidence; keep remote KiwiSDR sessions reference-only.
- `7872239489e273985e34c6e0c5f59007744e10a8` and `2ae5a36f3075e6dcc5e65fa76ec9098772524073` — publish typed operation outcomes and associate them with actual target IDs when supplied.
- `ae6d3303829c9c93f30486225618b9aae04c73c5`, `985ccb1406548b9898fd513401192737563f6336`, and `a049388ad8551cbf9561a982dac8187be5da32b5` — publish direct native capability outcomes and keep simulator results explicitly SIMULATED.
- `f086fd306d998382eadb3dd5db5abdcb921116a5`, `a4029030106328806b75674c91840366eec3f43b`, `39bad3ca4e35f8fc52eda3651eacb90e5f12dabf`, and `d56748d3faefbbaef9a3fec04f6bc767d0cb7090` — update provider lifecycle automatically from evidence intake and operation source identity.
- `fff7a64e4496806ff892f0ea2fe78d4f93c25b73` — expose `system.providers.status` and `system.world.encounters` through the canonical IntelEngine.
- `82862adc35d683268f70275d6a76daf2cb6483df` — add the shared provider/evidence/execution lifecycle invariant to `ENGINEERING-PROTOCOL.md`.
- `8ecd85ddbe988183c0fc8e3d24c01b8d75363fae` — refresh the architecture audit.

### Regression tests
- `8c8c8b4a6abd8c7d29ba2cfbf8f8759829fc490b` — provider lifecycle transition and capability-union test.
- `4aad0f8c5746d87da5ecd69c3460555dc8e9c4cf`, `258c34eece6891b7ecaea0bc01f41be7e7bdf199`, and `ce76ead15fd11883a7beb16c0917b62bee83456f` — evidence-intake-to-provider-lifecycle regression coverage.
- `d40f6bf7a4a494ba8ae934c489f47440e73b33be` and `a1bfd9cc325685cb4a2b5871e2d4d431fe6baed6` — typed OperationRunner result ingestion test and assertion import.
- `668f4b717564159c610bb02684f5403970b63c37` and `263726520220620b2e0cf1710f757c5069380343` — native-handle CONNECTED evidence and remote KiwiSDR REFERENCE-only tests.

### Validation
- Latest source validation is GitHub Actions run `48964641402` (#1124), for app-source SHA `2ae5a36f3075e6dcc5e65fa76ec9098772524073`. Refresh its final Android APK and JVM test results before calling this source batch build-verified.
- Later commits `82862adc...`, `8ecd85dd...` and `ab130aab...` update governing documentation/state only; they do not change the app source SHA validated by run #1124.
- The successful #1072 result applies only to the earlier app-source SHA `460ffdbc5efc5c13e47c6c51761ccea420524d3a`; it is not validation of this newer integration batch.
- No physical-device-control validation is claimed. Automated build/tests, simulator conformance, provider registration and real physical device response remain distinct evidence levels.


- Run `48964641402` (#1124) exposed two Kotlin nullability mismatches in the new Wi-Fi provider lifecycle messages at `NetworkToolsViewModel.kt:381` and `:487`: the Compose-backed `wifiDiscoverNote` is nullable while provider transition details are non-null. Both call sites now provide explicit fallback detail in commit `9c6444ec37f21c73d6ef0dafe00e4023abf4e890`.
- Follow-up validation run `48964948282` (#1125) is queued for that corrected app-source SHA. Do not count #1124 as a successful build; its JVM compile job failed on those two type mismatches.


## 21. Remaining provider lifecycle completion — 2026-12-12

Additional provider families and their lifecycle callbacks were brought into the same mainline model:

- `aed03dd300f4bce8da06972dec675c0020cff75c` and `b6984b97b6641c7f157f8c5a813874b4fb6ab2f3` — pass operation metadata through shared evidence ingestion, preserve failed-provider states, and suppress redundant high-rate provider-status updates.
- `ffcf413bab35cbfc6ec18b9bf28ff41b05c53bec` — register NFC host-card emulation, Android accessibility screen control and Consumer IR transmission as distinct providers.
- `f9e0049cb8068033fa2374149c472dfd17191a10` — synchronize accessibility provider state with actual Android service binding/unbinding.
- `52a056bc1526fb8efece989bf125a1e4915b1ba8`, `77b15f0281f24d4b5f1618932d0a2ed8a0ac58cb`, and `0e4910a997ba5a6eb192412bcb9f65e75f8b4cef` — record actual NFC HCE AID selection, read/write and deactivation events as bounded shared-world evidence, without storing raw APDU/NDEF payloads or blocking the NFC response with synchronous evidence persistence.
- `699e0a1198eaa98f55b107d8273be89ad4756206` and `59f472f3eddc4f8fbbe3e710926c463b49ec3872` — separate visual analysis readiness from physical camera permission state.
- `295ab5470c5da5fb4118f5fbbe0017f4f842de2e` — add regression coverage that a failed Consumer IR operation leaves its provider degraded rather than falsely ready.
- `bd3f30a53d9a492693a4c007c9241971876561bd` and `62c2c1c9cdd2bbcebe0d46cc1c083ad6b402fab9` — centralize peer-provider startup and Android permission-result provider activation inside `GhostTapBootstrap`.
- `687605ff75a0ed92394de16a1e4f2c88138f7961` and `194821a112160d7319f6777cb38f86986c8a2f4b` — synchronize FlipperZeroEmu and Consumer IR provider states with live Termux installation, RUN_COMMAND authorization and Termux:API probe outcomes.

Current validation run: `48965681718` (#1139), source SHA `0e4910a997ba5a6eb192412bcb9f65e75f8b4cef`. It is in progress; do not claim the APK job passed until its final result and installer artifact are present. The prior #1125 JVM suite passed, but its APK job was cancelled by this additional provider work.


## 22. Current mainline audit and task queue checkpoint — 2026-12-15

**Application-source HEAD audited:** `a1f16fbc99b97c0fe772e10b38a72ab8325c07bd`  
**Current documentation commits:** master capability audit `c5e8cb92b532fae0dee36f38f39b8f82cc97b54a`; operation-catalog census extension `cca8472c30ffd3f45c5a82fe9fb23ec0285a0836`.  
**Audit record:** `docs/MASTER-CAPABILITY-AUDIT-2026-12-15.md`.  
**Build #1145:** run `49518012869`, exact application SHA `a1f16fbc99b97c0fe772e10b38a72ab8325c07bd`; Android APK packaging and JVM unit-test jobs both succeeded. Embedded C6/Classic QEMU packaging, native linkage, VirtualESP32 conformance and unified installer packaging steps succeeded.

### Task queue and cancellation source changes

- `a8539a3260` — allow new requests to queue while a task is running.
- `b997f475f2` — add the global task queue panel.
- `cf5a6d212f` — expose the task manager and cancellation controls.
- `77db93d9ca` — preserve coroutine cancellation in task execution.
- `a1f16fbc99` — propagate cancellation through intelligence requests.

The queue is sequential: multiple requests can be tabled, while one worker executes them in order. Active work has a cancellation action; queued work can be removed. Cancellation remains cooperative and cannot guarantee immediate interruption of a non-cancellable native/driver call. The current build proves compilation/package and JVM tests, not the queue panel's actual visibility or cancellation behavior on the REVVL 8.

### Audit findings and open work

- Recursive tree census: 466 tracked file blobs at the audited application-source HEAD; tree was not truncated.
- Canonical operation registration files contain 270 static operation-ID declarations and 263 unique IDs. Seven duplicate declarations use the registry's documented latest-registration-wins behavior; the audit records the IDs and registration order. A production catalog-completeness/duplicate-contract test is still needed.
- Current source includes FlipperZeroEmu Termux/PRoot provisioning and Unleashed virtual firmware operations, KiwiSDR live remote WebSocket/audio and bounded recovery code, SGP4/SDP4 satellite pass prediction, public ADS-B, SatNOGS, Remote ID, signal-identification, TSCM baseline and evidence-correlation workflows. Older source matrices/audits contain stale statements and must be reconciled against current source.
- A concrete lifecycle mapping issue was identified: `ConnectionEngine.emit()` maps TCP/NETWORK sessions to `android.wifi.scan`, conflating network sessions with Wi-Fi discovery. Fix this with an accurate network-session provider mapping and regression test; do not create a second connection engine.
- Full iNTERCEPT route/utility/data/config/test and license crosswalk remains incomplete. The upstream file manifest is a census, not proof of full porting.
- No physical-device verification is claimed for the current build: BLE/RFCOMM/TCP/USB/NFC hardware behavior, FlipperEmu install/boot on Termux, KiwiSDR playback/recovery, extended REVVL 8 stability, task queue visibility and active cancellation remain device-validation items.

**Completion status:** Ghost Tap remains in active integration. Do not call it finished, do not remove or weaken any existing source/protocol/capability, and continue applying `ENGINEERING-PROTOCOL.md` and `GHOST-TAP-UNIFIED-INTELLIGENCE.md` to every existing and future provider.


## 2026-12-16 — Core provider startup correction

- User's governing requirement: Ghost Tap must own its integrated sources as core runtime providers. Registration, provider initialization, and bridge attachment begin when the launcher Activity opens; a task must not repeatedly discover/configure/connect a source already owned and initialized by Ghost Tap. Preserve all existing capabilities; do not create a weakened Android edition.
- Commit `c82f35c17959ce6c8602131221a950b81d7975b6` changes `VirtualEsp32Client.connect()` to issue `C6_START` immediately after attaching the event receiver. This corrects the previous query-only startup path. The C6 service is already embedded in the Ghost Tap APK and reports asynchronous INITIALIZING/READY/ERROR states.
- Commit `48605a6f2c97560a26219fbdc4fa9e86e136ec13` records the startup contract and corrects the source lifecycle audit.
- Existing startup: `MainActivity.onCreate` attaches the embedded ESP32 client and invokes `GhostTapBootstrap.startProviders(termuxVm, shizukuVm)`. Termux probes automatically; Shizuku automatically detects its binder and requests authorization when available. These integrations remain dependent on Termux installation/RUN_COMMAND permission and Shizuku/Sui running plus user authorization. Ghost Tap cannot grant either external permission itself.
- CI run #1153, ID `50000148385`, was triggered for code commit `c82f35c17959ce6c8602131221a950b81d7975b6`; at checkpoint it was still in progress. Do not install an artifact until the run passes and the resulting APK artifact is verified.
- **Not complete:** this is the first concrete startup correction, not fulfillment of the entire all-source integration requirement. The provider-by-provider work remains: package every legally/technically embeddable source, initialize all integrated providers at launch, unify provider lifecycle and persistent session ownership, remove repeated per-task setup where a bridge is already authorized, and map external hardware/apps/services/permissions as explicit provider dependencies. The all-source completion claim must wait for source-to-runtime-to-operation verification and device tests.


## 2026-12-17 — Permanent Core VNIC Master Directive (ACTIVE)

- **Governing implementation bookmark:** `docs/CORE-VNIC-MASTER-DIRECTIVE.md`.
- Created directly on canonical `main` in commit `84ac05cde7075e0a78e7df34b6020b9c023dfb83` — “Establish permanent Core VNIC master implementation directive”.
- This is the user's controlling product/engineering requirement: Ghost Tap is a real-world communications and controllability execution platform. VNIC is the unified core for every integrated source, protocol, reference, research family, simulator, Termux capability, Unleashed/Flipper integration, Shizuku bridge, software engine, and operation. No disconnected tool dashboard and no repeated per-task discovery/configuration for providers Ghost Tap already owns.
- Startup must idempotently register and initialize every applicable embedded provider, attach available/authorized external bridges, initialize native provider owners, restore eligible sessions, and publish truthful provider state before UI composition. Remote research providers are registered and invoked when relevant; do not fire indiscriminate network jobs at boot.
- “Baked in” means core-owned knowledge, provenance, capability metadata, prerequisites, execution adapters, startup lifecycle, VNIC routing, evidence return, and managed session ownership. It does **not** mean loading every large binary/dataset/runtime into RAM permanently. Heavyweight engines may be activated by VNIC when applicable; no capability may be removed or require repeated manual setup.
- Preserve all existing capabilities and the full intended architecture. No weakened Android edition, hidden operations, arbitrary capability reductions, or parallel registry/planner/executor/session/memory architecture.
- Dedicated Devices/Discovery workspace requirement remains: incoming scan events must not move the home screen or steal its scroll position; auto-follow is opt-in and user-controlled. Keep scan functionality intact.
- Latest REVVL 8 bug-report evidence still includes repeated `OutOfMemoryError`; memory/stability is an active implementation blocker. Fix allocation/retention/event/UI fan-out without reducing acquisition, evidence, or execution fidelity. Do not claim fixed without real-device soak evidence.
- Immediate work sequence and completion gates are specified in the master directive. Start with source-tracing current `main` across bootstrap, operation/capability publication, provider lifecycle, VNIC dispatch, connection sessions, every source family, OOM ingestion/retention, and discovery/home UI; then implement, test, build, and validate. An audit alone is not completion.
- Current mainline at time of this bookmark includes the prior core provider startup checkpoint `4d429a6e156f2c985136d2fd82acfc8cd071d934`; the directive commit above is documentation-only and does not claim source behavior has changed.


## 2026-12-17 — Startup provider activation moved into pre-Compose bootstrap

- Source commit `876d19eae7b025113d067643c01b518a7848a8d6` moves `GhostTapBootstrap.startProviders(termuxVm, shizukuVm)` into the same `MainActivity.onCreate` startup sequence immediately after canonical catalog/context/provider initialization and before `setContent`.
- This removes the remaining post-composition timing gap: Termux auto-discovery and Shizuku binder/authorization discovery now begin before the first UI composition. Their actual permission, installed-service, and user-authorization checks remain authoritative; this does not grant permissions or claim either bridge is connected.
- Source inspection confirmed `TermuxViewModel.autoDiscoverOnce()` is idempotent and `ShizukuViewModel.requestAccessIfNeeded()` requests authorization only when the binder is connected, permission is absent, and an automatic request has not already been attempted.
- This is a bounded startup-order correction. It does not claim all source families are fully integrated or that the latest change has passed CI/device validation.
- The 2026-12-15 master audit's TCP-to-Wi-Fi mapping finding is stale against current `ConnectionEngine.emit()`: current `main` maps TCP/NETWORK/HTTP/WebSocket sessions to the separately registered `android.network.sessions` provider. Do not reintroduce the obsolete mapping; refresh the audit document when the full provider pass is reconciled.
- Latest code commit for this batch: `876d19eae7b025113d067643c01b518a7848a8d6`. Latest documentation bookmark commits: master directive `84ac05cde7075e0a78e7df34b6020b9c023dfb83`, engineering-state bookmark follows in this commit.


## 2026-12-19 — Mainline source-history intelligence checkpoint

- Current main at this checkpoint: `9044048c3f66cbe340b51370617706cb974c6133`. Latest code commit: `30c7a083303c240838a536131c47dd95af02f08c`; subsequent commit updates the source ledger and audit documents.
- `GhostTapRepositoryWorkspace` mirrors all advertised branches/tags and GitHub pull-request head refs, keeps a separate writable checkout, disables remote pushes from that checkout, and refreshes every 15 minutes while the host remains alive.
- `GhostTapRepositoryResearchProvider` is wired into the actual Termux-hosted VNIC `VnicResearcher`; it searches local main/branch/PR source and documentation and returns immutable source provenance (ref, commit, path, line, snippet, canonical URL). Exact retrieved Git snapshots are `verified=true` at `SOURCE_CONTENT` scope. This verifies the source content and provenance; it does not automatically prove every claim is current or that a physical target is present.
- Branch reconciliation: all 22 branches are retained in the mirror; 13 PRs are merged. The draft PR #3 remains open pending its recorded phone UI validation; divergent legacy branches were inspected and not blindly merged. Their dispositions are in the unified source ledger.
- Three `potential ghost auth*.zip` archives were inspected: they contain Android APEX/package inventories and license notices, not implementation source or grants of privileged permissions.
- CI run #1223 passed the initial repository-workspace implementation. Run #1226 for the later repository-research/periodic-refresh source commit was pending at the time of this checkpoint. No claim is made that these later changes have passed CI or that the host has been exercised on the phone.
- The OOM/stability issue, Android-native provider bridge, external source ingestion, full upstream iNTERCEPT crosswalk, and physical device validation remain open. The 2026-12-17 master directive remains governing.


## 2026-12-19 — Termux catch-up verification and host-readiness checkpoint

- Catch-up scope is the external technical material the user supplied for Ghost Tap (repositories, links, specifications, documentation, firmware/tool sources and related references). Do not reconstruct MUSE-era or ChatGPT-generated development history, obsolete internal implementations, or unrelated branches. Revisit older material only when a current external dependency or active requirement proves it necessary.
- Current active ESP32 simulator scope is the embedded ESP32-C6 runtime from the user's ESP32sim fork, pinned at `ee3617a5f83cc0b4b296782333e864b74137879a`. Preserve immediate initialization on Ghost Tap startup. Do not resurrect MUSE-era VirtualESP32/classic ESP32-QEMU as part of this catch-up.
- Termux reported a clean local checkout on `main` and six commits on `origin/pull/4`: `2e88a237`, `25368cd`, `8e43d7d`, `bad3450`, `ec082f9`, and `72b31bd`. The wider PR #4 comparison is 26 files, 70 commits ahead and 734 behind current main; it is divergent and is not a safe wholesale merge.
- The named GATT changes are represented in current main: `SigUuids.kt`, `GattIntelligence.kt`, and `Models.kt` are exact blob matches between main and PR #4; current main's ViewModel contains live descriptor enumeration, permissions, service instance/type metadata and descriptor counts; the current UI and tests expose the intelligence. `DeviceClassifier.kt` is also an exact blob match.
- EMV diagnostics are represented in current main: `EmvDiagnostics.kt` is an exact blob match with PR #4, and current `EmvEngine.kt` calls the diagnostics for observed AIP/AFL/tag and PDOL/CDOL1 data.
- PR #4's Termux app implementation is older than current main. Main retains native Termux RUN_COMMAND, helper-free tool probing, broader tool coverage, native Android NSD discovery before compatibility fallback, and the validated one-shot raw IR path. The PR version reintroduces an optional localhost/helper-script execution dependency, older bridge-oriented behavior, and omits the current IR path. Do not import it or regress current main. A generic phone-detail planning row in PR #4 is not yet separately represented in the current planner; Termux:API phone tools are already part of the current live probe. Treat any planner addition as a separate additive task.
- Detailed evidence and file hashes are recorded in `docs/TERMUX-HOST-CATCHUP-CHECKPOINT-2026-12-19.md`.
- Host source readiness remains incomplete: `:vnic-core` and `:termux-host` are wired; the loopback authenticated host, repository mirror, periodic refresh and source research provider exist in source. However, host status reports `providerBridge: NOT_ATTACHED`; task dispatch only executes `termux.shell`; Android native provider invocation/result/session transport is not complete; Ghost Tap does not yet launch/supervise/attach to the Termux host automatically; Android still has its own VNIC runtime; and no phone-side host handshake has been verified.
- The workflow associated with prior checkpoint `f377013f5dd6f461900c8e679fe4db186288c260` (#1232) was cancelled. No green-CI or phone-readiness claim is made for that checkpoint.
- The reference checkpoint document was committed to main as `6fcba608109b55203523eff1466806cde6f9f246`. This makes the reference available in the repository; it does not prove the currently unattached Termux process or phone has fetched it.
- Governing product rule: **the connection is the product; commands are what the connection enables.** Termux is to host the authoritative unified VNIC; Ghost Tap remains the command/control interface; Android remains a first-class native provider through an authenticated typed bridge. Known pathways must work without an AI API. Preserve existing capability, C6 startup and discovery UI behavior; do not alter Android/Termux permissions until the user explicitly proceeds. The OOM/stability issue remains open pending real-device soak validation.

## 2026-12-19 — Termux VNIC host/RPC implementation stage

- Mainline HEAD for this stage: `a15d6251983dcbaa57aa748dd20dacc61f59208c`.
- Added `AndroidProviderBridge` to the Termux host: authenticated session attach/heartbeat lease, typed provider request queue, request IDs/deadlines, correlated result completion, and explicit disconnected/timeout outcomes.
- Added authenticated loopback endpoints: `/v1/android/attach`, `/v1/android/heartbeat`, `/v1/android/requests/next`, `/v1/android/results`, and `/v1/android/status`.
- Routed non-Termux VNIC provider execution through the Android provider rendezvous instead of immediately returning the previous hard-coded NOT_ATTACHED result. Requests still fail honestly unless an Android session attaches and returns a result.
- Added Android `TermuxVnicHostClient` transport methods for attach, heartbeat, request polling, correlated results, and status.
- Added host-side request-correlation/disconnected-state tests.
- Updated Android build workflow to package the Termux host distribution into the Ghost Tap APK assets.
- Added an Android installer that stages the bundled host archive in Downloads and starts it through the existing Termux RUN_COMMAND path. Token persistence uses Android encrypted preferences. The installer does not grant or alter permissions.
- Added Termux discovery startup to install/start the bundled host and check for an authenticated local response.

**Not yet complete or verified:** the Android provider polling/dispatch worker is not yet wired to the canonical `OperationRunner`; provider attachment therefore is not yet active. Cancellation propagation and session recovery beyond heartbeat lease expiry remain to be implemented. The APK/host distribution has not yet been built or tested on-device; no workflow run or CI status was returned for these commits. Termux shared-storage access and Java runtime availability must be verified on the phone. Do not report the bridge as connected or production-ready until those checks pass.

**Preserved:** no Android permission changes; no ESP32-C6 startup changes; no edits to the user's Termux settings; no legacy VirtualESP32/MUSE backtracking. All changes are on `main`.

### Follow-up implementation update — Android provider attachment added

- Added `TermuxVnicProviderWorker`: synchronizes the canonical Android capability descriptors to the host, attaches the provider session, maintains a 5-second heartbeat, polls typed requests, and dispatches them only through the existing `CapabilityRegistry` run lambdas (which retain their `OperationRunner` path).
- Added bounded concurrent dispatch (up to eight in-flight Android provider operations) rather than a single sequential worker.
- Bound queued requests to their authenticated session so a replacement Android session cannot inherit stale queued work.
- Wired the worker to start after the bundled host returns an authenticated local response; the worker is cancelled when the Termux ViewModel is cleared.
- Updated host launch preflight to report missing Java rather than silently claiming startup.

**Remaining:** task submission from Ghost Tap's user-facing VNIC still needs to be routed to the Termux host's `/v1/tasks` endpoint so Termux becomes authoritative for task planning/execution rather than merely hosting the provider bridge. Explicit remote cancellation propagation is also outstanding. Build/CI and phone validation remain unverified; no successful build or live CONNECTED state is claimed.
