package com.ghosttap.core

/** Distinguishes a finished command cycle from a successful command. */
object CommandTaskOutcome {
    fun classify(lines: List<String>): String {
        val normalized = lines.map { it.trim().lowercase() }.filter { it.isNotBlank() }
        val failed = normalized.any { line ->
            line.startsWith("fail:") ||
                line.startsWith("it didn't work:") ||
                line.startsWith("command execution failed:") ||
                line.contains(Regex("""capability '.+' failed:""")) ||
                line.contains("state failed")
        }
        if (!failed) return "COMPLETED"
        val succeeded = normalized.any { line ->
            line.startsWith("pass:") ||
                line.contains("state verified") ||
                line.contains("state controllable")
        }
        return if (succeeded) "PARTIAL" else "FAILED"
    }
}
