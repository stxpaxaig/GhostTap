# Three-stack binary conformance plan

This document defines what “binary-for-binary” means for the three distinct
VirtualESP32 layers and what evidence is needed before claiming parity.

## 1. Espressif provisioning wire protocol

**Boundary:** a real Espressif provisioning client on one phone talks over BLE
GATT to VirtualESP32 on the other phone.

Current source implementation exposes the Espressif-style service and endpoint
map, User Description descriptors, protocol-version JSON, Security-0 session
handshake, and protobuf handlers for Wi-Fi scan/config/control. The advertised
security version is 0. Security 1 (Curve25519/AES-CTR) and Security 2
(SRP6a/AES-GCM) are not implemented and must not be advertised as supported.

Binary conformance means:
- Capture the exact client write bytes and device response bytes for each
  endpoint; retain raw hex, direction, endpoint UUID, offset, and timing.
- Compare protobuf field numbers, wire types, enum values, nested messages,
  and response status against the included Espressif 2.2.3 schemas.
- Test fragmentation/offset reads, notification behavior, reconnect, malformed
  frames, and credential redaction.
- Compare the same transaction with an Espressif-compatible physical device
  or reference implementation. A source-level vector test is not a live BLE
  interoperability test.

**Do not send real Wi-Fi passwords during Security-0 testing.** Security 0 is
plaintext and unauthenticated. Use a disposable test SSID/password.

## 2. Xtensa / Classic ESP32 machine execution

**Boundary:** a merged ESP-IDF flash image is loaded into Espressif QEMU's
classic `esp32` machine, and the guest's Xtensa instructions execute under
the TCI interpreter.

Binary conformance means:
- Preserve the original firmware image and record SHA-256, size, flash size,
  partition table, bootloader/app offsets, and eFuse input (if any).
- Confirm the native ARM64 library loads and exposes all seven JNI symbols:
  `nativeStart`, `nativeReset`, `nativeStop`, `nativeGetLastError`,
  `nativeGetGpio2`, `nativeSetGpio4`, `nativeGetSessionState`.
- Start the guest and require native session state RUNNING, not an Android
  UI flag. Capture UART0 boot output and a clean reset/stop cycle.
- Run deterministic guest test firmware that toggles a supported emulated
  GPIO output and reads an injected input. Compare UART bytes and pin states
  against the expected vectors.
- Do not infer Wi-Fi, BLE, full GPIO matrix/IOMUX, RF, ADC/DAC, or electrical
  behavior from the QEMU machine. Those peripherals are outside the currently
  documented classic-machine model.

The pinned native library currently referenced by the build is
`ghosttap-v2-191/libesp32_qemu_android.so`, SHA-256
`6a1fde2ceea5d9c7c9802fea161824b40dbfb392266aae2a72d2708833694894`.
The build downloads and verifies it before packaging. This does not prove
that a particular phone has booted a guest successfully.

## 3. Python / MicroPython guest runtime

**Boundary:** MicroPython v1.28.0 is the firmware image booted by the Xtensa
guest. It is not CPython embedded in the Android app.

Binary/runtime conformance means:
- Verify the bundled 4 MiB merged image SHA-256
  `7adfc0b15179a8d242ac856bce15516472f046df67c61c836a70bdb3311abaec`.
- Boot that exact image under the QEMU guest and capture the startup banner
  through UART0.
- Send a deterministic REPL script over guest UART, including arithmetic,
  bytes/hex conversion, and a state mutation/readback. Capture exact input
  and output bytes, including CR/LF and prompt behavior.
- Reset the guest and determine which state persists (flash/NVS) versus
  volatile RAM. Repeat after a cold stop/start.
- Test Python standard-library modules individually; availability in
  MicroPython must not be inferred from CPython compatibility.

## Cross-layer acceptance sequence

1. Espressif BLE client discovers the device and reads version/capabilities.
2. Security-0 session and a disposable provisioning transaction complete.
3. QEMU starts the pinned merged firmware and reports a live native session.
4. UART0 returns the firmware boot banner.
5. A MicroPython REPL command executes on the guest and returns the exact
   expected output.
6. A UART/GPIO interaction reaches the emulated guest peripheral and is
   observed on the host bridge.
7. Stop/reset/reconnect leaves no stale “connected” or “running” state.

## Evidence bundle to retain

For each run save: APK version/hash, phone Android version and ABI, native
library SHA-256, firmware SHA-256, QEMU session-state transitions, BLE HCI
snoop or client transaction log, raw protobuf hex vectors, UART RX/TX hex,
GPIO input/output trace, timestamps, and pass/fail per step.

Never mark a layer PASS based only on its screen label, source code, firmware
import, or a successful APK build. Record source checks, host vectors, CI
builds, and physical-phone runtime tests as separate evidence classes.
