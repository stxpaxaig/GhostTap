# Ghost Tap Unified World Intelligence Architecture

Status: foundation specification and implementation contract
Canonical branch: `main`
Architecture rule: every encounter starts unknown; previous knowledge is a lead, never a substitute for fresh evidence.

## Mission

Ghost Tap is an Android-first, expandable system for discovering, understanding and communicating with the electronic world around it. It is not a scanner collection, a command launcher, a single-device remote, or an AI front end. Its intelligence must coordinate every built-in capability, every supported adapter/backend, its research sources, its virtual laboratories and its persistent learning system.

The architecture must evolve the existing Ghost Tap code. It must not create a competing second planner, second capability registry, second memory database, or disconnected rewrite.

## Non-negotiable encounter rule

Every target begins as **UNKNOWN**:
- Unknown identity, manufacturer, model, protocol, purpose, services and capabilities.
- A previous encounter may supply candidate matches and research leads, but never silently confirms a current target.
- Fresh observations are attached to the current encounter and compared with stored knowledge.
- Identity and capability claims are promoted only when their required evidence is present.
- A name, MAC address, UUID, SSID, USB VID/PID, visual resemblance, repository page or simulator label alone is not proof of identity or control capability.
- Uncertainty is a valid result. Ghost Tap must say what it does not know.

## One intelligence system

Existing systems are the implementation base:
- `CapabilityRegistry` is the canonical list of invokable operations.
- `OperationRegistry` adapts real app operations into that registry.
- `VnicCore` is the cognition lifecycle and decision loop.
- `VnicMemoryStore` / `vnic.db` is persistent episodic, semantic, procedural and working memory.
- `VnicCapabilityBridge` exposes the real capability surface to cognition.
- `IntelEngine`, `InvestigationLoop`, and the existing transport ViewModels perform the real planning and execution.

Do not fork or replace these. New world-intelligence code must feed them, enrich their evidence and connect new adapters through their existing contracts.

## Universal encounter lifecycle

`UNKNOWN → DISCOVER → OBSERVE → FINGERPRINT → IDENTIFY CANDIDATES → RESEARCH → CORRELATE → PLAN → CHECK REQUIREMENTS → CONNECT → ENUMERATE → INTERACT → VERIFY → RETAIN → ADAPT`

This is a loop, not a promise that every target can be controlled. It can stop at any stage with an honest reason: not observable, insufficient evidence, unsupported hardware, missing permission, unknown protocol, encrypted/closed interface, authorization absent, or no safe operation available.

- **Discover:** use every applicable, permissioned local discovery provider and attached adapter.
- **Observe:** preserve source, timestamp, channel, raw-evidence reference/hash and conditions.
- **Fingerprint:** derive protocol/service/device clues without claiming identity.
- **Identify candidates:** rank possibilities and state the evidence behind each.
- **Research:** consult bundled protocol knowledge and permitted external references when available; source claims remain reference evidence.
- **Correlate:** compare current evidence with learned facts and related devices/protocols.
- **Plan:** select from real registered capabilities and their prerequisites, not imagined tools.
- **Check requirements:** verify hardware, Android permissions, adapter, range, pairing, network route, protocol and authorization.
- **Connect/enumerate/interact:** use the appropriate existing operation/backend and require approval for meaningful side effects.
- **Verify:** require a real response or measurable external state change appropriate to the operation.
- **Retain/adapt:** save observations, provenance, results, failures, limitations and confidence without turning guesses into facts.

## World coverage model

The world model is open-ended. It must not be a finite hardcoded device list. It covers these expandable domains:

1. **Radio and proximity:** Wi-Fi/802.11, Bluetooth Classic, BLE, NFC, RFID, infrared, sub-GHz, 802.15.4, Thread, Zigbee, cellular and future standards.
2. **Wired/electrical interfaces:** USB, USB-C, serial/UART, GPIO, I2C, SPI, 1-Wire, CAN, LIN, JTAG, SWD, Ethernet, audio and future buses.
3. **Networks and services:** IP, DNS, DHCP, mDNS/NSD, TCP/UDP, HTTP(S), SSH, SMB, FTP, MQTT, printer services, APIs, local/cloud service relationships.
4. **Embedded and computing systems:** ESP families, microcontrollers, SBCs, computers, bootloaders, firmware, operating systems, debug interfaces, drivers and device management.
5. **Consumer and industrial devices:** phones, computers, routers, printers, displays, TVs, speakers, wearables, sensors, appliances, vehicles, controllers, access systems and industrial equipment.
6. **Signals and physical measurements:** signal presence/strength, timing, modulation clues, electrical measurements and energy/spectrum observations where suitable hardware exists.
7. **Software and knowledge sources:** source repositories, protocol specifications, firmware images, SDKs, APIs, vendor documentation, package/tool metadata, license and compatibility records.
8. **Virtual systems:** ESP32-C6 simulation, VirtualESP32, protocol fixtures, emulators and deterministic test devices.

