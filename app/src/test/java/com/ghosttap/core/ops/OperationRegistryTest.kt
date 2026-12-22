package com.ghosttap.core.ops

import com.ghosttap.core.CapabilityRegistry
import com.ghosttap.core.OpResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for the operation registry and its CapabilityRegistry
 * bridge. Pure Kotlin, JUnit 4 — no Android framework, no ViewModels.
 * Test ids use the "test.pkg0." prefix so they can never collide with
 * real capability ids in the shared CapabilityRegistry singleton.
 */
class OperationRegistryTest {

    private fun testOp(
        id: String,
        area: OperationArea = OperationArea.SYSTEM,
        route: String? = null
    ): Operation = Operation(
        id = id,
        title = "Test: $id",
        description = "A test operation that always succeeds.",
        area = area,
        execute = { OpResult(true, "did it", "test evidence") },
        route = route
    )

    @Before
    fun setUp() {
        OperationRegistry.clear()
    }

    @After
    fun tearDown() {
        OperationRegistry.clear()
    }


    @Test
    fun termuxRawInfraredTransmitIsRegisteredAsAnExplicitControlOperation() {
        registerAreaTermuxOperations()
        val operation = OperationRegistry.get("termux.infrared.transmit-raw")
        assertNotNull(operation)
        assertEquals("CONTROL", operation?.riskLevel)
        assertEquals(listOf("frequency_hz", "raw_timings"), operation?.inputs)
        assertFalse(operation?.verified ?: true)
    }

    @Test
    fun flipperEmuOperationsAreRegisteredAsExplicitSimulationOperations() {
        registerAreaTermuxOperations()
        val install = OperationRegistry.get("termux.flipperemu.install")
        val firmware = OperationRegistry.get("termux.flipperemu.download-unleashed")
        val boot = OperationRegistry.get("termux.flipperemu.boot-unleashed")
        val status = OperationRegistry.get("termux.flipperemu.status")
        val command = OperationRegistry.get("termux.flipperemu.command")
        val stop = OperationRegistry.get("termux.flipperemu.stop")
        listOf(install, firmware, boot, status, command, stop).forEach { assertNotNull(it) }
        assertEquals("WRITE", install?.riskLevel)
        assertEquals("WRITE", firmware?.riskLevel)
        assertEquals("CONTROL", boot?.riskLevel)
        assertEquals("READ", status?.riskLevel)
        assertEquals("CONTROL", command?.riskLevel)
        assertEquals("CONTROL", stop?.riskLevel)
        assertEquals(listOf("args"), command?.inputs)
        listOf(install, firmware, boot, status, command, stop).forEach {
            assertFalse(it?.verified ?: true)
        }
        assertTrue(command?.description?.contains("never transmits through physical radios") == true)
    }

    @Test
    fun nativeAndroidDiagnosticsAreRegisteredAsReadOnlyOperations() {
        registerSeedOperations()
        val expected = listOf(
            "native.android.device-summary",
            "native.android.storage",
            "native.android.battery",
            "native.android.network-state"
        )
        expected.forEach { id ->
            val operation = OperationRegistry.get(id)
            assertNotNull("Missing native operation: $id", operation)
            assertEquals("READ", operation?.riskLevel)
            assertFalse(operation?.verified ?: true)
        }
    }

    @Test
    fun explicitOperationCommandResolvesExactIdAndRunPrefix() {
        val op = testOp("native.android.network-state")
        OperationRegistry.register(op)
        assertEquals(op, OperationRegistry.resolveExplicitCommand("native.android.network-state"))
        assertEquals(op, OperationRegistry.resolveExplicitCommand("Run native.android.network-state"))
        assertEquals(op, OperationRegistry.resolveExplicitCommand("execute native.android.network-state"))
    }

    @Test
    fun explicitOperationCommandDoesNotFuzzyMatchOrGuess() {
        OperationRegistry.register(testOp("native.android.network-state"))
        assertNull(OperationRegistry.resolveExplicitCommand("check my network"))
        assertNull(OperationRegistry.resolveExplicitCommand("native.android.network-state now"))
        assertNull(OperationRegistry.resolveExplicitCommand("net.ask-device"))
    }

    @Test
    fun registerAndLookupById() {
        val op = testOp("test.pkg0.lookup")
        OperationRegistry.register(op)
        assertEquals(op, OperationRegistry.get("test.pkg0.lookup"))
    }

    @Test
    fun lookupUnknownIdReturnsNull() {
        assertNull(OperationRegistry.get("test.pkg0.nope"))
    }

