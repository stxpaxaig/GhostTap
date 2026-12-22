# GhostTap unified-engine source and integration matrix

**Audit date:** 2026-12-11  
**Canonical repository:** https://github.com/stxpaxaig/GhostTap  
**Canonical branch:** `main`  
**Build #1057 application-source checkpoint:** `aeeb373be8e0492da1f487ec74da6ccc0d9d3532` (followed by documentation-only commit `545fbac666cab809cc8084f3b7b52b1970c24a42`; no application source changed)  
**Current CI build:** #1057 — 661 tests, 0 failures, 1 ignored; Android APK and native/firmware packaging passed.

## Governing product flow

Every function follows the established GhostTap flow:

`DISCOVER → SELECT → AUTO-CONNECT → COMMANDS`

The user selects a discovered target once. GhostTap performs the available bring-up, discovery, enumeration and control mapping through its existing capability/operation system. It then presents the target's available commands. It must not fabricate discovery, credentials, hardware observations, or successful actions. Physical observations, simulated results, and reference/research evidence retain distinct provenance.

## Current unified runtime

| Engine / layer | Current implementation | Runtime relationship |
|---|---|---|
| GhostTap intelligence core | VNIC, Planner, OperationRegistry, OperationRunner, BringUpPipeline, Investigator, IntelDb, LiveTargetStore, DynamicCapability, Rhino ScriptCapability, ZeroConfig/IntentRouter | Canonical coordinator and memory; no parallel intelligence store is introduced for integrations. |
| Cross-encounter intelligence | InterceptEvidenceCorrelationEngine and anonymous TSCM baseline engine | Reuses existing WorldEncounter and VNIC memory; reference/simulated evidence is excluded from physical baselines. |
| Classic ESP32 | Espressif QEMU 9.2.2-based runtime, `libesp32_qemu_android.so`, Java backend and UART/GPIO bridge | Embedded in GhostTap; runs in isolated `:classic` process and starts on demand. |
| ESP32-C6 | Rust `esp32sim` native runtime, ROM and C6 firmware assets | Embedded in GhostTap; runs in isolated `:c6` process and starts on demand. |
| VirtualESP32 bridge | IPC client, firmware manager, UART/GPIO/status protocol, classic QEMU backend and C6 simulator | Embedded in the GhostTap APK. The standalone VirtualESP32 APK is retained only as an optional legacy/reference build; it is not required for normal use. |
| Android-native hardware | BLE/GATT, classic Bluetooth, Wi-Fi, NFC, USB host/UART, sensors, camera and Consumer IR through Android/Termux APIs | Selected by the existing discovery and bring-up paths; OS permissions and actual hardware availability still apply. |
| Termux | TermuxClient, TermuxViewModel, approved script bridge, command/capability probes, IR raw transmit | Separate Termux app is the execution host. Current command bridge still depends on Termux RUN_COMMAND authorization and its GhostTap helper scripts; direct no-helper bootstrap remains open work. |
| Shizuku/Sui | 32 fixed inspections, typed package actions, explicit shell-command operation, auto permission prompt when the Shizuku binder is already running | Runs under the identity Shizuku/Sui grants. Android shell UID is not represented as root; root exists only when the installed Shizuku service itself is root-backed. |
| EMV lab | Existing `emv-lab` test-bank, test-card and payment-simulation sources | Local test/simulation environment; not a live payment or bank connection. |

## External source inventory and disposition

