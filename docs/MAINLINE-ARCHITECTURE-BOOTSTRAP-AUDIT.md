# Mainline Architecture and Startup Audit

Audit date: 2026-12-12
Canonical repository/branch: `stxpaxaig/GhostTap` / `main`
Purpose: preserve the user's requested unified architecture while exposing the actual boot and integration boundaries. This is a source audit, not a claim of physical-device validation.

## Governing contracts

This audit is subordinate to, and must be read with:
- `ENGINEERING-PROTOCOL.md`
- `GHOST-TAP-UNIFIED-INTELLIGENCE.md`
- `BUILD-AND-INSTALL-PROTOCOL.md`

The canonical implementation remains on `main`. Do not create a parallel planner, capability registry, operation runner, world model, memory store, or transport session engine. Do not remove or downgrade an existing provider or execution protocol to make a build pass.

## Canonical architecture that must remain intact

| Concern | Existing canonical implementation |
|---|---|
| Unknown-first external-world evidence | `WorldEvidenceIngestion`, `WorldEncounterRegistry`, `WorldEncounter` |
| Capability source of truth | `CapabilityRegistry` |
| User-facing typed operations | `OperationRegistry`, `OperationRunner`, `OperationContext` |
| Existing provider/capability wiring | `IntelEngine` |
| Investigation planning/execution | `Planner`, `InvestigationLoop`, `BringUpPipeline` |
| Cognition lifecycle | `VnicCore`, owned by `VnicEngine` |
| Cognition's capability view | `VnicCapabilityBridge` reading `CapabilityRegistry` |
| Persistent intelligence memory | `VnicMemoryStore` / `vnic.db` |
| Maintained transport sessions | `ConnectionEngine.shared` |
| Dynamic extension | Existing `DynamicCapabilityRuntime` and `ScriptRuntime`; no second extension engine |

The user-facing workflow is not satisfied by scan count. It must carry one target through evidence, candidate identity, research, correlation, capability/prerequisite selection, native session establishment, enumeration, typed operation, response correlation, verification, and retention.

## Actual app startup path observed in source

1. `MainActivity.onCreate` calls `GhostTapBootstrap.initialize(termuxVm, shizukuVm, netVm)` before composing the UI. This registers the complete seed/area operation catalog once, wires the existing Termux/Shizuku peer engines, attaches the Termux command runner, and installs the live Termux plan gate.
2. `MainActivity` creates `VirtualEsp32Client`, calls `connect()`, then accesses `intelVm` via `attachVesp32()`. Accessing `intelVm` creates `IntelEngine`; its constructor registers visual, BLE, network, USB, NFC, system and Shizuku capabilities.
3. `IntelViewModel.attachVesp32()` forces the lazy `VnicEngine` to instantiate and attach the ESP32 bridge. The VNIC attaches the shared encounter registry to its existing memory store and starts its memory-restore task.
4. After `setContent`, `MainActivity` starts Termux auto-discovery and Shizuku access discovery. The `GhostTapApp` Compose effect now only publishes the already-registered operations into the canonical `CapabilityRegistry` using the live screen-owned `OperationContext`, then marks the catalog ready.
5. This closes the previous UI-owned operation registration and peer-wiring gap. One remaining boundary is that the final `OperationRegistry.publishToCapabilityRegistry(operationContext)` call still waits for the UI-owned context. The next architecture pass should make the capability publication context-independent or provide an application-scoped context, without duplicating the registry or losing navigation/permission callbacks. A complete provider lifecycle/status registry is also still absent.

## Source lifecycle inventory — observed from current source

