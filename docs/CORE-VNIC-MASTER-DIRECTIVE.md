# Ghost Tap Core VNIC Master Directive

Status: ACTIVE — governing implementation directive
Canonical repository: `stxpaxaig/GhostTap`
Canonical branch: `main`
Established: 2026-12-17

This document is a permanent engineering bookmark and implementation contract. It is not a proposal, a feature wishlist, or a completion claim. Every subsequent Ghost Tap change must be checked against it.

## 1. Product purpose — execution first

Ghost Tap is a persistent real-world device communications, intelligence, and controllability execution platform. It is not primarily a discovery dashboard, a scanner, a list of tools, or a shell launcher.

Its central job is to establish and maintain communication with supported real targets, exchange information, understand capabilities and protocols, execute the applicable operation, receive and correlate responses, detect loss, recover where possible, and retain useful session/capability knowledge.

Discovery, fingerprinting, research, and simulation support this job. They are not the product's end state.

## 2. VNIC is the unified core

VNIC is the authoritative integration and execution path for all Ghost Tap source families. Do not create parallel registries, planners, executors, memory stores, or connection engines.

The existing canonical components remain authoritative:
- `GhostTapBootstrap` — application startup ownership and idempotent initialization.
- `CapabilityRegistry` — canonical invokable capability source.
- `OperationRegistry`, `OperationRunner`, `OperationContext` — typed operation publication and execution.
- `IntelEngine`, `Planner`, `InvestigationLoop`, `BringUpPipeline` — capability selection and investigation/execution orchestration.
- `VnicCore`, `VnicCapabilityBridge`, `VnicMemoryStore` — VNIC cognition, capability view, and persistent intelligence memory.
- `WorldEvidenceIngestion`, `WorldEncounterRegistry` — shared evidence and encounter model.
- `ProviderRuntimeRegistry` — truthful provider lifecycle projection.
- `ConnectionEngine.shared` — maintained transport-session ownership and lifecycle.
- Existing dynamic capability/script runtimes — extension path; do not introduce a competing runtime.

Every integrated source must be represented in this architecture with a traceable path from source/provider to capability/operation, through VNIC, to an actual execution adapter and returned evidence.

## 3. Bake in the sources; do not make the user repeatedly summon them

The user's explicit requirement is that every applicable source, reference, research result, repository integration, simulator, Termux capability/command, Unleashed documentation/capability, Shizuku integration, software engine, and implemented protocol be integrated directly into Ghost Tap's core VNIC architecture.

"Baked in" means:
1. The source and its provenance/version/license are recorded in the project.
2. Its applicable protocol knowledge, capability definitions, prerequisites, and execution route are integrated into the canonical core.
3. A real adapter/operation exists wherever the source is intended to execute, not merely a catalog entry or reference link.
4. The provider is registered and its eligible initialization begins automatically at application startup.
5. Once an external bridge is authorized and available, Ghost Tap attaches to and reuses it automatically; the user must not repeat discovery/configuration for every task.
6. VNIC routes applicable work through the existing shared operation and connection architecture and receives the result/evidence.
7. Unsupported, external, permission-gated, hardware-gated, or reference-only pieces are explicitly identified as such; never disguise them as integrated execution.

Do not interpret "bake in" as keeping every large binary, firmware image, remote dataset, or expensive runtime resident in RAM at all times. Keep the core registry, capability metadata, protocol knowledge, routing, and provider lifecycle ready. Load or start heavyweight engines/data when their provider is applicable, manage their lifecycle centrally, and preserve warm/persistent sessions where supported. Resource management must not remove functionality or require repeated user setup.

## 4. Startup contract

