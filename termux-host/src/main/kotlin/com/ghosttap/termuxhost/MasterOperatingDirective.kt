package com.ghosttap.termuxhost

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/**
 * Loads the operator-authored master directive before the VNIC host starts.
 * The pinned digest prevents a stale, partial, or different local file from
 * being silently treated as the installed master directive.
 */
data class MasterOperatingDirective private constructor(
    val path: String,
    val sha256: String,
    val text: String
) {
    val state: String = "LOADED_AND_VALIDATED"
    val heading: String = "TERMUX MASTER OPERATING DIRECTIVE"

    fun statusJson() = org.json.JSONObject()
        .put("state", state)
        .put("path", path)
        .put("sha256", sha256)
        .put("heading", heading)
        .put("characters", text.length)
        .put("loadedBeforeHostStart", true)

    companion object {
        const val EXPECTED_SHA256 = "c4d9f2e126a250a02278536af91c5e66ba783efd8ac4848ff13c7e2a0ccf26ce"
        private const val REQUIRED_HEADING = "TERMUX MASTER OPERATING DIRECTIVE"

        fun load(home: Path): MasterOperatingDirective {
            val path = home.resolve(".ghosttap/MASTER-OPERATING-DIRECTIVE.txt")
            require(Files.isRegularFile(path) && Files.isReadable(path)) {
                "MASTER_DIRECTIVE_MISSING: expected readable file at $path"
            }
            val bytes = Files.readAllBytes(path)
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
            require(digest == EXPECTED_SHA256) {
                "MASTER_DIRECTIVE_FINGERPRINT_MISMATCH: expected $EXPECTED_SHA256 but found $digest"
            }
            val content = String(bytes, StandardCharsets.UTF_8)
            require(content.contains(REQUIRED_HEADING, ignoreCase = true)) {
                "MASTER_DIRECTIVE_INVALID: required heading is missing."
            }
            require(content.isNotBlank()) { "MASTER_DIRECTIVE_INVALID: file is empty." }
            return MasterOperatingDirective(path.toString(), digest, content)
        }
    }
}
