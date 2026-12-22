# Virtual ESP32 for Android

A standalone native Android app that hosts an ESP32-compatible virtual device runtime. It includes an Android BLE peripheral implementing a subset of Espressif's provisioning protocol, plus a Classic ESP32 Xtensa guest backend using Espressif QEMU. The guest backend is packaged from a pinned ARM64 native library and runs a bundled MicroPython firmware image. It remains independent of Levoit and the Ghost Tap main APK. No third-party Android app dependencies are used at runtime. The supplied Espressif source archive and its Apache 2.0 license are included under `protocol/espressif-2.2.3/` as protocol references.

## Espressif reference reverse-map

The supplied ZIP and TAR.GZ were fully extracted and compared: each contains the same 203 files with identical relative paths and file hashes. Both supplied APKs were also checked as ZIP/APK files, including their manifest and `classes.dex`. The client app source imports Espressif provisioning library 2.2.3; the source archive also includes that library's Java and `.proto` sources. The important opposite-side behavior is:

| Client path | Device protocol | Implemented here |
|---|---|---|
| Discovery | BLE scan results contain a `PROV_` local name and primary service UUID | Connectable BLE advertisement, `PROV_PHONE32`, advertised primary UUID `7ab1ffff-6b3d-4f60-9e2f-13572468f00d` |
| Endpoint map | Each GATT characteristic has a User Description (`0x2901`) containing the endpoint name; client writes then reads the same characteristic | Device-side GATT server exposes names and response reads. UUID suffixes: session FF51, config FF52, version FF53, scan FF54, control FF55 |
| Version | Client writes to `proto-ver`, then reads UTF-8 JSON `prov.ver`, `prov.sec_ver`, `prov.sec_patch_ver`, and `prov.cap` | Returns v1.1, Security 0, and truthful `no_pop`; includes `wifi_scan` only after Android location permission |
| Session | `Session.init()` sends a Security 0 `SessionData.sec0.sc` command, then expects `SessionData.sec0.sr` with success | Security 0 handshake implemented from `session.proto` and `sec0.proto`; data is plaintext and unauthenticated |
| Wi-Fi scan | Protobuf command enum 0 + `cmd_scan_wifi_start` (field 10), status enum 2, paged results enum 4, four AP entries per page in this client | Uses Android `WifiManager` via `AndroidNetworkHal`. Returns actual OS scan observations/cached results, with SSID, channel, RSSI, BSSID and auth mode. Fresh scan timing is controlled/throttled by Android |
| Wi-Fi config | `NetworkConfigPayload`: get status enum 0; set config enum 2 (SSID field 1/passphrase field 2); apply enum 4 | Config writes persist in virtual NVS. Status is connected only when the host phone is currently on the same Wi-Fi SSID and config was applied; otherwise it truthfully reports disconnected |
| Control | `NetworkCtrlPayload`: reset Wi-Fi enum 1 and re-provision enum 3 | Reset clears virtual credentials/state; reprovision is acknowledged and logged |
| Custom data | Client sends opaque app-specific bytes to the named endpoint and reads response bytes | `custom-data` echoes raw bytes and persists the last request in Base64 |
| Extra HAL endpoints | Not standard Espressif endpoints; discoverable through `0x2901` | `virtual-uart` UTF-8 append/`OK`; `virtual-gpio` JSON pin read/write; `virtual-flash` JSON NVS read/write/erase; `virtual-state` JSON state snapshot |

The Android project includes source protocol schemas, and the app uses a minimal protobuf wire-format codec for the implemented messages. The supplied source defines Security 1 as Curve25519 + AES-CTR, Security 2 as SRP6a + AES-GCM. Neither is implemented or advertised. Security 0 provides no confidentiality or authentication; the app warns that Wi-Fi credentials are sent in plaintext. Do not use it for sensitive networks.

## Android runtime and HAL