| Source/provider | Current implementation path | Startup/activation truth |
|---|---|---|
| BLE scan/GATT | `GhostTapViewModel` native Bluetooth APIs; scan callback feeds target/evidence; GATT connection/read/write callbacks | Permission-gated; scan is user-triggered, not an always-on scan |
| Bluetooth Classic/SPP | `GhostTapViewModel` Bluetooth socket/session code | Target/session action; not implied by BLE discovery |
| Wi-Fi observations | `NetworkToolsViewModel` native Wi-Fi scan and evidence ingestion | Refresh/permission/platform gated; not equivalent to monitor mode |
| NSD/mDNS | `GhostTapViewModel` and `NetworkToolsViewModel` service discovery listeners | Explicit discovery operations; no continuous blanket scan claim |
| USB/UART | `UsbUartViewModel`, Android USB host attach/permission flow | Starts when an adapter is attached and permission is granted |
| NFC | `MainActivity` reader mode; `GhostTapViewModel` tag handling | Reader mode enabled while Activity resumes; physical tag required |
| Termux | `TermuxViewModel.autoDiscoverOnce()`, Termux engine and operation area | Auto-discovery invoked during app composition; depends on install and explicit RUN_COMMAND permission |
| Shizuku | `ShizukuViewModel.requestAccessIfNeeded()`, Shizuku engine/operations | Access discovery invoked during app composition; requires Shizuku service and user authorization |
| Embedded Classic ESP32/QEMU | `VirtualEsp32Client`, private receiver, foreground runtime service | IPC listener/status probe attaches at startup; guest execution is on-demand |
| Embedded ESP32-C6 simulator | C6 service/client in `VirtualEsp32Client` and VNIC | `VirtualEsp32Client.connect()` now issues `C6_START` during launcher Activity startup; service initializes asynchronously and reports INITIALIZING/READY/ERROR. It is a core simulated provider, not a discovery target; simulation is never physical RF proof |
| Remote research/reference providers | `VnicResearcher` and iNTERCEPT provider classes | Invoked by relevant research/operation workflows; not all remote providers should run indiscriminately at boot |
| Sensors/environment | `GhostTapViewModel` sensor listener and world evidence ingestion | Sensor availability/lifecycle controlled by Android; evidence must remain bounded and freshness-aware |
| Visual analysis | `VisualIntelViewModel` and camera/gallery paths | User supplies a capture; no camera capture should be fabricated at startup |
| Flipper/reference parsers | Existing passive file parsers/catalogs and operation registration | Local analysis capability; does not imply a Flipper device/radio is present |

This inventory deliberately distinguishes registered capability, initialized provider, permissioned discovery, live native session, and verified external operation. They are not interchangeable.

## Known concrete build blocker addressed on main

- Commit `e5d96a572da6d3e8656fbd2b0b69d3fcb9a88317` added a truthful `Listening` state to `VirtualEsp32Client.ConnectionState` and corrected the status IPC path.
- CI run `48946046260` failed because `VirtualEsp32Screen.kt:430` did not handle the new sealed `Listening` state in an exhaustive `when`.
- Commit `81adf781dcf54ca149241bb8838f11031879cead` adds the explicit UI state: “Listening — waiting for a real status reply”; Connected is displayed only after a status reply.
- This is a compile/UI truthfulness correction only. It does not prove Classic ESP32/QEMU guest execution or any physical device connection.
- Follow-up CI run: `48948207211`, head `81adf781dcf54ca149241bb8838f11031879cead`. Record its final job/artifact outcome before claiming a build.

## Required architecture work before declaring Ghost Tap baked

1. **Complete bootstrap boundary (partially implemented):** `GhostTapBootstrap` now owns idempotent operation catalog registration and Termux/Shizuku peer wiring before UI composition; Termux/Shizuku discovery starts from Activity startup. Finish by removing the remaining UI dependency for publishing the catalog into `CapabilityRegistry`, while preserving live navigation/permission callbacks.
2. **Provider lifecycle registry:** each provider reports registered, initialized, permission-needed, hardware-missing, discovering, live, degraded, stopped, and failed states with timestamps and reasons. Startup initializes eligible providers; permission- or hardware-gated providers remain visible with exact prerequisites.
3. **Shared evidence boundary:** audit every discovery, reference, research, sensor, adapter, connection, and operation-result path. Each applicable observation must enter `WorldEvidenceIngestion` with source family, acquisition method, grade, freshness, and raw-evidence reference/hash where available.
4. **Unknown-first investigation:** discovery creates an UNKNOWN encounter. Fingerprints and research produce candidates, never automatic identity/control claims. Cross-source correlation must retain evidence and confidence.
5. **Unified planning/execution:** all operation-capable providers must expose real typed capabilities and prerequisites through the existing `CapabilityRegistry`; user operations must execute through existing `OperationRunner` / `IntelEngine` paths and maintained session infrastructure where applicable.
6. **Transport truth:** distinguish listener registration, connection requested, native session established, services enumerated, protocol handshake, TX accepted, transport completion, protocol acknowledgement, and independently verified state change.
7. **No blind writes:** unknown writable endpoints require protocol-aware bounded operations; arbitrary writes to unfamiliar targets are not a substitute for protocol understanding. Respect pairing/authentication/authorization.
8. **Research integration:** reference sources must be available to the intelligence workflow with source/version/license/provenance. Do not indiscriminately fire network requests at boot; initialize/register them, then invoke relevant providers for an encounter or explicit task.
9. **Regression coverage:** add tests for startup idempotency, catalog completeness, provider lifecycle transitions, missing permissions/hardware, source-to-world evidence routing, target/session correlation, operation verification levels, disconnect cleanup, and restart restoration.
10. **Physical validation ledger:** record device model, Android version, adapter, permission state, observed protocol, session proof, operation, response and verification level. CI/simulation results must remain separate from physical tests.

