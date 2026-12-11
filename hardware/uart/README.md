# GhostTap USB-UART adapter — source and manufacturing status

This directory tracks the hardware design lineage for GhostTap's USB-UART/target-reset adapter. The source archives remain in the user's ChatGPT Library; hashes below identify the exact reviewed artifacts.

## Intended board

- 60 × 40 mm, 2-layer USB-C to UART bridge.
- USB-C receptacle: GCT USB4105-GF-A.
- USB-UART bridge: Silicon Labs CP2102N-A02-GQFN24.
- USB ESD protection: USBLC6-2SC6 / TPD2E2U06DCKR depending on archive revision.
- Target header J2, from the final-project netlist:
  1. UART_TX
  2. UART_RX
  3. GND
  4. TARGET_BOOT
  5. TARGET_EN
- RTS/DTR drive NPN stages for target BOOT/EN control.
- The final-project netlist explicitly does **not** supply target power through J2. Do not assume the board powers the target.

## Source archive lineage

| Archive | SHA-256 | Finding |
|---|---|---|
| `ghosttap-uart-final-project.zip` | `e558271e1a02059dfc092ed38863eeea4d2a4b0c16c4d12f4d21e896f9122da1` | KiCad schematic/PCB/project and netlist. README claims 0 shorts and 0 unrouted; the included J1 notes still contain an older 9-short warning, so rerun DRC on the actual project. |
| `ghosttap-uart-editable-kicad(1).zip` | `2d7bdec367e6fdc4f37ed43be7bc5156fe0fea4b353c00ee33b6def1f670456e` | Earlier editable PCB revision. Its DRC_SHORTS.txt reports 20 shorts and explicitly says DO NOT MANUFACTURE. |
| `ghosttap-uart-manufacturing-final.zip` | `ecc8152e55e2e8c33d41e66cd58fcdc08a66bce52f66989601f0034233d3a6a9` | Gerber/drill/BOM/PnP candidate. Its BOM lists R13 as 0 Ω, while the final-project netlist lists R13 as 1 kΩ; exact revision match is not established. |

## Release gate

**No manufacturing release is currently certified.** Before ordering:

1. Open the final-project KiCad project in the intended KiCad version.
2. Refill copper zones and run the full DRC; archive the actual DRC report.
3. Regenerate Gerbers, drill files, BOM and PnP from that exact PCB revision.
4. Verify the USB-C CC1/CC2, DP/DM routing, bridge pinout, BOOT/EN polarity and target-header pin order against the schematic and datasheets.
5. Confirm the board never feeds target VBUS/3V3 unless a future revision explicitly adds a controlled power path.
6. Give the manufacturing bundle a revision and SHA-256, and keep the KiCad project and Gerbers from the same revision.

GhostTap's Android USB host/UART implementation can use a compatible USB-UART adapter once Android grants USB host permission. The PCB itself is not required to run the app.
