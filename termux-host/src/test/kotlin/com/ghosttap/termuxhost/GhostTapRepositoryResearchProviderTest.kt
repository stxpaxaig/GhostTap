package com.ghosttap.termuxhost

import com.ghosttap.core.vnic.VnicResearchConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator

class GhostTapRepositoryResearchProviderTest {

    @Test
    fun `searches tags and historical source removed from main tip`() = runBlocking {
        val root = Files.createTempDirectory("ghosttap-repository-research")
        try {
            val remote = root.resolve("origin.git")
            val work = root.resolve("work")
            git(root, "init", "--bare", remote.toString())
            git(root, "init", "-b", "main", work.toString())
            git(work, "config", "user.name", "GhostTap test")
            git(work, "config", "user.email", "ghosttap-test@example.invalid")

            val source = work.resolve("src/Board.kt")
            Files.createDirectories(source.parent)
            Files.writeString(source, "// ESP32 C6 protocol TAG_ONLY_REFERENCE\n")
            git(work, "add", ".")
            git(work, "commit", "-m", "Add ESP32 C6 source")
            val historicalCommit = git(work, "rev-parse", "HEAD")

            git(work, "remote", "add", "origin", remote.toString())
            git(work, "push", "-u", "origin", "main")
            Files.writeString(source, "// generic controller protocol\n")
            git(work, "add", ".")
            git(work, "commit", "-m", "Replace legacy source wording")
            git(work, "push", "origin", "main")
            git(work, "tag", "release-current")
            git(work, "push", "origin", "--tags")

            val workspace = GhostTapRepositoryWorkspace(
                homeDirectory = root.resolve("termux-home"),
                repositoryUrl = remote.toUri().toString()
            )
            try {
                val sync = workspace.sync()
                assertEquals("READY", sync.optString("state"))

                val provider = GhostTapRepositoryResearchProvider(workspace)
                val historical = provider.search("ESP32", VnicResearchConfig())
                assertTrue(
                    "Historical source should remain searchable after removal from main.",
                    historical.any { it.url.contains("commit/$historicalCommit/") }
                )
                assertTrue("Exact Git source snapshots must be marked verified at source scope.", historical.all { it.verified })
                assertTrue(historical.all {
                    it.verificationScope ==
                        com.ghosttap.core.vnic.VnicVerificationScope.SOURCE_CONTENT
                })

                git(work, "tag", "release-legacy", historicalCommit)
                git(work, "push", "origin", "--tags")
                val tagSync = workspace.sync()
                assertEquals("READY", tagSync.optString("state"))

                val tagged = provider.search("TAG_ONLY", VnicResearchConfig())
                assertTrue(
                    "Tag refs should be searched as independent source snapshots.",
                    tagged.any { it.url.contains("tag/release-legacy/") }
                )
                assertTrue(tagged.filter { it.url.contains("tag/release-legacy/") }
                    .all { it.verified && it.verificationScope ==
                        com.ghosttap.core.vnic.VnicVerificationScope.SOURCE_CONTENT })
            } finally {
                workspace.close()
            }
        } finally {
            deleteTree(root)
        }
    }

    private fun git(directory: Path, vararg arguments: String): String {
        val process = ProcessBuilder(listOf("git") + arguments)
            .directory(directory.toFile())
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val exit = process.waitFor()
        assertEquals("git ${arguments.joinToString(" ")} failed: $output", 0, exit)
        return output.trim()
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path)) return
        Files.walk(path).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
}
