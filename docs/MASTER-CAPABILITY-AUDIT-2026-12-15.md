# Ghost Tap Master Capability Audit — 2026-12-15

**Audit baseline:** `stxpaxaig/GhostTap`, branch `main`  
**Exact source HEAD inspected:** `a1f16fbc99b97c0fe772e10b38a72ab8325c07bd`  
**Build evidence:** GitHub Actions run #1145 / ID `49518012869`, exact HEAD above; both Android APK packaging and JVM test jobs succeeded.  
**Purpose:** establish what is actually present in the current source, what is wired into the canonical runtime, what is external/hardware-dependent, and what remains unverified. This is an audit record, not a completion declaration.

## 1. Audit method and limits

- Enumerated the complete recursive Git tree at the exact HEAD: **466 tracked file blobs**, tree not truncated.
- Inspected the governing contracts: `ENGINEERING-PROTOCOL.md`, `GHOST-TAP-UNIFIED-INTELLIGENCE.md`, `ENGINEERING-STATE.md`, and the source/integration ledgers.
- Traced the current bootstrap, operation registration, shared connection engine, BLE/GATT lifecycle, USB/UART lifecycle, TCP session lifecycle, iNTERCEPT operation registration, Termux FlipperEmu operations, and selected provider implementations.
- Compared current source against older audit documents and identified stale statements.
- No application source, provider, adapter, protocol, operation, or capability was modified or removed during this audit.

**Important limit:** this is the first source-trace pass, not yet a literal line-by-line review of every one of the 466 GhostTap files or every one of the 676 iNTERCEPT upstream files. The iNTERCEPT path manifest is exhaustive as a file census, but it is not an exhaustive semantic port/license/test crosswalk.

## 2. Current architecture — what is actually present

| Layer | Current source evidence | Audit status |
|---|---|---|
| Canonical bootstrap | `GhostTapBootstrap` registers seed/area operations, creates the canonical `OperationContext`, wires Termux/Shizuku engines, publishes operations to `CapabilityRegistry`, and initializes provider status before Compose. | Implemented in source; CI compiled it. |
| Capability/operation path | `CapabilityRegistry`, `OperationRegistry`, `OperationRunner`, `IntelEngine`, Planner and VNIC bridge use the shared operation/capability path. | Implemented in source; not every capability has physical validation. |
| World evidence | `WorldEvidenceIngestion`, `WorldEncounterRegistry`, VNIC memory and provider lifecycle receive evidence from many native, research, operation and simulator sources. | Broad integration present; every producer still needs call-site audit. |
| Provider lifecycle | `ProviderRuntimeRegistry` projects registered/initialized/permission/hardware/discovery/connection/degraded states and associated capability IDs. | Implemented as a status projection; it is not itself an executable provider. |
| Shared connection lifecycle | `ConnectionEngine.shared` persists session metadata and tracks native handles, state, RX/TX timestamps, capabilities, subscriptions, disconnect and restore-required states. | Implemented; transport coverage and lifecycle correctness still need a complete audit. |
| Task queue | Queue worker, multiple queued requests, task statuses, active cancellation and queued-task removal are present in the current source. | Build-verified in #1145; real UI/cancellation behavior not yet device-verified. |
| Dynamic capability/script runtime | Existing constrained extension/runtime code is present and registered through the canonical architecture. | Source present; each extension still requires its own safety and runtime verification. |

### Shared connection paths found

- BLE/GATT: native Android `connectGatt`, service enumeration, characteristic reads/writes, notifications/indications, RX/TX tracking, and bounded reconnect attempts.
- Bluetooth Classic/RFCOMM: native socket sessions, reader loop, RX/TX and bounded reconnect.
- USB/UART: shared connection engine, retained serial driver handle, serial RX/TX/configuration, detach and read-failure handling.
- TCP: persistent sockets, retained handles, inbound reader, EOF/error detection and bounded recovery.
- KiwiSDR: remote WebSocket session, SND/audio parsing, tuning, playback, status and bounded recovery. This is a remote receiver session, not phone-local RF.
- UDP: short-lived datagram operations; not a maintained bidirectional session.

The shared engine is a lifecycle ledger and native-handle registry. Transport owners still implement their own native protocol behavior. It does not automatically make every listed capability a working connection.

**Specific issue identified for follow-up:** `ConnectionEngine.emit()` currently maps TCP/NETWORK sessions to provider ID `android.wifi.scan`. That conflates a TCP session with Wi-Fi scanning and can report the wrong provider lifecycle. This needs a distinct network-session provider or an equivalent accurate mapping; do not create a duplicate execution engine.

## 3. Current source-family disposition

