package com.ghosttap.termuxhost

import com.ghosttap.core.vnic.VnicFinding
import com.ghosttap.core.vnic.VnicResearchConfig
import com.ghosttap.core.vnic.VnicResearchProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * Searches the complete local Ghost Tap mirror as an actual VNIC research
 * provider. It searches main, every fetched branch, and retained pull-request
 * head refs. Results are source evidence, never proof that a capability works.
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
        if (status.optString("state") !in setOf("READY", "READY_WITH_LOCAL_EDITS")) return@withContext emptyList()
        val mirror = Path.of(status.optString("mirrorPath"))
        if (!mirror.toFile().isDirectory) return@withContext emptyList()

        val terms = Regex("[A-Za-z0-9_.-]{3,}")
            .findAll(query.lowercase())
            .map { it.value }
            .distinct()
            .take(8)
            .toList()
        if (terms.isEmpty()) return@withContext emptyList()

        val refRows = runGit(mirror, listOf(
            "for-each-ref", "--format=%(refname) %(objectname)",
            "refs/remotes/origin/"
        )).lineSequence()
            .map { it.trim().split(Regex("\\s+"), limit = 2) }
            .filter { it.size == 2 && it[0].isNotBlank() && !it[0].endsWith("/HEAD") }
            .toList()
        val refs = refRows.map { it[0] }
        val commitByRef = refRows.associate { it[0] to it[1] }
        if (refs.isEmpty()) return@withContext emptyList()

        val expression = terms.joinToString("|") { Regex.escape(it) }
        val args = mutableListOf(
            "grep", "-n", "-I", "-i", "-E",
            "--max-count=8",
            expression
        )
        args += refs
        args += "--"
        args += listOf(
            "*.md", "*.kt", "*.kts", "*.java", "*.py", "*.xml",
            "*.json", "*.yaml", "*.yml", "*.toml", "*.txt",
            "*.properties", "*.gradle", "*.gradle.kts"
        )
        val raw = runGit(mirror, args, allowNoMatches = true)
        if (raw.isBlank()) return@withContext emptyList()

        raw.lineSequence().take(160).mapNotNull { line ->
            val fields = line.split(':', limit = 4)
            if (fields.size < 4) return@mapNotNull null
            val ref = fields[0]
            val path = fields[1]
            val lineNumber = fields[2]
            val sourceText = fields[3].trim().take(700)
            if (sourceText.isBlank()) return@mapNotNull null
            val matched = terms.count { sourceText.contains(it, ignoreCase = true) }
            val refLabel = ref.removePrefix("refs/remotes/origin/")
            val commit = commitByRef[ref].orEmpty()
            val canonicalPath = if (commit.isNotBlank()) {
                "https://github.com/stxpaxaig/GhostTap/blob/${commit}/${path}#L${lineNumber}"
            } else {
                "https://github.com/stxpaxaig/GhostTap"
            }
            VnicFinding(
                query = query,
                title = "${path} — ${refLabel}:L${lineNumber}",
                url = "ghosttap-source://${refLabel}/${path}#L${lineNumber}",
                snippet = sourceText,
                source = name,
                confidence = (0.72 + (matched * 0.03)).coerceAtMost(0.90),
                evidence = "Retrieved from local Git mirror; ref=${ref}; path=${path}; line=${lineNumber}; canonical=${canonicalPath}. Source text is reference evidence, not runtime verification.",
                verified = false
            )
        }.distinctBy { it.url }.take(24).toList()
    }

    private fun runGit(
        mirror: Path,
        arguments: List<String>,
        allowNoMatches: Boolean = false
    ): String {
        val process = ProcessBuilder(listOf("git", "--git-dir=${mirror}") + arguments)
            .redirectErrorStream(true)
            .apply {
                environment()["GIT_TERMINAL_PROMPT"] = "0"
            }
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText().take(2_000_000) }
        val completed = process.waitFor(90, TimeUnit.SECONDS)
        if (!completed) {
            process.destroyForcibly()
            throw IllegalStateException("Repository source search timed out.")
        }
        val exit = process.exitValue()
        if (exit != 0 && !(allowNoMatches && exit == 1)) {
            throw IllegalStateException("Repository source search failed (git exit $exit): ${output.take(1000)}")
        }
        return output
    }
}
