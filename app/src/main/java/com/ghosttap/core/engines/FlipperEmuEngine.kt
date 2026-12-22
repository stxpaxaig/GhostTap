package com.ghosttap.core.engines

/**
 * Adapter for Kara Zajac's FlipperZeroEmu, hosted by Termux in a Debian
 * PRoot container. All output from this adapter is virtual-device evidence:
 * it must never be merged into physical radio/device observations.
 */
object FlipperEmuEngine {
    const val UPSTREAM_REPOSITORY = "https://github.com/KaraZajac/FlipperZeroEmu.git"
    const val UPSTREAM_COMMIT = "ea7f411b18ce411e2e4b1c1e3c572b8a38655185"
    const val UPSTREAM_LICENSE = "BSD-3-Clause"
    const val UNLEASHED_TAG = "unlshd-097"
    const val UNLEASHED_FIRMWARE_FILE = "flipper-z-f7-update-unlshd-097.tgz"
    const val UNLEASHED_FIRMWARE_SHA256 = "5886b5ecc4864d6cf3dbead923cf7a9c2d4e89dea0ae7133289a35ba9fc92967"
    const val UNLEASHED_FIRMWARE_URL =
        "https://github.com/DarkFlippers/unleashed-firmware/releases/download/unlshd-097/flipper-z-f7-update-unlshd-097.tgz"
    const val DEVICE_NAME = "GHOSTTAP"
    const val INSTALL_TIMEOUT_MS = 2_700_000L
    const val FIRMWARE_TIMEOUT_MS = 120_000L
    const val COMMAND_TIMEOUT_MS = 90_000L
    const val FIRMWARE_PATH_IN_CONTAINER = "/root/FlipperFirmware/flipper-z-f7-update-unlshd-097.tgz"

    private val supportedCommands = setOf(
        "run", "flash", "sd", "stop", "ble", "snapshot", "gui", "status",
        "usb", "battery", "sound", "gpio", "uart", "i2c", "spi", "expansion",
        "ir", "subghz", "rfid", "nfc", "ibutton", "cli", "app", "ls", "push",
        "pull", "log", "coverage", "fuzz", "wait", "shot", "record", "press",
        "info", "reset", "pause", "continue", "enclave"
    )

    /**
     * Idempotent Termux bootstrap: install PRoot-Distro and Debian, check out
     * the reviewed source commit, build QEMU 11.1.3 headless with the upstream
     * SHA-256 check, and expose the emulator through Termux PATH.
     */
    fun provisioningCommand(): String = """
        set -euo pipefail
        command -v pkg >/dev/null 2>&1 || { echo "This installer must run in Termux."; exit 2; }
        pkg update -y
        pkg install -y proot-distro git curl ca-certificates
        if ! proot-distro login debian -- true >/dev/null 2>&1; then
          proot-distro install debian
        fi
        proot-distro login debian -- /bin/sh -c '
          set -eu
          apt-get update
          DEBIAN_FRONTEND=noninteractive apt-get install -y \
            bash build-essential ninja-build pkg-config python3 python3-venv \
            python3-pip git curl ca-certificates xz-utils patch \
            libglib2.0-dev libpixman-1-dev libslirp-dev zlib1g-dev libfdt-dev \
            libcap-ng-dev libattr1-dev libgcrypt20-dev libgnutls28-dev \
            libusb-1.0-0-dev libaio-dev liburing-dev
          mkdir -p /opt/ghosttap
          if [ ! -d /opt/ghosttap/FlipperZeroEmu/.git ]; then
            git clone ${UPSTREAM_REPOSITORY} /opt/ghosttap/FlipperZeroEmu
          fi
          cd /opt/ghosttap/FlipperZeroEmu
          git fetch --depth 1 origin ${UPSTREAM_COMMIT}
          git checkout --detach ${UPSTREAM_COMMIT}
          sed -i "s/ui=(--enable-gtk)/ui=(--disable-gtk --disable-sdl --disable-vnc --disable-curses)/" scripts/setup_qemu.sh
          sed -i "s/ninja -C/ninja -j2 -C/g" scripts/setup_qemu.sh
          ./scripts/setup_qemu.sh
          ./flipperemu --help >/dev/null
          test -x build/qemu/qemu-system-arm
        '
        mkdir -p "${'$'}PREFIX/bin"
        cat > "${'$'}PREFIX/bin/flipperemu" <<'GHOSTTAP_FLIPPEREMU'
        #!/data/data/com.termux/files/usr/bin/bash
        login_opts=(--shared-home)
        if proot-distro login debian --help 2>&1 | grep -q -- '--no-kill-on-exit'; then
          login_opts+=(--no-kill-on-exit)
        fi
        exec proot-distro login debian "${'$'}{login_opts[@]}" -- /bin/sh -c 'cd /opt/ghosttap/FlipperZeroEmu && exec ./flipperemu "${'$'}@"' sh "${'$'}@"
        GHOSTTAP_FLIPPEREMU
        cat > "${'$'}PREFIX/bin/qemu-system-arm" <<'GHOSTTAP_QEMU'
        #!/data/data/com.termux/files/usr/bin/bash
        exec proot-distro login debian --shared-home -- /bin/sh -c 'exec /opt/ghosttap/FlipperZeroEmu/build/qemu/qemu-system-arm "${'$'}@"' sh "${'$'}@"
        GHOSTTAP_QEMU
        chmod +x "${'$'}PREFIX/bin/flipperemu" "${'$'}PREFIX/bin/qemu-system-arm"
        flipperemu --help >/dev/null
        qemu-system-arm --version
        echo "GHOSTTAP_FLIPPEREMU_READY: headless QEMU and pinned FlipperZeroEmu are installed."
    """.trimIndent()