| Source family | What current source contains | What is not yet established |
|---|---|---|
| Android BLE/GATT | Scan, native connection, service/characteristic discovery, read/write, notifications, capability enumeration, lifecycle and reconnect code. | Successful, sustained communication with a representative set of physical targets on the current APK; device-specific pairing/authentication and protocol semantics. |
| Bluetooth Classic/RFCOMM | Native socket connect/read/write and recovery paths. | Current-build physical RFCOMM validation and broad device compatibility. BLE discovery does not prove RFCOMM support. |
| Wi-Fi/network | Android Wi-Fi observations, NSD/mDNS, TCP sockets, UDP operations, host/port/service workflows, hotspot operations. | Monitor mode, packet injection, or other radio modes not exposed by the phone/driver; complete shared-session coverage for every network path. |
| USB/UART | Android USB host, permission flow, CH340 and CP210x driver families, serial session and ESP32 flashing workflows. | Universal USB protocol support; physical attach/remove/reconnect and flashing validation on the current build with target hardware. |
| NFC/EMV | Native reader path, NFC operations, EMV engine and demo lab, NDEF/Type 2 parsers, HCE service/evidence path, guided read/write workflows. | Every NFC technology/card family or third-party card behavior; phone/card-specific validation. Parsers and demo data are not live-reader proof. |
| Termux | Native RUN_COMMAND peer integration, startup discovery, tool-family probes, approved scripts/commands, one-shot Consumer IR raw transmit operation. | Termux is a separate installed app and requires its external RUN_COMMAND authorization. A tool probe means detected/available, not that every upstream binary is bundled or every command works. |
| Shizuku/Sui | Peer engine, UserService, authorization discovery, typed operations and explicit shell-command operation. | Shizuku must be started/authorized through its supported Android mechanism. It is not root unless the underlying service is root-backed. |
| Classic ESP32/QEMU | Embedded QEMU runtime and UART/GPIO bridge, process isolation, on-demand runtime. | This is a virtual/emulated guest, not a physical ESP32 board or radio. |
| ESP32-C6 | Embedded ESP32sim runtime, native build/link and firmware staging checks. | Simulator success is not physical ESP32-C6 RF, firmware, or electrical validation. |
| FlipperZeroEmu / Unleashed | Current source includes Termux operations to provision the pinned FlipperZeroEmu/QEMU runtime in Debian PRoot, download and SHA-256-check a pinned Unleashed firmware package, boot, inspect, command and stop a virtual Flipper. Commands are allowlisted and shell arguments quoted. | The emulator is not packaged as a ready-to-run APK binary; it is provisioned inside Termux when requested. Successful installation, boot and command execution on this phone have not been demonstrated in this audit. All virtual radio/peripheral results remain simulated. |
| Flipper file/protocol work | Passive Flipper IR, Sub-GHz RAW, LF RFID and iButton file parsing; selected NEC/SIRC/Samsung/Princeton decoding; NFC/NDEF/TLV parsing; Unleashed capability map. | Not the full Flipper firmware, all Unleashed apps/drivers, live Flipper hardware control, all protocol families, or all radio acquisition/transmit adapters. |
| Consumer IR | One-shot raw Flipper `.ir` transmission via Termux:API with validation and emitter prerequisites. | Phone must expose a working IR emitter and Termux:API. Upstream protocol encoder/database coverage remains incomplete. |
| iNTERCEPT software providers | Public NOAA space-weather data, public ADS-B feed, CelesTrak TLE, SGP4/SDP4 pass prediction, SatNOGS transmitter catalogue, KiwiSDR directory/live remote WebSocket session, BLE Remote ID observations, signal heuristics/SigIDWiki, imported capture analysis, cross-encounter evidence correlation, and anonymous TSCM baseline capture/comparison. | Only a subset of upstream modes/utilities is ported. The full upstream application is not an Android dependency and its full feature set is not integrated. |
| SDR / RF hardware | Signal/capture parsers, reference providers and selected remote receiver workflows. | No general native RTL-SDR/HackRF/LimeSDR/Airspy/BladeRF/USRP adapter suite is proven in GhostTap. SDR-dependent decoders and modes require compatible hardware, Android/Termux host support or a trusted remote receiver. |
| iNTERCEPT aviation/maritime/telemetry | Public ADS-B lookup is present; some Remote ID BLE observation support is present. | Local ADS-B RF decoding/history/alerts, AIS, ACARS, VDL2, APRS, DSC, pager, RTL-AMR, radiosonde and other upstream modes remain unported or host/hardware-dependent. |
| Satellite/weather reception | Public TLE, SGP4 prediction, SatNOGS metadata and space-weather reference workflows. | NOAA APT/Meteor/SatDump, WeFax, SSTV, weather-satellite RF reception and other demodulation/decoder workflows are not established as integrated live capabilities. |
| Mesh | Source research and capability references exist. | Meshtastic/MeshCore live adapters and device-bound session workflows are not established as complete. |
| Remote sensor agents | iNTERCEPT architecture has been reviewed and a secure design boundary documented. | No complete authenticated, typed, replay-resistant GhostTap remote-agent system is established. |
| Levoit LAP-C201S-MUSW | Protocol research/reference material exists. | No verified 201S implementation; the required purifier mainboard is absent from the user's current hardware. Classic 200S protocol compatibility cannot be assumed. |