| Source | Pinned source / provenance | Disposition in GhostTap |
|---|---|---|
| GhostTap current source | This repository, `main` at `aeeb373be8e0492da1f487ec74da6ccc0d9d3532` | Canonical. Earlier archives are lineage and regression references; do not replace current main with an older ZIP. |
| GhostTap complete source archive | Library file `ghosttap-current-complete-1.zip`; SHA-256 `1442d3d1579fb3c2fa8ef8182c3b33db7300915f995d9542a035ee3842f8482c` | November source baseline. Its VNIC, EMV lab, VirtualESP32, ZeroConfig and docs have corresponding current-repo modules; preserve as a historical comparison source. |
| GhostTap binary archive | Library file `ghosttap-binaries-part1.zip`; SHA-256 `772aa91a62aa5977f7727b708c25c062ca684abeb5dd5aabcec5833316e9bb3e` | Historical APK/native/firmware artifacts. Use only as provenance or comparison; current CI rebuilds the canonical source. |
| AndroidForge | Private repo `stxpaxaig/AndroidForge`, main checkpoint `80045f865e050833b22ccc95df8b853604a5d408` | Historical ZIP-to-APK builder/source trail. Current GhostTap main and its GitHub Actions workflow are canonical for builds; AndroidForge is not an app runtime dependency. |
| iNTERCEPT | `https://github.com/smittix/intercept`, pinned `d1a655e41123ee25d5b2179d7706be90cbd568b7` | Partially integrated and audited. Source manifest records approximately 676 source files, 59 routes, 140 utilities, 137 tests, 199 assets, 56 templates and 8 data files. Correlation and TSCM baseline capabilities are integrated. The full per-route/per-utility/per-test crosswalk and licensing disposition are not yet complete; do not claim every upstream route is ported. |
| ESP32sim | `https://github.com/stxpaxaig/esp32sim`, pinned `ee3617a5f83cc0b4b296782333e864b74137879a` | Integrated into the Android build pipeline; Rust Android target is compiled and C6 runtime/ROM/firmware assets are staged and verified. |
| VirtualESP32 | `virtual-esp32/` in this repository; companion source and protocol/test assets retained | Embedded into GhostTap. Classic and C6 runtime processes are isolated and on-demand. Protocol vectors and firmware-image layout checks run in CI. |
| Espressif QEMU | `https://github.com/espressif/qemu`; source base `febae182e132e4055529be423a818225ebddaa3a`; GhostTap Android QEMU library SHA-256 `6a1fde2ceea5d9c7c9802fea161824b40dbfb392266aae2a72d2708833694894` | Classic Xtensa QEMU runtime is embedded. The native library is fetched from the pinned GhostTap release and hash-verified; corresponding fork diff, JNI source and build documentation remain in `virtual-esp32/native-sources/`. |
| Termux app | User-reported Termux 0.118.3 | Integrated as an external execution backend through RUN_COMMAND. It remains a separate Android app and requires its own external-app authorization. |
| Shizuku | `dev.rikka.shizuku:api:13.1.5`, `provider:13.1.5` | Integrated. Permission is requested automatically when the Shizuku binder is already available; Shizuku itself must first be started by its supported Android/ADB/root mechanism. |
| Termux-IRBlaster | `https://github.com/7wp81x/Termux-IRBlaster`, pinned `b6f00961c967017887448f4d64957b153bc620c6`, MIT | Partially integrated. GhostTap has a validated one-shot raw Flipper `.ir` transmission path through Termux:API. The upstream NEC/Samsung32/SIRC/RC5/RC6/Kaseikyo/RCA protocol encoders and Flipper-IRDB browsing are not yet fully ported. The upstream spam/broadcast mode is not included. |
| FlipperZeroEmu | `https://github.com/KaraZajac/FlipperZeroEmu`, reviewed at `ea7f411b18ce411e2e4b1c1e3c572b8a38655185`, BSD-3-Clause | **Source-integrated.** `FlipperEmuEngine.kt` and `OperationAreaTermux.kt` provide a Termux/PRoot Debian bootstrap, pinned source checkout, headless QEMU build, pinned Unleashed firmware download/checksum, and boot/status/command/stop operations. Runtime build/boot/command success on the phone remains unverified; all guest radio/peripheral output is simulated. |
| TermuxFlipper | `https://github.com/Bless419/termuxflipper`, main `c7ac2377f703aea3e9e7d8cc0273d70ad469434a` | README-only repository; no executable tool source is present. Its README links to `Bless419/termuxflipper-max`, which currently returns 404. The advertised 90+ tools are not treated as implemented code. |
| Flipper Unleashed firmware | `https://github.com/DarkFlippers/unleashed-firmware`; `dev` checkpoint `318d4b5df43b31bd86a3431f29a1c12b1b4b3600`; release `unlshd-097` | Firmware source/release is identified, not bundled in GhostTap. It becomes a selectable firmware image for FlipperZeroEmu after that emulator backend is integrated; firmware license and release checksum must be retained. |
| Levoit protocol | `https://github.com/kquinsland01/levoit-classic-200s-esphome`, checkpoint `c85ea97cf1ac81e3d2f5d47e887851744715774d` | Protocol/reference research only. The reported LAP-C201S-MUSW device is not proven protocol-compatible with the Classic 200S source. End-to-end validation remains blocked by the missing purifier mainboard; the separate ESP32 board alone is not proof of purifier control. |
| GhostTap UART board | Library archives `ghosttap-uart-final-project.zip`, `ghosttap-uart-editable-kicad(1).zip`, `ghosttap-uart-manufacturing-final.zip` | Hardware design source retained as an engineering artifact; see `hardware/uart/README.md`. Final-project claims 0 DRC shorts/unrouted, but its J1 notes are stale; the earlier editable project reports 20 shorts. The manufacturing Gerber/BOM revision does not match the final-project netlist (R13 is 0 Ω in the Gerber BOM versus 1 kΩ in the final-project netlist). Do not manufacture until the exact Gerber revision is reconciled and KiCad DRC is rerun. |
| Intercept integration directive | Library ZIP SHA-256 `5451f42ba33620a22521b5e7269fa85b4b769e8c083ebd6be3e7c97ba13f0ac0` | Applied as an integration audit requirement; source inventory and feature audit exist, full crosswalk remains open. |

