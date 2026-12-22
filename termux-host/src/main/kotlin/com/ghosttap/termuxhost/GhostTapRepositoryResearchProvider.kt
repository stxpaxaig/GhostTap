package com.ghosttap.termuxhost

import com.ghosttap.core.vnic.VnicFinding
import com.ghosttap.core.vnic.VnicResearchConfig
import com.ghosttap.core.vnic.VnicResearchProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Searches the local Ghost Tap mirror as a VNIC research provider.
 *
 * It searches current main, every fetched branch, tags and retained pull-request
 * head refs, then searches historical commits for lines added or removed in
 * matching source files. Every result carries immutable commit provenance
 * and is verified as exact source content. That establishes what the pinned
 * repository contains; it does not automatically prove every claim in that
 * source is current or that a physical target is present.
 *
 * Repository text is treated as data: this provider never executes source
 * snippets or turns a search hit into a shell command.
 */
class GhostTapRepositoryResearchProvider(
    private val workspace: GhostTapRepositoryWorkspace
) : VnicResearchProvider {
    override val name: String = "ghosttap-repository-history"

    override suspend fun search(
        query: String,
        config: VnicResearchConfig
    ): List<VnicFinding> = withContext(Dispatchers.IO) {
        val status = workspace.statusJson()
        if (status.optString("state") !in setOf("READY", "READY_WITH_LOCAL_EDITS")) {
            return@withContext emptyList()
        }
        val mirror = Path.of(status.optString("mirrorPath"))
        if (!mirror.toFile().isDirectory) return@withContext emptyList()

        val terms = Regex("[A-Za-z0-9_.-]{3,}")
            .findAll(query.lowercase())
            .map { it.value }
            .distinct()
            .take(8)
            .toList()
        if (terms.isEmpty()) return@withContext emptyList()

        // Query tokens contain only letters, digits, underscore, dot and dash.
        // In POSIX ERE used by git grep/log, only dot needs escaping here.
        val expression = terms.joinToString("|") { it.replace(".", "\\.") }
        val pathspecs = listOf(
            "*.md", "*.kt", "*.kts", "*.java", "*.py", "*.xml",
            "*.json", "*.yaml", "*.yml", "*.toml", "*.txt",
            "*.properties", "*.gradle", "*.gradle.kts"
        )

        val refRows = runGit(
            mirror,
            listOf(
                "for-each-ref",
                "--format=%(refname) %(objectname)",
                "refs/remotes/origin/",
                "refs/tags/"
            )
        ).lineSequence()
            .map { it.trim().split(Regex("\\s+"), limit = 2) }
            .filter { it.size == 2 && it[0].isNotBlank() && !it[0].endsWith("/HEAD") }
            .sortedBy { refPriority(it[0]) }
            .toList()
        if (refRows.isEmpty()) return@withContext emptyList()

        val currentCommitIds = refRows.map { it[1] }.toSet()
        val currentFindings = mutableListOf<VnicFinding>()

        // Search each ref separately so one busy branch cannot crowd out the
        // other branches, tags or retained pull-request implementations.
        for ((ref, commit) in refRows) {
            val raw = runGit(
                mirror,
                listOf(
                    "grep", "-n", "-I", "-i", "-E",
                    "--max-count=8",
                    expression,
                    ref,
                    "--"
                ) + pathspecs,
                allowNoMatches = true
            )
            currentFindings += parseRefHits(raw, query, terms, ref, commit)
        }

        val historicalFindings = searchHistoricalChanges(
            mirror = mirror,
            query = query,
            terms = terms,
            expression = expression,
            pathspecs = pathspecs,
            currentCommitIds = currentCommitIds
        )

        // Keep current source tips prominent while reserving space for
        // historical implementations that no longer exist at a branch tip.
        (currentFindings.take(18) + historicalFindings.take(6))
            .distinctBy { it.url }
            .take(24)
    }

    private fun refPriority(ref: String): Int = when {
        ref == "refs/remotes/origin/main" -> 0
        ref.startsWith("refs/remotes/origin/") &&
            !ref.startsWith("refs/remotes/origin/pull/") -> 1
        ref.startsWith("refs/tags/") -> 2
        ref.startsWith("refs/remotes/origin/pull/") -> 3
        else -> 4
    }

    private fun refLabel(ref: String): String = when {
        ref.startsWith("refs/remotes/origin/") ->
            ref.removePrefix("refs/remotes/origin/")
        ref.startsWith("refs/tags/") ->
            "tag/" + ref.removePrefix("refs/tags/")
        else -> ref
    }

    private fun parseRefHits(
        raw: String,
        query: String,
        terms: List<String>,
        ref: String,
        commit: String
    ): List<VnicFinding> {
        val label = refLabel(ref)
        val canonicalBase = "https://github.com/stxpaxaig/GhostTap/blob/$commit"
        return raw.lineSequence().take(24).mapNotNull { line ->
            val fields = line.split(':', limit = 4)
            if (fields.size < 4) return@mapNotNull null
            val path = fields[1]
            val lineNumber = fields[2]
            val sourceText = fields[3].trim().take(700)
            if (sourceText.isBlank()) return@mapNotNull null
            val matched = terms.count { sourceText.contains(it, ignoreCase = true) }
            VnicFinding(
                query = query,
                title = "$path — $label:L$lineNumber",
                url = "ghosttap-source://$label/$path#L$lineNumber",
                snippet = sourceText,
                source = name,
                confidence = (0.72 + (matched * 0.03)).coerceAtMost(0.90),
                evidence = "Verified exact repository source snapshot: ref=$ref; commit=$commit; path=$path; line=$lineNumber; canonical=$canonicalBase/$path#L$lineNumber. This establishes the source content and provenance; technical claims inherit the authority of the originating source and are not a live observation of a target.",
                verified = true,
                verificationScope = com.ghosttap.core.vnic.VnicVerificationScope.SOURCE_CONTENT
            )
        }.distinctBy { it.url }.take(3).toList()
    }

    private fun searchHistoricalChanges(
        mirror: Path,
        query: String,
        terms: List<String>,
        expression: String,
        pathspecs: List<String>,
        currentCommitIds: Set<String>
    ): List<VnicFinding> {
        val history = runGit(
            mirror,
            listOf(
                "log", "--all", "--format=%H", "--name-only",
                "-i", "-G$expression", "--"
            ) + pathspecs,
            allowNoMatches = true
        )
        if (history.isBlank()) return emptyList()

        val commitPathPairs = mutableListOf<Pair<String, String>>()
        var commit = ""
        for (line in history.lineSequence()) {
            val value = line.trim()
            if (SHA_PATTERN.matches(value)) {
                commit = value
            } else if (value.isNotBlank() && commit.isNotBlank() && commit !in currentCommitIds) {
                commitPathPairs += commit to value
            }
        }

        val findings = mutableListOf<VnicFinding>()
        for ((sha, path) in commitPathPairs.distinct().take(16)) {
            val content = runCatching {
                runGit(mirror, listOf("show", "$sha:$path"))
            }.getOrNull() ?: continue
            content.lineSequence().withIndex()
                .filter { (_, line) -> terms.any { line.contains(it, ignoreCase = true) } }
                .take(2)
                .forEach { (index, line) ->
                    val lineNumber = index + 1
                    val sourceText = line.trim().take(700)
                    val matched = terms.count { sourceText.contains(it, ignoreCase = true) }
                    val canonical = "https://github.com/stxpaxaig/GhostTap/blob/$sha/$path#L$lineNumber"
                    findings += VnicFinding(
                        query = query,
                        title = "$path — historical ${sha.take(8)}:L$lineNumber",
                        url = "ghosttap-source://commit/$sha/$path#L$lineNumber",
                        snippet = sourceText,
                        source = name,
                        confidence = (0.68 + (matched * 0.02)).coerceAtMost(0.86),
                        evidence = "Verified exact historical repository source snapshot: commit=$sha; path=$path; line=$lineNumber; canonical=$canonical. The source content and provenance are verified; this historical revision may be superseded and does not establish a currently present physical target.",
                        verified = true,
                        verificationScope = com.ghosttap.core.vnic.VnicVerificationScope.SOURCE_CONTENT
                    )
                }
        }
        return findings.distinctBy { it.url }
    }

    private fun runGit(
        mirror: Path,
        arguments: List<String>,
        allowNoMatches: Boolean = false
    ): String {
        val process = ProcessBuilder(listOf("git", "--git-dir=$mirror") + arguments)
            .redirectErrorStream(true)
            .apply { environment()["GIT_TERMINAL_PROMPT"] = "0" }
            .start()
        val outputFuture = CompletableFuture.supplyAsync {
            process.inputStream.bufferedReader().use { reader ->
                val output = StringBuilder()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (output.length < MAX_OUTPUT_CHARS) {
                        output.append(line).append('\n')
                    }
                }
                output.toString()
            }
        }
        val completed = process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!completed) {
            process.destroyForcibly()
            outputFuture.cancel(true)
            throw IllegalStateException("Repository source search timed out.")
        }
        val output = outputFuture.get(5, TimeUnit.SECONDS)
        val exit = process.exitValue()
        if (exit != 0 && !(allowNoMatches && exit == 1)) {
            throw IllegalStateException(
                "Repository source search failed (git exit $exit): ${output.take(1000)}"
            )
        }
        return output
    }

    private companion object {
        val SHA_PATTERN = Regex("^[0-9a-f]{40}$")
        const val MAX_OUTPUT_CHARS = 2_000_000
        const val GIT_TIMEOUT_SECONDS = 90L
    }
}