## 4. iNTERCEPT audit — explicit scope boundary

Pinned upstream revision: `smittix/intercept` commit `d1a655e41123ee25d5b2179d7706be90cbd568b7`, Apache-2.0.

The upstream manifest records 676 blobs, including 59 route modules, 140 utility modules, 137 test files, 199 assets, 56 templates and 8 data files. These numbers describe the upstream repository inventory, not the number of GhostTap features ported.

Current GhostTap integration is materially broader than older audit records show, but remains partial. In particular:
- KiwiSDR now has a live remote WebSocket/audio session and bounded recovery code.
- Satellite pass prediction now has an SGP4/SDP4 engine; the earlier “no SGP4” statement is stale.
- FlipperZeroEmu now has Termux provisioning/operation code; the older “not integrated” matrix entry is stale.
- Public ADS-B, SatNOGS, Remote ID, signal identification, TSCM baseline and correlation operations exist in current source.

Still open: a route-by-route, utility-by-utility, dataset-by-dataset, configuration-by-configuration and test-by-test disposition matrix with implementation status, license/data rights, Android compatibility, operation/UI path and validation evidence. The existing source manifest is a path census, not that completed matrix. Do not claim all 35 modes, 200+ protocols, or every upstream utility is ported.

## 5. Documentation drift found

The following repository documents predate current source and must be reconciled:
- `docs/UNIFIED-ENGINE-SOURCE-MATRIX.md` is dated 2026-12-11 and records build #1057 as its current build. Its statements that FlipperZeroEmu is not integrated and that the Termux-IRBlaster operation is pending do not reflect all current source.
- `docs/INTERCEPT-INTEGRATION-AUDIT.md` contains earlier statements that KiwiSDR live sessions and SGP4 prediction are absent; current source includes these paths.
- `docs/INTERCEPT-SOURCE-MANIFEST.md` contains a 2026-12-10 crosswalk that is not a current full implementation matrix.
- `ENGINEERING-STATE.md` currently ends with the 2026-12-12 provider lifecycle checkpoint and does not record the 2026-12-15 task queue/cancellation work or Build #1145.
- The governing `ENGINEERING-PROTOCOL.md` and `GHOST-TAP-UNIFIED-INTELLIGENCE.md` remain the correct normative contracts; the older status tables should not override current source.

## 6. Build evidence versus real-world evidence

Build #1145 verifies:
- Android source compiles and debug APK packaging succeeds.
- JVM test job succeeds.
- ESP32sim checkout, Rust Android target setup, embedded C6 runtime staging, Classic ESP32/QEMU preparation, native linkage checks, VirtualESP32 protocol/firmware conformance checks and installer artifact packaging succeed.

Build #1145 does **not** verify:
- GhostTap launches and remains stable for extended use on the REVVL 8 / Android 16.
- The task queue panel appears and works correctly on the phone.
- Active cancellation stops every relevant operation promptly.
- Every BLE/RFCOMM/TCP/USB/NFC/IR/ESP32 operation communicates with real hardware.
- FlipperZeroEmu successfully builds and boots under Termux/PRoot on this phone.
- KiwiSDR connects to a real public receiver and sustains playback/reconnect on this phone.
- Any physical SDR, sub-GHz, 802.15.4, mesh, or Levoit hardware workflow.

The CI result is source/build evidence only. It must not be promoted into physical verification.

## 7. Work required before “finished”

1. Complete a per-file/call-site audit of every Android discovery provider, adapter, operation, UI action and background worker against the governing lifecycle contract.
2. Fix the TCP-to-Wi-Fi provider lifecycle mapping and audit every transport's attach-handle, disconnect, timeout, reconnect, cleanup and evidence publication transitions.
3. Build the iNTERCEPT crosswalk for all upstream routes/utilities/data/assets/tests, including licenses and Android/host/hardware requirements.
4. Reconcile all stale status documents with exact current source commits and evidence.
5. Exercise FlipperZeroEmu install/boot/command/status on the actual phone through Termux; preserve its simulated provenance.
6. Complete remaining IR encoder/database work and distinguish phone Consumer IR from external IR adapters.
7. Continue Unleashed/Flipper protocol coverage and add only real adapter-backed acquisition/control paths; do not treat a catalog as implementation.
8. Complete and test remaining iNTERCEPT software-only providers and protocol parsers, then separately scope hardware/host-dependent decoders.
9. Add a source-to-world evidence coverage test matrix and operation catalog completeness tests.
10. Record physical validation per device/adapter/protocol/session/operation/response/verification level.
11. Verify stability, queue visibility, cancellation and multi-task behavior on the REVVL 8.
12. Preserve every existing source and capability; all additions must be additive and pass regression checks.