## Completion rule

The system is not “baked” because a catalog lists a feature, a screen exists, a scan returns targets, a service starts, or CI passes. A source is complete only at the highest evidence level actually tested. Preserve every existing subsystem and protocol while integrating it into the shared architecture.


## 2026-12-12 follow-up — bootstrap completed and provider lifecycle integrated

The first audit identified two remaining bootstrap gaps: capability publication still depended on a Compose-owned `OperationContext`, and provider lifecycle was not represented as one inspectable runtime projection. The following source changes address those gaps on `main`.

### Canonical bootstrap now owns the full context and publication

- `GhostTapBootstrap.initialize(...)` now receives the current BLE, USB, network, visual, Intel, VirtualESP32, Termux and Shizuku ViewModels/clients plus the application context.
- It creates and retains the canonical `OperationContext`, registers dynamic delegates for the four UI-only actions (navigation, permission request, firmware picker, image picker), and calls `OperationRegistry.publishToCapabilityRegistry(context)` before `setContent`.
- `GhostTapApp` now retrieves `GhostTapBootstrap.requireOperationContext()`; it no longer creates a second operation context or owns catalog publication. Compose only binds the current UI callbacks to the delegates.
- The bootstrap rebinds to the current Activity-retained ViewModels on Activity recreation while preserving the one process-wide catalog and existing capability registry.
- MainActivity permission handling no longer lets camera, microphone, Termux or notification denial suppress independent Bluetooth/NSD/USB/sensor startup. Bluetooth and Wi-Fi discovery retain their own permission gates. A queued explicit Bluetooth discovery is allowed to set its full-discovery mode before a generic startup scan begins.

### Provider lifecycle projection

Added `ProviderRuntimeRegistry` / `ProviderRuntimeState`. This is a status projection, not an executable registry. It records provider ID, current state, detail, associated capability IDs and world channels.

Registered source families include:
- Native BLE/GATT and Bluetooth Classic/RFCOMM.
- Wi-Fi scan and mDNS/NSD.
- USB host/UART, NFC reader, Android sensors, microphone and camera/visual analysis.
- Termux, Shizuku/Sui, VNIC core, embedded Classic ESP32/QEMU and ESP32-C6 simulator.
- ADS-B, KiwiSDR, SatNOGS, SigIDWiki, NOAA space weather, TLE/orbit prediction, Remote ID, signal classification/capture, cross-source correlation and anonymous TSCM baselines.
- FlipperZeroEmu/Unleashed virtual firmware, dynamic capability runtime and constrained script runtime.

The canonical IntelEngine now exposes `system.providers.status` and `system.world.encounters`, so VNIC/planner/investigation workflows can inspect the live provider projection and the shared encounter evidence without creating another registry.

### Shared world-evidence and execution integration

