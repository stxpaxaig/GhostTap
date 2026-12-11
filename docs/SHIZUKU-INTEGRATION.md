# Shizuku / Sui Integration

Implementation status: native Shizuku/Sui adapter, 32 fixed inspections, typed package writes and an explicit authorized shell-command path are on `main`. GitHub Actions run 722 (commit `bf932158b05f8247b3b770c0a5428285304e8482`) passed the Android APK build and JVM unit tests. Physical-phone runtime validation is still pending.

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
- `IShizukuShellService.aidl` + `GhostTapShizukuUserService.kt`: a dedicated Shizuku UserService. It accepts fixed diagnostic IDs, typed package writes, and a shell command explicitly supplied by the user.
- `ShizukuViewModel.kt` + `ShizukuScreen.kt`: connection, automatic Android authorization prompt when Shizuku is already running, service status, diagnostics, typed writes and an explicit shell-command workspace.
- `ShizukuEngine.kt`: supplies the human-readable titles for the 32 inspections plus the authorized shell-command capability.
- `OperationSeeds.registerShizukuOperations()` registers the ten operations; `OperationRegistry.publishToCapabilityRegistry()` exposes them to the same shared capability engine as Termux, NFC/EMV, BLE, USB/UART, network and visual operations.
- `ShizukuCommandResult.kt`: interprets the UserService process result. Only exit code 0 is success; non-zero exits, timeouts and unstructured output are failures.

## Current allowlist

| ID | Operation | Impact |
|---|---|---|
| `identity` | Read UID and execution identity | Read-only |
| `device` | Read manufacturer, model and Android version properties | Read-only |
| `third_party_apps` | List user-installed package names | Read-only |
| `battery` | Read battery service state | Read-only |
| `wifi_state` | Read Wi-Fi service status | Read-only |
| `processes` | Read the process table | Read-only |
| `storage` | Read /data and shared-storage usage | Read-only |
| `memory` | Read kernel memory information | Read-only |
| `network_interfaces` | Read network interface addresses | Read-only |
| `app_permissions` | List package permission declarations | Read-only |
| `bluetooth_state` | Inspect Bluetooth service state | Read-only |
| `connectivity` | Inspect connectivity and network routing | Read-only |
| `wifi_detail` | Inspect detailed Wi-Fi service state | Read-only |
| `location` | Inspect location service state | Read-only |
| `sensors` | Inspect registered sensors and sensor service | Read-only |
| `usb` | Inspect USB host and device state | Read-only |
| `power` | Inspect power-management state | Read-only |
| `thermal` | Inspect thermal status | Read-only |
| `activity_services` | Inspect Android services | Read-only |
| `activity_processes` | Inspect Android activity processes | Read-only |
| `packages_all` | Inventory installed packages | Read-only |
| `package_features` | Inventory device hardware and software features | Read-only |
| `package_libraries` | Inventory shared system libraries | Read-only |
| `jobs` | Inspect scheduled system jobs | Read-only |
| `alarms` | Inspect scheduled alarms | Read-only |
| `notifications` | Inspect notification service state | Read-only |
| `device_idle` | Inspect Doze and device-idle state | Read-only |
| `netstats` | Inspect network statistics | Read-only |
| `mounts` | Inspect mounted filesystems | Read-only |
| `kernel` | Read kernel and OS information | Read-only |
| `properties` | Read Android system properties | Read-only |
| `selinux` | Check SELinux enforcement state | Read-only |

The 32 inspections remain fixed argument arrays with an eight-second timeout and output cap. Typed package actions remain separate operations. The new shell operation accepts the exact command the user supplies, executes it as `sh -c` under the identity Shizuku/Sui has already granted to Ghost Tap, enforces a 16,000-character input limit, a 30-second timeout and a 40,000-character output cap, and reports the real exit status. It does not bypass Shizuku authorization or elevate shell UID to root.

## Runtime and privilege boundaries

- Shizuku must be started separately by the user (wireless debugging/ADB or root).
- Ghost Tap must receive Shizuku permission explicitly.
- A wireless-ADB Shizuku session normally runs as Android shell (UID 2000), not root. Sui or root-backed Shizuku may run as UID 0.
- Shell privileges vary by Android release and OEM. Shizuku does not grant universal access to private app data or every system API.
- Termux remains a separate backend. USB/UART and ESP32 remain separate physical/simulation backends.
- A successful Android build is not evidence of on-device Shizuku operation. The UserService bind and each diagnostic require a real-device test before being marked verified.

## Expanded inspection surface

The service now exposes 32 fixed inspections spanning identity, packages, permissions, process/activity state, Bluetooth, Wi-Fi, connectivity, location, USB, sensors, power, thermal state, jobs, alarms, notifications, Doze, network statistics, filesystems, kernel and SELinux state. OEM and Android-version differences are expected: unsupported commands return their real non-zero exit status and are not reported as success. Output is capped at 40,000 characters and each command has an eight-second timeout.

## Execution boundary

The shell command is user-supplied and runs only after Shizuku/Sui is active and Android has granted Ghost Tap permission. A wireless-debugging session normally runs as Android shell UID 2000; root is available only when the installed Shizuku/Sui service itself is root-backed. Ghost Tap does not start Shizuku through an exploit, bypass the permission prompt, or claim that shell UID is root. Android/OEM restrictions and command exit status remain visible. Do not port OmniShizuku's experimental privilege-escalation connector or LPE activator flow, and do not import its GPL-3.0 implementation without an explicit licensing decision.