## 8. Audit verdict

**GhostTap is not finished.** The current source contains a substantial and increasingly unified implementation, but not every established upstream tool, protocol, source or hardware adapter is baked in. Several integration paths are implemented but have not been demonstrated on the target phone. Some old documentation is materially stale and must be corrected.

This audit must remain open until the source-to-operation-to-backend-to-observed-result chain is demonstrated for every claimed capability, with physical, simulated, reference and imported evidence kept distinct.


## 9. Operation catalog census — second pass

The ten canonical registration files currently invoked by `GhostTapBootstrap` contain **270 static operation-ID declarations and 263 unique IDs**. The seven duplicate declarations are:

- Six screen IDs appear in both `OperationSeeds.kt` and `OperationAreaA.kt`; the later Area A registration replaces the seed definition.
- `baseline.compare` appears in both `OperationAreaA.kt` and `OperationAreaB.kt`; because bootstrap registers Area B after Area A, the Area B definition wins.

This is consistent with `OperationRegistry.register()`, which deliberately overwrites a matching ID with the latest definition. The Area B baseline comparison adds preparation checks and appears to be the intended final definition. However, the current test suite tests the generic “latest registration wins” behavior; it does not assert the complete production catalog, expected operation count, or the intended winner for every production duplicate. Add a catalog-completeness/duplicate-contract test before calling the catalog fully audited.

The 270 count is a static source declaration count across the listed registration files, not a runtime measurement of capabilities available on a particular phone. Runtime availability still depends on permissions, installed peers, attached hardware and provider prerequisites.


## 9. Current-main reconciliation — 2026-12-19

This addendum supersedes only findings whose current source has changed since the 2026-12-15 audit baseline above.

- **TCP/network provider mapping: fixed in current main.** `ConnectionEngine.emit()` now maps TCP, NETWORK, HTTP and WebSocket transports to the separately registered `android.network.sessions` provider. `GhostTapBootstrap` registers that provider, and `ConnectionEngineTest` covers its lifecycle projection. The old TCP-to-`android.wifi.scan` finding and work item 2 in section 7 are no longer open. Do not reintroduce the old mapping.
- **FlipperZeroEmu: source integration exists.** `FlipperEmuEngine.kt` and `OperationAreaTermux.kt` contain the pinned Termux/PRoot bootstrap, firmware verification, boot/status/command/stop operations. Phone-side Termux build/boot/command validation remains open; this is not a packaged Android emulator and its virtual radio/peripheral results remain simulated.
- **Termux IR: one-shot raw `.ir` transmission exists.** Remaining IR work is broader upstream encoder/database coverage and device/emitter validation, not creation of the first transmit operation.
- **Repository intelligence: newly implemented in the Termux host source.** A full-history mirror with branch/tag/PR refs and a separate writable checkout is maintained by `GhostTapRepositoryWorkspace`. `GhostTapRepositoryResearchProvider` is injected into the actual Termux-hosted VNIC researcher, searches mirrored source/documentation across refs, and returns immutable ref/path/line provenance with `verified=true` at `SOURCE_CONTENT` scope. The exact repository snapshot is verified; claims within it retain the authority and version context of their originating source, while physical target presence and live execution remain separate evidence scopes. The mirror now refreshes every 15 minutes while its host process is alive. These commits do not complete external-repository ingestion or the Android provider bridge.
- **Branch audit:** 22 branches are retained in the mirror; 13 PRs are merged. The open draft PR #3 and three divergent legacy branches were reviewed, not blindly merged. Their current-main dispositions are recorded in `GHOSTTAP-UNIFIED-SOURCE-LEDGER.md`.
- **Android platform inventory archives:** the three `potential ghost auth*.zip` archives were found to contain package/APEX file inventories and third-party license notices, not source code or permission grants. See the source ledger for exact package names and limitations.

### Build status for this addendum

Run #1223 / `ef57e8b` passed both CI jobs for the initial repository-workspace commit. The later VNIC repository-research and 15-minute refresh source changes are on current main at `30c7a083303c240838a536131c47dd95af02f08c`; workflow run #1226 was pending when this addendum was written. Do not treat the earlier green run as validation of the later source changes. Current main after the subsequent documentation commits is `9044048c3f66cbe340b51370617706cb974c6133`.

The overall audit remains open: the 466-file source trace was not a literal line-by-line review of every current file; the iNTERCEPT full upstream crosswalk is incomplete; Android/Termux bridge execution and physical provider/session behavior still require verification; and the previously recorded OOM issue remains unclosed until device soak evidence supports closure.