Coverage is capability-based: a domain can be represented in the world model before Ghost Tap has the physical hardware to observe or operate it. The UI and planner must clearly state whether a result is a reference, simulation, phone observation, adapter observation, connection, or verified real-world action.

## Capability and adapter contract

A capability is usable only when it is registered in the canonical `CapabilityRegistry`. Every operation/adapter must describe:
- stable ID, human title, domain and transport;
- what it discovers, reads, writes or controls;
- inputs, outputs and prerequisites;
- hardware, OS, permission, privilege and firmware requirements;
- authorization scope and side effects;
- source method and provenance;
- supported device/protocol families;
- limitations and failure modes;
- evidence needed to verify its result;
- verification status based on real tests.

Native Android APIs are preferred when they can do the job. Termux, Shizuku, ESP32 bridges, USB adapters and other providers extend the system; they do not become the authority for unrelated capabilities. Provider selection must be based on actual availability and declared requirements, not a fixed preference or an internal self-test.

## Communication and hardware reality

Ghost Tap should discover and use every interface Android and attached hardware actually expose. It cannot manufacture missing radios or electrical interfaces in software. Ordinary Android Wi-Fi does not imply monitor mode; a BLE radio does not imply Sub-GHz; a simulator does not prove physical RF reception, transmission, electrical timing or device behavior. External adapters are first-class providers with explicit compatibility and firmware requirements.

## Knowledge and learning

Use the existing persistent VNIC memory rather than a parallel store. Store:
- encounter records and evidence provenance;
- identity candidates separately from confirmed identity;
- protocol and firmware fingerprints;
- source URLs/repository commits, license, version and retrieval time;
- adapter, OS, permission and hardware requirements;
- plans, actual operations, responses, errors and verification evidence;
- confidence, recency and known limitations.

Memory classes:
- episodic = what happened during an encounter or operation;
- semantic = facts supported by sufficient evidence;
- procedural = reusable methods, promoted only after appropriate tests;
- working = temporary active investigation context.

Never promote a hypothesis, web claim, simulator output or attempted command to a verified real-world fact. Keep secrets, credentials and unnecessary raw personal data out of general memory. Preserve raw evidence separately when retention is needed and lawful.

## Simulation and test ladder

Every feature has a truthful state:
1. designed;
2. source implemented;
3. unit/fixture tested;
4. simulated;
5. phone API tested;
6. adapter connected;
7. physical target observed;
8. external action verified.

Passing CI proves compilation/tests only. A simulator proves simulator behavior only. A successful dispatch proves an attempt only. A live response proves communication only to the extent the response is attributable to the target. Verification is operation-specific.

## Safety and authorization

Passive observation of publicly broadcasting or user-accessible local devices is distinct from active probing and control. Before any state-changing action, Ghost Tap must establish the authorized target/scope, show the effect and obtain required approval. No credential theft, covert interception, unauthorized access, destructive firmware action, radio interference or bypass of access controls. The system should still provide useful safe identification, documentation, diagnostics and lab simulation when an action is not authorized or technically possible.

## Build order

1. Make the unknown-first encounter/evidence model canonical.
2. Map all existing operations and transports into a unified world/capability view.
3. Connect real discovery outputs to encounter evidence (BLE, Wi-Fi/network/NSD, USB/UART, NFC, camera/visual, ESP32 and supported external adapters).
4. Connect research/protocol/source intelligence to candidate identification with provenance.
5. Connect plans to existing operation execution and verification; do not duplicate executors.
6. Retain outcomes in existing VNIC memory and build evidence-backed reusable procedures.
7. Expand provider coverage domain by domain, with tests and hardware-state reporting.

## Definition of done

The architecture is not complete because a document or catalog exists. It is complete only as real code paths are connected, tested, and accurately labeled. Every new source must be traceable to a real implementation, every execution to a registered operation, every claimed discovery to evidence, and every claimed success to an appropriate verification result.


## Implementation status — 2026-12-08

The first connected implementation now includes:
- A shared, unknown-first `WorldEncounterRegistry` used by the Android scan-target path, Wi-Fi scans, reachable network hosts, mDNS/NSD services, camera investigation findings, and every report published through `InvestigationLedger`.
- `FindingsReport` now preserves its originating `InvestigationSource`. BLE, USB, NFC, network, visual, manual and VirtualESP32 findings are graded according to what they actually prove. VirtualESP32 evidence remains SIMULATED; manual input remains HYPOTHESIS.
- VNIC consumes current encounter evidence while preserving the real target ID for the existing bring-up router.
- VNIC execution outcomes feed CONNECTED or VERIFIED evidence back into the same encounter. Connectivity or a successful read does not automatically establish device identity.
- Identity promotion requires a separate explicit `identityProof` flag on VERIFIED physical-world evidence, plus candidate provenance from the same encounter.
- The shared registry attaches to the existing VNIC memory store. Encounter history is retained episodically; only verified physical-world outcomes are eligible for semantic memory. External research is retained as REFERENCE evidence and is not promoted to semantic fact.
- Research references retain source, safe URL (query/fragment removed), confidence and provenance. The concept graph labels research-derived concepts as reference leads.
- Investigation summaries filter raw readings, signals, credential-like values and long numeric identifiers before persistent world-memory retention.

