package com.ghosttap.termuxhost

import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Maintains a complete local engineering mirror of Ghost Tap.
 *
 * The mirror tracks every advertised branch and tag plus GitHub pull-request
 * head refs. The separate worktree is intentionally writable for local
 * engineering and analysis. The remote push URL is disabled: this service
 * never commits or pushes source changes to GitHub.
 */
class GhostTapRepositoryWorkspace(
    homeDirectory: Path,
    private val repositoryUrl: String = "https://github.com/stxpaxaig/GhostTap.git"
) : AutoCloseable {
    companion object {
        private const val COMMAND_TIMEOUT_SECONDS = 240L
    }

    private val root = homeDirectory.resolve(".ghosttap/repository-intelligence")
    private val mirror = root.resolve("GhostTap.git")
    private val checkout = root.resolve("GhostTap")
    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "ghosttap-repository-sync").apply { isDaemon = true }
    }
    private val lock = Any()
    @Volatile private var state = "NOT_SYNCED"
    @Volatile private var lastError: String? = null
    @Volatile private var mainCommit: String? = null
    @Volatile private var branchCount = 0
    @Volatile private var pullRequestRefCount = 0
    @Volatile private var commitCount = 0L
    @Volatile private var checkoutDirty = false
    @Volatile private var syncRunning = false
    @Volatile private var backgroundSyncStarted = false

    fun startBackgroundSync() {
        synchronized(lock) {
            if (backgroundSyncStarted) return
            backgroundSyncStarted = true
            syncRunning = true
        }
        executor.submit {
            try {
                sync()
            } finally {
                syncRunning = false
            }
        }
        // Keep the repository mirror current while the host remains alive.
        // A failed refresh is recorded by sync() and retried on the next interval.
        executor.scheduleWithFixedDelay({
            synchronized(lock) {
                if (syncRunning) return@scheduleWithFixedDelay
                syncRunning = true
            }
            try {
                sync()
            } finally {
                syncRunning = false
            }
        }, 15, 15, TimeUnit.MINUTES)
    }

    fun sync(): JSONObject = synchronized(lock) {
        state = "SYNCING"
        lastError = null
        try {
            Files.createDirectories(root)
            runGit(listOf("--version"))
            if (!Files.exists(mirror)) {
                runGit(listOf("clone", "--mirror", repositoryUrl, mirror.toString()), root)
            } else {
                require(Files.isDirectory(mirror) && Files.exists(mirror.resolve("HEAD"))) {
                    "Existing repository mirror path is not a valid bare Git repository: $mirror"
                }
            }

            runGit(
                listOf(
                    "--git-dir=$mirror",
                    "fetch",
                    "--prune",
                    "origin",
                    "+refs/heads/*:refs/remotes/origin/*",
                    "+refs/tags/*:refs/tags/*",
                    "+refs/pull/*/head:refs/remotes/origin/pull/*"
                )
            )
            // Local checkout is writable; remote publication is deliberately disabled.
            runGit(listOf("--git-dir=$mirror", "config", "remote.origin.pushurl", "disabled://ghosttap-local-only"))

            val remoteMain = runGit(listOf("--git-dir=$mirror", "rev-parse", "refs/remotes/origin/main"))
            if (!Files.exists(checkout.resolve(".git"))) {
                require(!Files.exists(checkout)) {
                    "Workspace path exists without Git metadata; refusing to overwrite it: $checkout"
                }
                runGit(
                    listOf("--git-dir=$mirror", "worktree", "add", "--detach", checkout.toString(), "refs/remotes/origin/main")
                )
            } else {
                val top = runGit(listOf("-C", checkout.toString(), "rev-parse", "--show-toplevel"))
                require(Path.of(top).toAbsolutePath().normalize() == checkout.toAbsolutePath().normalize()) {
                    "Existing checkout resolves to an unexpected working directory: $top"
                }
                val dirty = runGit(listOf("-C", checkout.toString(), "status", "--porcelain", "--untracked-files=all"))
                checkoutDirty = dirty.isNotBlank()
                if (!checkoutDirty) {
                    runGit(listOf("-C", checkout.toString(), "reset", "--hard", "refs/remotes/origin/main"))
                }
            }

            mainCommit = remoteMain
            branchCount = runGit(
                listOf("--git-dir=$mirror", "for-each-ref", "--format=%(refname)", "refs/remotes/origin/")
            ).lineSequence().count { it.isNotBlank() && !it.contains("/pull/") && !it.endsWith("/HEAD") }
            pullRequestRefCount = runGit(
                listOf("--git-dir=$mirror", "for-each-ref", "--format=%(refname)", "refs/remotes/origin/pull/")
            ).lineSequence().count { it.isNotBlank() }
            commitCount = runGit(listOf("--git-dir=$mirror", "rev-list", "--all", "--count")).toLongOrNull() ?: 0L
            if (Files.exists(checkout.resolve(".git"))) {
                checkoutDirty = runGit(
                    listOf("-C", checkout.toString(), "status", "--porcelain", "--untracked-files=all")
                ).isNotBlank()
            }
            state = if (checkoutDirty) "READY_WITH_LOCAL_EDITS" else "READY"
        } catch (error: Exception) {
            state = "SYNC_FAILED"
            lastError = error.message ?: error.javaClass.simpleName
        }
        toJson()
    }

    fun statusJson(): JSONObject = toJson()

    private fun toJson(): JSONObject = JSONObject()
        .put("state", state)
        .put("repository", "stxpaxaig/GhostTap")
        .put("mirrorPath", mirror.toString())
        .put("writableCheckoutPath", checkout.toString())
        .put("mainCommit", mainCommit ?: JSONObject.NULL)
        .put("branchCount", branchCount)
        .put("pullRequestHeadRefCount", pullRequestRefCount)
        .put("reachableCommitCount", commitCount)
        .put("localEditsPresent", checkoutDirty)
        .put("localCheckoutWritable", Files.exists(checkout) && Files.isWritable(checkout))
        .put("remotePushEnabled", false)
        .put("lastError", lastError ?: JSONObject.NULL)

    private fun runGit(arguments: List<String>, directory: Path? = null): String {
        val process = ProcessBuilder(listOf("git") + arguments)
            .apply {
                if (directory != null) directory(directory.toFile())
                redirectErrorStream(true)
                environment()["GIT_TERMINAL_PROMPT"] = "0"
                environment()["GCM_INTERACTIVE"] = "Never"
            }
            .start()
        val output = CompletableFuture.supplyAsync {
            process.inputStream.bufferedReader().use { it.readText() }
        }
        val completed = try {
            process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!completed) {
            process.destroyForcibly()
            output.cancel(true)
            throw IllegalStateException("Git command timed out after $COMMAND_TIMEOUT_SECONDS seconds: ${arguments.firstOrNull()}")
        }
        val text = runCatching { output.get(5, TimeUnit.SECONDS) }.getOrDefault("")
        check(process.exitValue() == 0) {
            "Git command failed (${process.exitValue()}): ${arguments.joinToString(" ")}\n${text.take(4000)}"
        }
        return text.trim()
    }

    override fun close() {
        executor.shutdownNow()
    }
}
