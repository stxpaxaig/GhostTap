# Termux-Hosted VNIC Execution Architecture

Status: ACTIVE — implementation requirement, not a completion claim
Canonical repository: `stxpaxaig/GhostTap`
Canonical branch: `main`
Established: 2026-12-18

## 1. Objective

Make Termux the persistent host for Ghost Tap's actual unified VNIC execution core. This is an expansion of Ghost Tap, not an Android replacement, reduced edition, permission workaround, or feature restriction.

The goal is a single coordinated intelligence and execution system that understands integrated sources, understands their capabilities and prerequisites, understands relationships between capabilities, composes compatible capabilities into task-specific pathways, and executes those pathways through real provider adapters to perform real work and communications.

A source is not integrated merely because its repository, documentation, package name, or tool name appears in a catalog. Integration must connect source knowledge to executable capabilities, providers, adapters, lifecycle, results, and evidence.

## 2. Required runtime topology

### Termux-hosted VNIC core
Termux hosts the canonical long-lived VNIC runtime and its service endpoint. It owns the shared cognition/coordination lifecycle, source-and-capability relationship model, pathway composition, execution coordination, session supervision, and durable VNIC working state.

The Termux process must run the same shared VNIC core implementation used by the Android application. Do not create a second VNIC, a parallel planner, a duplicate capability registry, or a separate memory system. The implementation path is to extract the Android-independent VNIC core and its ports/contracts into a shared JVM module that can be packaged both for Android and as a Termux-hosted JVM service.

### Android-native execution environment
The Android application remains a first-class execution environment and provider host. Its existing native capabilities, permissions, ViewModels, Bluetooth/GATT, Bluetooth Classic, Wi-Fi/network, USB/UART, NFC, sensors, camera, accessibility, Shizuku, embedded ESP32-C6 runtime, VirtualESP32 IPC, and other Android-owned adapters remain available and are not removed or weakened.

Android exposes its live provider/capability descriptors and accepts typed execution requests from the Termux VNIC host through an authenticated local bridge. Android performs native work using its existing real adapters and returns structured results, live session handles/status, and evidence. The bridge must not pretend Termux can directly access Android app-private objects or platform permissions.

### Termux-native execution environment
Termux exposes its actual installed tools, packages, scripts, language runtimes, files and services as providers with real capability metadata and executable adapters. These capabilities participate in the same VNIC source/capability model and can be combined with Android and external-provider capabilities.

### External providers
Physical devices, Flipper/Unleashed integrations, ESP32 devices, SDRs, network endpoints, simulators, public reference services, and other providers remain first-class participants through their actual adapters and prerequisites. Simulation and reference data must retain their evidence grades and never be promoted to physical execution proof.

## 3. Source and capability intelligence — not a fixed command list

The canonical capability inventory remains authoritative. Add structured source/provenance and relationship metadata to it; any relationship index or graph is a derived view, not a competing executable registry.

Each source/provider and capability needs, as applicable:
- stable source/provider/capability identity;
- upstream origin, pinned version/commit, license and attribution obligations;
- functions and supported protocols;
- input/output types and data formats;
- target classes and transport requirements;
- permissions, hardware, packages, firmware, network, credentials and authorization prerequisites;
- operating environment (Android, Termux, external device, simulator, remote reference);
- side effects, risk, user-confirmation requirements and reversibility;
- evidence grade and confidence;
- adapter entry point, lifecycle owner and session owner;
- emitted evidence and the capabilities that can consume it.

Capability relationships must represent at least:
- produces/consumes data;
- identifies/enriches/fingerprints;
- establishes/maintains a transport;
- protocol compatibility and translation;
- depends-on/requires;
- controls/observes/verifies;
- alternative/fallback route;
- same-target/session affinity;
- mutually exclusive or incompatible combinations.

The VNIC must reason over these relationships, current provider availability, live target evidence, permissions, hardware, authorization, and session state. It must be able to construct a multi-provider pathway that is not a hardcoded single operation. For example, evidence acquisition from one source can feed protocol identification, which can select a compatible transport provider, establish a real session, enumerate supported services, invoke a device-specific capability, and verify the response through another evidence channel.

