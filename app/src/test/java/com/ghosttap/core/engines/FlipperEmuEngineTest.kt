package com.ghosttap.core.engines

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperEmuEngineTest {
    @Test
    fun pinnedUpstreamAndFirmwareHaveVerifiableIdentities() {
        assertEquals("BSD-3-Clause", FlipperEmuEngine.UPSTREAM_LICENSE)
        assertEquals(40, FlipperEmuEngine.UPSTREAM_COMMIT.length)
        assertEquals("unlshd-097", FlipperEmuEngine.UNLEASHED_TAG)
        assertEquals(64, FlipperEmuEngine.UNLEASHED_FIRMWARE_SHA256.length)
        assertTrue(FlipperEmuEngine.UNLEASHED_FIRMWARE_SHA256.all { it in "0123456789abcdef" })
    }

    @Test
    fun bootCommandUsesHeadlessDetachedVirtualDeviceAndPinnedFirmware() {
        val command = FlipperEmuEngine.bootUnleashedCommand()
        assertTrue(command.contains("run"))
        assertTrue(command.contains("--headless"))
        assertTrue(command.contains("--detach"))
        assertTrue(command.contains(FlipperEmuEngine.DEVICE_NAME))
        assertTrue(command.contains(FlipperEmuEngine.FIRMWARE_PATH_IN_CONTAINER))
    }

    @Test
    fun commandParserPreservesQuotedArgumentsAsSingleShellQuotedValues() {
        val command = FlipperEmuEngine.buildUserCommand("cli \"storage list /ext\"")
        assertEquals("flipperemu -d 'GHOSTTAP' 'cli' 'storage list /ext'", command)
    }

    @Test
    fun commandParserDoesNotAllowShellMetacharactersToEscapeTheirArgument() {
        val command = FlipperEmuEngine.buildUserCommand("gpio PA7 \"low; rm -rf /\"")
        assertEquals("flipperemu -d 'GHOSTTAP' 'gpio' 'PA7' 'low; rm -rf /'", command)
        assertFalse(command.contains("'; rm -rf /"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedShellLikeCommands() {
        FlipperEmuEngine.buildUserCommand("rm -rf /")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnclosedQuotes() {
        FlipperEmuEngine.buildUserCommand("cli \"storage list")
    }
}
