package com.ghosttap.termux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the Termux capability registry: the allowlist, the
 * argument validation, the probe-answer parsing, and the 26
 * categories. Pure Kotlin, JUnit 4 — no Android framework.
 */
class TermuxCapabilitiesTest {

    @Test
    fun `the built-in list has the helpers plus the runner and the lister`() {
        // 6 user scripts + 3 internal (probe, runner, library lister).
        assertEquals(9, TermuxRegistry.scripts.size)
        assertEquals(6, TermuxRegistry.userScripts.size)
        assertTrue(TermuxRegistry.isAllowlisted("hello"))
        assertTrue(TermuxRegistry.isAllowlisted("check-python"))
        assertTrue(TermuxRegistry.isAllowlisted("check-network"))
        assertTrue(TermuxRegistry.isAllowlisted("list-tools"))
        assertTrue(TermuxRegistry.isAllowlisted("check-storage"))
        assertTrue(TermuxRegistry.isAllowlisted("check-time"))
        assertTrue(TermuxRegistry.isAllowlisted(TermuxRegistry.PROBE_SCRIPT_ID))
        assertTrue(TermuxRegistry.isAllowlisted(TermuxRegistry.FREE_COMMAND_SCRIPT_ID))
        assertTrue(TermuxRegistry.isAllowlisted(TermuxRegistry.LIST_LIBRARY_SCRIPT_ID))
        assertFalse(TermuxRegistry.isAllowlisted("rm"))
        assertFalse(TermuxRegistry.isAllowlisted("bash"))
        assertFalse(TermuxRegistry.isAllowlisted(""))
        assertFalse(TermuxRegistry.isAllowlisted("ghosttap-hello.sh"))
    }

    @Test
    fun `a script the user added is runnable the moment it is found`() {
        val added = ApprovedScript(
            id = "lib:my-backup.sh",
            fileName = "my-backup.sh",
            title = "My backup",
            detail = "A script you put in Termux.",
            category = "Your scripts",
            origin = ScriptOrigin.ADDED
        )
        assertTrue(TermuxRegistry.isRunnable(added))
        assertFalse(TermuxRegistry.isRunnable(added.copy(id = "lib:other.sh", origin = ScriptOrigin.BUILT_IN)))
        val unknown = ApprovedScript(
            id = "nope",
            fileName = "nope.sh",
            title = "Nope",
            detail = "Not known.",
            category = "Your scripts"
        )
        assertFalse(TermuxRegistry.isRunnable(unknown))
    }

    @Test
    fun `every allowlisted script lives under the tasker dir`() {
        TermuxRegistry.scripts.forEach { script ->
            assertTrue(script.termuxPath.startsWith(TermuxClient.TASKER_DIR + "/"))
            assertTrue(script.termuxPath.endsWith(".sh"))
            assertFalse(script.termuxPath.contains(" "))
        }
    }

    @Test
    fun `registry covers core and advanced connected-device tool families`() {
        val caps = TermuxRegistry.defaultCapabilities()
        assertEquals(26, caps.size)
        assertEquals(26, caps.map { it.id }.toSet().size)
        assertTrue(caps.any { it.id == "flipper-emulation" && it.probeTools == listOf("flipperemu") })
        assertTrue(caps.any { it.id == "firmware-analysis" && it.probeTools.contains("binwalk") })
        assertTrue(caps.any { it.id == "embedded-debug" && it.probeTools.contains("esptool.py") })
        assertTrue(caps.any { it.id == "iot-protocols" && it.probeTools.contains("mosquitto_sub") })
        assertTrue(caps.any { it.id == "bluetooth-analysis" && it.probeTools.contains("btmon") })
        assertTrue(caps.any { it.id == "matter-thread" && it.probeTools.contains("chip-tool") })
        assertTrue(caps.any { it.id == "zigbee-tools" && it.probeTools.contains("zigpy") })
        assertTrue(caps.any { it.id == "sdr-rf-tools" && it.probeTools.contains("rtl_sdr") })
        assertTrue(caps.any { it.id == "serial-usb-tools" && it.probeTools.contains("picocom") })
        assertTrue(caps.any { it.id == "canbus-tools" && it.probeTools.contains("candump") })
        assertTrue(caps.any { it.id == "jtag-swd-tools" && it.probeTools.contains("pyocd") })
        assertTrue(caps.any { it.id == "termux-api" && it.probeTools.contains("termux-infrared-transmit") })
        assertTrue(caps.any { it.id == "serial-usb-tools" && it.probeTools.contains("ufbt") })
        assertTrue(caps.any { it.id == "sdr-rf-tools" && it.probeTools.contains("hackrf_sweep") })
        assertTrue(caps.all { it.probeTools.isNotEmpty() })
        assertTrue(caps.all { it.state == TermuxCapabilityState.UNKNOWN })
        assertTrue(caps.all { it.enabled })
    }