    @Test
    fun listReturnsAllInRegistrationOrder() {
        val first = testOp("test.pkg0.first")
        val second = testOp("test.pkg0.second")
        OperationRegistry.register(first)
        OperationRegistry.register(second)
        assertEquals(listOf(first, second), OperationRegistry.all())
    }

    @Test
    fun registeringSameIdKeepsLatest() {
        OperationRegistry.register(testOp("test.pkg0.dup"))
        val updated = testOp("test.pkg0.dup").copy(title = "Updated title")
        OperationRegistry.register(updated)
        assertEquals("Updated title", OperationRegistry.get("test.pkg0.dup")?.title)
        assertEquals(1, OperationRegistry.all().size)
    }

    @Test
    fun listByAreaFilters() {
        OperationRegistry.register(testOp("test.pkg0.ble", OperationArea.BLE))
        OperationRegistry.register(testOp("test.pkg0.net", OperationArea.NETWORK))
        OperationRegistry.register(testOp("test.pkg0.ble2", OperationArea.BLE))
        assertEquals(
            listOf("test.pkg0.ble", "test.pkg0.ble2"),
            OperationRegistry.byArea(OperationArea.BLE).map { it.id }
        )
        assertEquals(
            listOf("test.pkg0.net"),
            OperationRegistry.byArea(OperationArea.NETWORK).map { it.id }
        )
    }

    @Test
    fun areasListsFirstSeenOrder() {
        OperationRegistry.register(testOp("test.pkg0.a", OperationArea.NFC))
        OperationRegistry.register(testOp("test.pkg0.b", OperationArea.BLE))
        OperationRegistry.register(testOp("test.pkg0.c", OperationArea.NFC))
        assertEquals(
            listOf(OperationArea.NFC, OperationArea.BLE),
            OperationRegistry.areas()
        )
    }

    @Test
    fun asCapabilityKeepsIdTitleDetailAndCategory() {
        val op = testOp("test.pkg0.cap", OperationArea.NETWORK)
        val cap = op.asCapability(OperationContext())
        assertEquals("test.pkg0.cap", cap.id)
        assertEquals(op.title, cap.title)
        assertEquals(op.description, cap.detail)
        assertEquals("NETWORK", cap.category)
        assertTrue(cap.readOnly)
        assertEquals("READ", cap.riskLevel)
        assertFalse(cap.verified)
    }

    @Test
    fun asCapabilityPublishesDeclaredInputs() {
        val op = testOp("test.pkg0.inputs").copy(inputs = listOf("command", "targetId"))
        val cap = op.asCapability(OperationContext())
        assertEquals(listOf("command", "targetId"), cap.inputs)
    }

    @Test
    fun asCapabilityPassesDeclaredInputsToOperationContext() = runBlocking {
        val context = OperationContext()
        val op = testOp("test.pkg0.named-input")
            .copy(inputs = listOf("host", "port"))
            .copy(execute = { ctx ->
                OpResult(true, "received", "${ctx.pendingArgs}")
            })
        val result = op.asCapability(context).run(
            mapOf("host" to "192.168.1.42", "port" to "8080", "unrelated" to "ignored")
        )
        assertTrue(result.ok)
        assertEquals("{host=192.168.1.42, port=8080}", result.data)
        assertTrue(context.pendingArgs.isEmpty())
    }

    @Test
    fun asCapabilityForScreenOpNamesItsScreen() {
        val op = testOp("test.pkg0.screen", OperationArea.USB, route = "usb_uart")
        val cap = op.asCapability(OperationContext())
        assertTrue(cap.sourceMethod.contains("usb_uart"))
    }

    @Test
    fun publishMakesOperationsVisibleToCapabilityRegistry() {
        val op = testOp("test.pkg0.published", OperationArea.VISUAL)
        OperationRegistry.register(op)
        OperationRegistry.publishToCapabilityRegistry(OperationContext())
        val cap = CapabilityRegistry.get("test.pkg0.published")
        assertNotNull(cap)
        assertEquals("VISUAL", cap?.category)
        assertEquals(op.title, cap?.title)
    }

    @Test
    fun publishedCapabilityRunsTheOperation() = runBlocking {
        val op = testOp("test.pkg0.runnable")
        OperationRegistry.register(op)
        OperationRegistry.publishToCapabilityRegistry(OperationContext())
        val cap = CapabilityRegistry.get("test.pkg0.runnable")
        assertNotNull(cap)
        val result = cap!!.run(emptyMap())
        assertTrue(result.ok)
        assertEquals("test evidence", result.data)
    }

    @Test
    fun asCapabilityPropagatesCoroutineCancellation() = runBlocking {
        val op = testOp("test.pkg0.cancel").copy(
            execute = { throw CancellationException("operator stopped the task") }
        )
        val cap = op.asCapability(OperationContext())
        try {
            cap.run(emptyMap())
            throw AssertionError("Cancellation must propagate through the capability bridge.")
        } catch (expected: CancellationException) {
            assertEquals("operator stopped the task", expected.message)
        }
    }

