package io.github.langkurst.ruru.app.tools

import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.DemoHeadsets
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.core.DeviceInfo
import io.github.langkurst.ruru.core.HeadphoneCapabilities
import io.github.langkurst.ruru.core.HeadphoneEq
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.core.ListeningMode
import io.github.langkurst.ruru.link.Logging
import io.github.langkurst.ruru.vendors.DeviceFamily
import io.github.langkurst.ruru.vendors.HeadsetCommand
import io.github.langkurst.ruru.vendors.VendorRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Test my headphones": what it reads, what it changes and puts back, and what leaves the device. */
class HeadphoneTestTest {
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        Logging.sink = { _, _, _, _ -> }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    /** Bose headphones that do what they are told, unless [refuse] or [ignore] says otherwise. */
    private class FakeHeadset(start: HeadphoneState = bose(), demo: Boolean = false) : TestHeadset {
        override val state = MutableStateFlow(AppState(phase = Phase.Connected, headset = start, platformName = "Windows", demo = demo))
        val sent = ArrayList<HeadsetCommand>()
        var refuse: (HeadsetCommand) -> Boolean = { false }
        var ignore: (HeadsetCommand) -> Boolean = { false }
        var lines = listOf("[1.1] a: 2 bytes 01 02", "[1.2] b: no reply", "[1.3] c: refused (FuncNotSupp)")

        override suspend fun send(command: HeadsetCommand): Boolean {
            sent += command
            if (refuse(command)) return false
            if (!ignore(command)) set {
                when (command) {
                    is HeadsetCommand.SetMode -> it.copy(currentModeIndex = command.index)
                    is HeadsetCommand.SetEq -> it.copy(eq = command.eq)
                    is HeadsetCommand.SetVolume -> it.copy(volume = command.level)
                    is HeadsetCommand.SetNoise -> it.copy(noise = command.settings)
                    else -> error("the test sent $command")
                }
            }
            return true
        }

        override suspend fun scan() = lines
        fun set(change: (HeadphoneState) -> HeadphoneState) = state.update { it.copy(headset = change(it.headset)) }
        val now get() = state.value.headset
    }

    private class FakeSender : TestSender {
        val bodies = ArrayList<String>()
        val removed = ArrayList<String>()
        var answer = TestAnswer(counted = true, testers = 3, needed = 5)
        var fails = false
        override suspend fun send(body: String): TestAnswer {
            if (fails) error("offline")
            bodies += body
            return answer
        }

        override suspend fun remove(body: String) {
            if (fails) error("offline")
            removed += body
        }
    }

    private fun test(h: TestHeadset, sender: TestSender = FakeSender(), settings: MemorySettingsStore = MemorySettingsStore(), answerMs: Long = 5_000) =
        HeadphoneTest(h, settings, sender, "0.3.9", scope, settleMs = 200, answerMs = answerMs)

