# Ghost Tap Master Bookmark — 2026-12-10

## Purpose
Durable checkpoint for the exact source/build state reached before the iNTERCEPT SIGINT integration directive is applied. This bookmark is intentionally independent of build outcome and must be updated after each meaningful engineering milestone.

## Canonical source
- Repository: https://github.com/stxpaxaig/GhostTap
- Branch: main
- Source commit pinned by the verified build: 4e7072aadad4d9633ad03c8e4b4a8f11248127c7
- Commit message: Prioritize enterprise Wi-Fi authentication markers
- Parent: 1fae307ca276be212065c3f92591f11b7f841a44
- Source status: pushed to main; this is the source snapshot used by build run 48509630536.

## Build checkpoint
- GitHub Actions run: https://github.com/stxpaxaig/GhostTap/actions/runs/48509630536
- Run ID: 48509630536
- Head branch/SHA: main / 4e7072aadad4d9633ad03c8e4b4a8f11248127c7
- Build/package job: SUCCESS (job 149024277607)
- JVM unit test job: SUCCESS (job 149024278216)
- APK artifact: ghosttap-debug
- Artifact ID: 16387685192
- Artifact size: 43,183,915 bytes
- Artifact SHA-256: 463359b58513c41c4068219f01d7c73d07f3360c39de4db6fae5f9710e61fba2
- Artifact archive URL: https://api.github.com/repos/stxpaxaig/GhostTap/actions/artifacts/16387685192/zip
- Run page / user download path: open run URL, download Artifacts > ghosttap-debug.
- Artifact created: 2026-12-10T09:03:42Z
- Artifact expires: 2027-03-10T08:57:37Z
- Build is a debug APK; CI success is not a claim of physical radio or on-device field validation.

## Changes represented by pinned source
- Wi-Fi security classification is conservative: unknown/blank capability strings remain UNKNOWN; only explicit unsecured ESS tags classify OPEN.
- Enterprise authentication markers (EAP, SUITE_B, FILS-, OSEN) take precedence over WPA generation markers, correcting the prior WPA2-EAP misclassification.
- Unit tests cover open, WPS-open, WPA/WPA2/WPA3/SAE, WEP, OWE, enterprise, WAPI, DPP, and unknown/future/IBSS cases.
- Failed predecessor run 48483237158 (commit 1fae307...) had APK packaging success but JVM tests failed on WPA2-EAP precedence. Do not use its artifact as a validated build.

## Current governing project direction
Ghost Tap is one unified external-world discovery, investigation, intelligence, communication, and engineering command center. Preserve and expand the existing canonical intelligence architecture; do not create parallel brains, registries, planners, executors, or memory systems. Use real provider capabilities, provenance-aware evidence, truthful operation states, maintained native sessions, and explicit hardware/permission/authorization constraints.

Core lifecycle:
INTENT → DISCOVER → OBSERVE → IDENTIFY → RESEARCH → CORRELATE → PLAN → PREPARE → EXECUTE → VERIFY → RETAIN → ADAPT

## Active integration directive
Library file: GhostTap_Intercept_Core_Integration_Directive(2).zip
Library path: /GhostTap_Intercept_Core_Integration_Directive(2).zip
Library file ID: file_000000003c9481f59886963f5f85c0ea
Extracted SHA-256: 5451f42ba33620a22521b5e7269fa85b4b769e8c083ebd6be3e7c97ba13f0ac0
Archive contains one instruction file: GhostTap_Intercept_Core_Integration_Directive.txt
The directive requires deep source-level audit of https://github.com/smittix/intercept and https://www.intercept-sigint.com/, complete inventory and licensing review, then staged tested integration into Ghost Tap main. It explicitly calls for software-only capabilities (remote WebSDR/KiwiSDR, public aircraft/maritime/satellite/weather/space-weather sources, imported signal analysis, offline reference intelligence, phone-native sensors) while preserving source provenance and distinguishing remote/local/simulated/reference observations.
The directive has been extracted and read in full. Its implementation audit is now the active task. Do not treat the directive as completed merely because this bookmark exists.

## Immediate next actions
1. Inspect current main's ENGINEERING-PROTOCOL.md, GHOST-TAP-UNIFIED-INTELLIGENCE.md, ENGINEERING-STATE.md, and BUILD-AND-INSTALL-PROTOCOL.md at the pinned source commit; reconcile any newer main changes before editing.
2. Audit the entire iNTERCEPT repository (tree, code, routes, utilities, scripts, dependencies, datasets, configuration, documentation, tests, remote agent, external integrations) and official site. Verify exact source commit and Apache-2.0/license notices plus dependency licenses.
3. Produce exhaustive component inventory and integration mapping, with source paths, license, provenance, dependencies, hardware requirements, Android compatibility, remote/software-only classification, risk, and implementation/test status.
4. Implement in small testable stages directly on main, reusing existing WorldEncounterRegistry, evidence model, CapabilityRegistry, OperationRegistry, VNIC, ConnectionEngine.shared, and persistence. No duplicate architecture.
5. Add fixtures/tests, update ENGINEERING-STATE.md and governing docs, commit each meaningful stage, run CI, verify artifacts, and keep this bookmark current.

