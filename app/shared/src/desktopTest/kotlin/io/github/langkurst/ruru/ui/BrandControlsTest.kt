@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.PhoneTab
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.UnsupportedPlatform
import io.github.langkurst.ruru.core.ControlCategory
import io.github.langkurst.ruru.core.VendorControl
import io.github.langkurst.ruru.vendors.DeviceFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The generic card for each maker's own settings, over that maker's virtual headset (demo mode):
 * every control the headset reports is drawn exactly once, on the page its category names, a change
 * made on screen reaches the headset and comes back through the state, and Bose, which has no such
 * controls, gets no extra panel. (The drawing needs the native Skia library; without it those checks
 * are skipped, the rest still run.)
 */
class BrandControlsTest {
    private val makers = listOf(DeviceFamily.SONY, DeviceFamily.SENNHEISER, DeviceFamily.SOUNDCORE, DeviceFamily.JBL, DeviceFamily.BRAGI)

    /** Ids whose title is not a `vendor_` string: the headset names them itself, or the maker's own name stays. */
    private fun keepsEnglish(id: String) = id.startsWith("sony_eq_band_") || id.startsWith("sony_general_") || id == "sony_dsee"

    private class Shown(val texts: List<String>, val described: Map<String, SemanticsNode>, val tags: List<String>)