`VirtualDeviceService` exposes BLE through Android `BluetoothGattServer` and `BluetoothLeAdvertiser`. `AndroidNetworkHal` is the network adapter; `VirtualHal` owns persistent virtual device state. Virtual GPIO values do not drive electrical pins. UART is an internal terminal; physical USB-UART would require a later USB Host adapter. Timers/events are software-only. NVS and flash are app-private `SharedPreferences` JSON, not ESP flash geometry. State can be imported/exported as JSON using Android's Storage Access Framework. The UI reads live Android connectivity and persistent device values.

SoftAP/HTTP Protocomm, Thread provisioning, NFC, GPS, real SPI/I2C, ADC/DAC, ESP-NOW, raw ESP radio behavior, camera/mic integration, and GPIO voltage are not claimed. Android has BLE peripheral and local-only hotspot APIs, but LocalOnlyHotspot is a managed hotspot, not arbitrary ESP SoftAP behavior; a SoftAP HTTP transport has not been built here. The virtual device can use the phone's existing network only where host networking exposes it.

## Classic ESP32 firmware emulation status

The current Android app build configuration downloads the real ARM64
`libesp32_qemu_android.so` from the pinned Ghost Tap release and verifies
SHA-256 `6a1fde2ceea5d9c7c9802fea161824b40dbfb392266aae2a72d2708833694894`
before packaging. The library is not produced by the default CMake STUB
configuration. See `app/src/main/cpp/REBUILD.md` and
`native-sources/README.md` for the recovered native source, build recipe,
JNI symbol checks, and reproducibility record.

The native backend is Espressif QEMU's classic `esp32` machine
(`xtensa-softmmu`) with the Xtensa CPU, flash, eFuse, UART0 and selected
peripherals. Android uses the TCI interpreter rather than the JIT. The
bundled 4 MiB MicroPython v1.28.0 merged flash image is supplied as the
default guest firmware. This is actual Xtensa instruction execution when
the QEMU guest starts; it is not a GPIO-only mock.

**Important verification boundary:** repository build configuration and
native-source records establish that a real QEMU library was built and
pinned for packaging. They do not, by themselves, prove that the current
APK successfully boots the bundled image on a particular phone. Confirm
native library load, QEMU session state, guest boot output over UART, and
MicroPython REPL execution on-device before calling the complete path
validated.

The classic QEMU machine does not model ESP32 Wi-Fi or Bluetooth, and its
stock GPIO matrix/IOMUX coverage is limited. The Android BLE provisioning
peripheral is a separate host-side implementation; it is not driven by
guest ESP-IDF BLE code. See `EMULATOR_PORT.md` for the bridge boundaries.

## Python / MicroPython

Python is supplied as MicroPython v1.28.0 firmware running inside the
emulated Classic ESP32 guest. It is not a separate CPython interpreter
embedded in the Android process. The meaningful conformance test is to
boot the image under QEMU, exchange bytes through guest UART0, enter a
small Python expression/script at the MicroPython REPL, and verify the
exact returned bytes and persistent guest state.

## Three-stack interpretation

The exact byte-level acceptance vectors and on-device evidence checklist are in [`THREE-STACK-CONFORMANCE.md`](THREE-STACK-CONFORMANCE.md).

These are three distinct layers, not three interchangeable wire protocols:

- **Espressif provisioning:** BLE GATT discovery/endpoints and protobuf
  messages between a phone provisioning client and the virtual device.
- **Xtensa:** the ESP32 CPU instruction set and firmware execution inside
  the QEMU guest.
- **Python:** MicroPython language/runtime executing as guest firmware on
  that Xtensa CPU.

A complete end-to-end demonstration connects these layers without
pretending unsupported guest peripherals exist.
## Build

The project has a Gradle wrapper pinned to Gradle 8.9 and Android Gradle Plugin 8.7.3. With JDK 17 and Android SDK platform/build-tools 35 installed, build with `./gradlew :app:assembleDebug`; output is `app/build/outputs/apk/debug/app-debug.apk`. BLE peripheral support depends on the phone/controller and Android permissions. The current environment has no installed Gradle, no `javac`, no Android SDK, no `adb`, and no connected phone. The Gradle wrapper could not download Gradle because outbound socket access is denied, so compile/install and physical-device tests remain unrun. No APK is included because none could be produced honestly.

