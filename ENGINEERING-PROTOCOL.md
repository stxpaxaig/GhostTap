# Ghost Tap Engineering and System Protocol

**Status:** Governing engineering contract  
**Applies to:** Every existing and future Ghost Tap source, transport, adapter, protocol, device integration, capability, and UI action.

This document is normative. A source is not exempt because it predates this contract, is experimental, or uses a different transport. Existing implementations must be audited and brought into compliance; new implementations must satisfy this contract before being treated as complete.

## Product invariant

Ghost Tap is an external-world discovery, connection, intelligence, and operation command center. Its purpose is to discover, identify, understand, communicate with, and operate supported external devices and systems. It must not confuse checking its own app, phone, or backend health with discovering the external environment.

## Required lifecycle

Every applicable source must implement the following lifecycle, using the stages relevant to its technology:

`INTENT → DISCOVER → OBSERVE → IDENTIFY → RESEARCH → CORRELATE → PLAN → PREPARE → EXECUTE → VERIFY → RETAIN → ADAPT`

Every connection-capable transport must implement:

1. **Establish:** Create the real native handle/session (for example, GATT, USB serial, or TCP socket). Do not mark connected merely because a scan result exists or a request was queued.
2. **Retain:** Keep the native handle and required reader/listener/session work alive for as long as the platform and peer permit. Respect lifecycle, permission, and radio constraints.
3. **Exchange:** Support actual inbound and outbound traffic where the peer/protocol exposes it. Track RX and TX independently.
4. **Observe health:** Track connection state, last inbound/outbound activity, errors, timeouts, protocol health, and capability availability. Do not invent heartbeats that the peer does not support.
5. **Detect loss/degradation:** Handle callbacks, EOF, detach, GATT status, socket errors, permission revocation, adapter shutdown, and other transport-specific failure signals.
6. **Recover:** Reconnect only when appropriate, with bounded/backed-off attempts and cancellation. Never silently replay non-idempotent commands or payloads after reconnect.
7. **Remember:** Retain stable device identity, observed metadata, supported capabilities, subscriptions, and last-known state with freshness/provenance. Mark stale data stale; do not present it as live.
8. **Operate:** Execute typed operations against the external target using the actual supported protocol and advertised capabilities. No fake controls, generic success paths, or hard-coded assumptions about every device.
9. **Verify:** Distinguish API acceptance, transport completion, protocol acknowledgement, and independently observed target-state change. Report exactly the strongest level actually established.
10. **Release:** Close native handles, cancel jobs/listeners, clear pending operations, and release resources on disconnect, replacement, failure, and owner lifecycle end.

Discovery-only sources must still provide truthful observation, identity/provenance, freshness, and correlation. They must not pretend to have an operational connection if the technology is passive or receive-only.

## Operation truth and verification levels

All UI, logs, operation results, and telemetry must distinguish:

- **Requested:** Ghost Tap accepted the user's intent.
- **Prepared:** Target, capability, permissions, and payload were validated.
- **Queued/accepted:** The local API or transport accepted the request.
- **Transport completed:** The transport reported completion (for example, a GATT write callback or completed serial write).
- **Protocol acknowledged:** The remote protocol explicitly acknowledged the operation.
- **State verified:** A subsequent independent read/observation confirms the intended target state.

Never label a weaker level as a stronger one. In particular, a BLE write-without-response cannot be described as remote acknowledgement; a successful local API return is not proof of device action; and a transport callback is not necessarily semantic state verification.

## Capability and authorization model

- Capabilities must be discovered or established from the real device/protocol and represented explicitly (read, write, notify/subscribe, configure, control, etc.).
- Do not impose arbitrary read-only restrictions when the real interface supports an operation and the user is authorized. Conversely, do not fabricate write support on read-only characteristics or unsupported protocols.
- Validate target identity, operation type, payload shape/size, protocol constraints, and required permissions before execution.
- Use typed, bounded operations. No unbounded shell passthrough, arbitrary code execution, stealth, exploit escalation, or bypass of pairing/authentication.
- Respect actual ownership, pairing, authentication, platform permissions, and device-side access controls. Explain genuine technical limitations rather than inventing product restrictions.
- Shizuku and Termux are optional local Android bridges/tools, not substitutes for external radios or device protocols. They must not be presented as proof of external-world discovery or connectivity.
- The phone cannot natively emulate hardware/radios it does not contain. External adapters (such as ESP32-class hardware) must expose their own real transport, identity, capabilities, and lifecycle.

## Architecture requirements

