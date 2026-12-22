# Termux Catch-up and Host Readiness Checkpoint — 2026-12-19

**Canonical repository:** https://github.com/stxpaxaig/GhostTap  
**Canonical branch:** `main`  
**Checkpoint HEAD verified:** `f377013f5dd6f461900c8e679fe4db186288c260`  
**Latest code commit recorded at this checkpoint:** `30c7a083303c240838a536131c47dd95af02f08c`  
**Purpose:** give the Termux-hosted source-intelligence path one current, unambiguous reference for the user's goals, the relevant catch-up findings, and the actual host-readiness state.

This is a source/reference checkpoint, not a claim that the Termux service is running on the phone or that Android provider execution is complete.

## 1. Scope rule — what must be caught up

The catch-up target is the external technical material the user deliberately supplied for Ghost Tap: repositories, web links, protocol specifications, documentation, firmware/tool sources, and other external references intended for incorporation.

Do not reconstruct MUSE-era development history, ChatGPT's previous failed attempts, superseded internal implementations, or unrelated old branches merely to make the audit look comprehensive. Revisit an older item only when a current external dependency or an active requirement demonstrably depends on it.

**Current ESP32 scope:** the active simulator integration is the embedded ESP32-C6 runtime sourced from the user's ESP32sim fork, pinned in the current source ledger at `ee3617a5f83cc0b4b296782333e864b74137879a`. Preserve its existing immediate Ghost Tap startup behavior. Do not resurrect or re-implement the MUSE-era VirtualESP32/classic ESP32-QEMU path as part of this catch-up. Historical references in older documents are not a request to rebuild that path.

## 2. Termux-reported catch-up: PR #4 / six named commits

Termux reported a clean checkout (`## main...origin/main`) and identified these commits on `origin/pull/4`:

| Commit | Reported change | Current-main verification |
|---|---|---|
| `2e88a2376242eca08237d362fd2fdd3d88d1808d` | Expanded offline Bluetooth SIG GATT service/characteristic catalog | `SigUuids.kt` is byte-identical between main and PR #4 (blob `12bb327ff7d8731397b8973c008838cf0f77b076`). |
| `25368cd79a90028cb0e377b28dbaf3800265b1b1` | Capture complete live GATT attribute metadata | `Models.kt` and `GattIntelligence.kt` are byte-identical between main and PR #4 (blobs `4419dafce5c16727cca9a8c7992c268e1043463e` and `91609634955830b7500598b844ff5979b27c9699`). Current main's ViewModel also carries discovered descriptors, permissions, service instance IDs, and primary/secondary service state. |
| `8e43d7d281d4504ec24bfc204659004eb19c54a1` | Enumerate GATT descriptors and access permissions | Current main contains `decodeGattPermissions`, descriptor enumeration, service instance/type metadata, and descriptor counts. The current UI exposes GATT intelligence and access/permission metadata. |
| `bad34503ff331ae41dda2d028101a36ab26d54e7` | Correct manufacturer-payload inference language | `DeviceClassifier.kt` is byte-identical between main and PR #4 (blob `19d831cdfa3c6a84b3403fc02235005f56a04e28`). Current wording correctly says an unidentified vendor format may be decodable if its protocol/format becomes known; it does not claim the data is proprietary or unreadable. |
| `ec082f94cc2d4c7e414642083f7e655f002f2e2f` | Test expanded GATT catalog | Current main contains `GattIntelligenceTest.kt` and GATT catalog/classifier tests. |
| `72b31bd1f72ac5acaf767e542a1b07e208621d5e` | Expose discovered GATT metadata in the control workspace | Current main's GATT workspace includes service/characteristic naming, observed properties, access permissions, descriptor information, and custom/unknown labels. |

Termux described the wider PR #4 change set as 26 files (1,335 insertions, 96 deletions), spanning GATT, Termux discovery/planning, and EMV diagnostics. The comparison of current main with `refs/pull/4/head` reports that PR head as 70 commits ahead and 734 behind main, with 26 changed files. It is a divergent, older line—not a safe merge candidate.