## Test results

| Capability/test | Result | Evidence |
|---|---|---|
| All supplied source and APK files inspected | PASS | ZIP/TAR trees and hashes match; both APK containers inspected |
| BLE advertisement/GATT server/device endpoint source | PASS (source checks) | `tests/check_project.py`; live RF discovery not available here |
| Security 0 session + Wi-Fi config/scan protobuf schemas mapped | PASS | Included source `.proto` schemas and Espressif client `Session`, `BLETransport`, `MessengeHelper`, `ESPDevice` paths |
| Protocol message wire vectors | PASS | `python3 tests/proto_vectors.py` checks copied schema field numbers and deterministic Security 0/config message bytes |
| App project static checks | PASS | `python3 tests/check_project.py` |
| Synthetic merged-image layout vector | PASS | `python3 tests/firmware_image_layout.py` validates expected ESP-IDF bootloader/table/app offsets and `AA 50` partition magic; this tests the format assumption, not Java execution |
| Image importer / loopback UART / JNI boundary | PASS (source checks); native library pinned for packaging | `FirmwareImageManager`, `EmulatorUartBridge`, `ClassicEsp32QemuBackend`; see `app/build.gradle` and `native-sources/README.md` |
| Android compile / APK | NOT RUN | No installed Gradle, `javac`, or Android SDK; wrapper download blocked by outbound socket restriction |
| Second Android phone discovery, connect and exchange | NOT RUN | Requires APK install and phone BLE peripheral hardware; neither available |
| Espressif app Security 0 session | NOT RUN | Device-side handlers exist in source, but runtime build/device test unavailable |
| Provisioning config/reconnect persistence | NOT RUN | Code stores config; live client/storage test requires Android build/device |
| Security 1/2, SoftAP, Thread | FAIL / unsupported | Not advertised; no corresponding server implementation |
| Physical GPIO / guest GPIO matrix, Wi-Fi, BLE from firmware | FAIL / unsupported | Android has no general electrical GPIO; classic Espressif QEMU matrix omits GPIO matrix, Wi-Fi and Bluetooth |
| Arbitrary ESP32 firmware execution | IMPLEMENTED BACKEND; phone boot not yet verified here | Real QEMU ARM64 library is pinned for packaging; require on-device session, UART boot, and REPL evidence |

## What works now

- Existing Android-hosted BLE GATT provisioning runtime and Security 0 handlers remain in the project.
- Android app-private virtual state, NVS, GPIO values, UART terminal, timer/event logs, and JSON import/export remain separate from ESP hardware.
- A merged flash image can be imported and screened for a supported flash size, bootloader image header, default partition table, and app image header.
- UART bridge sockets and terminal-to-guest transmit plumbing are implemented; the pinned native QEMU library is included by the Gradle asset-preparation task.
- The project has an explicit `ClassicEsp32QemuBackend` JNI boundary and refuses to report a firmware guest running until a native QEMU machine starts successfully.
- The build downloads the ARM64 QEMU library from a pinned release and verifies its SHA-256 before packaging; the bundled MicroPython image is also checked for its merged 4 MiB flash layout.
- No APK was built and no live Android device/client tests ran in this environment.


## Ghost Tap embedded ESP32-C6 runtime

Ghost Tap now builds the ESP32sim ARM64 runtime, C6 ROM and bundled firmware directly into the Ghost Tap APK. The C6 execution service starts automatically when Ghost Tap launches; the standalone VirtualESP32 package remains available for the existing Classic ESP32/QEMU companion workflow. C6 firmware, multi-node simulation, GPIO, console and radio statistics are handled by the embedded runtime without requiring this companion package.


Ghost Tap's VNIC now exposes the embedded ESP32-C6 runtime for network creation, node configuration, firmware loading, GPIO input, simulated execution and console reads. These are local simulator operations and do not require the separate companion package.