## Safety and evidence rules
- No arbitrary shell execution or unbounded command passthrough.
- No unauthorized access, interception, decryption, bypass, stealth, or interference.
- Restrict signal operations to lawful public broadcasts, user-owned/authorized equipment, passive analysis, imported captures, and documented public APIs/services.
- Do not expose protected/private communications or operationalize sensitive interception.
- Physical radios cannot be synthesized by software; remote receivers are separate remote observations, not local RF hardware.
- A simulation/test fixture is not physical hardware proof.
- Preserve licenses, notices, source attribution, version/commit identity, and modifications.
- Report actual implementation and validation status; do not claim integration from a catalog/UI/documentation stub.

## Checkpoint maintenance
At every new source/build milestone, update this file with the exact main SHA, commit, CI run/jobs, artifact identity/digest/expiry, test evidence, and remaining blockers. If CI is running or failed, record that truthfully. Never erase the preceding pinned state.



## 2026-12-10 integration stage checkpoint
- Directive archive: `GhostTap_Intercept_Core_Integration_Directive(2).zip`; SHA-256 `5451f42ba33620a22521b5e7269fa85b4b769e8c083ebd6be3e7c97ba13f0ac0`; extracted and fully read.
- Upstream audit pinned to `smittix/intercept` main commit `d1a655e41123ee25d5b2179d7706be90cbd568b7`, version 2.33.89, Apache-2.0, 730 recursive tree entries.
- Initial integration implementation: curated 180-entry offline signal-reference asset; parser/matcher; REFERENCE-only evidence published into `WorldEncounterRegistry`; READ operation registered into existing `OperationRegistry`/ `CapabilityRegistry` and VNIC. Added Apache license/NOTICE and an upstream source inventory at `docs/INTERCEPT-INTEGRATION-AUDIT.md`.
- Tests added for matching, no-match behavior, parser validation, and reference evidence not confirming identity.
- Integration parent commit: `171fddbce05ecee595a893f666f1fdf9c04718b5`. The resulting integration commit SHA and CI state will be recorded in the next bookmark update.
- Remaining work: public NOAA/NASA space weather, Celestrak/SatNOGS TLE and orbit computation, public ADS-B/AIS sources, KiwiSDR sessions, imported capture analysis, secure remote agents, and hardware-bound SDR adapters. Not yet implemented in this stage.


## Exact integration source/build pin — 2026-12-10
- **Canonical source commit:** `8926abe1de888e0753311462020c9435451c1604` on `main`; message: `Integrate iNTERCEPT offline signal references into world intelligence`.
- **Current Android validation:** Actions run #972, ID `48511959118`, URL https://github.com/stxpaxaig/GhostTap/actions/runs/48511959118; head SHA matches exactly.
- **Job IDs:** JVM unit tests `149032196426`; Android APK packaging `149032196931`. Both were `in_progress` at the time this checkpoint was written. The result must be refreshed before any ready/build-success claim.
- **Main branch verified head before this docs-only update:** `8926abe1de888e0753311462020c9435451c1604`.
- **Implemented source files:** `app/src/main/assets/intercept/signals-public.json` (180 curated records), Apache license and NOTICE; `InterceptSignalReferenceIndex.kt`; `OperationAreaIntercept.kt`; app operation registration; JVM tests; `docs/INTERCEPT-INTEGRATION-AUDIT.md`; updated `ENGINEERING-STATE.md`.
- **Evidence contract:** lookup creates REFERENCE-grade repository evidence and unconfirmed identity candidates in the existing `WorldEncounterRegistry`; no live reception, decoding, or physical identity is claimed.
- **Remaining iNTERCEPT extraction/integration is explicitly open:** public NOAA/NASA/HamQSL space weather; Celestrak/SatNOGS TLE and orbital prediction; public ADS-B/AIS sources; KiwiSDR; imported-capture analysis; trusted remote agents; hardware-bound SDR adapters; exhaustive per-file/test/dependency inventory.


