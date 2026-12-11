package com.ghosttap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuCommandResultTest {
    @Test
    fun zeroExitWithOutputIsSuccess() {
        val result = parseShizukuCommandResult("Exit code: 0\nuid=2000(shell) gid=2000(shell)")
        assertTrue(result.ok)
        assertEquals(0, result.exitCode)
    }

    @Test
    fun zeroExitWithoutOutputIsSuccess() {
        val result = parseShizukuCommandResult("Command exited with code 0 and returned no output.")
        assertTrue(result.ok)
        assertEquals(0, result.exitCode)
    }

    @Test
    fun nonZeroExitIsFailureEvenWhenOutputExists() {
        val result = parseShizukuCommandResult("Exit code: 127\n/system/bin/sh: cmd: not found")
        assertFalse(result.ok)
        assertEquals(127, result.exitCode)
    }

    @Test
    fun parsesAuthorizedShellSuccessStatus() {
        val parsed = parseShizukuCommandResult("SUCCESS (exit 0)\nuid=2000(shell)")
        assertTrue(parsed.ok)
        assertEquals(0, parsed.exitCode)
    }

    @Test
    fun parsesAuthorizedShellFailureStatus() {
        val parsed = parseShizukuCommandResult("FAILED (exit 127)\nsh: nmap: not found")
        assertFalse(parsed.ok)
        assertEquals(127, parsed.exitCode)
    }
    @Test
    fun timeoutIsFailure() {
        val result = parseShizukuCommandResult("Timed out after 8 seconds.\npartial output")
        assertFalse(result.ok)
        assertEquals(null, result.exitCode)
    }

    @Test
    fun unstructuredOutputIsNotTreatedAsSuccess() {
        val result = parseShizukuCommandResult("service unavailable")
        assertFalse(result.ok)
        assertEquals(null, result.exitCode)
    }
}