Do not infer compatibility from keyword overlap alone. Each pathway edge must be supported by declared contracts, protocol knowledge, tested adapters, or explicit user confirmation. Unknown relationships remain unknown until researched or tested.

## 4. Pathway composition and execution

The VNIC must:
1. Interpret the user's real objective and identify the relevant target(s), desired outcome and constraints.
2. Gather current provider availability, source metadata, capability contracts, permissions, hardware and session state.
3. Retrieve relevant source knowledge and capability relationships from the integrated inventory.
4. Build candidate multi-step, multi-provider pathways from compatible capability contracts.
5. Check prerequisites, missing providers, protocol compatibility, authorization, risk and required user actions before execution.
6. Select and sequence a viable pathway, retaining alternatives when a route fails.
7. Dispatch each step through the real adapter owned by its provider/runtime.
8. Pass typed outputs/evidence from one step to the next; correlate by target, protocol, session and request identity.
9. Maintain real communications, subscriptions and sessions where supported; detect timeouts, disconnects, stale data and protocol errors.
10. Recover/reconnect within actual transport limits and re-plan using current evidence when a path becomes unavailable.
11. Verify results using transport responses or independent evidence appropriate to the requested outcome.
12. Retain source provenance, learned protocol/capability relationships, pathway history, failures, verified procedures and session metadata.

A dispatched request is not a completed operation. A successful tool exit code is not proof that a target responded. A connected socket is not proof of application-level protocol success. A simulator response is not physical-device evidence.

## 5. Local intelligence must execute without an AI API

Known source capabilities, declared relationships, protocol contracts, prerequisites, and verified pathway patterns must be sufficient for local planning and execution. No remote AI API may be required to authorize, select, sequence, dispatch, or complete an already-understood pathway.

The existing built-in reasoner and deterministic planners must be expanded to reason over capability contracts and relationship paths, not replaced. Remote AI may optionally help interpret unfamiliar objectives, research unknown protocols, or propose hypotheses. It is an optional research/reasoning aid only; its absence, failure, lack of credits, or disabled state must not disable known local execution.

## 6. Termux-hosted service and Android bridge

The Termux host must expose a versioned local API for:
- authenticated startup handshake and runtime identity;
- core/runtime health and readiness;
- source/provider and capability descriptor synchronization;
- task submission, cancellation and progress;
- typed provider invocation and result delivery;
- session open/status/close, inbound/outbound activity and subscriptions;
- evidence ingestion and correlation;
- capability/source relationship updates;
- recovery/reconnect status;
- diagnostics and bounded logs.

Initial binding must be loopback-only (127.0.0.1), with a high-entropy per-install/session credential, authenticated requests, request IDs, replay/duplicate handling, bounded payloads, explicit API version negotiation, and no unauthenticated arbitrary shell endpoint. Do not expose a public network listener as part of the initial implementation.

The Android app must use the existing Termux RUN_COMMAND authorization to start or supervise the Termux host and attach automatically when authorized. It must report precise states: Termux missing, permission required, host starting, host ready, bridge handshake failed, version mismatch, provider unavailable, degraded, reconnecting, and connected. Do not mark the host ready merely because a launch Intent was sent or a port opened.

The existing TermuxBridge currently hosts a listener inside Ghost Tap and describes the reverse Termux-hosted service as future work. That ownership direction must be reversed for the VNIC host role. Preserve existing useful bridge message/contracts where compatible, but do not leave the Android app as the authoritative VNIC server.

Termux process survival is subject to Android background-execution and battery-management policies. Implement service supervision, foreground execution where supported/authorized, heartbeat, restart/reconnect, durable state restoration, and truthful process-death recovery. Never promise an unkillable daemon or claim a session remains live after its owning process dies.

## 7. Shared implementation boundaries

Audit and extract the Android-independent VNIC code into a shared JVM module. Keep Android-only adapters and stores behind ports. The shared module should contain the canonical VNIC cognition loop, reasoning interfaces/local reasoning, capability contracts, relationship/pathway composition, task orchestration, and portable memory abstractions.

Android-specific implementations remain in the app module: Android capability adapters, Android permission checks, ViewModels, Room-backed persistence where appropriate, Android lifecycle integration, and native transport handles.