- `WorldEvidenceIngestion.publish` now updates provider lifecycle from the actual source-family/source ID after the evidence is accepted into `WorldEncounterRegistry`.
- Existing native discovery and research publishers therefore update both the world encounter model and provider lifecycle without duplicating per-provider storage.
- BLE/Classic/NSD discovery callbacks, Wi-Fi scan completion, Termux live probe completion, Shizuku authorization/service refresh, NFC Activity reader lifecycle and native connection sessions update provider states from actual outcomes.
- `ConnectionEngine` now publishes native session state into the shared world model. CONNECTED evidence requires a connected session plus a retained native handle. Remote KiwiSDR WebSocket sessions remain REFERENCE evidence, not physical device connections.
- `OperationRunner` publishes typed operation outcomes into the shared world model and associates them with a selected target when an actual encounter ID is supplied.
- `IntelEngine.run` publishes direct native capability outcomes into the same world model, skipping typed operations already recorded by `OperationRunner`.
- Virtual ESP32/QEMU, ESP32-C6 and FlipperZeroEmu operation results are explicitly SIMULATED evidence. They are not physical radio/device observations and cannot confirm physical identity.

### Regression coverage added

- Provider lifecycle transition and capability-union tests.
- Evidence-intake-to-provider-lifecycle test.
- Typed operation result → shared world evidence test.
- Native connection handle → CONNECTED evidence test.
- Remote KiwiSDR live session → REFERENCE-only evidence test.

### Remaining validation and follow-up

- The source-level changes are committed to `main`; their Android build and JVM test run must pass before offering a new installer.
- Audit the remaining low-level provider call sites against the provider list to ensure every failure/permission transition is surfaced and every output uses the shared evidence intake. In particular, review camera/visual result provenance, Termux backend readiness after permission changes, and the exact runtime state of both embedded simulators.
- Add device-level verification records for actual BLE GATT, Bluetooth Classic/RFCOMM, NSD/network, USB serial, NFC and any attached external adapters. Build/test success and simulator conformance do not establish physical-device control.
- The universal workflow remains: discover → unknown encounter → correlate/research → choose supported native transport → establish and enumerate a real session → select protocol-aware operation → execute through the existing runner/engine → verify response → retain evidence.


### Additional provider families now represented

The lifecycle inventory was extended to include NFC host-card emulation (reader APDU events are recorded without retaining raw payloads), Android accessibility screen control, Consumer IR via the existing one-shot Termux:API operation, and a separate visual-analysis provider so gallery analysis is not misreported as camera permission. Termux readiness now updates both FlipperZeroEmu and Consumer IR prerequisite states. Provider lifecycle transitions are driven by operation result metadata, and high-rate evidence no longer emits redundant status updates.


## 2026-12-16 core-startup requirement and first implementation

- User requirement: Ghost Tap is to own the integrated source families as its core runtime. Source registration, provider initialization, bridge attachment, and readiness checks begin at app launch; user tasks must not have to repeatedly discover, select, configure, and connect a source that Ghost Tap already owns.
- First concrete correction on main: `VirtualEsp32Client.connect()` now starts the embedded ESP32-C6 service immediately after registering its event receiver. This replaces the prior query-only startup behavior. The service remains responsible for reporting its real asynchronous state; an ERROR or Android service-start failure must not be relabeled READY.
- The C6 service is started from `MainActivity.onCreate` through the existing client attachment path. It is no longer a task-triggered/discovery-triggered provider.
- Termux and Shizuku startup discovery already runs through `GhostTapBootstrap.startProviders()` from `MainActivity.onCreate`. The remaining setup boundaries are external: Termux must be installed and grant its RUN_COMMAND permission; Shizuku/Sui must be running and authorize Ghost Tap. Ghost Tap can attach and reuse those bridges automatically after authorization, but Android does not permit Ghost Tap to grant another app's permission or start Shizuku's privileged service without the user's supported setup.
- This is the first startup correction, not completion of the all-source integration requirement. Remaining work is a provider-by-provider pass to move every source that can legally and technically be embedded into Ghost Tap's package, initialize every integrated provider at launch, unify provider readiness/session ownership, and remove repeated per-task setup where an already-authorized provider is available. Physical adapters, external apps/services, firmware, network services, and Android permissions remain real dependencies; they must be surfaced once as provider state, not disguised as missing software features.
- No capability is to be removed, hidden, or weakened to achieve this architecture. Keep registration, initialized state, permission state, live session state, and verified operation as distinct evidence levels.