    @Test
    fun `generic utilities do not falsely imply specialized hardware toolchains`() {
        val caps = TermuxRegistry.defaultCapabilities().associateBy { it.id }
        assertFalse(caps["discovery"]!!.probeTools.contains("ping"))
        assertFalse(caps["serial-usb-tools"]!!.probeTools.contains("stty"))
        assertFalse(caps["serial-usb-tools"]!!.probeTools.contains("screen"))
        assertFalse(caps["firmware-analysis"]!!.probeTools.contains("file"))
        assertTrue(caps["dns"]!!.probeTools.contains("dns_lookup"))
        val dns = TermuxRegistry.applyProbeResult(
            TermuxRegistry.defaultCapabilities(),
            """{"dns_lookup":true}"""
        )
        assertEquals(TermuxCapabilityState.YES, dns.first { it.id == "dns" }.state)
    }

    @Test
    fun `Aircrack tools are detected as a separate wireless diagnostics capability`() {
        val caps = TermuxRegistry.defaultCapabilities()
        val wireless = caps.first { it.id == "wireless-audit" }
        assertTrue(wireless.probeTools.contains("aircrack-ng"))
        val updated = TermuxRegistry.applyProbeResult(caps, """{"aircrack-ng":true}""")
        assertEquals(TermuxCapabilityState.YES, updated.first { it.id == "wireless-audit" }.state)
    }
    @Test
    fun dynamicInventoryParserRetainsUnknownToolsPackagesAndRuntimeVersions() {
        val parsed = parseTermuxInventory(
            "GTINV1\\n" +
                "BIN\\tnew-radio-tool\\t/data/data/com.termux/files/usr/bin/new-radio-tool\\n" +
                "BIN\\tpython3\\t/data/data/com.termux/files/usr/bin/python3\\n" +
                "BIN\\tpython3\\t/data/data/com.termux/files/usr/bin/python3\\n" +
                "PKG\\tnew-radio-package\\n" +
                "PKG\\tpython\\n" +
                "RT\\tpython3\\tPython 3.12.1\\n"
        )
        assertNotNull(parsed)
        assertEquals(2, parsed!!.executables.size)
        assertTrue(parsed.executableNames.contains("new-radio-tool"))
        assertEquals(listOf("new-radio-package", "python"), parsed.packages)
        assertEquals("Python 3.12.1", parsed.runtimes["python3"])
    }

    @Test
    fun dynamicInventoryParserRejectsBadHeadersAndUnsafePaths() {
        assertNull(parseTermuxInventory("not an inventory"))
        val parsed = parseTermuxInventory(
            "GTINV1\\nBIN\\tbad\\trelative/path\\nPKG\\t\\nRT\\tnode\\tNode v22\\n"
        )
        assertNotNull(parsed)
        assertTrue(parsed!!.executables.isEmpty())
        assertTrue(parsed.packages.isEmpty())
        assertEquals("Node v22", parsed.runtimes["node"])
    }

    @Test
    fun dynamicInventoryCommandDoesNotRequireUsbOrHelperScripts() {
        val command = buildTermuxInventoryCommand()
        assertTrue(command.contains("compgen -c"))
        assertTrue(command.contains("dpkg-query"))
        assertTrue(command.contains("GTINV1"))
        assertFalse(command.contains("ghosttap-probe.sh"))
        assertFalse(command.contains("usb"))
    }

    @Test
    fun directProbeCommandIsHelperFreeAndOnlyEmbedsValidExecutableNames() {
        val command = buildTermuxProbeCommand(listOf("python3", "bash", "nmap", "bad;touch"))
        assertTrue(command.contains("for tool in python3 bash nmap"))
        assertFalse(command.contains("bad;touch"))
        assertFalse(command.contains("ghosttap-probe.sh"))
        assertTrue(command.contains("command -v"))
        assertTrue(command.contains("found=true"))
    }

    @Test
    fun `probe JSON parsing reads true and false per tool`() {
        val parsed = parseProbeToolsJson("""{"python3":true,"git":false,"curl":true}""")
        assertNotNull(parsed)
        assertEquals(true, parsed!!["python3"])
        assertEquals(false, parsed["git"])
        assertEquals(true, parsed["curl"])
    }

    @Test
    fun `probe JSON parsing rejects non-objects`() {
        assertNull(parseProbeToolsJson("not json"))
        assertNull(parseProbeToolsJson("[1, 2]"))
        assertNull(parseProbeToolsJson(""))
        assertEquals(emptyMap<String, Boolean>(), parseProbeToolsJson("{}"))
    }

    @Test
    fun `applyProbeResult marks YES only on a real true answer`() {
        val caps = TermuxRegistry.defaultCapabilities()
        val updated = TermuxRegistry.applyProbeResult(
            caps,
            """{"python3":true,"bash":true,"git":false,"nmap":false}"""
        )
        val byId = updated.associateBy { it.id }
        assertEquals(TermuxCapabilityState.YES, byId["python"]!!.state)
        assertEquals(TermuxCapabilityState.YES, byId["bash"]!!.state)
        // dev probed git (false) and ssh/scp (unanswered): git answered,
        // so the capability is NO, not "couldn't check".
        assertEquals(TermuxCapabilityState.NO, byId["dev"]!!.state)
        // discovery probed nmap (false) and arp-scan/ping (unanswered).
        assertEquals(TermuxCapabilityState.NO, byId["discovery"]!!.state)
        // json probed jq (unanswered) and python3 (true) -> YES.
        assertEquals(TermuxCapabilityState.YES, byId["json"]!!.state)
        // build probed nothing in this answer -> COULD_NOT_CHECK.
        assertEquals(TermuxCapabilityState.COULD_NOT_CHECK, byId["build"]!!.state)
    }