### Disposition of the wider PR #4 changes

- **GATT:** the named catalog, metadata, descriptor/access, manufacturer-inference, test, and UI behaviors are already represented in current main. Do not reapply them as duplicate changes.
- **EMV diagnostics:** `EmvDiagnostics.kt` is byte-identical between main and PR #4 (blob `1447f29eeb06e6f5d14fef1131c372d11b42aed9`). Current main's `EmvEngine.kt` calls the diagnostics path for AIP/AFL, observed tags, and requested PDOL/CDOL1 data. Current main remains authoritative; do not replace it with the older PR version.
- **Termux app integration:** current main is newer and more capable than the PR #4 variant. Main uses Termux's native `RUN_COMMAND` path, a helper-free live probe, native Android NSD discovery before any compatibility fallback, broader tool probes, and the validated one-shot raw IR operation. PR #4's older version routes ordinary execution through the optional localhost helper bridge, reintroduces helper-script assumptions, uses Termux/Avahi as the discovery path, and lacks the current one-shot IR operation. Do not import that older implementation or regress main to it.
- **Termux planning:** main's `TermuxPlanSelection.kt` is a newer 620-line implementation versus the PR head's 586-line version. Main retains the explicit one-shot IR plan. PR #4 has a generic phone-detail planning row; the current main probe already checks Termux:API phone tools (battery status, Termux info, clipboard) as well as IR tools, but a distinct generic phone-detail planner row is not yet represented. Treat that as a small, separately reviewable possible follow-up—not a reason to import the old planner or bridge.
- **No blanket completion claim:** this verifies the named Termux-reported work and the relevant GATT/EMV/Termux paths. It does not assert that every unrelated line in the 26-file PR #4 diff is needed or should be ported.

## 3. Product and architecture requirements Termux must retain

1. **The connection is the product. Commands are what the connection enables.** Interpret the objective, establish a real session, exchange information, maintain it where supported, independently monitor health, accept subsequent commands over the held session, detect drops, recover where possible, and report CONNECTED / DEGRADED / RECOVERING / DISCONNECTED truthfully. A successful command is not proof that a session remains alive.
2. **Termux hosts the authoritative unified VNIC runtime.** It must comprehend the applicable user-supplied external sources, their protocols, capabilities, prerequisites, relationships, providers, evidence grades, and session affinity; compose compatible multi-provider pathways; and coordinate tasks, memory, sessions, communications, and recovery.
3. **Ghost Tap remains the user-facing command/control interface.** Android remains a first-class native provider environment. Bluetooth/GATT, Wi-Fi/network, USB/UART, NFC, sensors, camera/accessibility, Shizuku, and embedded C6 handles remain owned by Android and must be invoked through an authenticated typed bridge—not by pretending Termux owns Android permissions or app-private objects.
4. **One canonical VNIC architecture.** No competing planner, registry, executor, memory store, or connection engine. Share the portable VNIC implementation; Termux is authoritative during normal hosted operation. Android fallback/control behavior must be explicit and must not claim the Termux core is active when it is not attached.
5. **Known local pathways must work without an AI API.** Remote AI is optional for unfamiliar research/interpretation, never a prerequisite for known capability selection, sequencing, dispatch, or verification.
6. **No capability shrinkage or hidden ceilings.** Distinguish technical capability from actual permission, authorization, hardware, driver, firmware, and provider availability. Preserve the full intended functionality and report real prerequisites.
7. **Preserve existing user-facing behavior.** Embedded ESP32-C6 initialization remains immediate on Ghost Tap open. Continuous discovery must not steal home-screen scroll; discovery results belong on the dedicated Devices/Discovery workspace. The known OOM/stability issue remains open until real-device soak tests and fresh bug reports establish otherwise.
8. **No Android/Termux permission changes are part of this source catch-up.** The user has not authorized the pending Android task-handling settings. Do not enable them or claim they are enabled.