On application startup, the core must idempotently:
- establish the canonical application-scoped execution context and publish the full existing operation catalog without relying on a Compose effect;
- register every built-in provider and associate its real capability IDs;
- initialize all embedded/lightweight providers that are valid to initialize immediately;
- attach existing authorized external bridges (Termux, Shizuku/Sui, VirtualESP32 and other implemented peers);
- start the embedded ESP32-C6 simulator as an owned core provider, retaining truthful INITIALIZING/READY/ERROR states;
- initialize native Android provider owners and permission/hardware watchers without pretending a permission or device exists;
- restore eligible persistent session metadata and reconnect only where the transport/provider supports it;
- register remote research/reference providers for on-demand VNIC use without indiscriminately launching network jobs at boot;
- publish provider state, missing prerequisites, and readiness to VNIC;
- remain idempotent across Activity recreation and avoid duplicate listeners, workers, scans, receivers, or sessions.

Provider state must distinguish at least: registered, initialized, permission required, hardware/service unavailable, ready, discovering, connecting, connected, degraded, stopped, and failed. "Registered" or "READY" must never be used as proof of a live target connection or verified operation.

## 5. Source families in scope

The integration inventory must cover all existing and intended source families, including:
- Android BLE/GATT and Bluetooth Classic/RFCOMM.
- Wi-Fi/network observations, NSD/mDNS, TCP, UDP, and supported network sessions.
- USB host, UART/serial, CH340/CP210x and attached adapters.
- NFC reader, NDEF, Type 2, EMV and HCE paths.
- Termux RUN_COMMAND, Termux:API and Termux/PRoot-backed software workflows.
- Shizuku/Sui privileged bridge and its supported typed operations.
- Embedded ESP32-C6 simulation and Classic ESP32/QEMU, plus physical ESP32 adapters/boards when attached.
- Flipper/Unleashed knowledge, file parsers, supported FlipperZeroEmu/PRoot workflows, and actual Flipper transports where implemented.
- iNTERCEPT sources and workflows: ADS-B, KiwiSDR, SatNOGS, NOAA space weather, TLE/orbit prediction, Remote ID, signal identification/capture, correlation, and TSCM baseline.
- Sensors, audio, visual analysis, accessibility/screen-control, infrared, and all other existing operation/provider families.
- Dynamic capability/script runtime and every additional source already present in the repository.
- Research repositories, protocol references, documentation, firmware metadata, and license/provenance records that inform these integrations.

This list is an audit scope, not a claim that every item is currently executable. Keep precise implementation states and close each gap.

## 6. Required integration ledger

For every source/provider, maintain one traceable row containing:
- source family and upstream/source URL;
- pinned version/commit and license/attribution obligations;
- files/modules actually incorporated;
- provider ID and startup initializer;
- capability IDs and operation IDs;
- execution adapter and transport/session owner;
- required external app/service, permission, hardware, firmware, network, or account;
- lifecycle state transitions and cleanup/recovery behavior;
- evidence route into VNIC/world memory;
- tests (unit, integration, simulator, device);
- exact highest verified evidence level and scope: reference, source-content-verified, authoritative-specification-verified, implementation-source-verified, fixture-tested, adapter-connected, simulated, target-observed, physical-connected, operation-executed, independently-verified.

Do not collapse evidence scopes. Authentic source content can be verified as source content; an authoritative specification can establish technical protocol semantics; reference implementations and fixture tests can establish implementation details at their own scope. These are valid engineering knowledge and must directly inform protocol understanding, capability modelling, adapter design, and execution planning. They do not, by themselves, establish that a particular physical target is currently present or that a live operation succeeded. A catalog entry, successful compile, simulator response, or provider READY state must not be promoted to physical execution.

## 7. Persistent communications and controllability

For each supported transport, the implementation must pursue:
- establish a real native session;
- enumerate services/endpoints/capabilities;
- exchange data and correlate responses;
- maintain subscriptions/read loops/session state where possible;
- detect disconnect, timeout, stale data, and protocol errors;
- recover/reconnect within transport limits;
- remember target identity evidence and supported capabilities;
- expose typed next actions and truthful operation outcomes;
- close native handles, listeners, jobs, and subscriptions correctly.