    @Test
    fun `an unparseable probe answer never invents a YES`() {
        val caps = TermuxRegistry.defaultCapabilities()
        val updated = TermuxRegistry.applyProbeResult(caps, "garbage")
        assertTrue(updated.all { it.state == TermuxCapabilityState.COULD_NOT_CHECK })
        assertFalse(updated.any { it.state == TermuxCapabilityState.YES })
    }

    @Test
    fun `argument validation accepts a plain host and refuses a bad address`() {
        val script = TermuxRegistry.scriptById("check-network")!!
        assertNotNull(TermuxRegistry.validateArgs(script, mapOf("host" to "google.com")))
        assertNotNull(TermuxRegistry.validateArgs(script, mapOf("host" to "192.168.1.1")))
        assertNotNull(TermuxRegistry.validateArgs(script, mapOf("host" to "")))
        // The host box wants a website or address — these fail that shape, not a character rule.
        assertNull(TermuxRegistry.validateArgs(script, mapOf("host" to "google.com; rm -rf /")))
        assertNull(TermuxRegistry.validateArgs(script, mapOf("host" to "a|b")))
        assertNull(TermuxRegistry.validateArgs(script, mapOf("host" to "\$(whoami)")))
        assertNull(TermuxRegistry.validateArgs(script, mapOf("host" to "x".repeat(201))))
        assertTrue(TermuxRegistry.validateArgsProblem(script, mapOf("host" to "a;b")).isNotBlank())
    }

    @Test
    fun `a typed command runs exactly as typed, pipes and redirects included`() {
        val script = TermuxRegistry.scriptById(TermuxRegistry.FREE_COMMAND_SCRIPT_ID)!!
        val command = "ls -la ~/storage | grep -i photo > /tmp/photos.txt; echo done"
        val cleaned = TermuxRegistry.validateArgs(script, mapOf("command" to command))
        assertNotNull(cleaned)
        assertEquals(listOf(command), cleaned)
        assertEquals("", TermuxRegistry.validateArgsProblem(script, mapOf("command" to command)))
        // Only an empty command is refused.
        assertNull(TermuxRegistry.validateArgs(script, mapOf("command" to "   ")))
        assertTrue(TermuxRegistry.validateArgsProblem(script, mapOf("command" to "")).isNotBlank())
    }

    @Test
    fun `library JSON parsing reads file names from an array or an object`() {
        assertEquals(
            listOf("my-backup.sh", "ghosttap-hello.sh"),
            parseLibraryJson("""[{"file":"my-backup.sh"},{"file":"ghosttap-hello.sh"}]""")
        )
        assertEquals(
            listOf("my-backup.sh"),
            parseLibraryJson("""{"scripts":[{"file":"my-backup.sh"}]}""")
        )
        assertEquals(emptyList<String>(), parseLibraryJson("not json"))
        assertEquals(emptyList<String>(), parseLibraryJson(""))
        assertEquals(emptyList<String>(), parseLibraryJson("[]"))
        assertEquals(emptyList<String>(), parseLibraryJson("""{"scripts":[]}"""))
    }

    @Test
    fun `script titles come from the file name in plain words`() {
        assertEquals("My Backup", TermuxRegistry.scriptTitleFromFile("my-backup.sh"))
        assertEquals("Check Disk Space", TermuxRegistry.scriptTitleFromFile("check_disk_space.sh"))
        assertEquals("Hello", TermuxRegistry.scriptTitleFromFile("hello.sh"))
        assertEquals("Photos 2026", TermuxRegistry.scriptTitleFromFile("photos-2026.sh"))
    }

    @Test
    fun `merging the library keeps the user's scripts and leaves built-ins out`() {
        val merged = TermuxRegistry.mergeLibrary(
            listOf("my-backup.sh", "ghosttap-hello.sh", "ghosttap-lib.sh", "notes.txt", "my-backup.sh", "check-disk.sh")
        )
        assertEquals(listOf("my-backup.sh", "check-disk.sh"), merged.map { it.fileName })
        assertEquals(listOf("lib:my-backup.sh", "lib:check-disk.sh"), merged.map { it.id })
        assertTrue(merged.all { it.origin == ScriptOrigin.ADDED })
        assertEquals("My Backup", merged[0].title)
        assertEquals("Check Disk", merged[1].title)
        assertTrue(TermuxRegistry.mergeLibrary(emptyList()).isEmpty())
    }

    @Test
    fun `scripts without args need no arguments`() {
        val script = TermuxRegistry.scriptById("hello")!!
        assertEquals(emptyList<String>(), TermuxRegistry.validateArgs(script, emptyMap()))
    }
}