The governing documents remain:
- `docs/CORE-VNIC-MASTER-DIRECTIVE.md`
- `docs/TERMUX-HOSTED-VNIC-EXECUTION-ARCHITECTURE.md`
- `docs/GHOSTTAP-UNIFIED-SOURCE-LEDGER.md`
- `docs/INTERCEPT-SOURCE-MANIFEST.md`
- `ENGINEERING-STATE.md`

## 4. Actual Termux-host readiness at this checkpoint

### Present in source

- Gradle includes `:vnic-core`, `:termux-host`, and `:app`; `termux-host` depends on the shared `:vnic-core` module.
- `TermuxVnicHostServer` implements a loopback-only authenticated HTTP service.
- `Main.kt` starts the host using required `GHOSTTAP_VNIC_TOKEN` and `GHOSTTAP_VNIC_PORT` environment variables.
- The host has health/handshake/capability/task/status endpoints and a persistent host-side memory store.
- `GhostTapRepositoryWorkspace` implements a Git mirror for main, branches, tags, and PR head refs, plus a separate writable local checkout with remote pushes disabled and a 15-minute refresh while the host remains alive.
- `GhostTapRepositoryResearchProvider` is wired into the host's `VnicResearcher` and returns source provenance. Exact Git snapshots are verified at SOURCE_CONTENT scope only.

### Blocking gaps — host is not operationally ready

- The host's own `/v1/status` reports `providerBridge: NOT_ATTACHED`.
- The task executor currently dispatches only `termux.shell`. Other provider IDs return “not attached” and no operation is dispatched.
- There is no completed authenticated typed Android-provider execution/result/session bridge from the Termux host to Android's native adapters.
- Android's `TermuxBridge` still hosts a listener inside Ghost Tap for the optional reverse direction; it is not the required Android client attachment to a Termux-hosted authoritative VNIC.
- `GhostTapBootstrap.startProviders()` starts Termux auto-discovery and Shizuku discovery and observes C6 state, but does not launch/supervise the Termux VNIC host or attach its bridge.
- The Android app still has its own VNIC execution path and Android-backed memory/runtime. The single-authoritative-Termux-runtime transition is therefore incomplete; avoid running two competing VNIC brains.
- The Termux host executable's source presence is not proof that it has been packaged, installed, launched, or kept alive on the user's phone. No current phone-side host handshake or repository-mirror status has been observed.
- The latest workflow run associated with checkpoint `f377013f5dd6f461900c8e679fe4db186288c260` (#1232) was cancelled. Do not claim the latest checkpoint has green CI. Earlier successful CI runs do not prove this exact source checkpoint or phone runtime is verified.

**Readiness classification:** source implementation present; shared module wiring present; authenticated loopback host source present; repository source-intelligence path present; Android provider bridge NOT ATTACHED; host auto-launch/supervision/reconnect unverified; on-device host readiness unverified; full persistent cross-provider session execution not ready.

## 5. Next work, in order

1. Keep canonical `main` as the only write target. Do not merge PR #4 wholesale or create a branch.
2. Continue only the user-supplied external-source reconciliation that materially informs current Ghost Tap. Do not resurrect MUSE/legacy VirtualESP32 work.
3. Complete the Termux host/Android bridge contract: authenticated version negotiation, provider descriptors, typed invocation/results/evidence, request correlation/idempotency, cancellation, session open/status/close/events, heartbeat, and reconnect/recovery.
4. Make Termux RUN_COMMAND authorization the explicit host-launch/supervision path; verify the actual host process and handshake before reporting READY. Do not change phone settings until the user explicitly proceeds.
5. Resolve the duplicate VNIC/memory ownership so Termux is the authoritative hosted runtime and Android is a first-class provider/control participant.
6. Test real multi-provider pathways and persistent sessions, then build/test the exact main SHA and record phone validation separately from CI.
7. Keep the source ledger and engineering state synchronized with each verified checkpoint.

**Delivery truth:** committing this document to `main` makes the reference available to the repository and to the host's repository-intelligence sync when that host next runs. It does not mean the currently unattached Termux process or the user's phone has already received it.