## NOAA provider implementation stage
- Source provider: `routes/space_weather.py` and upstream NOAA SWPC feeds.
- Ghost Tap provider: `InterceptSpaceWeatherProvider` with bounded HTTPS, five-minute cache, partial parsing, provenance, and REFERENCE-only WorldEncounter evidence.
- Canonical operation: `intel.intercept.space-weather-briefing`.
- Tests added for parser, partial/malformed feeds and provenance. CI is pending at the time of this commit.



## Master pin update — parser correction and active build
- Current implementation commit: `222fe3db6e1d0a8db59a18c24f83a584d0cb7550` on `main`. Fix: `InterceptSignalReferenceIndex.kt` now calls its existing `stringValues()` JSON-array helper rather than nonexistent `toStringArray()`.
- Latest matching build: run #974 / ID `48512511392`, source SHA exactly `222fe3db6e1d0a8db59a18c24f83a584d0cb7550`; URL https://github.com/stxpaxaig/GhostTap/actions/runs/48512511392. At pin time, both jobs are in progress (APK job `149034125044`; JVM job `149034125593`).
- Failed predecessor: run #972 / ID `48511959118`, source SHA `8926abe1de888e0753311462020c9435451c1604`; JVM compile failed at `InterceptSignalReferenceIndex.kt:83:62` because of a nonexistent helper call. APK job was cancelled before artifact upload. No artifact is valid from that run.
- Superseded run #973 / ID `48512445616`, source SHA `52ae9f5a40d7038fcd6558386691c1698363ea2a`, cancelled by the parser-fix push.
- Source tree annex added: `docs/INTERCEPT-SOURCE-TREE-INVENTORY.md` (676 files, 54 directories, 730 entries). Official site checked; its `admin/admin` quick-start credential text conflicts with current repo security docs, which require a random first-run password. The safe repository behavior takes precedence.
- This bookmark is a durable state pin, not a build-success claim. Refresh run #974 before making any build or artifact claim.


## Current exact source/build pin — 2026-12-10, run #975
- Code source commit on `main`: `47ec5f0ce6eefc5ed3153beae5ab8b8947c9f91e`.
- Run #975 / ID `48513185355`, matching head SHA, status `pending` at pin time. [Run #975](https://github.com/stxpaxaig/GhostTap/actions/runs/48513185355).
- Fix in this source commit: NOAA provenance test asserts `WorldDomain.ENERGY` instead of nonexistent `WorldEncounter.targetId`.
- Run #974 / ID `48512511392` failed JVM tests at `InterceptSpaceWeatherProviderTest.kt:87:66` because the test expected a targetId property on the encounter model. The production source compiled; no approved artifact. APK job had not completed at last check.
- Run #972 / ID `48511959118` was superseded/cancelled after its compile failure; run #973 / ID `48512445616` was cancelled by the next push.
- Last fully verified installable artifact remains historical build #971 on commit `4e7072a...`; it predates the iNTERCEPT integration. Do not label it as containing the new providers.
- This pin records the state even while CI is queued/running. Refresh #975 before claiming build success.


## User-directed correction: executable signal intelligence is now on main

The user explicitly rejected a reference-only integration and directed that capabilities be baked into Ghost Tap's core intelligence, pushed directly to main, with failures corrected on main.

- Replaced the registered offline signal-catalog operation with `intel.intercept.analyze-signal-capture`.
- Added core `SignalIntelligenceEngine`: Flipper Sub-GHz RAW/IR import, actual Princeton and NEC/Samsung/Sony decoders, timing feature extraction, SHA-256 capture fingerprinting, decoded-field retention, protocol candidate publication and shared-world encounter ingestion.
- Added live adapter entry points for real Sub-GHz and IR capture objects; live calls publish OBSERVED evidence. Imported file calls publish HYPOTHESIS evidence.
- Unknown signals are still fingerprinted and feature-analyzed; no unsupported protocol is invented.
- Kept the NOAA SWPC operation as a separate executable public-data capability.
- Removed the GPL-derived signal catalog asset and the former catalog-only parser/test.
- CI is run against the mainline implementation commit; do not create a parallel preflight branch.



