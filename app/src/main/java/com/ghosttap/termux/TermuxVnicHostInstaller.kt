package com.ghosttap.termux

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.Base64
import kotlin.coroutines.resume

/**
 * Delivers the APK-bundled Termux VNIC distribution through Android's
 * Downloads provider, then starts it through the existing RUN_COMMAND path.
 * It never changes Android permissions or Termux settings.
 */
class TermuxVnicHostInstaller(
    private val context: Context,
    private val termux: TermuxClient
) {
    data class InstallResult(val ok: Boolean, val summary: String, val token: String = "")

    private val preferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "ghosttap-vnic-host",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    suspend fun installAndStart(): InstallResult {
        if (!termux.isInstalled()) return InstallResult(false, "Termux is not installed.")
        if (!termux.hasRunCommandPermission()) {
            return InstallResult(false, "Ghost Tap needs the existing Termux RUN_COMMAND permission before it can start the VNIC host.")
        }
        if (Build.VERSION.SDK_INT < 29) {
            return InstallResult(false, "Automatic host delivery requires Android's Downloads provider (Android 10 or newer).")
        }

        val archiveUri = withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/GhostTap")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            try {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
                } ?: throw IllegalStateException("Android could not open the Downloads destination.")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                uri
            } catch (e: Exception) {
                context.contentResolver.delete(uri, null, null)
                throw e
            }
        }.let { it } ?: return InstallResult(false, "Android could not stage the Termux host archive in Downloads.")

        val token = preferences.getString(KEY_TOKEN, null) ?: newToken().also {
            preferences.edit().putString(KEY_TOKEN, it).apply()
        }
        val command = """
            set -eu
            ARCHIVE="${'            [ -r "${'$'}ARCHIVE" ] || { echo "HOST_INSTALL_BLOCKED: Termux shared Downloads is not available. Run termux-setup-storage in Termux and allow access, then retry."; exit 21; }
            command -v java >/dev/null 2>&1 || { echo "HOST_JAVA_MISSING: Install OpenJDK 17 in Termux before starting the VNIC host."; exit 22; }
            mkdir -p "${'$'}ROOT"
            tar -xzf "${'$'}ARCHIVE" -C "${'$'}ROOT"
            chmod +x "${'$'}ROOT/bin/termux-host"
            PIDFILE="${'$'}HOME/.ghosttap/vnic-host.pid"
            if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'$'}PIDFILE")"
            else
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'$'}HOME/.ghosttap/vnic-state" "${'$'}ROOT/bin/termux-host" >> "${'$'}HOME/.ghosttap/vnic-host.log" 2>&1 < /dev/null &
              echo "$!" > "${'$'}PIDFILE"
              echo "HOST_START_REQUESTED pid=${'$'}!"
            fi
        """.trimIndent()

        val outcome = runCommand(command)
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank { outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host." } }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host distribution installed and launch requested. A live health response still needs to be verified.",
            token
        )
    }

    private suspend fun runCommand(command: String): TermuxClient.RunOutcome =
        suspendCancellableCoroutine { continuation ->
            termux.runShellCommand(command, timeoutMs = 45_000L) { outcome ->
                if (continuation.isActive) continuation.resume(outcome)
            }
        }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_PORT = 18765
        private const val ASSET_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val ARCHIVE_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val KEY_TOKEN = "host_token"
    }
}
}HOME/storage/downloads/GhostTap/$ARCHIVE_NAME"
            ROOT="${'$'}HOME/.ghosttap/vnic-host"
            [ -r "${'$'}ARCHIVE" ] || { echo "HOST_INSTALL_BLOCKED: Termux shared Downloads is not available. Run termux-setup-storage in Termux and allow access, then retry."; exit 21; }
            command -v java >/dev/null 2>&1 || { echo "HOST_JAVA_MISSING: Install OpenJDK 17 in Termux before starting the VNIC host."; exit 22; }
            mkdir -p "${'$'}ROOT"
            tar -xzf "${'$'}ARCHIVE" -C "${'$'}ROOT"
            chmod +x "${'$'}ROOT/bin/termux-host"
            PIDFILE="${'$'}HOME/.ghosttap/vnic-host.pid"
            if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'$'}PIDFILE")"
            else
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'$'}HOME/.ghosttap/vnic-state" "${'$'}ROOT/bin/termux-host" >> "${'$'}HOME/.ghosttap/vnic-host.log" 2>&1 < /dev/null &
              echo "$!" > "${'$'}PIDFILE"
              echo "HOST_START_REQUESTED pid=${'$'}!"
            fi
        """.trimIndent()

        val outcome = runCommand(command)
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank { outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host." } }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host distribution installed and launch requested. A live health response still needs to be verified.",
            token
        )
    }

    private suspend fun runCommand(command: String): TermuxClient.RunOutcome =
        suspendCancellableCoroutine { continuation ->
            termux.runShellCommand(command, timeoutMs = 45_000L) { outcome ->
                if (continuation.isActive) continuation.resume(outcome)
            }
        }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_PORT = 18765
        private const val ASSET_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val ARCHIVE_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val KEY_TOKEN = "host_token"
    }
}
}HOME/storage/downloads/GhostTap/${ARCHIVE_NAME}"
            ROOT="${'$'}HOME/.ghosttap/vnic-host"
            [ -r "${'$'}ARCHIVE" ] || { echo "HOST_INSTALL_BLOCKED: Termux shared Downloads is not available. Run termux-setup-storage in Termux and allow access, then retry."; exit 21; }
            command -v java >/dev/null 2>&1 || { echo "HOST_JAVA_MISSING: Install OpenJDK 17 in Termux before starting the VNIC host."; exit 22; }
            mkdir -p "${'$'}ROOT"
            tar -xzf "${'$'}ARCHIVE" -C "${'$'}ROOT"
            chmod +x "${'$'}ROOT/bin/termux-host"
            PIDFILE="${'$'}HOME/.ghosttap/vnic-host.pid"
            if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'$'}PIDFILE")"
            else
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'$'}HOME/.ghosttap/vnic-state" "${'$'}ROOT/bin/termux-host" >> "${'$'}HOME/.ghosttap/vnic-host.log" 2>&1 < /dev/null &
              echo "$!" > "${'$'}PIDFILE"
              echo "HOST_START_REQUESTED pid=${'$'}!"
            fi
        """.trimIndent()

        val outcome = runCommand(command)
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank { outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host." } }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host distribution installed and launch requested. A live health response still needs to be verified.",
            token
        )
    }

    private suspend fun runCommand(command: String): TermuxClient.RunOutcome =
        suspendCancellableCoroutine { continuation ->
            termux.runShellCommand(command, timeoutMs = 45_000L) { outcome ->
                if (continuation.isActive) continuation.resume(outcome)
            }
        }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_PORT = 18765
        private const val ASSET_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val ARCHIVE_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val KEY_TOKEN = "host_token"
    }
}
}HOME/storage/downloads/GhostTap/$ARCHIVE_NAME"
            ROOT="${'$'}HOME/.ghosttap/vnic-host"
            [ -r "${'$'}ARCHIVE" ] || { echo "HOST_INSTALL_BLOCKED: Termux shared Downloads is not available. Run termux-setup-storage in Termux and allow access, then retry."; exit 21; }
            command -v java >/dev/null 2>&1 || { echo "HOST_JAVA_MISSING: Install OpenJDK 17 in Termux before starting the VNIC host."; exit 22; }
            mkdir -p "${'$'}ROOT"
            tar -xzf "${'$'}ARCHIVE" -C "${'$'}ROOT"
            chmod +x "${'$'}ROOT/bin/termux-host"
            PIDFILE="${'$'}HOME/.ghosttap/vnic-host.pid"
            if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'$'}PIDFILE")"
            else
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'$'}HOME/.ghosttap/vnic-state" "${'$'}ROOT/bin/termux-host" >> "${'$'}HOME/.ghosttap/vnic-host.log" 2>&1 < /dev/null &
              echo "$!" > "${'$'}PIDFILE"
              echo "HOST_START_REQUESTED pid=${'$'}!"
            fi
        """.trimIndent()

        val outcome = runCommand(command)
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank { outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host." } }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host distribution installed and launch requested. A live health response still needs to be verified.",
            token
        )
    }

    private suspend fun runCommand(command: String): TermuxClient.RunOutcome =
        suspendCancellableCoroutine { continuation ->
            termux.runShellCommand(command, timeoutMs = 45_000L) { outcome ->
                if (continuation.isActive) continuation.resume(outcome)
            }
        }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_PORT = 18765
        private const val ASSET_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val ARCHIVE_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val KEY_TOKEN = "host_token"
    }
}
}HOME/storage/downloads/GhostTap/${ARCHIVE_NAME}"
            [ -r "${'$'}ARCHIVE" ] || { echo "HOST_INSTALL_BLOCKED: Termux shared Downloads is not available. Run termux-setup-storage in Termux and allow access, then retry."; exit 21; }
            command -v java >/dev/null 2>&1 || { echo "HOST_JAVA_MISSING: Install OpenJDK 17 in Termux before starting the VNIC host."; exit 22; }
            mkdir -p "${'$'}ROOT"
            tar -xzf "${'$'}ARCHIVE" -C "${'$'}ROOT"
            chmod +x "${'$'}ROOT/bin/termux-host"
            PIDFILE="${'$'}HOME/.ghosttap/vnic-host.pid"
            if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'$'}PIDFILE")"
            else
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'$'}HOME/.ghosttap/vnic-state" "${'$'}ROOT/bin/termux-host" >> "${'$'}HOME/.ghosttap/vnic-host.log" 2>&1 < /dev/null &
              echo "$!" > "${'$'}PIDFILE"
              echo "HOST_START_REQUESTED pid=${'$'}!"
            fi
        """.trimIndent()

        val outcome = runCommand(command)
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank { outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host." } }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host distribution installed and launch requested. A live health response still needs to be verified.",
            token
        )
    }

    private suspend fun runCommand(command: String): TermuxClient.RunOutcome =
        suspendCancellableCoroutine { continuation ->
            termux.runShellCommand(command, timeoutMs = 45_000L) { outcome ->
                if (continuation.isActive) continuation.resume(outcome)
            }
        }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_PORT = 18765
        private const val ASSET_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val ARCHIVE_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val KEY_TOKEN = "host_token"
    }
}
}HOME/storage/downloads/GhostTap/$ARCHIVE_NAME"
            ROOT="${'$'}HOME/.ghosttap/vnic-host"
            [ -r "${'$'}ARCHIVE" ] || { echo "HOST_INSTALL_BLOCKED: Termux shared Downloads is not available. Run termux-setup-storage in Termux and allow access, then retry."; exit 21; }
            command -v java >/dev/null 2>&1 || { echo "HOST_JAVA_MISSING: Install OpenJDK 17 in Termux before starting the VNIC host."; exit 22; }
            mkdir -p "${'$'}ROOT"
            tar -xzf "${'$'}ARCHIVE" -C "${'$'}ROOT"
            chmod +x "${'$'}ROOT/bin/termux-host"
            PIDFILE="${'$'}HOME/.ghosttap/vnic-host.pid"
            if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'$'}PIDFILE")"
            else
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'$'}HOME/.ghosttap/vnic-state" "${'$'}ROOT/bin/termux-host" >> "${'$'}HOME/.ghosttap/vnic-host.log" 2>&1 < /dev/null &
              echo "$!" > "${'$'}PIDFILE"
              echo "HOST_START_REQUESTED pid=${'$'}!"
            fi
        """.trimIndent()

        val outcome = runCommand(command)
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank { outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host." } }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host distribution installed and launch requested. A live health response still needs to be verified.",
            token
        )
    }

    private suspend fun runCommand(command: String): TermuxClient.RunOutcome =
        suspendCancellableCoroutine { continuation ->
            termux.runShellCommand(command, timeoutMs = 45_000L) { outcome ->
                if (continuation.isActive) continuation.resume(outcome)
            }
        }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_PORT = 18765
        private const val ASSET_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val ARCHIVE_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val KEY_TOKEN = "host_token"
    }
}
}HOME/storage/downloads/GhostTap/${ARCHIVE_NAME}"
            ROOT="${'$'}HOME/.ghosttap/vnic-host"
            [ -r "${'$'}ARCHIVE" ] || { echo "HOST_INSTALL_BLOCKED: Termux shared Downloads is not available. Run termux-setup-storage in Termux and allow access, then retry."; exit 21; }
            command -v java >/dev/null 2>&1 || { echo "HOST_JAVA_MISSING: Install OpenJDK 17 in Termux before starting the VNIC host."; exit 22; }
            mkdir -p "${'$'}ROOT"
            tar -xzf "${'$'}ARCHIVE" -C "${'$'}ROOT"
            chmod +x "${'$'}ROOT/bin/termux-host"
            PIDFILE="${'$'}HOME/.ghosttap/vnic-host.pid"
            if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'$'}PIDFILE")"
            else
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'$'}HOME/.ghosttap/vnic-state" "${'$'}ROOT/bin/termux-host" >> "${'$'}HOME/.ghosttap/vnic-host.log" 2>&1 < /dev/null &
              echo "$!" > "${'$'}PIDFILE"
              echo "HOST_START_REQUESTED pid=${'$'}!"
            fi
        """.trimIndent()

        val outcome = runCommand(command)
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank { outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host." } }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host distribution installed and launch requested. A live health response still needs to be verified.",
            token
        )
    }

    private suspend fun runCommand(command: String): TermuxClient.RunOutcome =
        suspendCancellableCoroutine { continuation ->
            termux.runShellCommand(command, timeoutMs = 45_000L) { outcome ->
                if (continuation.isActive) continuation.resume(outcome)
            }
        }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_PORT = 18765
        private const val ASSET_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val ARCHIVE_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val KEY_TOKEN = "host_token"
    }
}
}HOME/storage/downloads/GhostTap/$ARCHIVE_NAME"
            ROOT="${'$'}HOME/.ghosttap/vnic-host"
            [ -r "${'$'}ARCHIVE" ] || { echo "HOST_INSTALL_BLOCKED: Termux shared Downloads is not available. Run termux-setup-storage in Termux and allow access, then retry."; exit 21; }
            command -v java >/dev/null 2>&1 || { echo "HOST_JAVA_MISSING: Install OpenJDK 17 in Termux before starting the VNIC host."; exit 22; }
            mkdir -p "${'$'}ROOT"
            tar -xzf "${'$'}ARCHIVE" -C "${'$'}ROOT"
            chmod +x "${'$'}ROOT/bin/termux-host"
            PIDFILE="${'$'}HOME/.ghosttap/vnic-host.pid"
            if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'$'}PIDFILE")"
            else
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'$'}HOME/.ghosttap/vnic-state" "${'$'}ROOT/bin/termux-host" >> "${'$'}HOME/.ghosttap/vnic-host.log" 2>&1 < /dev/null &
              echo "$!" > "${'$'}PIDFILE"
              echo "HOST_START_REQUESTED pid=${'$'}!"
            fi
        """.trimIndent()

        val outcome = runCommand(command)
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank { outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host." } }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host distribution installed and launch requested. A live health response still needs to be verified.",
            token
        )
    }

    private suspend fun runCommand(command: String): TermuxClient.RunOutcome =
        suspendCancellableCoroutine { continuation ->
            termux.runShellCommand(command, timeoutMs = 45_000L) { outcome ->
                if (continuation.isActive) continuation.resume(outcome)
            }
        }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_PORT = 18765
        private const val ASSET_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val ARCHIVE_NAME = "ghosttap-termux-vnic-host.tar.gz"
        private const val KEY_TOKEN = "host_token"
    }
}
