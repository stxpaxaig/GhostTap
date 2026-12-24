package com.ghosttap.termuxhost

import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Maintains the Termux engineering checkout for Ghost Tap.
 * Sync never overwrites a dirty checkout. Publishing is an explicit,
 * authenticated API operation and is restricted to the main branch.
 */
class GhostTapRepositoryWorkspace(
    homeDirectory: Path,
    private val repositoryUrl: String = "https://github.com/stxpaxaig/GhostTap.git"
) : AutoCloseable {
    companion object {
        private const val COMMAND_TIMEOUT_SECONDS = 240L
        private const val MAX_PUBLISH_PATHS = 100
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
            try { sync() } finally { syncRunning = false }
        }
        executor.scheduleWithFixedDelay({
            synchronized(lock) {
                if (syncRunning) return@scheduleWithFixedDelay
                syncRunning = true
            }
            try { sync() } finally { syncRunning = false }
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

            runGit(listOf("--git-dir=$mirror", "remote", "set-url", "origin", repositoryUrl))
            runGit(listOf("--git-dir=$mirror", "config", "remote.origin.pushurl", repositoryUrl))
            // A --mirror clone defaults to fetching refs/heads/* into refs/heads/*.
            // That conflicts with the checked-out main worktree on every later sync.
            // Keep the bare object mirror, but fetch branches into remote-tracking refs.
            runGit(listOf("--git-dir=$mirror", "config", "remote.origin.mirror", "false"))
            runGit(listOf("--git-dir=$mirror", "config", "--replace-all", "remote.origin.fetch", "+refs/heads/*:refs/remotes/origin/*"))
            runGit(listOf(
                "--git-dir=$mirror", "fetch", "--prune", "origin",
                "+refs/heads/*:refs/remotes/origin/*",
                "+refs/tags/*:refs/tags/*",
                "+refs/pull/*/head:refs/remotes/origin/pull/*"
            ))

            val remoteMain = runGit(listOf("--git-dir=$mirror", "rev-parse", "refs/remotes/origin/main"))
            if (!Files.exists(checkout.resolve(".git"))) {
                require(!Files.exists(checkout)) {
                    "Workspace path exists without Git metadata; refusing to overwrite it: $checkout"
                }
                runGit(listOf("--git-dir=$mirror", "worktree", "add", "-B", "main", checkout.toString(), "refs/remotes/origin/main"))
            } else {
                val top = runGit(listOf("-C", checkout.toString(), "rev-parse", "--show-toplevel"))
                require(Path.of(top).toAbsolutePath().normalize() == checkout.toAbsolutePath().normalize()) {
                    "Existing checkout resolves to an unexpected working directory: $top"
                }
                val dirty = runGit(listOf("-C", checkout.toString(), "status", "--porcelain", "--untracked-files=all"))
                checkoutDirty = dirty.isNotBlank()
                if (!checkoutDirty) {
                    val branch = runGit(listOf("-C", checkout.toString(), "branch", "--show-current"))
                    if (branch != "main") {
                        runGit(listOf("-C", checkout.toString(), "checkout", "-B", "main", "refs/remotes/origin/main"))
                    } else {
                        runGit(listOf("-C", checkout.toString(), "reset", "--hard", "refs/remotes/origin/main"))
                    }
                }
            }

            mainCommit = remoteMain
            branchCount = runGit(listOf("--git-dir=$mirror", "for-each-ref", "--format=%(refname)", "refs/remotes/origin/"))
                .lineSequence().count { it.isNotBlank() && !it.contains("/pull/") && !it.endsWith("/HEAD") }
            pullRequestRefCount = runGit(listOf("--git-dir=$mirror", "for-each-ref", "--format=%(refname)", "refs/remotes/origin/pull/"))
                .lineSequence().count { it.isNotBlank() }
            commitCount = runGit(listOf("--git-dir=$mirror", "rev-list", "--all", "--count")).toLongOrNull() ?: 0L
            checkoutDirty = runGit(listOf("-C", checkout.toString(), "status", "--porcelain", "--untracked-files=all")).isNotBlank()
            state = if (checkoutDirty) "READY_WITH_LOCAL_EDITS" else "READY"
        } catch (error: Exception) {
            state = "SYNC_FAILED"
            lastError = error.message ?: error.javaClass.simpleName
        }
        toJson()
    }

    /**
     * Explicitly stages only caller-selected paths, creates one commit, pushes
     * exactly HEAD to origin/main, then verifies the remote branch SHA.
     */
    fun publishChanges(message: String, requestedPaths: List<String>): JSONObject = synchronized(lock) {
        require(message.isNotBlank() && message.length <= 160 && !message.contains('\n') && !message.contains('\r')) {
            "Commit message must be 1–160 characters on one line."
        }
        require(requestedPaths.isNotEmpty() && requestedPaths.size <= MAX_PUBLISH_PATHS) {
            "Provide between 1 and $MAX_PUBLISH_PATHS explicit repository paths."
        }
        val paths = requestedPaths.distinct()
        paths.forEach { path ->
            require(path.isNotBlank() && !path.startsWith("/") && !path.startsWith("-") &&
                !path.contains("\\") && path.split("/").none { it == ".." || it == "." || it.isBlank() } &&
                !path.split("/").any { it == ".git" }) {
                "Unsafe repository path rejected: $path"
            }
        }
        require(Files.isDirectory(checkout.resolve(".git")) || Files.exists(checkout.resolve(".git"))) {
            "Repository checkout is not initialized; run repository sync first."
        }
        val branch = runGit(listOf("-C", checkout.toString(), "branch", "--show-current"))
        require(branch == "main") { "Publishing is restricted to the main branch; current branch is '$branch'." }
        val stagedBefore = runGit(listOf("-C", checkout.toString(), "diff", "--cached", "--name-only"))
        require(stagedBefore.isBlank()) { "The Git index already contains staged changes; refusing to mix commits." }

        runGit(listOf("--git-dir=$mirror", "fetch", "origin", "+refs/heads/main:refs/remotes/origin/main"))
        val remoteBefore = runGit(listOf("--git-dir=$mirror", "rev-parse", "refs/remotes/origin/main"))
        val localBefore = runGit(listOf("-C", checkout.toString(), "rev-parse", "HEAD"))
        require(localBefore == remoteBefore) {
            "Local main is not at the current origin/main. Sync/reconcile first; no changes were pushed."
        }

        runGit(listOf("-C", checkout.toString(), "add", "--") + paths)
        val staged = runGit(listOf("-C", checkout.toString(), "diff", "--cached", "--name-only"))
        require(staged.isNotBlank()) { "None of the selected paths contain changes; nothing was committed." }
        runGit(listOf("-C", checkout.toString(), "diff", "--cached", "--check"))
        val commitOutput = runGit(listOf(
            "-c", "user.name=Ghost Tap Termux Host",
            "-c", "user.email=stxpaxaig@users.noreply.github.com",
            "-C", checkout.toString(), "commit", "-m", message
        ))
        val commit = runGit(listOf("-C", checkout.toString(), "rev-parse", "HEAD"))
        runGit(listOf("-c", "remote.origin.mirror=false", "-C", checkout.toString(), "push", "origin", "HEAD:refs/heads/main"))
        val remoteAfter = runGit(listOf("--git-dir=$mirror", "ls-remote", "origin", "refs/heads/main"))
            .substringBefore('\t')
        require(remoteAfter == commit) {
            "Push returned, but remote main SHA did not verify against the new commit."
        }
        mainCommit = commit
        checkoutDirty = runGit(listOf("-C", checkout.toString(), "status", "--porcelain", "--untracked-files=all")).isNotBlank()
        state = if (checkoutDirty) "READY_WITH_LOCAL_EDITS" else "READY"
        lastError = null
        JSONObject()
            .put("published", true)
            .put("branch", "main")
            .put("commit", commit)
            .put("remoteVerified", true)
            .put("paths", JSONArray(staged.lineSequence().filter { it.isNotBlank() }.toList()))
            .put("commitOutput", commitOutput.take(2000))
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
        .put("remotePushEnabled", true)
        .put("pushTarget", "refs/heads/main")
        .put("lastError", lastError ?: JSONObject.NULL)

    private fun runGit(arguments: List<String>, directory: Path? = null): String {
        val process = ProcessBuilder(listOf("git") + arguments)
            .apply {
                if (directory != null) directory(directory.toFile())
                redirectErrorStream(true)
                environment()["GIT_TERMINAL_PROMPT"] = "0"
                environment()["GCM_INTERACTIVE"] = "Never"
            }.start()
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
            "Git command failed (${process.exitValue()}): ${arguments.joinToString(" ")}\\n${text.take(4000)}"
        }
        return text.trim()
    }

    override fun close() { executor.shutdownNow() }
}
