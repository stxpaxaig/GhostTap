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
| Embedded ESP32-C6 simulator | C6 service/client in `VirtualEsp32Client` and VNIC | Embedded and registered; runtime work is task-triggered; simulation is never physical RF proof |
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