- Reuse the shared connection/session engine where appropriate; do not build disconnected per-screen notions of connection state.
- Each source owns and closes its native resources and reports lifecycle transitions to the shared model.
- Keep discovery, identity, capability description, transport session, protocol operations, verification, and presentation separable.
- Serialize operations where the transport requires it; correlate asynchronous callbacks to the correct target/session/operation; reject stale callbacks from replaced sessions.
- Pending operations must have bounded lifetimes and be cleared or resolved on disconnect. Surface timeout, rejection, and remote failure distinctly.
- Reconnection must not duplicate commands. Retry policy must be explicit, bounded, cancellable, and appropriate to operation idempotency.
- Persist only useful device/session metadata; never persist secrets or imply that a remembered device is currently connected.

## Required source audit

This contract applies to all code already baked into Ghost Tap, including but not limited to:

- Bluetooth Classic, BLE scanning/GATT, pairing, notifications, reads, and writes.
- Wi-Fi discovery, network interfaces, access points, and TCP/UDP/network sessions.
- USB host, USB serial, UART bridges, and attached adapters.
- ESP32-C6 and other external radio/IoT adapters, including their firmware and companion protocols.
- IR, 802.15.4/Thread, sub-GHz, SDR, and other radio capabilities when supported by actual attached hardware.
- VirtualESP32, ESP32 simulation, and other simulators (clearly labeled simulated, never conflated with physical devices).
- Device/protocol profiles, generic device discovery, sensors, and other external source integrations.
- Shizuku, Termux, and Android platform bridges (clearly classified as local-device integration, not external-device transport).
- Every future source and every UI action that claims to connect, inspect, control, configure, transmit, or verify.

For each source, maintain an explicit status: **implemented**, **partially implemented**, **discovery-only**, **simulated**, **blocked by hardware/platform**, or **not implemented**. A source is not complete merely because a screen or button exists.

## Definition of done for every source

A source is complete only when applicable automated tests and documented hardware tests establish:

1. Discovery and identity are correct and do not confuse unrelated targets.
2. Native session establishment and truthful connected/disconnected states work.
3. Bidirectional traffic works where supported; RX/TX accounting is accurate.
4. Health, loss, cleanup, and bounded recovery work.
5. Capabilities match the real target and protocol.
6. Operations are validated, correctly correlated, and safely serialized.
7. Results report the correct verification level.
8. Stale callbacks, disconnect races, permission failures, and adapter removal are handled.
9. Unit/integration tests cover success, rejection, timeout, loss, recovery, and cleanup.
10. Physical-device validation is recorded separately from CI/simulator results.

CI passing proves only what its tests actually cover. It does not prove physical Bluetooth, Wi-Fi, USB, or radio behavior on a user's phone or hardware.

## Enforcement

- Apply this contract retroactively to existing sources, not only new work.
- Fix foundational lifecycle and truth-reporting defects before adding superficial UI breadth.
- Do not mark work complete, tell the user it is fixed, or request device testing until the relevant code is committed and the available build/test evidence is reported accurately.
- Keep the canonical implementation on the repository's `main` branch unless the user explicitly directs otherwise.
- Update this contract when the architecture evolves; do not silently weaken it.


## Unified intelligence is the governing engineering objective

This is not a Bluetooth project, a scanner collection, or a set of isolated feature pages. The governing product objective is one continuously expandable intelligence system that discovers and understands unfamiliar real-world devices, systems, interfaces, protocols and environments, then selects and operates the appropriate authorized communication path.

The companion architecture contract is `GHOST-TAP-UNIFIED-INTELLIGENCE.md`. Read and apply it together with this document for every engineering task. Neither document replaces the other:
- This document governs engineering correctness, transport/session lifecycle, capability truth, authorization, verification, cleanup, testing and mainline discipline.
- The unified-intelligence document governs the shared world model, unknown-first evidence, cross-domain discovery, correlation, research, orchestration, learning and expansion.

### Cross-domain integration rule

1. Do not make Bluetooth, Wi-Fi, USB, NFC, Termux, Shizuku, ESP32, visual analysis, or any other one source the center of the architecture. They are providers/adapters contributing evidence and operations to the same intelligence system.
2. Every existing and future source must publish structured observations and provenance into the shared world/encounter model where applicable. Do not leave useful discovery, identity, protocol, capability, connection or operation evidence trapped in a screen-specific silo.
3. The intelligence layer must correlate evidence across sources conservatively. Similar names, addresses, UUIDs or timing are candidate links, not proof that two observations are the same physical target.
4. The planner must select from real registered capabilities and their declared prerequisites. It must reason across available providers, platform limits, attached hardware, permissions, authentication and authorization; it must not assume a single preferred transport.
5. Unknown targets and unknown protocols are first-class investigation cases. The system should gather safe additional evidence, fingerprint what it can, consult provenance-bearing protocol/reference knowledge, and explain the next useful investigation step. It must not hallucinate a device identity, protocol, capability or successful action.
6. Existing functionality must be preserved and progressively integrated. Do not replace working providers with a narrow rewrite or add a parallel registry, planner, executor, or memory store.
7. A source audit is required before declaring the unified intelligence architecture complete. The audit must enumerate every existing discovery/communication provider and UI action, show its real code path into shared intelligence and execution, identify gaps, and label each capability by implementation/validation state.
8. Engineering priorities must be cross-cutting foundations first: evidence ingestion/provenance, encounter correlation, canonical capability/operation planning, maintained sessions, truthful verification, persistent learning, then source-specific breadth. A Bluetooth bug may be fixed as part of this work, but it must not displace the universal architecture objective.