    private fun HeadphoneTest.await(what: String, check: (TestUi) -> Boolean): TestUi = runBlocking {
        try {
            withTimeout(20_000) { ui.first(check) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("never $what: ${ui.value}")
        }
    }

    private fun HeadphoneTest.looked(): TestResult {
        look()
        return await("looked") { it.phase == TestPhase.Ready }.result!!
    }

    private fun HeadphoneTest.asked(part: TestPart) = await("asked about $part") { val p = it.phase; p is TestPhase.Trying && p.moment == TestPhase.Moment.ASKING && p.step.part == part }

    @Test
    fun `a firmware text that could be an address or a serial number is left out`() {
        for (v in listOf("04aabbccddee", "0123456789012345", "04-aa-bb-cc-dd-ee", "1.0-1234567", "my words", null)) assertEquals("", TestWire.firmwareOf(v), "$v")
        for (v in listOf("1.6.7+g6ebabd2", "10.12.12+ga927c9a", "1.0.4+g1234567", "2.3.1", "01.91", "8.2.20-11538")) assertEquals(v, TestWire.firmwareOf(v))
    }

    @Test
    fun `the first test sends the headphones nothing and counts what they answered`() {
        val h = FakeHeadset()
        val result = test(h).looked()
        assertEquals(emptyList(), h.sent)
        assertEquals("Bose", result.maker)
        assertEquals("QuietComfort Ultra Headphones", result.model)
        assertEquals(3, result.reads)
        assertEquals(1, result.answered)
        assertEquals("windows", result.system)
        assertTrue(Feature.EQUALISER in result.works && Feature.MULTIPOINT in result.missing)
        assertEquals(emptySet(), result.works.toSet().intersect(result.missing.toSet()))
    }

    @Test
    fun `a press on another page is the first test, and a result that is showing stays`() {
        val h = FakeHeadset()
        val sender = FakeSender()
        val t = test(h, sender)
        t.open()
        val first = t.await("looked") { it.phase == TestPhase.Ready }
        assertTrue(first.arriving, "the panel is told to come into view")
        assertEquals(1, first.result!!.answered)
        t.arrived()
        assertFalse(t.ui.value.arriving)
        // Coming back while a result is on the panel only shows it again, so the second test's answers are not thrown away.
        t.open()
        assertTrue(t.ui.value.result === first.result && t.ui.value.phase == TestPhase.Ready && t.ui.value.arriving)
        assertEquals(emptyList(), h.sent)
        assertEquals(emptyList(), sender.bodies)
    }

    @Test
    fun `nothing is uploaded until Send and then only the fields on the screen`() {
        val sender = FakeSender()
        val settings = MemorySettingsStore()
        val t = test(FakeHeadset(), sender, settings)
        t.watch()
        t.looked()
        assertEquals(emptyList(), sender.bodies)
        assertNull(settings.getString(HeadphoneTest.INSTALL_KEY), "the random id is made at the first Send")
        t.send()
        val ui = t.await("sent") { it.answer != null }
        assertEquals(3, ui.answer?.testers)
        assertTrue(ui.onList)
        val body = Json.parseToJsonElement(sender.bodies.single()).jsonObject
        assertEquals(setOf("v", "install", "maker", "model", "firmware", "system", "app", "reads", "answered", "works", "missing", "tries"), body.keys)
        assertTrue(Regex("^[0-9a-f]{32}$").matches(body.getValue("install").jsonPrimitive.content))
        assertTrue(body.getValue("works").jsonArray.any { it.jsonPrimitive.content == "equaliser" })
        for (private in listOf("Alex", "SERIAL123", "AA:BB", "01 02")) assertFalse(private in sender.bodies.single(), "$private was sent")

        // A second press sends nothing more.
        t.send()
        assertEquals(1, sender.bodies.size)

        t.takeBack()
        t.await("taken back") { it.takenBack && !it.onList }
        val removed = Json.parseToJsonElement(sender.removed.single()).jsonObject
        assertEquals(setOf("install", "maker", "model"), removed.keys)
        assertEquals(body["install"], removed["install"])
    }

    @Test
    fun `a send that fails says so and can be pressed again`() {
        val sender = FakeSender().apply { fails = true }
        val t = test(FakeHeadset(), sender)
        t.looked()
        t.send()
        assertFalse(t.await("failed") { it.problem == TestProblem.SEND_FAILED }.onList)
        sender.fails = false
        t.send()
        t.await("sent") { it.answer != null }
    }

    @Test
    fun `the demo headphones never send and never leave a note`() {
        val sender = FakeSender()
        val settings = MemorySettingsStore()
        val t = test(FakeHeadset(demo = true), sender, settings)
        t.looked()
        t.send()
        t.takeBack()
        t.tryChanges()
        t.asked(TestPart.MODE)
        assertFalse(settings.contains(HeadphoneTest.UNDO_KEY))
        t.stop()
        t.await("stopped") { it.phase == TestPhase.Ready }
        assertTrue(sender.bodies.isEmpty() && sender.removed.isEmpty())
        assertNull(settings.getString(HeadphoneTest.INSTALL_KEY))
    }

    @Test
    fun `the second test changes one setting at a time and puts each back before the next`() {
        val h = FakeHeadset()
        val before = h.now
        val settings = MemorySettingsStore()
        val t = test(h, settings = settings)
        t.looked()
        t.tryChanges()

        t.asked(TestPart.MODE)
        assertEquals(before.copy(currentModeIndex = 1), h.now)
        assertTrue(settings.contains(HeadphoneTest.UNDO_KEY))
        t.answer(Heard.YES)

        t.asked(TestPart.BASS)
        assertEquals(before.copy(eq = HeadphoneEq(-3, 1, -1)), h.now)
        t.answer(Heard.NO)

        t.asked(TestPart.VOLUME)
        assertEquals(before.copy(volume = 9), h.now)
        t.answer(Heard.SKIPPED)

        val ui = t.await("finished") { it.phase == TestPhase.Ready }
        assertEquals(before, h.now)
        assertEquals(listOf(TestTry(TestPart.MODE, Heard.YES, true), TestTry(TestPart.BASS, Heard.NO, true), TestTry(TestPart.VOLUME, Heard.SKIPPED, true)), ui.result?.tries)
        assertFalse(settings.contains(HeadphoneTest.UNDO_KEY))
        assertEquals(6, h.sent.size, "each change once and each way back once: ${h.sent}")
    }

    @Test
    fun `Stop and no answer both put the setting back`() {
        val h = FakeHeadset()
        val before = h.now
        val t = test(h)
        t.looked()
        t.tryChanges()
        t.asked(TestPart.MODE)
        t.stop()
        assertEquals(1, t.await("stopped") { it.phase == TestPhase.Ready }.result?.tries?.size)
        assertEquals(before, h.now)

        val quiet = test(h, answerMs = 50)
        quiet.looked()
        quiet.tryChanges()
        val ui = quiet.await("timed out") { it.phase == TestPhase.Ready && it.result?.tries?.size == 3 }
        assertTrue(ui.result!!.tries.all { it.heard == Heard.SKIPPED && it.back })
        assertEquals(before, h.now)
    }

    @Test
    fun `closing the screen in the middle still puts the setting back`() {
        val h = FakeHeadset()
        val before = h.now
        val own = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val t = HeadphoneTest(h, MemorySettingsStore(), FakeSender(), "0.3.9", own, settleMs = 200, answerMs = 5_000)
        t.looked()
        t.tryChanges()
        t.asked(TestPart.MODE)
        assertNotEquals(before, h.now)
        t.close()
        runBlocking { withTimeout(5_000) { h.state.first { it.headset == before } } }
    }

    @Test
    fun `a change the headphones refuse is reported and they are left as they were`() {
        val h = FakeHeadset().apply { refuse = { it is HeadsetCommand.SetEq } }
        val before = h.now
        val t = test(h)
        t.looked()
        t.tryChanges()
        t.asked(TestPart.MODE)
        t.answer(Heard.YES)
        t.asked(TestPart.VOLUME)
        t.answer(Heard.YES)
        val tries = t.await("finished") { it.phase == TestPhase.Ready }.result!!.tries
        assertEquals(TestTry(TestPart.BASS, Heard.REFUSED, true), tries[1])
        assertEquals(before, h.now)
    }

    @Test
    fun `a setting that will not go back stops the test, is named, and is tried again at the next connection`() {
        val h = FakeHeadset()
        val settings = MemorySettingsStore()
        val from = h.now.currentModeIndex
        h.ignore = { it == HeadsetCommand.SetMode(from!!) }
        val t = test(h, settings = settings)
        t.watch()
        t.looked()
        t.tryChanges()
        t.asked(TestPart.MODE)
        t.answer(Heard.YES)
        val ui = t.await("stopped") { it.phase == TestPhase.Ready }
        assertEquals(TestProblem.NOT_PUT_BACK, ui.problem)
        assertEquals(listOf(TestTry(TestPart.MODE, Heard.YES, false)), ui.result?.tries)
        assertTrue(settings.contains(HeadphoneTest.UNDO_KEY))

        h.ignore = { false }
        h.state.update { it.copy(phase = Phase.NoHeadset(null)) }
        runBlocking { delay(50) }
        h.state.update { it.copy(phase = Phase.Connected) }
        t.await("put back late") { it.putBackLate }
        assertEquals(from, h.now.currentModeIndex)
        assertFalse(settings.contains(HeadphoneTest.UNDO_KEY))
    }

    @Test
    fun `a note from a closed app is undone only on the same model and only if the headphones still show the change`() {
        fun start(note: List<String>, h: FakeHeadset): MemorySettingsStore {
            val settings = MemorySettingsStore().apply { putStringList(HeadphoneTest.UNDO_KEY, note) }
            test(h, settings = settings).watch()
            runBlocking { delay(600) }
            return settings
        }
        val model = "QuietComfort Ultra Headphones"
        val left = FakeHeadset(bose().copy(volume = 9))
        assertFalse(start(listOf(model, "volume=15>9"), left).contains(HeadphoneTest.UNDO_KEY))
        assertEquals(15, left.now.volume)

        val moved = FakeHeadset(bose().copy(volume = 4))
        assertFalse(start(listOf(model, "volume=15>9"), moved).contains(HeadphoneTest.UNDO_KEY))
        assertEquals(4, moved.now.volume, "the person's own volume stays")
        assertTrue(moved.sent.isEmpty())

        val other = FakeHeadset(bose().copy(volume = 9))
        assertTrue(start(listOf("WH-1000XM5", "volume=15>9"), other).contains(HeadphoneTest.UNDO_KEY))
        assertTrue(other.sent.isEmpty())

        val broken = FakeHeadset(bose().copy(volume = 15))
        assertFalse(start(listOf(model, "volume=9>31"), broken).contains(HeadphoneTest.UNDO_KEY), "a note that would raise the volume from a test is not one of ours")
        assertTrue(broken.sent.isEmpty())
    }

    @Test
    fun `a setting the person moves during the question stays where they put it`() {
        val h = FakeHeadset()
        val t = test(h)
        t.looked()
        t.tryChanges()
        t.asked(TestPart.MODE)
        t.answer(Heard.YES)
        t.asked(TestPart.BASS)
        t.answer(Heard.YES)
        t.asked(TestPart.VOLUME)
        h.set { it.copy(volume = 5) }
        t.answer(Heard.YES)
        val ui = t.await("finished") { it.phase == TestPhase.Ready }
        assertEquals(5, h.now.volume)
        assertTrue(ui.result!!.tries.all { it.back })
        assertNull(ui.problem)
    }

    @Test
    fun `the volume only ever goes down and a quiet headset is left alone`() {
        for (max in listOf(10, 31, 100)) for (now in 0..max) {
            val step = TestPlan.volume(bose().copy(volume = now, volumeMax = max)) ?: continue
            assertTrue(step.to in 1 until now, "$now of $max went to ${step.to}")
        }
        assertNull(TestPlan.volume(bose().copy(volume = 3)))
        assertNull(TestPlan.volume(bose().copy(volume = null)))
        assertNull(TestPlan.volume(bose().copy(volumeMax = null)))
    }

    @Test
    fun `the bass stays in the headphones' range from every starting point`() {
        for (range in listOf(-10..10, -6..6)) for (bass in range) {
            val step = assertNotNull(TestPlan.bass(bose().copy(eq = HeadphoneEq(bass, 2, 3), eqRange = range)))
            assertTrue(step.to.bass in range && step.to.bass != bass)
            assertEquals(2 to 3, step.to.mid to step.to.treble)
        }
    }

    @Test
    fun `a saved mode's noise is never written again`() {
        val custom = ListeningMode(index = 5, name = "Mine", isPreset = false, isEditable = true, isConfigured = true)
        val h = bose()
        assertNull(TestPlan.mode(h.copy(modes = h.modes + custom, currentModeIndex = 5))?.noise)
    }

    @Test
    fun `every maker's demo headphones can be tested, and are exactly as before afterwards`() {
        val families = DeviceFamily.entries.filter { it != DeviceFamily.GENERIC && (it == DeviceFamily.BOSE || it == DeviceFamily.APPLE_ADVERT || VendorRegistry.forFamily(it)?.virtual() != null) }
        assertTrue(families.size >= 6)
        for (family in families) {
            val controller = HeadsetController(DemoHeadsets.platform(family), scope, demo = true, advertPauseMs = 20)
            controller.start()
            try {
                runBlocking { withTimeout(30_000) { controller.state.first { it.phase == Phase.Connected && it.headset.info?.modelName != null } } }
                runBlocking { delay(500) }
                val t = HeadphoneTest(controller, MemorySettingsStore(), FakeSender(), "0.3.9")
                val result = t.looked()
                assertTrue(result.maker in TestWire.MAKERS, "$family: maker ${result.maker}")
                assertNotNull(result.model, "$family has no model")
                if (family == DeviceFamily.APPLE_ADVERT) assertEquals(0, result.reads) else assertTrue(result.answered in 1..result.reads, "$family answered ${result.answered} of ${result.reads}")

                fun shown() = controller.state.value.headset.let { listOf(it.currentModeIndex, it.eq, it.volume, it.noise) }
                val before = shown()
                val steps = TestPlan.steps(controller.state.value.headset)
                if (family == DeviceFamily.BOSE) assertEquals(TestPart.entries, steps.map { it.part }) else assertTrue(steps.all { it.part == TestPart.MODE }, "$family: $steps")
                if (steps.isEmpty()) continue
                t.tryChanges()
                for (step in steps) {
                    t.asked(step.part)
                    assertNotEquals(before, shown(), "$family: ${step.part} changed nothing")
                    t.answer(Heard.YES)
                }
                val ui = t.await("$family finished") { it.phase == TestPhase.Ready }
                assertTrue(ui.result!!.tries.size == steps.size && ui.result!!.tries.all { it.back }, "$family: ${ui.result!!.tries}")
                assertEquals(before, shown(), "$family is not as it was")
                t.close()
            } finally {
                controller.stop()
            }
        }
    }

    @Test
    fun `a name a person gave their headphones is never the model`() {
        fun model(maker: DeviceInfo, name: String) = TestWire.resultOf(AppState(phase = Phase.Connected, platformName = "Windows", headset = HeadphoneState(info = maker, capabilities = HeadphoneCapabilities(ownSettings = true)).let { it.copy(connection = it.connection.copy(deviceName = name)) }), emptyList(), "0.3.9").model
        assertEquals("JBL Tune 770NC", model(DeviceInfo(modelName = "JBL Tune 770NC"), "JBL Tune 770NC"))
        assertNull(model(DeviceInfo(modelName = "Alex's kitchen buds"), "JBL Alex's kitchen buds"))
    }

    @Test
    fun `the list's answers are read, and anything else is a failure`() {
        assertEquals(TestAnswer(true, testers = 4, needed = 5), TestWire.parseAnswer("""{"ok":true,"counted":true,"testers":4,"needed":5}"""))
        assertEquals(TestAnswer(true, waiting = true), TestWire.parseAnswer("""{"ok":true,"counted":true,"waiting":true}"""))
        assertEquals(TestAnswer(false), TestWire.parseAnswer("""{"ok":true,"counted":false}"""))
        for (bad in listOf("", "<html>", "[]", "{}", """{"ok":false}""", """{"ok":"true","counted":true}""", """{"ok":true,"counted":true}""", """{"ok":true,"counted":true,"testers":-1,"needed":5}"""))
            assertNull(TestWire.parseAnswer(bad), bad)
    }

    @Test
    fun `an undo note survives being written and read`() {
        val steps = TestPlan.steps(bose())
        assertEquals(3, steps.size)
        for (step in steps) {
            val back = assertNotNull(TestStep.parse(step.note()))
            assertEquals(step.restore, back.restore)
            assertEquals(step.note(), back.note())
        }
        for (bad in listOf("", "mode", "mode=1", "mode=a>b", "bass=1,2>3,4", "bass=1,2,3>4,5,60", "name=1>2")) assertNull(TestStep.parse(bad), bad)
    }

    private companion object {
        fun bose() = HeadphoneState(
            capabilities = HeadphoneCapabilities(ownSettings = true, listeningModes = true),
            info = DeviceInfo(modelName = "QuietComfort Ultra Headphones", serialNumber = "SERIAL123", firmwareVersion = "1.6.7"),
            modes = listOf(
                ListeningMode(index = 0, name = "Quiet", isPreset = true, isEditable = false, isConfigured = true),
                ListeningMode(index = 1, name = "Aware", isPreset = true, isEditable = false, isConfigured = true),
            ),
            currentModeIndex = 0,
            eq = HeadphoneEq(2, 1, -1), eqRange = -10..10,
            volume = 15, volumeMax = 31,
        ).let { it.copy(connection = it.connection.copy(deviceName = "Alex's Bose QC Ultra", deviceAddress = "AA:BB:CC:DD:EE:FF")) }
    }
}