## Exact mainline implementation pin — 2026-12-10, run #977
- Source commit: `cba48ada882fa614e2dde08aa90fcc90eebee9a8` on canonical `main`.
- Matching CI: [run #977](https://github.com/stxpaxaig/GhostTap/actions/runs/48514578385), ID `48514578385`, exact source SHA match. JVM tests and APK package jobs were running at pin time.
- Core implementation: `SignalIntelligenceEngine.kt` imports Flipper RAW Sub-GHz and IR captures, executes existing Princeton and NEC/Samsung/Sony decoders, computes signal features and SHA-256 fingerprints, publishes decoded data/protocol candidates into the existing WorldEncounterRegistry, and provides live-adapter entry points that publish OBSERVED evidence.
- Canonical operation: `intel.intercept.analyze-signal-capture`; it is registered at startup and flows through the existing OperationRegistry → CapabilityRegistry → VNIC intelligence path.
- Unknown captures remain analyzable (timing/features/fingerprint retained) without inventing a protocol. File imports are HYPOTHESIS; adapter-supplied live captures are OBSERVED.
- Removed the former offline derived catalog and its packaged assets/test; no GPL-derived catalog data is redistributed in the APK.
- Prior matching run #975 passed both jobs on older source `47ec5f0...`, before this code. It is not the artifact for the current integration.
- This bookmark is a state pin, not a claim that run #977 passed. Refresh run #977 before build/artifact claims.


## Master handoff — full-scope unified core directive (2026-12-10)

This bookmark is the persistent engineering handoff. Resume from this state and read the linked governing documents before editing; do not treat the bookmark as a build-only note.

### User-supplied source pair and directive
- Official iNTERCEPT platform: https://www.intercept-sigint.com/
- Canonical iNTERCEPT source: https://github.com/smittix/intercept
- User's complete packaged directive: `GhostTap_Intercept_Core_Integration_Directive.zip` (text file `GhostTap_Intercept_Core_Integration_Directive.txt`). It commands a deep source-code audit and extraction of all useful tools, algorithms, datasets, adapters, providers, protocols, remote-agent design, and software-only functions into Ghost Tap's existing core. It is not a request to clone the web app or create a separate SIGINT silo.
- Preserve the original Ghost Tap mission and every existing capability. The target is one unified, expandable external-world discovery, investigation, intelligence, communication and engineering command center.
- The iNTERCEPT source audit is pinned at upstream commit `d1a655e41123ee25d5b2179d7706be90cbd568b7` (tree `b29dffb8e25800c0cdfb5903d92f30784f2ef582` per the inventory document). The complete recursive inventory reports 730 tree entries, 676 files and 54 directories. Recheck upstream main before the next extraction stage.

### Canonical Ghost Tap core — do not duplicate
- `WorldEncounterRegistry` / `WorldEvidence`: shared unknown-first evidence and encounter model.
- `CapabilityRegistry`: only invokable capability source of truth.
- `OperationRegistry` + `OperationRunner`: real operation lifecycle.
- `IntelEngine`, `InvestigationLoop`, `Planner`: current investigation and execution coordination.
- `VnicCore`, `VnicCapabilityBridge`, `VnicMemoryStore`: cognition, capability projection and persistent memory.
- `ConnectionEngine.shared`: maintained connection/session infrastructure.
- Keep Android-native, Termux, Shizuku, USB/UART, BLE, Wi-Fi/network, NFC/EMV, Flipper formats, Classic ESP32/QEMU, embedded ESP32-C6/ESP32sim, VirtualESP32, firmware and existing UI/workspaces intact. Do not regress them to a scanner, command list, standalone iNTERCEPT app or AI demo.

### New unified evidence-intake implementation
- Commit `3467bd786a694be6cce36374ce3f0ece6a9a29da` adds `WorldEvidenceIngestion.kt` as a common provenance-validating intake into the existing WorldEncounterRegistry.
- Signal analysis and NOAA SWPC now use it. Provenance keeps source family, acquisition type, HTTPS source URI, source revision, source-observed time and retrieval time. Evidence grades are not upgraded; identity proof requires VERIFIED.
- Test added: `WorldEvidenceIngestionTest.kt`.
- The next code step is to extend the same intake to all relevant existing local providers/adapters, then add iNTERCEPT software-only providers (satellite/TLE, public ADS-B/AIS, KiwiSDR/WebSDR directory/session, public data) and hardware/remote adapters only through real supported transports. Map each upstream component to implementation, hardware/Android compatibility, license, provenance, risk, tests and status.
- Never bulk-copy the Python/Flask platform, privileged shell tooling, or unsafe capabilities into Android. Port compatible algorithms/data only after per-file/per-dataset/dependency license review. Keep public/reference/remote observations separate from phone-local RF reception. Do not implement deauth, credential capture, auth bypass, jamming, spoofing, protected-comms decryption or non-consensual tracking.

### Current exact state
- Latest code commit currently on main: `3467bd786a694be6cce36374ce3f0ece6a9a29da`.
- Previous verified build: run #977 / ID `48514578385`, source `cba48ada882fa614e2dde08aa90fcc90eebee9a8`, successful JVM and APK jobs, artifact `ghosttap-debug`. It predates the new unified intake commit and is not the current build.
- A new Actions run must be verified for the exact current main SHA. Do not reuse the #977 artifact as if it contains this code.
- Keep this bookmark and ENGINEERING-STATE.md updated after each meaningful mainline commit and exact CI result.


## Remote software-only providers added — 2026-12-10

- KiwiSDR directory discovery is now executable in `InterceptKiwiSdrProvider`, operation `intel.intercept.find-remote-kiwisdr`. It uses iNTERCEPT's public directory parsing model and the fixed HTTPS source `https://rx.skywavelinux.com/kiwisdr_com.js`. Active remote receiver entries are published as REFERENCE evidence through `WorldEvidenceIngestion`; no receiver is automatically connected and no phone-local SDR is implied.
- CelesTrak GP TLE retrieval is now executable in `InterceptTleProvider`, operation `intel.intercept.refresh-satellite-elements`. It uses a fixed CelesTrak HTTPS endpoint and an allowlist of upstream-supported groups, parses TLE/NORAD/orbital element fields and publishes REFERENCE evidence. It does not yet implement SGP4 pass prediction.
- Added tests: `InterceptKiwiSdrProviderTest`, `InterceptTleProviderTest`. Both share the same existing evidence intake and canonical operation path.
- Code commits: `93bd769a0bf279d9f4bf0570d5252298e9d2747d` (Kiwi provider), `9e9c95564888b3d1f353ed3c010b9017e0fe60ee` (Kiwi fixture/provenance correction), `e03fbc321cca3f23bcfb702cbd264e9a076b6a13` (CelesTrak provider), `fba6692bff15cead19ebaefe3f7a826eb928d8d3` (TLE parser compatibility correction).
- The latest APK must be built from the final main SHA after this bookmark update. Earlier run #977 is historical and predates all these changes.
- Do not mark the overall iNTERCEPT extraction complete. Next: SGP4 pass prediction, KiwiSDR session/audio, public ADS-B/AIS feeds if supported by verified upstream/public APIs, remote-agent enrollment/health with a redesigned trust model, additional software-only data, and hardware-bound adapters.


## Full directive and unified core handoff — 2026-12-10

The exact user-supplied directive is preserved verbatim in `docs/GHOSTTAP-INTERCEPT-MASTER-DIRECTIVE.md`. Original archive SHA-256: `5451f42ba33620a22521b5e7269fa85b4b769e8c083ebd6be3e7c97ba13f0ac0`. Read this file as the governing command, not a summary.

The two source URLs are:
- https://www.intercept-sigint.com/
- https://github.com/smittix/intercept

The upstream repository is pinned at commit `d1a655e41123ee25d5b2179d7706be90cbd568b7` (version 2.33.89; Apache-2.0 root license). The official site advertises 35 modes and 200+ protocols. The source tree inventory records 730 tree entries (676 files and 54 directories); the audit maps modules, routes, dependencies, tests, hardware/software distinctions and licensing concerns.

### Unified implementation now on main
- `WorldEvidenceIngestion` is the single shared provenance intake into existing `WorldEncounterRegistry`, not a second registry.
- Signal analysis and NOAA SWPC use it.
- Public KiwiSDR directory discovery uses it and is registered as `intel.intercept.find-remote-kiwisdr`.
- CelesTrak TLE acquisition uses it and is registered as `intel.intercept.refresh-satellite-elements`.
- Android Wi-Fi scans, host reachability, mDNS/NSD, InvestigationLedger reports, VNIC research references, VNIC execution outcomes and embedded ESP32-C6 simulator observations now use the same intake.
- Planner maps natural language for KiwiSDR/WebSDR, satellite/TLE/CelesTrak and space-weather intents to the real registered operations.
- Provenance preserves source family, acquisition method, HTTPS source URL, source revision, source observation time and local retrieval time. Evidence grades are not promoted by ingestion.
- Current integration does NOT yet include accurate SGP4 pass prediction, KiwiSDR WebSocket audio sessions, all remaining iNTERCEPT decoders/adapters, every remote agent feature or all 35 advertised modes.

### Current code and build handoff
- Latest code commit: `ee6839738d82712aaab1d6c354fa061899d2248a`.
- Matching CI run #985 / ID `48542537593`: https://github.com/stxpaxaig/GhostTap/actions/runs/48542537593
- At this bookmark update, run #985 was still in progress; no approved artifact is claimed. Wait for both JVM test and APK jobs to succeed, verify `ghosttap-debug`, and update this bookmark with the exact result.
- Previous successful build #977 on `cba48ada...` predates the current intake, KiwiSDR, TLE and planner changes. Do not use it as the artifact for the current integration.