## UART adapter design audit

- Final editable project archive SHA-256: `e558271e1a02059dfc092ed38863eeea4d2a4b0c16c4d12f4d21e896f9122da1`.
- Earlier editable archive SHA-256: `2d7bdec367e6fdc4f37ed43be7bc5156fe0fea4b353c00ee33b6def1f670456e`; its `DRC_SHORTS.txt` reports 20 shorts and explicitly says do not manufacture.
- Manufacturing package SHA-256: `ecc8152e55e2e8c33d41e66cd58fcdc08a66bce52f66989601f0034233d3a6a9`.
- Intended interface from final-project netlist: USB-C → CP2102N USB-UART; J2 pins 1–5 are UART_TX, UART_RX, GND, TARGET_BOOT, TARGET_EN. RTS/DTR drive NPN control stages for BOOT/EN. Target power is intentionally not supplied by J2.
- The manufacturing package's R13 value and revision do not match the final-project netlist. Treat the Gerbers as an unverified candidate, not a released manufacturing package.

## Remaining integration work

1. Execute and validate the existing FlipperZeroEmu Termux/PRoot bootstrap and operation adapter on the phone; add runtime smoke evidence against the pinned Unleashed firmware. Do not recreate the already-present adapter.
2. Port Termux-IRBlaster's protocol encoders and Flipper-IRDB lookup into GhostTap's one-shot IR transport; preserve the no-repeat/no-spam behavior.
3. Finish the iNTERCEPT per-route, per-utility, per-dataset, per-config and per-test disposition matrix; resolve licenses before redistributing data or source.
4. Reconcile the UART KiCad final-project against manufacturing Gerbers, rerun DRC, and issue a single revision-controlled manufacturing bundle.
5. Verify the Levoit 201S protocol against the actual board/mainboard before adding device-specific control.
6. Exercise build #1057 on the target Android device. CI proves compilation, tests and packaging—not real-device startup, permissions, native runtime stability or physical hardware behavior.
7. Remove remaining Termux helper-script setup by adding a direct RUN_COMMAND shell adapter and automatic capability/bootstrap path, while retaining Termux's required external-app authorization.


## 2026-12-19 current-main addendum

- The FlipperZeroEmu row and remaining-work item above have been corrected: the Termux/PRoot engine and typed GhostTap operations are already source-integrated. What remains is real Termux build/boot/command validation on the phone, not initial adapter development.
- Termux-IRBlaster is partially integrated through a validated one-shot raw Flipper `.ir` transmit path using Termux:API. The upstream encoder families and Flipper-IRDB retrieval remain incomplete.
- Current main now includes a Termux-hosted full-history Ghost Tap repository mirror, writable local checkout with remote pushes disabled, branch/tag/PR-ref retention, and 15-minute refresh. The mirrored source history is connected to the VNIC research pathway by `GhostTapRepositoryResearchProvider`; each hit retains immutable ref/path/line provenance and is verified as exact `SOURCE_CONTENT`. This evidence is valid for source comprehension and engineering design; it is not automatically a live physical-target observation.
- CI run #1223 passed the initial repository-workspace commit. The subsequent VNIC source-research and periodic-refresh source commit `30c7a083303c240838a536131c47dd95af02f08c` was still awaiting run #1226 when recorded. Do not use #1223 as proof of the later source changes.
- The full iNTERCEPT crosswalk, external-repository ingestion, real phone validation, and OOM closure remain open.
