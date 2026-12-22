package com.ghosttap.core

/**
 * Interprets the explicit process status emitted by GhostTapShizukuUserService.
 * A returned string is not proof of command success: non-zero exits and timeouts
 * must remain failures all the way through the shared operation engine.
 */
data class ShizukuCommandResult(
    val ok: Boolean,
    val exitCode: Int?,
    val summary: String
)

fun parseShizukuCommandResult(output: String): ShizukuCommandResult {
    val text = output.trim()
    if (text.startsWith("Timed out after ")) {
        return ShizukuCommandResult(false, null, "The Shizuku diagnostic timed out.")
    }

    val exitCode = Regex("^(?:Exit code: |Command exited with code |(?:SUCCESS|FAILED) \\(exit )(-?\\d+)")
        .find(text)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()

    if (exitCode == null) {
        return ShizukuCommandResult(
            false,
            null,
            if (text.isBlank()) "Shizuku returned no execution status."
            else "Shizuku returned output without a verifiable process exit code."
        )
    }

    return if (exitCode == 0) {
        ShizukuCommandResult(true, 0, "Shizuku command completed.")
    } else {
        ShizukuCommandResult(false, exitCode, "The Shizuku command exited with code $exitCode.")
    }
}