Do not conflate Wi-Fi discovery with TCP/network sessions. Use the correct provider identity and regression tests. Do not report a connection merely because a scan found a device or a connection request was issued.

## 8. Preserve the complete product

No capability removal, hidden operations, weakened Android edition, reduced protocol scope, or arbitrary restrictions to make builds pass. No replacement of working architecture with a smaller rewrite. Android compatibility fixes must preserve the full intended feature set.

Real platform, permission, authorization, firmware, driver, hardware, and legal/licensing constraints must be reported precisely with the actual route needed to satisfy them. Ghost Tap cannot create a missing physical radio, grant another app's permission, or make a simulator equivalent to hardware. Those facts do not justify omitting the integration architecture.

## 9. Home UI and discovery behavior

Continuous device findings/loss events must not move the home screen or steal the user's scroll position. Live discovery belongs on its dedicated Devices/Discovery workspace. Keep the scan engines and full discovery capability intact. Auto-follow/auto-scroll must be user-controlled and opt-in; incoming results must not force navigation or move the home UI.

## 10. Memory, stability, and resource ownership

The current REVVL 8 bug-report evidence includes repeated `OutOfMemoryError` crashes, including BLE result handling, `WorldEncounterRegistry.observeScanTarget()`, Compose/accessibility rendering, and coroutine/Binder paths under a reported 256 MiB app heap limit. This is an active blocker, not a solved issue.

Audit allocation, retention, event fan-out, persistence, UI observation, scan-result processing, and lifecycle leaks end-to-end. Bound duplicate/stale evidence and presentation work without discarding raw evidence or weakening scan/communications behavior. Keep acquisition fidelity separate from UI publication frequency. Avoid unbounded encounter registries, duplicate serialized snapshots, per-packet formatting churn, and high-rate recomposition. Heavy engines may be activated on demand by the core; their integration and route must already be known to VNIC.

Every memory/performance change requires tests and must preserve the underlying capability, evidence, and operation behavior. Do not label the crash fixed until repeated real-device soak tests and fresh bug reports show the OOM path is resolved.

## 11. Implementation order and completion gates

Work directly on `main`, in small reviewable commits:
1. Reconcile the latest master capability audit with actual source and refresh the exact current-main inventory.
2. Trace and correct the remaining VNIC/bootstrap/provider lifecycle gaps without adding duplicate infrastructure.
3. Audit every provider from startup registration through operation execution and evidence return; implement missing adapters/wiring.
4. Fix inaccurate provider/session mappings and add contract tests.
5. Investigate and resolve the OOM/stability path without reducing acquisition or execution capability.
6. Preserve the dedicated discovery workspace and home scroll behavior.
7. Run CI build and JVM tests; inspect artifacts and exact commit SHA.
8. Maintain a physical-device validation ledger and test real operations on actual targets/adapters.
9. Update `ENGINEERING-STATE.md` and this directive after each meaningful implementation batch.

A provider is complete only when its actual route is proven at the highest applicable evidence level. Overall Ghost Tap is not complete until the source inventory is reconciled, every applicable provider is core-owned and startup-managed, every executable capability routes through VNIC, session/recovery behavior is verified, the OOM issue is resolved, and device tests substantiate the claims.

## 12. Immediate next source audit

Begin from current `main` HEAD and inspect actual code—not just this document—in this order:
1. `GhostTapBootstrap` and `MainActivity` startup/idempotency.
2. `OperationContext`, `OperationRegistry`, `CapabilityRegistry`, and publication.
3. `ProviderRuntimeRegistry` versus actual provider initializer/adapter ownership.
4. `VnicCore`, `VnicCapabilityBridge`, `IntelEngine`, Planner and operation dispatch.
5. `ConnectionEngine.shared` and each transport owner/recovery path.
6. Every provider and source-to-evidence route, cross-checking the master capability audit.
7. `WorldEncounterRegistry`, sensor/scan ingestion, persistence, Compose observers, and latest OOM stacks.
8. Discovery page and home layout event/scroll coupling.