### Mandatory engineering handoff

At the start of each Ghost Tap engineering session, inspect the current `main` head and read:
- `ENGINEERING-PROTOCOL.md` (this contract);
- `GHOST-TAP-UNIFIED-INTELLIGENCE.md` (shared intelligence architecture);
- `ENGINEERING-STATE.md` (actual implementation and validation checkpoint).

For build/release work, also read `BUILD-AND-INSTALL-PROTOCOL.md`. Do not infer that a planned architecture is implemented; reconcile these contracts with current source code and tests before making changes or reporting status.

### Mainline and evidence discipline

Keep canonical implementation on `main`. Commit meaningful code, tests and state-document updates there. Verify the remote branch head after each push. Report exact commits, CI runs, jobs, artifacts and physical validation separately. Do not claim a source is integrated merely because its name appears in a registry, catalog, document or UI.


## Startup and source-bootstrap invariant

- The complete operation catalog, provider registrations, adapter bindings and available local execution peers must be initialized by one idempotent application/Activity bootstrap before the UI is composed.
- Compose/navigation may supply live presentation callbacks and user interaction context, but must not be the authority that defines which Ghost Tap capabilities exist or whether a provider has been registered.
- A provider's startup state must be explicit: registered, initialized, permission-required, hardware-required, discovering, connected, degraded, stopped or failed. “Registered” is not “discovering”; “discovering” is not “connected”; and none of those imply a verified operation.
- Startup must initialize every eligible source and initiate its appropriate discovery/availability probe. It must not launch continuous radio scans or remote requests indiscriminately where Android lifecycle, battery, privacy, permissions or provider contracts require task-scoped activation. Such providers must still be registered and visible with exact prerequisites.
- Bootstrap must be idempotent across Activity recreation, must preserve the existing `CapabilityRegistry`, `OperationRegistry`, `IntelEngine`, `VnicEngine`, `ConnectionEngine.shared` and `OperationRunner`, and must not create parallel registries or executors.
- Any source that cannot start must retain its registration and publish a truthful reason. A failed optional provider must not block unrelated providers or make the overall app claim that all sources are ready.


## Shared provider, evidence and execution lifecycle invariant

- The canonical process bootstrap creates one `OperationContext` from the current Activity-retained ViewModels, embedded clients and application context, then publishes every registered operation into the existing `CapabilityRegistry` before the first UI composition. UI-only callbacks are late-bound delegates; Compose does not own catalog registration or capability publication.
- `ProviderRuntimeRegistry` is a health/status projection only. It must never become a second executable capability registry. `CapabilityRegistry` remains the sole source of callable capabilities; `OperationRegistry` remains the sole source of typed operations; `OperationRunner` remains the typed operation execution path; `IntelEngine` remains the native capability execution path.
- Every provider must be represented with a stable provider ID, its real capability IDs, applicable world channels, current lifecycle state and a plain-words prerequisite/failure reason. State changes must be driven by actual Android callbacks, provider results, native session events or evidence publication—not guessed from a button or scan count.
- `WorldEvidenceIngestion` is the shared evidence boundary. It updates the UNKNOWN-first `WorldEncounterRegistry` and the provider lifecycle projection from provenance/source identity. Discovery, investigation, research, signal analysis, native connection sessions and typed/native capability outcomes must all be visible to the same world model and VNIC memory path.
- Native transport lifecycle events from `ConnectionEngine` publish evidence into the same encounter model. CONNECTED evidence requires both a connected transport state and an attached native handle. Remote public feeds such as KiwiSDR remain REFERENCE evidence even when their WebSocket session is live.
- Typed operation results publish through `OperationRunner`; direct native capability results publish through `IntelEngine`. These execution traces are not identity proof. Simulator operations (Classic ESP32/QEMU, ESP32-C6 simulation, FlipperZeroEmu) must remain SIMULATED evidence and must never be promoted into physical-world observations.
- Public research/reference providers are initialized and registered at startup but are invoked only for relevant tasks; indiscriminate network polling at app launch is not an acceptable substitute for source integration. Hardware/permission-gated providers remain registered and publish exact prerequisites.