Termux-specific implementations belong in a Termux host module/runtime: process/service lifecycle, Termux tool adapters, host persistence, and the local API server/client.

The shared VNIC core must be instantiated as the single authoritative runtime in Termux during normal operation. The Android app must attach as a provider/control participant, not run an independent competing VNIC brain. During host-unavailable states, Android may retain its existing native functionality and local safety/control surfaces; it must not silently claim the Termux-hosted core is active.

Do not move Android-native adapters into Termux or pretend Termux can access Android app-private memory, permissions, Binder handles, or native objects. Pass typed requests and results across the bridge.

## 8. Existing Ghost Tap architecture to preserve and reconcile

Current mainline source shows:
- `GhostTapBootstrap` owns Android process startup and publishes the operation catalog.
- `CapabilityRegistry` is the canonical callable capability registry.
- `OperationRegistry` and `OperationRunner` own typed operations and preparation/execution/verification.
- `IntelEngine` owns Android-native capability execution.
- `VnicCore` is documented as pure Kotlin and accepts injected executor, capability map, research, memory and bring-up ports.
- `VnicEngine` currently owns Android Context, Room memory, the Android `IntelEngine` execution bridge, research and `ConnectionEngine.shared`.
- `VnicExecution` calls `IntelEngine.run`.
- `TermuxEngine` is currently a peer engine, while `TermuxViewModel` and `TermuxClient` own the Android-to-Termux RUN_COMMAND integration.
- `TermuxBridge` currently hosts its localhost server inside Ghost Tap and allows Termux to ask Ghost Tap for allowlisted operations; it is not the Termux-hosted VNIC service.
- `ConnectionEngine` is currently Android Context-backed and owns native handles in the Android process.

These existing components must be reconciled deliberately. In particular, Android-native live handles cannot be transferred to Termux; the shared core must own transport/session intent and lifecycle coordination while each provider process owns its native handle and reports actual session state. The connection abstraction must be adapted without creating a competing connection engine.

## 9. Implementation sequence and acceptance gates

Work on canonical `main`, in small source-backed commits. Keep all existing capabilities and the Android native execution environment.

1. **Source audit and shared-core boundary**
   - Enumerate every source file, import, dependency and test used by `VnicCore` and its pure ports.
   - Identify exactly which classes can move into a JVM module and which require Android adapters.
   - Confirm one canonical VNIC implementation can be consumed by both Android and Termux.
   - Add module/build wiring and tests before moving production call sites.

2. **Source/capability contract and relationship composition**
   - Extend canonical capability metadata with provenance, provider ownership, protocol, inputs/outputs, prerequisites, evidence, lifecycle and composition relations.
   - Derive relationship views from the canonical inventory; do not add a parallel callable registry.
   - Add deterministic multi-provider pathway construction and compatibility/prerequisite validation.
   - Test combinations, alternatives, missing prerequisites, conflicts, stale provider state and evidence handoff.

3. **Termux host runtime**
   - Package the shared VNIC core and Termux adapters as a real JVM service/runtime executable inside Termux.
   - Add durable host state, health/heartbeat, lifecycle supervision, bounded logs and graceful shutdown/recovery.
   - Verify the actual installed Termux Java/runtime prerequisites on the user's device before claiming operational readiness.

4. **Authenticated local API and Android provider bridge**
   - Implement protocol/version negotiation, authentication, typed messages, request correlation, retries/idempotency, task cancellation, provider descriptors, result/evidence and session events.
   - Android remains the native provider owner and executes requests through existing real adapters.
   - Add host and Android integration tests, including host restart and bridge reconnect.

5. **Unified execution and persistent communication**
   - Route composed pathways across Termux, Android and external providers.
   - Preserve target/session affinity and typed data handoff.
   - Implement real connection health, inbound/outbound activity, subscription, disconnect and recovery reporting.
   - Validate real target workflows end-to-end; do not use a simulator as a substitute for physical proof.

