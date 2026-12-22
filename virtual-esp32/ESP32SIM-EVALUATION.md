# esp32sim evaluation for VirtualESP32

Reference: https://github.com/mikroverk/esp32sim
Evaluated against its README, `docs/esp32.md`,
`docs/getting-started.md`, and `docs/hardware-testing.md` on 2026-12-01.

## Decision

**Treat esp32sim as the strongest candidate for the next-generation guest engine,
not as a drop-in protocol library.** It is an MIT-licensed Rust emulator that
executes unmodified ESP32 firmware through the mask ROM, second-stage
bootloader, FreeRTOS, and application. This is materially closer to
binary-for-binary device emulation than a command/protocol mock.

Do not replace the existing VirtualESP32 implementation until an Android
ARM64 build and a Levoit-relevant firmware acceptance test have passed.
Keep the current QEMU guest path available as a comparison/fallback during
evaluation.

## How it maps to the three requested layers

### 1. Espressif

esp32sim models the Espressif silicon/SoC behavior that Espressif firmware
uses; it is not itself the BLE provisioning protocol implementation. Its
classic ESP32 model documents Wi-Fi station behavior with virtual APs,
WPA2, DHCP, DNS, SNTP, and a host NAT relay, and a virtual BLE controller
through VHCI/HCI.

The Wi-Fi path can scan and associate with virtual access points, obtain a
lease, and make TCP/UDP connections through the host. It can emit network
frames to PCAP/live network panel. This is useful for observing firmware
network behavior and testing guest networking, but it is not over-the-air
802.11 RF, monitor mode, arbitrary nearby AP discovery, or a replacement
for a physical Wi-Fi adapter.

Classic BLE is documented as a virtual LE-only controller with one link,
MTU 23, and no pairing. This is not sufficient evidence of full BLE GATT,
pairing, or Levoit OTA compatibility. Keep the existing Espressif BLE
provisioning peripheral as a separate host-side component unless/until a
real guest controller path is demonstrated.

### 2. Xtensa

The repository implements the classic ESP32 dual-core Xtensa LX6 and
ESP32-S3 dual-core LX7. The classic ESP32 model is marked early, while S3
is mature. The classic model documents real mask-ROM boot, bootloader,
application execution, memory, flash/MMU, eFuse, UARTs, GPIO/IO_MUX,
interrupt routing, timers, SPI, I2C, LEDC, PCNT, MCPWM, RMT, ADC/DAC,
I2S, Wi-Fi and other peripherals with explicitly stated fidelity limits.

This is instruction-level emulation of guest firmware, not a translation
of a handful of commands. Its classic ESP32 model reports ECO3 / silicon
revision 3.0 and does not model double-precision arithmetic. Those assumptions
must be checked against the target ESP32-SOLO-1C board's silicon revision,
ROM, flash size, eFuses, and single-core configuration before using it as a
Levoit-equivalent machine.

The project reports hardware comparison for S3 and console comparison for
C3/C6. The cited hardware-testing page does not report an equivalent
physical classic-ESP32 lock-step result. Classic ESP32 therefore remains
early and requires its own hardware differential test.

### 3. Python

Python is not a separate host-side emulator layer in esp32sim. The project
runs an official MicroPython ESP32 firmware image as guest code on the
emulated Xtensa machine. Its README identifies a MicroPython v1.29.0
T-Display demo. That means Python bytecode/runtime behavior is provided by
real MicroPython firmware running on the emulated CPU, not by a fake
Python command handler.

For our current VirtualESP32 MicroPython v1.28.0 image, compare image
hashes, target board/port, ESP-IDF base, partition layout, flash size,
PSRAM and native modules. Do not silently replace the existing image with
the v1.29.0 demo image.

## Android integration implications

esp32sim is a Rust workspace, not a prebuilt Android SDK library. A practical
integration requires:
- Build the required Rust crates for `aarch64-linux-android` with the Android
  NDK toolchain and link a JNI/C ABI wrapper.
- Provide the exact ESP ROM ELF assets separately; the upstream README says
  mask ROMs are downloaded from Espressif and are not committed.
- Adapt host networking: Android app socket/NAT permissions and lifecycle,
  PCAP export, and a safe virtual-AP configuration interface.
- Expose guest UART, GPIO, timers, flash/NVS, Wi-Fi frame capture, and BLE
  controller state through a stable bridge API to the existing VirtualESP32
  UI and Ghost Tap command router.
- Check runtime performance and memory on the user's Android ABI/device.
- Preserve upstream MIT license and notices; keep all third-party firmware,
  ROM and demo asset licenses separate.

A CLI or WebAssembly build is not an Android-native integration. Do not claim
Android support until the NDK build, JNI load, guest boot, UART and peripheral
tests pass on a phone.

## Recommended acceptance order

1. Build and run upstream classic ESP32 hello-world fixture on a desktop;
   record ROM, bootloader, partition table, app hashes and complete UART log.
2. Build same sources for Android ARM64; prove JNI load and guest boot.
3. Run an unmodified MicroPython ESP32 image and verify REPL input/output
   over guest UART, including state mutation/readback.
4. Test GPIO/UART/SPI/I2C/timers against deterministic guest fixtures.
5. Test virtual Wi-Fi scan, association, DHCP, DNS, TCP/HTTPS and PCAP
   capture with a disposable virtual AP.
6. Test virtual BLE controller behavior independently; do not infer GATT
   pairing or provisioning from controller startup.
7. Only then compare the classic model with the exact Levoit board revision,
   ROM, flash and firmware. Treat mismatches as explicit model gaps.

## What it does not provide

- It does not recreate physical RF, antenna, analog behavior, or electrical
  measurements.
- Virtual Wi-Fi networks are configured APs, not passive discovery of all
  nearby physical networks.
- The classic ESP32 model is early and not proven against the Levoit board.
- The virtual BLE controller's documented constraints do not establish
  Levoit-compatible BLE provisioning or OTA.
- It does not itself implement the Espressif provisioning Security 0/1/2
  app-level protocol.

## Upstream

- Repository: https://github.com/mikroverk/esp32sim
- Classic ESP32 model: https://github.com/mikroverk/esp32sim/blob/main/docs/esp32.md
- Architecture: https://github.com/mikroverk/esp32sim/blob/main/docs/architecture.md
- Peripheral fidelity: https://github.com/mikroverk/esp32sim/blob/main/docs/peripherals.md
- Hardware testing: https://github.com/mikroverk/esp32sim/blob/main/docs/hardware-testing.md
- License: MIT