    /** Downloads the pinned Unleashed update package and verifies its SHA-256. */
    fun downloadUnleashedFirmwareCommand(): String = """
        set -euo pipefail
        mkdir -p "${'$'}HOME/FlipperFirmware"
        target="${'$'}HOME/FlipperFirmware/${UNLEASHED_FIRMWARE_FILE}"
        temporary="${'$'}target.part"
        curl -fL --retry 3 --connect-timeout 20 -o "${'$'}temporary" "${UNLEASHED_FIRMWARE_URL}"
        echo "${UNLEASHED_FIRMWARE_SHA256}  ${'$'}temporary" | sha256sum -c -
        mv -f "${'$'}temporary" "${'$'}target"
        echo "UNLEASHED_FIRMWARE_READY: ${UNLEASHED_TAG} SHA-256 ${UNLEASHED_FIRMWARE_SHA256}"
    """.trimIndent()

    fun readinessCommand(): String =
        "command -v flipperemu >/dev/null 2>&1 && flipperemu --help >/dev/null 2>&1 && echo FLIPPEREMU_READY"

    fun statusCommand(): String = "flipperemu -d '$DEVICE_NAME' status --json || true"
    fun infoCommand(): String = "flipperemu -d '$DEVICE_NAME' info"
    fun stopCommand(): String = "flipperemu -d '$DEVICE_NAME' stop"

    /** Boots the pinned Unleashed update package in the virtual Flipper, headless and detached. */
    fun bootUnleashedCommand(): String = buildCommand(
        listOf("run", "--headless", "--detach", "--name", DEVICE_NAME, "--firmware", FIRMWARE_PATH_IN_CONTAINER)
    )

    /** Parse CLI arguments without invoking a shell, then quote each argument independently. */
    fun buildUserCommand(rawArguments: String): String {
        val args = parseArguments(rawArguments)
            ?: throw IllegalArgumentException("The FlipperEmu arguments contain an unfinished quote or escape.")
        require(args.isNotEmpty()) { "Enter a FlipperEmu command, such as: status --json or gpio." }
        require(args.size <= 40) { "A FlipperEmu command may contain at most 40 arguments." }
        require(args.all { it.length <= 512 && it.none { ch -> ch == '\u0000' } }) {
            "A FlipperEmu argument is too long or contains a null character."
        }
        require(args.first() in supportedCommands) {
            "Unsupported FlipperEmu command '${args.first()}'."
        }
        return buildCommand(args)
    }

    fun buildCommand(arguments: List<String>): String {
        require(arguments.isNotEmpty())
        require(arguments.first() in supportedCommands)
        return "flipperemu -d " + shellQuote(DEVICE_NAME) + " " +
            arguments.joinToString(" ") { shellQuote(it) }
    }

    private fun parseArguments(raw: String): List<String>? {
        if (raw.length > 4_096 || raw.any { it == '\u0000' }) return null
        val result = mutableListOf<String>()
        val token = StringBuilder()
        var quote: Char? = null
        var escaped = false
        var started = false
        for (ch in raw) {
            if (escaped) {
                token.append(ch)
                escaped = false
                started = true
                continue
            }
            if (ch == '\\' && quote != '\'') {
                escaped = true
                started = true
                continue
            }
            if (quote != null) {
                if (ch == quote) quote = null else token.append(ch)
                started = true
                continue
            }
            if (ch == '\'' || ch == '"') {
                quote = ch
                started = true
            } else if (ch.isWhitespace()) {
                if (started) {
                    result += token.toString()
                    token.setLength(0)
                    started = false
                }
            } else {
                token.append(ch)
                started = true
            }
        }
        if (escaped || quote != null) return null
        if (started) result += token.toString()
        return result
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