This is a connected foundation, not a claim of universal physical hardware support. Remaining implementation work includes deeper per-transport observation/verification hooks, richer protocol/source indexing, firmware and adapter intelligence, additional simulator and visual/electrical channels, and hardware-backed acceptance tests.


## Unified cross-source ingestion implementation — 2026-12-10

The first shared provider intake is now executable code: `WorldEvidenceIngestion` in the VNIC/world-model package. It is deliberately a thin boundary into the existing `WorldEncounterRegistry`, not a competing intelligence brain. Signal capture analysis and NOAA SWPC public data now use it.

The intake attaches bounded provenance fields (source family, acquisition method, HTTPS source URI, source revision, source-observed time and retrieval time) to the canonical `WorldEvidence`. It never changes the evidence grade. Imported files remain hypotheses; public feeds and remote directories remain references; simulator results remain simulated; live phone/adapter observations must be backed by real callbacks/data; and identity proof must be VERIFIED before the existing encounter model can consider confirmation.

The next integration stages must feed existing Android discovery, Termux/Shizuku operations, USB/UART, ESP32/VirtualESP32, trusted remote providers, public satellite/aircraft/maritime feeds and remote receiver sessions through this same world model and canonical capability/operation path. No parallel registry, planner, executor or memory store is permitted. See `docs/INTERCEPT-INTEGRATION-AUDIT.md` and `docs/INTERCEPT-SOURCE-TREE-INVENTORY.md` for the extraction ledger and licensing/hardware classifications.


## iNTERCEPT software-only provider integrations — 2026-12-10

The shared evidence intake now receives three additional provider families alongside NOAA space weather and signal capture analysis:

- **KiwiSDR directory:** public receiver metadata, location, frequency coverage and user capacity are ingested as remote REFERENCE evidence. Directory discovery does not establish a receiver session. The remote WebSocket audio/session lifecycle remains a separate next stage.
- **CelesTrak GP TLE:** allowlisted public TLE groups are fetched over HTTPS; NORAD IDs, TLE epoch and orbital elements enter the shared world model as REFERENCE evidence. TLE retrieval is not satellite visibility. Accurate AOS/TCA/LOS, azimuth/elevation trajectories and ground tracks require the validated SGP4 propagation stage; do not approximate and call it SGP4.
- Both providers are registered READ operations and are visible to the existing planner through the canonical operation/capability bridge.

All provider evidence flows through `WorldEvidenceIngestion` into the existing `WorldEncounterRegistry`. No new planner, provider registry, executor, or memory store has been introduced.


## Core source convergence — 2026-12-10

The shared intake is no longer limited to the new iNTERCEPT providers. Android Wi-Fi, network reachability, mDNS/NSD, all InvestigationLedger source types, VNIC external research, VNIC execution outcomes and ESP32-C6 simulator status now feed the same provenance-aware `WorldEvidenceIngestion` path into `WorldEncounterRegistry`.

The existing Planner now routes natural-language KiwiSDR/WebSDR, satellite/TLE/CelesTrak and space-weather intent to their real registered operations. This connects the newly acquired software-only providers to Ghost Tap's command-and-investigation path rather than leaving them as isolated operations.

The exact user directive is stored at `docs/GHOSTTAP-INTERCEPT-MASTER-DIRECTIVE.md`. The source audit remains open: every upstream component still requires per-component implementation, license, compatibility and test status; a shared intake does not imply every source utility is already ported.


## iNTERCEPT signal-intelligence expansion — 2026-12-10

The iNTERCEPT frequency heuristic is ported as a local, region-aware scoring engine. It uses frequency ranges, modulation hints, bandwidth and burst/repetition traits to produce ranked candidates with LOW/MEDIUM/HIGH confidence, always as HYPOTHESIS evidence. A bounded SigID Wiki metadata provider enriches results with page links and frequency/mode/modulation metadata as REFERENCE evidence; no page text or uncleared 594-entry database is bundled.

These results use the existing Planner, operation registry and shared `WorldEvidenceIngestion` / `WorldEncounterRegistry`. They do not create a parallel signal database or identity store. The implementation and tests must pass their own CI before being treated as build-verified.


## Remote KiwiSDR sessions

The remote KiwiSDR path now extends beyond directory discovery: Ghost Tap can open a public receiver WebSocket, negotiate AM/USB/LSB/CW audio, parse SND telemetry and stream PCM16 mono audio through Android playback. Session state, tuning and teardown are routed through the existing operation registry and Planner. A successful connection is recorded as a remote CONNECTED event, never as evidence of phone-local RF hardware. Foreground persistence, reconnect and real receiver validation remain open.