Do not stop after producing another audit. The audit must lead into implementation commits, tests, CI, and device-validation steps. Record what is done, what remains, and why.


## 13. Termux-hosted unified VNIC — expanded execution requirement

The active implementation specification is `docs/TERMUX-HOSTED-VNIC-EXECUTION-ARCHITECTURE.md`. It expands this directive and must be followed together with it.

The Termux requirement is NOT limited to executing already-known commands or operations. Ghost Tap must understand the accumulated sources and what each source can do; understand how those capabilities relate, complement and depend on one another; and dynamically compose compatible capabilities from multiple sources/providers into real execution pathways for actual work and communications.

The system is source-aware, capability-aware, relationship-aware and execution-capable. Capability relationships include data production/consumption, protocol compatibility, target/session affinity, transport establishment, observation, identification, control, verification, prerequisites, alternatives and conflicts. The VNIC must use this information with live provider availability, evidence, permissions, hardware, authorization and session state to build and execute multi-provider pathways. Keyword overlap or a static list of known operation IDs is not sufficient.

Termux is to host the canonical VNIC runtime, not a second or reduced brain. The implementation direction is to extract the Android-independent VNIC cognition core and portable ports/contracts into a shared JVM module consumed by both Android and a Termux-hosted JVM service. Termux owns the authoritative VNIC coordination runtime, source/capability relationship reasoning, pathway composition, task orchestration and durable core state. Android remains a full first-class provider/execution environment; its native APIs, permissions, ViewModels, transports, Shizuku, embedded runtimes and existing capabilities must remain intact and callable through an authenticated typed bridge. Native handles remain owned by the process/provider that created them.

Known sources, declared capability contracts, protocol knowledge and verified relationships must be enough for local pathway planning and execution without an AI API. Remote AI remains optional for unfamiliar interpretation or research; it must not gate known execution.

The existing `TermuxBridge` currently hosts its localhost server inside Ghost Tap. That is not the required Termux-hosted VNIC service. The host role and authoritative VNIC coordination must move to Termux, with a versioned, authenticated, loopback-only API, typed request/result/evidence/session messages, health/heartbeat, cancellation, process supervision and truthful reconnect/recovery. Do not expose unauthenticated arbitrary shell execution or claim Android can keep a Termux process alive against OS termination.

A source/capability catalog, a localhost endpoint, a successful compile, a simulator response or a populated relationship graph does not satisfy this requirement. Acceptance requires real cross-provider pathways invoking actual adapters, exchanging real data, maintaining supported sessions, verifying outcomes and retaining evidence, while preserving every existing Android capability.
## 14. Universal USB host requirement

USB support is not synonymous with UART/serial. Preserve the existing CH340/CP210x UART drivers and add a general USB-host capability layer that enumerates every attached USB device, including devices for which no serial driver exists. At minimum, expose truthful device descriptors and interface/endpoint metadata (class/subclass/protocol, interface numbers, endpoint direction/type/max packet size), request Android USB permission per device, and provide a typed, permission-gated transport abstraction for compatible control, bulk and interrupt transfers. Add class-specific drivers/adapters incrementally (for example HID, CDC-ACM, mass storage where platform/API and policy permit, vendor-specific board interfaces, debug/programming interfaces), without treating arbitrary USB devices as serial. Unsupported devices remain visible with their actual descriptors and an explicit unsupported/no-adapter state. USB attach/detach must update provider state automatically; attached hardware must be ready for an appropriate capability pathway without requiring the user to manually discover Ghost Tap's internal USB sources. Never claim communication until a real interface is claimed and a transfer/response is evidenced. Preserve permission prompts, interface release, detach cleanup, and session recovery. USB host hardware support and Android USB host mode are prerequisites; no software can make an unsupported phone/adapter physically host a device.
