# Shizuku / Sui Integration

Implementation status: native Shizuku/Sui adapter and ten fixed read-only operations are on `main`. GitHub Actions run 722 (commit `bf932158b05f8247b3b770c0a5428285304e8482`) passed the Android APK build and JVM unit tests. Physical-phone runtime validation is still pending.

## What was used as a reference

- OmniShizuku: https://github.com/krishna3163/OmniShizuku
  - Reviewed its Shizuku Connectors documentation, ADB start state-machine notes, and PorterShell UserService wrapper.
  - OmniShizuku is GPL-3.0. Ghost Tap does **not** copy or vendor its source files. Its implementation patterns informed the integration review only.
- Official Shizuku API: https://github.com/RikkaApps/Shizuku-API
  - Public API dependency: `dev.rikka.shizuku:api:13.1.5`
  - Official provider dependency: `dev.rikka.shizuku:provider:13.1.5`
  - Shizuku-API is MIT licensed; retain its license notice as required by the dependency's distribution.
  - Official developer guide: https://github.com/RikkaApps/Shizuku-API/blob/master/README.md

## Ghost Tap implementation

- `ShizukuClient.kt`: binder detection, permission checks, identity reporting, UserService binding and teardown.
- `IShizukuShellService.aidl` + `GhostTapShizukuUserService.kt`: a dedicated Shizuku UserService. It accepts only fixed diagnostic IDs; it does not accept arbitrary shell text.
- `ShizukuViewModel.kt` + `ShizukuScreen.kt`: connection, explicit permission request, service status and read-only diagnostics.
- `ShizukuEngine.kt`: supplies the human-readable titles for the ten Shizuku diagnostic operations in the engine workspace.
- `OperationSeeds.registerShizukuOperations()` registers the ten operations; `OperationRegistry.publishToCapabilityRegistry()` exposes them to the same shared capability engine as Termux, NFC/EMV, BLE, USB/UART, network and visual operations.
- `ShizukuCommandResult.kt`: interprets the UserService process result. Only exit code 0 is success; non-zero exits, timeouts and unstructured output are failures.

## Current allowlist

| ID | Operation | Impact |
|---|---|---|
| `identity` | Read UID and execution identity | Read-only |
| `device` | Read manufacturer, model and Android version properties | Read-only |
| `third_party_apps` | List user-installed package names | Read-only |
| `battery` | Read battery service state | Read-only |
| `wifi_state` | Read Wi-Fi service status | Read-only |\n| `processes` | Read the process table | Read-only |\n| `storage` | Read /data and shared-storage usage | Read-only |\n| `memory` | Read kernel memory information | Read-only |\n| `network_interfaces` | Read network interface addresses | Read-only |\n| `app_permissions` | List package permission declarations | Read-only |

Commands are fixed argument arrays; user-supplied strings are never interpreted as shell syntax. Each process has an eight-second timeout and output cap. A command is reported successful only when the UserService reports exit code 0; timeout, non-zero exit and unstructured status are surfaced as failures. No package installation, permission changes, app-data access, security-setting changes, credential extraction, or arbitrary command execution is included.

## Runtime and privilege boundaries

- Shizuku must be started separately by the user (wireless debugging/ADB or root).
- Ghost Tap must receive Shizuku permission explicitly.
- A wireless-ADB Shizuku session normally runs as Android shell (UID 2000), not root. Sui or root-backed Shizuku may run as UID 0.
- Shell privileges vary by Android release and OEM. Shizuku does not grant universal access to private app data or every system API.
- Termux remains a separate backend. USB/UART and ESP32 remain separate physical/simulation backends.
- A successful Android build is not evidence of on-device Shizuku operation. The UserService bind and each diagnostic require a real-device test before being marked verified.

## Deferred work

Do not port OmniShizuku's experimental privilege-escalation connector or LPE activator flow. Do not import its GPL-3.0 implementation into Ghost Tap without an explicit licensing decision. Broader system operations should be added one at a time, with a fixed allowlist, clear impact classification, user authorization, and tests.
