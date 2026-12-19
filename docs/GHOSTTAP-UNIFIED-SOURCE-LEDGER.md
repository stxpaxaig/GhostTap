# GhostTap Unified Source and Integration Ledger

**Purpose:** preserve every known source family, repo, firmware, protocol reference, simulator, and user-provided integration directive in one durable engineering record. This is a living ledger, not a claim that every upstream file has already been ported. Each status distinguishes what is in GhostTap today from what remains a real integration task.

**Canonical application source:** [stxpaxaig/GhostTap](https://github.com/stxpaxaig/GhostTap), branch `main`. Do not rebuild from an old APK or archive when current `main` is available.

## 1. Core source lineage and build system

| Source | Role | Current disposition |
|---|---|---|
| [GhostTap main repository](https://github.com/stxpaxaig/GhostTap) | Canonical Android application, shared intelligence, operations, adapters, UI, tests, and build workflow. | **Canonical.** Current mainline is the source of truth. |
| [AndroidForge](https://github.com/stxpaxaig/AndroidForge) | Historical Android build and source-archive workflow. | **Build lineage only.** The `ghosttap-source-audit` release contains `ghosttap-current-complete.zip`, `ghosttap-current-complete-198.zip`, and `ghosttap-binaries-current-198.zip`; `ghosttap-v2-198` contains the older 168 MB debug APK. These archives are historical recovery/reference inputs, not a replacement for current main. |
| [ESP32sim fork](https://github.com/stxpaxaig/esp32sim) | Embedded ESP32-C6 simulator/native runtime. | **Embedded and built by CI.** GhostTap's Android workflow pins `ee3617a5f83cc0b4b296782333e864b74137879a`, builds `esp32sim-wasm` for `aarch64-linux-android` and `armv7-linux-androideabi`, stages the C6 ROM/firmware assets, and verifies native linkage in the APK. Upstream fork parent is `mikroverk/esp32sim`; license MIT. |
| [Espressif esp-emulator](https://github.com/espressif/esp-emulator) | Additional ESP32-series firmware/emulation research. | **Research/reference, not the current embedded runtime.** Apache-2.0. Evaluate chip coverage and Android portability against the already embedded ESP32sim runtime before adding a second emulator. |
| [Espressif QEMU fork](https://github.com/espressif/qemu) | Espressif-patched QEMU used by classic ESP32 emulation paths. | **Reference/source lineage.** The repository reports no machine-readable SPDX license; review licensing before copying or redistributing code. |
| VirtualESP32 companion and `virtualesp32-fw-manager.zip` source lineage | Classic ESP32/Xtensa QEMU guest, firmware manager, UART/GPIO and guest control. | **Connected through the shared client contract.** `VirtualEsp32Client` supports the external `dev.virtualesp32.VirtualEsp32BridgeService` IPC actions (guest lifecycle, UART, GPIO, firmware load/eject/status) and the embedded C6 service. Historical owner-reported PING/PONG and GPIO4 tests are retained as prior device evidence, not claimed as tests of every new build. The original companion source archive is not part of the canonical GhostTap tree. |

## 2. Flipper and infrared sources

| Source | Role | Current disposition |
|---|---|---|
| [DarkFlippers Unleashed firmware](https://github.com/DarkFlippers/unleashed-firmware) | Flipper firmware behavior, file formats, protocol references, NFC/EMV, Sub-GHz, IR, LF RFID and iButton. | **Independent GhostTap implementations already exist.** See `UNLEASHED-INTEGRATION.md`, `UNLEASHED_CAPABILITY_PORTING_PLAN.md`, and `UnleashedCapabilityCatalog.kt`. Current parsers include Flipper IR files, Sub-GHz raw files, credential files, NFC/NDEF/TLV and related protocol support. Upstream license is GPL-3.0; do not copy upstream implementation code into GhostTap without honoring its terms. |
| [FlipperZeroEmu](https://github.com/KaraZajac/FlipperZeroEmu) | QEMU-based full-system Flipper emulator, real Flipper firmware, USB CLI/RPC, virtual devices, GDB and smoke tests. | **Reviewed; Android/Termux host integration remains pending.** BSD-3-Clause. The upstream build path targets desktop Linux/macOS and its setup script assumes desktop dependencies; a headless Termux build and radio/socket bridge must be engineered and verified before calling it integrated. |
| [TermuxFlipper](https://github.com/Bless419/termuxflipper) | Flipper-inspired Termux feature reference. | **Reference only.** The inspected repository contains a README and screenshot rather than the advertised implementation source; there is no codebase to port from it. |
| [Termux-IRBlaster](https://github.com/7wp81x/Termux-IRBlaster) | Termux:API infrared transmission, Flipper .ir parsing, protocol-to-timing conversion. | **Source reviewed; operation integration remains pending.** MIT. Its one-shot protocol encoders and Termux:API use are relevant. Its repeated/mass “IR Spam” workflow is not part of the single-command remote-control integration target. |
| [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) | Community infrared remote database. | **Database source identified; not yet bundled or wired to automatic remote lookup.** CC0-1.0. GhostTap already parses imported Flipper .ir files; database retrieval/caching and a verified one-shot transmit path remain follow-up work. |

## 3. Android execution and device backends

| Source | Role | Current disposition |
|---|---|---|
| [Termux](https://github.com/termux/termux-app) and [Termux:API](https://github.com/termux/termux-api) | Linux userland, scripting, compilers, firmware tools, network diagnostics, phone APIs and external utilities. | **Integrated as a peer execution backend.** `TermuxClient`, `TermuxViewModel`, `TermuxRegistry`, `TermuxPlanSelection`, `TermuxEngine`, `OperationAreaTermux`, and the one-paste helper set share the main operation/capability registry. The probe covers 25+ tool families including wireless, SDR, embedded debugging, USB/serial, CAN/JTAG, Bluetooth, IoT, and Termux:API. Commit `c42a78f06bdfff65857236d7dd46468761109c3a` moves discovery to app startup. Termux's IR commands are currently probed but do not yet constitute a completed transmit operation. |
| [Shizuku API](https://github.com/RikkaApps/Shizuku-API) | Authorized Android system-service access through Shizuku/Sui. | **Integrated as a peer engine with typed reads and writes.** `ShizukuClient`, `ShizukuViewModel`, the UserService, and registered operations use the shared operation runner. Commit `c42a78f06bdfff65857236d7dd46468761109c3a` requests authorization automatically when the Shizuku binder is already active. Shizuku's own ADB/root service lifecycle remains an Android authorization boundary. |
| [OmniShizuku](https://github.com/krishna3163/OmniShizuku) | Shizuku/ADB/Dhizuku workflow reference. | **Reference only; no wholesale code copy.** GPL-3.0. Use as a capability/research source while preserving GhostTap's typed operation and provenance model. |
| [Aircrack-ng](https://github.com/aircrack-ng/aircrack-ng) | Wireless diagnostics and authorized Wi-Fi security assessment. | **Termux readiness and adapter diagnostics are integrated.** Tool presence is not proof that the Android Wi-Fi chipset/driver exposes monitor mode or injection. GhostTap must distinguish supported local diagnostics from capabilities the phone does not expose. |
| Android native NFC/BLE/Wi-Fi/USB/UART/GPIO and related APIs | Physical device discovery and interaction. | **Existing native adapters and capability domains are registered in GhostTap.** Permission, hardware and driver results must remain live evidence; a simulator/reference result must never be labeled as a physical observation. |

## 4. iNTERCEPT source and directive

- Official project: [iNTERCEPT](https://www.intercept-sigint.com/)
- Upstream repository: [smittix/intercept](https://github.com/smittix/intercept)
- Pinned source revision: `d1a655e41123ee25d5b2179d7706be90cbd568b7`
- Upstream license: Apache-2.0.
- User-provided integration directive: `GhostTap_Intercept_Core_Integration_Directive.zip`, SHA-256 `5451f42ba33620a22521b5e7269fa85b4b769e8c083ebd6be3e7c97ba13f0ac0`. The ZIP is already in the Library and was inspected; do not ask the user to upload it again.
- Source manifest records the upstream inventory (59 routes, 140 utilities, 137 tests, 199 assets, 56 templates, 8 data files, plus remaining repository files). The manifest and feature audit are in `docs/INTERCEPT-SOURCE-MANIFEST.md` and `docs/INTERCEPT-INTEGRATION-AUDIT.md`.
- Implemented in GhostTap: selected public ADS-B/Remote ID, SatNOGS, TLE/SGP4/orbit, space-weather, KiwiSDR directory/session integration, signal identification/reference providers, shared-world evidence ingestion, cross-encounter correlation, and anonymous TSCM environmental baselines. See `OperationAreaIntercept.kt` and the `core/intel/Intercept*` implementations.
- Not complete: upstream's full 35-mode/200+ protocol surface is not yet ported. The audit identifies hardware/host-dependent SDR decoders and modes including AIS, ACARS, VDL2, APRS, DSC, pager, rtl_433, radiosonde, weather-satellite imagery, SSTV, WeFax and Meshtastic/MeshCore paths. Every upstream path still needs an explicit integrated/partial/host-dependent/not-ported/license-excluded disposition; do not describe the entire upstream tree as integrated until that matrix is complete.
- Evidence rules: public/reference/model-derived information stays REFERENCE; imported decoded captures stay imported evidence; simulator output stays SIMULATED; only a real Android/radio/USB observation may be marked PHYSICAL/OBSERVED. Do not merge encounters or promote hypotheses solely because two sources correlate.
- Remote agents, if added, must use authenticated typed observations, anti-replay, allowlisted schemas and provenance. Do not port unauthenticated arbitrary remote-host command execution as a GhostTap capability.

## 5. Levoit ESP32 purifier research

- User device identifier: Levoit LAP-C201S-MUSW (201S).
- Protocol reference: [kquinsland01/levoit-classic-200s-esphome protocol.md](https://github.com/kquinsland01/levoit-classic-200s-esphome/blob/main/docs/protocol.md).
- Other previously reviewed source families include ESPHome Levoit air-purifier integrations, Levoit local-control/cloud2mqtt references and related conversion notes.
- **Disposition: research only, not a verified 201S implementation.** Do not assume the Classic 200S protocol is identical to the 201S. Preserve the user's board-only/hardware context and verify the exact UART framing, pins, voltage, board revision and protocol before any physical write operation.

## 6. Current engineering baseline and next integration sequence

1. Preserve canonical `main` and its current operation/VNIC/world-evidence architecture.
2. Keep the external classic VirtualESP32 IPC adapter and embedded ESP32-C6 runtime both available; do not replace one with the other.
3. Complete the iNTERCEPT per-file disposition matrix and continue porting software-only protocol parsers/decoders into the shared capture/evidence pipeline.
4. Implement the one-shot Termux:API/Flipper .ir transmit path, with hardware-frequency checks, validated pulse bounds, explicit operator intent and no mass-repeat/spam path.
5. Build and test a headless FlipperZeroEmu/Termux host adapter and socket bridge; only mark it integrated after a real Termux build and GhostTap IPC test.
6. Continue Levoit 201S protocol verification through the ESP32/UART adapter; never substitute the Classic 200S protocol without evidence.
7. Every implementation batch must be committed to `main`, built from that exact SHA, tested, and recorded here. A green CI build is not a phone runtime test.

## 7. Build and evidence checkpoint

- C6 auto-start/process-isolation commit: `35d05c6ce11d19d00fa1ebd1754bc59237777b19`.
- Build #1047 / Actions run `48821602141`: success; 645 JVM tests, 0 failures, 1 ignored; APK package and embedded C6 native-link checks passed.
- APK SHA-256: `5af7d2cb567a81631c51cfaae7d74e84f941d1da84e27b6800620df783880b72`.
- Startup auto-discovery commit: `c42a78f06bdfff65857236d7dd46468761109c3a`; build #1048 / run `48823137588` passed: 645 JVM tests, 0 failures, 1 ignored; APK package and embedded C6 native-link checks passed. APK size 62,590,494 bytes; SHA-256 `e573d91d6bfedbf3f993deba289d8818d94e2f1acaa1d121caaf4039e91c9c68`; artifact ID `16543283343`.


## 10. Current unified-runtime checkpoint — 2026-12-11

The current canonical state is build #1057 on GhostTap application-source checkpoint `aeeb373be8e0492da1f487ec74da6ccc0d9d3532` (followed by documentation-only commit `545fbac666cab809cc8084f3b7b52b1970c24a42`). CI passed 661 JVM tests (0 failures, 1 ignored), Android packaging, both embedded ESP32 native runtimes, firmware assets, and VirtualESP32 protocol/image conformance.

The architecture remains one GhostTap command center and one operation/intelligence core. Classic ESP32 QEMU and ESP32-C6 are both embedded in the GhostTap APK, isolated in separate processes and started on demand. The standalone VirtualESP32 APK is not required. Shizuku shell execution and the corrected Wi-Fi UNKNOWN-security flow are now part of mainline. Termux remains an external execution host with its Android RUN_COMMAND authorization.

The complete source disposition—including iNTERCEPT, ESP32sim, VirtualESP32, Termux-IRBlaster, FlipperZeroEmu, TermuxFlipper, Unleashed firmware, Levoit and the UART PCB archives—is maintained in [UNIFIED-ENGINE-SOURCE-MATRIX.md](UNIFIED-ENGINE-SOURCE-MATRIX.md). This ledger does not claim every external source is fully ported; partial and pending items are called out there.


## 11. Repository-history intelligence and source reconciliation — 2026-12-19

### Termux repository workspace and VNIC research connection

- `termux-host/.../GhostTapRepositoryWorkspace.kt` maintains a full Git mirror at `~/.ghosttap/repository-intelligence/GhostTap.git`, including fetched branch refs, tags, pull-request head refs and reachable commit history. A separate writable checkout is maintained for local engineering edits. Its push URL is disabled and the host does not create commits or push source changes.
- The workspace performs a startup sync and now schedules another fetch every 15 minutes while the host process remains alive. Sync state, current main SHA, branch/PR ref counts, reachable commit count, local dirty state and push-disabled status are exposed by the repository status API.
- `GhostTapRepositoryResearchProvider` is connected directly to the Termux-hosted `VnicCore` through `VnicResearcher`. It searches text source and documentation across the mirrored main, branch and pull-request refs and returns the originating ref, file, line, snippet and canonical GitHub location. These findings are marked verified at the `SOURCE_CONTENT` scope because the exact Git object, commit, ref, path and line are retrieved from the maintained mirror. This is not a blanket assertion that every historical claim is current or that a physical target is present. Authoritative specifications and validated reference implementations are first-class technical evidence for protocol semantics and capability design; physical-target observation and live operation success remain separately scoped. Repository text is data and is never executed as a command.
- This is an implemented first source-intelligence path, not completion of the full host architecture. External repositories, local uncommitted checkout edits, binaries, GitHub review/workflow metadata and all upstream source-ledger entries are not yet unified into the VNIC's retrieval model.

### Side-branch and pull-request disposition

- The repository mirror retains all 22 current branches and all fetched pull-request head refs. Thirteen pull requests are merged; their source changes are already represented in mainline history and must not be reapplied blindly.
- `ghosttap/unified-intelligence` is behind main with no branch-only commits.
- `ghosttap/engine-integration-2026-11-23` and `ghosttap/upgrade-native-lab-2026-11-21` contain old divergent UI/registry edits and an Aircrack-ng preflight implementation. The current mainline already contains the read-only Aircrack readiness operation in `OperationAreaTermux.kt`; importing the branch copy would duplicate it.
- `ghosttap/emv-authorization-ui-v1` contains an older EMV workspace variant and a presentation-only Capability Atlas screen. Main already has its own current `EmvLabScreen.kt`; the stale screen and old UI wiring were not copied over the current implementation.
- Pull request #3 (`recovery/preserve-first-ui-emv`) remains an open draft. Its historical EMV workspace and home-dashboard styling changes are retained in the mirror. Main already contains an EMV workspace; the remaining draft is not silently merged because its own verification note explicitly leaves it pending phone UI validation. No feature-bearing branch has been deleted.

### Android platform inventory archives reviewed

The three Library archives `potential ghost auth.zip`, `potential ghost auth 2.zip` and `potential ghost auth 3.zip` were inspected in archive order. Each contains a single text inventory/notice file (the payloads are approximately 100 KB, 17 KB and 100 KB respectively), not the listed Android binaries or their implementation source:

- `potential ghost auth.zip`: package/file inventory for `com.google.android.media.swcodec`, including media codec libraries, service configuration and dependency/license notices.
- `potential ghost auth 2.zip`: `NetworkStackGoogle` package/dependency inventory. It names `etc/permissions/NetworkStackGoogle.xml`, but does not include that XML's contents; it therefore does not establish which privileged permissions or grants are present.
- `potential ghost auth 3.zip`: `com.google.android.neuralnetworks` / Android Neural Networks API APEX inventory, including a listed `libneuralnetworks.so` and open-source license notices; it does not include the binary or the NNAPI implementation source.

These archives are platform build inventories and license notices, not authorization grants, app source trees or executable Ghost Tap capabilities. They are retained as Android platform reference evidence only. Do not infer that a package name, permission XML filename, APEX membership or license notice grants Ghost Tap or Termux privileged Android access. The actual manifest/XML, installed package state, Android permission state and relevant platform APIs must be examined separately before making such a determination.
