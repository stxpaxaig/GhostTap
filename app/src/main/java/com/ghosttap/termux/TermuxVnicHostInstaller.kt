package com.ghosttap.termux

import android.content.ContentValues
import android.content.ContentUris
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
 * Delivers the APK-bundled Termux VNIC distribution through Android Downloads
 * and starts it through Termux's already-authorized RUN_COMMAND service.
 * It does not change Android permissions or Termux settings.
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
            return InstallResult(false, "Ghost Tap does not have Termux RUN_COMMAND permission.")
        }
        if (Build.VERSION.SDK_INT < 29) {
            return InstallResult(false, "Automatic host delivery requires Android 10 or newer.")
        }

        val staged = runCatching { stageHostArchive() }
            .getOrElse {
                return InstallResult(false, "Could not stage the bundled Termux host archive: ${it.message ?: "Android Downloads error"}")
            }
        if (!staged) return InstallResult(false, "Android could not stage the Termux host archive in Downloads.")

        val token = runCatching { preferences.getString(KEY_TOKEN, null) }
            .getOrNull() ?: newToken().also {
                runCatching { preferences.edit().putString(KEY_TOKEN, it).commit() }
                    .getOrElse { error -> return InstallResult(false, "Could not securely save the VNIC host authentication key: ${error.message}") }
            }

        val command = """
            set -eu
            ARCHIVE="${'$'}HOME/storage/downloads/GhostTap/$ARCHIVE_NAME"
            ROOT="${'$'}HOME/.ghosttap/vnic-host"
            STATE="${'$'}HOME/.ghosttap/vnic-state"
            PIDFILE="${'$'}HOME/.ghosttap/vnic-host.pid"
            LOGFILE="${'$'}HOME/.ghosttap/vnic-host.log"
            [ -r "${'$'}ARCHIVE" ] || { echo "HOST_INSTALL_BLOCKED: Archive missing at ${'$'}ARCHIVE. Check Termux shared Downloads access."; exit 21; }
            command -v java >/dev/null 2>&1 || { echo "HOST_JAVA_MISSING: OpenJDK is not installed in Termux."; exit 22; }
            command -v sha256sum >/dev/null 2>&1 || { echo "HOST_SHA256_MISSING: sha256sum is required to verify the installed host archive."; exit 25; }
            mkdir -p "${'$'}ROOT" "${'$'}STATE"
            tar -xzf "${'$'}ARCHIVE" -C "${'$'}ROOT"
            [ -x "${'$'}ROOT/bin/termux-host" ] || chmod +x "${'$'}ROOT/bin/termux-host"
            [ -f "${'$'}ROOT/lib/termux-host.jar" ] || { echo "HOST_ARCHIVE_INVALID: Expected host launcher/JAR not found after extraction."; exit 23; }
            ARCHIVE_SHA="$(sha256sum "${'$'}ARCHIVE" | awk '{print ${'$'}1}')"
            STAMP="${'$'}ROOT/.archive.sha256"
            if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null && [ -f "${'$'}STAMP" ] && [ "$(cat "${'$'}STAMP")" = "${'$'}ARCHIVE_SHA" ]; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'$'}PIDFILE") archive=${'$'}ARCHIVE_SHA"
            else
              if [ -f "${'$'}PIDFILE" ] && kill -0 "$(cat "${'$'}PIDFILE")" 2>/dev/null; then
                OLD_PID="$(cat "${'$'}PIDFILE")"
                kill "${'$'}OLD_PID" 2>/dev/null || true
                for attempt in $(seq 1 20); do
                  kill -0 "${'$'}OLD_PID" 2>/dev/null || break
                  sleep 0.25
                done
                kill -9 "${'$'}OLD_PID" 2>/dev/null || true
              fi
              rm -f "${'$'}PIDFILE"
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'$'}STATE" "${'$'}ROOT/bin/termux-host" >> "${'$'}LOGFILE" 2>&1 < /dev/null &
              HOST_PID="${'$'}!"
              echo "${'$'}HOST_PID" > "${'$'}PIDFILE"
              sleep 1
              if kill -0 "${'$'}HOST_PID" 2>/dev/null; then
                printf '%s' "${'$'}ARCHIVE_SHA" > "${'$'}STAMP"
                echo "HOST_START_REQUESTED pid=${'$'}HOST_PID archive=${'$'}ARCHIVE_SHA"
              else
                echo "HOST_EXITED: Host process stopped during startup; inspect ${'$'}LOGFILE."
                exit 24
              fi
            fi
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}ARCHIVE" | awk '{print ${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}1}')"
            STAMP="${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}ROOT/.archive.sha256"
            if [ -f "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}PIDFILE" ] && kill -0 "$(cat "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}PIDFILE")" 2>/dev/null && [ -f "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}STAMP" ] && [ "$(cat "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}STAMP")" = "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}ARCHIVE_SHA" ]; then
              echo "HOST_ALREADY_RUNNING pid=$(cat "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}PIDFILE") archive=${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}ARCHIVE_SHA"
            else
              if [ -f "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}PIDFILE" ] && kill -0 "$(cat "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}PIDFILE")" 2>/dev/null; then
                OLD_PID="$(cat "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}PIDFILE")"
                kill "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}OLD_PID" 2>/dev/null || true
                for attempt in $(seq 1 20); do
                  kill -0 "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}OLD_PID" 2>/dev/null || break
                  sleep 0.25
                done
                kill -9 "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}OLD_PID" 2>/dev/null || true
              fi
              rm -f "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}PIDFILE"
              nohup env GHOSTTAP_VNIC_TOKEN=$token GHOSTTAP_VNIC_PORT=$DEFAULT_PORT GHOSTTAP_VNIC_STATE_DIR="${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}STATE" "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}ROOT/bin/termux-host" >> "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}LOGFILE" 2>&1 < /dev/null &
              HOST_PID="${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}!"
              echo "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}HOST_PID" > "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}PIDFILE"
              sleep 1
              if kill -0 "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}HOST_PID" 2>/dev/null; then
                printf '%s' "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}ARCHIVE_SHA" > "${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}STAMP"
                echo "HOST_START_REQUESTED pid=${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}HOST_PID archive=${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}ARCHIVE_SHA"
              else
                echo "HOST_EXITED: Host process stopped during startup; inspect ${'
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
}LOGFILE."
                exit 24
              fi
            fi
        """.trimIndent()

        val outcome = runCatching { runCommand(command) }
            .getOrElse { return InstallResult(false, "Termux RUN_COMMAND failed while launching the VNIC host: ${it.message}") }
        if (!outcome.ok) {
            return InstallResult(
                false,
                outcome.problem.ifBlank {
                    outcome.stderr.ifBlank { outcome.stdout }.ifBlank { "Termux did not start the VNIC host (exit ${outcome.exitCode ?: "unknown"})." }
                }
            )
        }
        return InstallResult(
            true,
            "Termux VNIC host launch command completed. Authenticated health still must be confirmed.",
            token
        )
    }

    private suspend fun stageHostArchive(): Boolean = withContext(Dispatchers.IO) {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/GhostTap/"
        val existing = context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(ARCHIVE_NAME, relativePath),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }

        val uri = existing ?: context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, ARCHIVE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/gzip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        ) ?: return@withContext false

        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                context.assets.open(ASSET_NAME).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Android could not open the Downloads output stream.")
            context.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            true
        } catch (e: Exception) {
            if (existing == null) context.contentResolver.delete(uri, null, null)
            throw e
        }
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