    @Test
    fun asCapabilitySeedsPendingChoiceFromStepArgs() = runBlocking {
        // Piece 3: a plan step's args reach the operation through the
        // context's choice channel — this is how the intelligence hands
        // a composed command to termux.run-command.
        val context = OperationContext()
        val op = Operation(
            id = "test.pkg0.choice",
            title = "Test: choice echo",
            description = "Echoes the pending choice back.",
            area = OperationArea.SYSTEM,
            execute = { ctx ->
                val choice = ctx.pendingChoice ?: "(none)"
                OpResult(true, "choice was: $choice")
            }
        )
        val cap = op.asCapability(context)
        val result = cap.run(mapOf("command" to "ping -c 3 192.168.1.42"))
        assertTrue(result.ok)
        assertEquals("choice was: ping -c 3 192.168.1.42", result.summary)
    }

    @Test
    fun asCapabilitySeedsScriptArgsFromArgPrefixedKeys() = runBlocking {
        // Piece 3: "arg.<name>" step args become the operation's named
        // script arguments — how a plan hands a host to a script.
        val context = OperationContext()
        val op = Operation(
            id = "test.pkg0.scriptargs",
            title = "Test: script args echo",
            description = "Echoes the pending args back.",
            area = OperationArea.SYSTEM,
            execute = { ctx ->
                OpResult(true, "args were: ${ctx.pendingArgs}")
            }
        )
        val cap = op.asCapability(context)
        val result = cap.run(
            mapOf("scriptTitle" to "Check the network", "arg.host" to "example.com")
        )
        assertTrue(result.ok)
        assertEquals("args were: {host=example.com}", result.summary)
        // The channel is restored after the run — nothing leaks into
        // the next operation on the same context.
        assertTrue(context.pendingArgs.isEmpty())
        assertNull(context.pendingChoice)
    }

    @Test
    fun asCapabilityRestoresAPreExistingPendingChoice() = runBlocking {
        // A manual run that already had a pending choice (set by the
        // entry screen) is never clobbered by a seeded step arg.
        val context = OperationContext()
        context.pendingChoice = "picked by hand"
        val op = Operation(
            id = "test.pkg0.restore",
            title = "Test: restore",
            description = "Reads the choice, then succeeds.",
            area = OperationArea.SYSTEM,
            execute = { ctx -> OpResult(true, "saw: ${ctx.pendingChoice}") }
        )
        val cap = op.asCapability(context)
        val result = cap.run(mapOf("command" to "ping -c 3 192.168.1.42"))
        assertTrue(result.ok)
        assertEquals("saw: ping -c 3 192.168.1.42", result.summary)
        assertEquals("picked by hand", context.pendingChoice)
    }

    @Test
    fun asCapabilityWithNoChoiceArgsLeavesTheChannelAlone() = runBlocking {
        // Steps for operations that take no choice (host, targetId,
        // …) must not touch pendingChoice.
        val context = OperationContext()
        val op = testOp("test.pkg0.nochoice")
        val cap = op.asCapability(context)
        val result = cap.run(mapOf("host" to "192.168.1.42"))
        assertTrue(result.ok)
        assertNull(context.pendingChoice)
    }

    @Test
    fun aircrackReadinessIsRegisteredAsReadOnlyTermuxOperation() {
        registerAreaTermuxOperations()
        val op = OperationRegistry.get("aircrack.preflight")
        assertNotNull(op)
        assertEquals(OperationArea.TERMUX, op?.area)
        assertEquals("READ", op?.riskLevel)
        assertFalse(op?.verified ?: true)
        assertTrue(op?.description?.contains("read-only") == true)
    }

    @Test
    fun nativeNaturalLanguageIntentsResolveToNativeAndroidOperations() {
        registerSeedOperations()
        val cases = mapOf(
            "show device information" to "native.android.device-summary",
            "how much storage is left" to "native.android.storage",
            "check battery" to "native.android.battery",
            "what network am i on" to "native.android.network-state"
        )
        cases.forEach { (phrase, expectedId) ->
            assertEquals(expectedId, OperationRegistry.resolveNativeIntent(phrase)?.id)
        }
    }

    @Test
    fun nativeNaturalLanguageIntentsDoNotResolveShizukuOperations() {
        registerSeedOperations()
        assertEquals("native.android.battery", OperationRegistry.resolveNativeIntent("battery")?.id)
        assertEquals(null, OperationRegistry.resolveNativeIntent("run processes through shizuku"))
    }

}