6. **Startup, user visibility and stability**
   - Start/supervise the Termux host automatically when Termux and RUN_COMMAND authorization are available.
   - Expose exact host/provider readiness and blockers in Ghost Tap.
   - Preserve existing Android operations and UI behavior, including the dedicated discovery page and home-scroll requirement.
   - Audit memory/resource use; keep the existing OOM blocker open until sustained physical-device soak tests and fresh bug reports demonstrate resolution.

7. **Verification**
   - Run JVM tests, Android build/tests, Termux-host unit/integration tests and API contract tests.
   - Inspect CI result against the exact commit SHA and retain artifacts.
   - Test Termux host startup, authenticated handshake, host process death/restart, Android native provider invocation, cross-provider capability composition, real communications, cancellation, disconnect/recovery and evidence retention on the REVVL 8.
   - Record highest verified evidence level for every provider/pathway.

No phase is complete because a document exists, a module compiles, an endpoint responds, a capability is listed, or a simulator succeeds. The acceptance target is real multi-source pathways executing real work and communications through their actual provider adapters, with honest evidence and preserved Android capabilities.

## 10. Internal source awareness is not device discovery

This distinction is mandatory.

At Ghost Tap startup, the unified VNIC must initialize and load its own integrated source inventory, protocol knowledge, capability contracts, relationships, adapters, provider identities, prerequisites, and execution-pathway knowledge. This is internal core awareness: the system is loading and understanding its own architecture. It is not device discovery, external scanning, target enumeration, or a user task.

Ghost Tap must never scan, discover, enumerate, or probe its own internal sources/tools/protocols as though they were external devices. Do not create an internal source-discovery loop, self-scan workflow, fake target, or discovery feed to populate core awareness. Internal source and capability knowledge must be available from the canonical integrated inventory at startup and refreshed by controlled versioned synchronization or explicit engineering updates.

External device discovery is a separate real-world provider activity. It runs only through the applicable external discovery provider and reports actual observations about external targets. Its events must not be used as a substitute for internal source awareness.

The user-facing task/command engine remains Ghost Tap. Ghost Tap interprets the user's task, reasons over the Termux-hosted VNIC's already-available source and capability intelligence, chooses/composes the necessary pathway, directs execution through the real provider adapters, evaluates evidence, and manages the operation. Termux supplies hosting capacity and infrastructure; it is not a replacement task engine or separate product.

## 11. ESP32-C6 immediate startup invariant

The currently working automatic ESP32-C6 initialization behavior must be preserved exactly: opening Ghost Tap immediately starts/attaches to the embedded C6 simulator as it does now. This startup must not be delayed until a task is submitted, made dependent on internal source discovery, moved behind a manual activation control, or disabled while the Termux host starts. Termux-host initialization and ESP32-C6 startup are coordinated startup responsibilities; preserve the C6 provider's existing owner and lifecycle unless an implementation change is proven necessary and behaviorally equivalent. Readiness must reflect the simulator's actual lifecycle state.

## 12. Required VNIC engineering intelligence

The VNIC must explicitly understand the full integrated source composition and what each source and capability enables. It must model the difference between a source, a protocol, a provider, an adapter, a capability, an operation, a target, a session, and evidence. It must understand how individual capabilities combine to unlock higher-order functions, including multi-provider pathways for observation, identification, signal/data capture, protocol interpretation, transport establishment, communication, control, verification, and session maintenance.

This is not satisfied by a larger catalog, a keyword matcher, or a static list of known operation IDs. The VNIC needs an explicit engineering model of:
- source provenance, implementation status and evidence grade;
- actual capabilities and protocol support;
- input/output semantics and data transformations;
- provider/runtime ownership and lifecycle;
- prerequisites, permissions, hardware, packages and authorization;
- compatibility, dependency, target/session affinity and conflicts;
- execution adapters and their real invocation contracts;
- returned data, response correlation, verification and recovery.

When prompted with a task, Ghost Tap must use this model to determine what the available source composition opens up, engineer the correct intelligence pathway and tools pathway, execute the pathway, and hold supported connectivity. Unknown or unverified relationships must remain explicitly unknown; they must not be invented or treated as executable. Local, known-source pathway reasoning must work without an AI API.

Acceptance is based on real adapter execution and returned evidence, not source count, startup catalog loading, or a successful plan.