    private fun read(scene: ImageComposeScene): Shown {
        val texts = ArrayList<String>()
        val described = LinkedHashMap<String, SemanticsNode>()
        val tags = ArrayList<String>()
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.TestTag)?.let { if (it.startsWith("brand:")) tags += it.removePrefix("brand:") }
            n.config.getOrNull(SemanticsProperties.Text)?.let { texts += it.joinToString("") { part -> part.text } }
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")?.let { described.putIfAbsent(it, n) }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return Shown(texts, described, tags)
    }

    /** Runs [block] with the app in demo mode for [family], drawn [widthDp] wide on one thread that owns the scene. */
    private fun <T> withApp(family: DeviceFamily, widthDp: Int, block: (AppModel, ImageComposeScene?) -> T): T {
        val expectControls = family != DeviceFamily.BOSE
        Locale.setDefault(Locale.ENGLISH)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(UnsupportedPlatform("test"), scope, startInDemo = true, demoFamily = family)
        model.start()
        var stopped = false
        // Stop everything that can change state before the scene closes, as in EqualiserPageTest.
        fun stopSources() {
            if (stopped) return
            stopped = true
            model.stop()
            scope.cancel()
        }
        val ui = Executors.newSingleThreadExecutor { Thread(it, "brand-controls-test-ui").apply { isDaemon = true } }
        try {
            runBlocking {
                withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected && (!expectControls || it.headset.vendorControls.isNotEmpty()) } }
            }
            return ui.submit<T> {
                val scene = try {
                    ImageComposeScene(width = widthDp, height = 2400, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                        RuruTheme(dark = true) { RuruScreen(model, "0.0.0") }
                    }
                } catch (e: UnsatisfiedLinkError) {
                    println("skipped: no native Skia here (${e.message})")
                    null
                }
                try {
                    scene?.let { for (i in 0..10) it.render(i * 50_000_000L) }
                    block(model, scene)
                } finally {
                    stopSources()
                    // Compose's own RectManager sometimes loses a node while the scene is torn down ("LayoutNode n not
                    // found in RectList", seen on CI on main too). The test body has already run by now, and its own
                    // failures still count.
                    try {
                        scene?.close()
                    } catch (e: IllegalArgumentException) {
                        if (e.message?.contains("RectList") != true) throw e
                        println("ignored Compose's RectList error while closing the scene: ${e.message}")
                    }
                }
            }.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } finally {
            ui.shutdown()
            stopSources()
        }
    }

    private var clock = 600_000_000L
    private fun ImageComposeScene.frames(n: Int = 24) = repeat(n) { render(clock); clock += 50_000_000L }

    private fun controlsOf(model: AppModel) = model.controller.value.state.value.headset.vendorControls

    @Test
    fun `every maker reports controls and each is in exactly one row`() {
        for (family in makers) {
            withApp(family, 1100) { model, _ ->
                val controls = controlsOf(model)
                assertTrue(controls.isNotEmpty(), "$family reports no controls")
                val rows = planBrandRows(controls)
                assertEquals(controls.map { it.id }.sorted(), rows.flatMap { it.ids }.sorted(), "$family: a control is missing from the rows or in two of them")
                assertEquals(controls.size, controls.map { it.id }.toSet().size, "$family: two controls share an id")
                println("$family: ${controls.size} controls (sound ${controls.count { it.category == ControlCategory.SOUND }}, buttons ${controls.count { it.category == ControlCategory.CONTROLS }}, general ${controls.count { it.category == ControlCategory.GENERAL }})")
            }
        }
    }

    @Test
    fun `every control is drawn exactly once, on the page of its category, in the wide layout`() {
        for (family in makers) {
            withApp(family, 1100) { model, scene ->
                scene ?: return@withApp
                val controls = controlsOf(model)
                model.page.value = DeskPage.Sound
                scene.frames()
                val sound = read(scene)
                model.page.value = DeskPage.Settings
                scene.frames()
                val settings = read(scene)
                assertEquals(controls.filter { it.category == ControlCategory.SOUND }.map { it.id }.sorted(), sound.tags.sorted(), "$family: the Sound page")
                assertEquals(controls.filter { it.category != ControlCategory.SOUND }.map { it.id }.sorted(), settings.tags.sorted(), "$family: the Settings page")
                for (c in controls) {
                    // Each control's own words are on its page: its title (or its translation, here English).
                    val here = if (c.category == ControlCategory.SOUND) sound else settings
                    assertTrue(c.title in here.texts, "$family: '${c.title}' is not written on its page")
                }
            }
        }
    }

    @Test
    fun `every control is drawn exactly once on the phone's Headphones and More tabs`() {
        for (family in makers) {
            withApp(family, 400) { model, scene ->
                scene ?: return@withApp
                val controls = controlsOf(model)
                model.tab.value = PhoneTab.Headphones
                scene.frames()
                val headphones = read(scene)
                model.tab.value = PhoneTab.More
                scene.frames()
                val more = read(scene)
                assertEquals(controls.filter { it.category == ControlCategory.SOUND }.map { it.id }.sorted(), headphones.tags.sorted(), "$family: the Headphones tab")
                assertEquals(controls.filter { it.category != ControlCategory.SOUND }.map { it.id }.sorted(), more.tags.sorted(), "$family: the More tab")
            }
        }
    }

    @Test
    fun `a switch changed on screen reaches the virtual headset and comes back through the state`() {
        for (family in makers) {
            withApp(family, 1100) { model, scene ->
                scene ?: return@withApp
                val target = controlsOf(model).firstOrNull { it.options == null && it.range == null && it.value != null && it.enabled && !it.readOnly }
                    ?: return@withApp
                model.page.value = if (target.category == ControlCategory.SOUND) DeskPage.Sound else DeskPage.Settings
                scene.frames()
                val node = read(scene).described[target.title] ?: error("$family: no switch named '${target.title}' on screen")
                val before = target.value
                val click = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: error("$family: '${target.title}' has no click")
                click()
                val after = runBlocking {
                    withTimeout(10_000) {
                        model.controller.value.state.first { s -> s.headset.vendorControls.first { it.id == target.id }.value != before }
                    }
                }.headset.vendorControls.first { it.id == target.id }.value
                assertEquals(1 - before!!, after, "$family: '${target.title}' did not flip on the headset")
                scene.frames()
                val node2 = read(scene).described[target.title]
                assertTrue(node2 != null, "$family: the switch vanished after the change")
            }
        }
    }

    @Test
    fun `a choice and a slider change reach the virtual headset too`() {
        for (family in makers) {
            withApp(family, 1100) { model, scene ->
                scene ?: return@withApp
                val controller = model.controller.value
                // The same call the segmented row, the list and the slider make.
                controlsOf(model).firstOrNull { it.options != null && it.options!!.size >= 2 && it.value != null && !it.readOnly }?.let { c ->
                    val next = (c.value!! + 1) % c.options!!.size
                    controller.setVendorControl(c.id, next)
                    val got = runBlocking { withTimeout(10_000) { controller.state.first { s -> s.headset.vendorControls.first { it.id == c.id }.value == next } } }
                    assertEquals(next, got.headset.vendorControls.first { it.id == c.id }.value, "$family: choice ${c.id}")
                }
                controlsOf(model).firstOrNull { it.range != null && it.value != null && !it.readOnly }?.let { c ->
                    val r = c.range!!
                    val next = if (c.value!! < r.last) c.value!! + 1 else c.value!! - 1
                    controller.setVendorControl(c.id, next, debounce = true)
                    val got = runBlocking { withTimeout(10_000) { controller.state.first { s -> s.headset.vendorControls.first { it.id == c.id }.value == next } } }
                    assertEquals(next, got.headset.vendorControls.first { it.id == c.id }.value, "$family: slider ${c.id}")
                }
            }
        }
    }

    @Test
    fun `a slider dragged on screen sends its last value once`() {
        withApp(DeviceFamily.SONY, 1100) { model, scene ->
            scene ?: return@withApp
            val c = controlsOf(model).first { it.id == "sony_ambient_level" }
            model.page.value = DeskPage.Sound
            scene.frames()
            val node = read(scene).described[c.title] ?: error("no slider named '${c.title}'")
            val setProgress = node.config.getOrNull(SemanticsActions.SetProgress)?.action ?: error("the slider has no progress action")
            val target = if (c.value!! < c.range!!.last) c.value!! + 1 else c.value!! - 1
            setProgress(target.toFloat())
            val got = runBlocking { withTimeout(10_000) { model.controller.value.state.first { s -> s.headset.vendorControls.first { it.id == c.id }.value == target } } }
            assertEquals(target, got.headset.vendorControls.first { it.id == c.id }.value)
        }
    }

    @Test
    fun `Bose has none of these panels and no brand controls`() {
        withApp(DeviceFamily.BOSE, 1100) { model, scene ->
            assertTrue(controlsOf(model).isEmpty())
            scene ?: return@withApp
            model.page.value = DeskPage.Sound
            scene.frames()
            val shown = read(scene)
            assertTrue(shown.tags.isEmpty(), "a brand row showed on Bose")
            assertTrue("Noise and sound" !in shown.texts && "Buttons and touch" !in shown.texts, "a brand panel showed on Bose")
            model.page.value = DeskPage.Settings
            scene.frames()
            assertTrue(read(scene).tags.isEmpty(), "a brand row showed on Bose's Settings page")
        }
    }

    @Test
    fun `the headset's controls all have a vendor string in English that says the same as the code`() {
        val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val dir = File(root, "app/shared/src/commonMain/composeResources/values")
        val english = HashMap<String, String>()
        for (f in dir.listFiles { f -> f.name.startsWith("strings") && f.extension == "xml" }!!) {
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement.childNodes
            for (i in 0 until nodes.length) (nodes.item(i) as? org.w3c.dom.Element)?.let { english[it.getAttribute("name")] = it.textContent }
        }
        for (family in makers) {
            withApp(family, 1100) { model, _ ->
                for (c in controlsOf(model)) {
                    if (keepsEnglish(c.id)) continue
                    val text = english["vendor_${c.id}"] ?: error("$family: no string vendor_${c.id} (title '${c.title}')")
                    assertEquals(c.title, text, "$family: vendor_${c.id} differs from the code")
                }
            }
        }
    }

    @Test
    fun `a row with no value, a switched off row and a read-only row are drawn`() {
        withApp(DeviceFamily.JBL, 1100) { model, _ ->
            val odd = listOf(
                VendorControl("a_switch", "No answer switch", value = null),
                VendorControl("a_off", "Off row", "Why it is off", value = 1, enabled = false, disabledReason = "Needs noise cancelling on"),
                VendorControl("a_read", "Read only row", value = 1, options = listOf("One", "Two", "Three"), readOnly = true),
                VendorControl("a_level", "Level", value = null, range = 0..5),
                VendorControl("a_list", "Long list", value = 6, options = (1..8).map { "Choice $it" }),
            )
            val plan = planBrandRows(odd)
            assertEquals(odd.map { it.id }, plan.flatMap { it.ids })
            assertEquals(Kind.VALUE, (plan[2] as BrandRow.Single).kind)
            assertEquals(Kind.LIST, (plan[4] as BrandRow.Single).kind)
            assertEquals(Kind.SEGMENTED, kindOfForTest(VendorControl("b", "B", value = 0, options = listOf("Off", "Low", "High"))))
            val bands = (0..4).map { VendorControl("band$it", "B$it", value = 0, range = -6..6, unit = "dB") }
            assertTrue(planBrandRows(bands).single() is BrandRow.Bands, "five bands with one range are one block")
            assertTrue(planBrandRows(bands.take(2)).all { it is BrandRow.Single }, "two levels are ordinary rows")
            val ui = Executors.newSingleThreadExecutor { Thread(it, "brand-odd-test-ui").apply { isDaemon = true } }
            try {
                ui.submit {
                    val scene = try {
                        ImageComposeScene(width = 500, height = 900, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                            RuruTheme(dark = true) { Panel("Odd") { BrandRows(odd + bands, model.controller.value) } }
                        }
                    } catch (e: UnsatisfiedLinkError) {
                        return@submit
                    }
                    try {
                        scene.frames()
                        val shown = read(scene).texts
                        for (t in listOf("No answer switch", "Off row", "Why it is off".let { "Needs noise cancelling on" }, "Read only row", "Two", "Not reported", "Level", "Long list")) {
                            assertTrue(shown.contains(t), "'$t' is not drawn: $shown")
                        }
                        assertEquals(5, shown.count { it == "0 dB" }, "each band shows its value")
                    } finally {
                        scene.close()
                    }
                }.get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            } finally {
                ui.shutdown()
            }
        }
    }

    private fun kindOfForTest(c: VendorControl): Kind = (planBrandRows(listOf(c)).single() as BrandRow.Single).kind
}
