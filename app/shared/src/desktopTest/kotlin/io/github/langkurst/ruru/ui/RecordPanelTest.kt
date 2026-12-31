@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Feature
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.record.BatteryUse
import io.github.langkurst.ruru.app.record.FirmwareChange
import io.github.langkurst.ruru.app.record.MonthOfUse
import io.github.langkurst.ruru.app.record.PairLook
import io.github.langkurst.ruru.app.record.PairRecord
import io.github.langkurst.ruru.app.record.PairRecords
import io.github.langkurst.ruru.core.ConnectionState
import io.github.langkurst.ruru.core.ConnectionStatus
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.ui.pages.LocalPairRecords
import io.github.langkurst.ruru.ui.pages.RecordPanel
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "This pair" on the Devices page: the figures it shows, and that its switch deletes the record. (Needs the native Skia library; without it the checks are skipped.) */
class RecordPanelTest {
    private val state = AppState(phase = Phase.Connected, headset = HeadphoneState(connection = ConnectionState(ConnectionStatus.CONNECTED, "Bose QC Ultra")))
    private val worn = PairRecord(
        "2026-10-04",
        PairLook("2.0+gabc1234", emptySet(), emptyMap()),
        listOf(MonthOfUse("1.0", "2026-10", BatteryUse(100, 1_260)), MonthOfUse("2.0+gabc1234", "2026-12", BatteryUse(120, 1_224))),
        listOf(FirmwareChange("2026-12-02", "1.0", "2.0+gabc1234", lost = setOf(Feature.VOICE_PROMPTS), gained = emptySet(), changed = emptySet())),
    )

    private fun records(pair: PairRecord?) = PairRecords.inMemory(emptyMap(), demo = false).let { empty ->
        if (pair == null) empty else PairRecords.inMemory(mapOf(empty.keyOf(state)!! to pair), demo = false)
    }

    private fun withPanel(records: PairRecords, block: (texts: (String) -> List<String>, flip: () -> Unit) -> Unit) {
        Locale.setDefault(Locale.ENGLISH)
        val scene = try {
            ImageComposeScene(800, 600, Density(1f)) { RuruTheme(dark = true) { CompositionLocalProvider(LocalPairRecords provides records) { RecordPanel(state) } } }
        } catch (e: UnsatisfiedLinkError) {
            return
        }
        try {
            var t = 0L
            fun nodes(): List<SemanticsNode> {
                scene.render(t).close(); t += 16_000_000
                val all = ArrayList<SemanticsNode>()
                fun walk(n: SemanticsNode) { all += n; n.children.forEach(::walk) }
                scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
                return all
            }
            fun texts() = nodes().mapNotNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } }
            block(
                { until ->
                    val end = System.nanoTime() + 10_000_000_000L
                    while (texts().none { until in it } && System.nanoTime() < end) Thread.sleep(10)
                    texts().also { all -> assertTrue(all.any { until in it }, "never saw '$until' in $all") }
                },
                { nodes().first { SemanticsProperties.ToggleableState in it.config }.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke() },
            )
        } finally {
            scene.close()
        }
    }

    @Test
    fun `it says how long the battery lasts, what it was before and what the update took`() = withPanel(records(worn)) { texts, _ ->
        val all = texts("about 17 hours")
        assertTrue(all.any { "Version 1.0 lasted about 21 hours." in it }, "$all")
        assertTrue("Updated from 1.0 to 2.0" in all, "without the build code: $all")
        assertTrue(all.any { it.startsWith("Not there since: Voice prompts.") }, "$all")
    }

    @Test
    fun `it says so while the battery life isn't known`() = withPanel(records(null)) { texts, _ -> texts("Not known yet") }

    @Test
    fun `the switch deletes the record and hides the figures`() {
        val records = records(worn)
        withPanel(records) { texts, flip ->
            texts("about 17 hours")
            flip()
            assertEquals(emptyMap(), records.records.value)
            assertFalse(records.on.value)
            assertFalse(texts("Keep a record").any { "hours" in it })
        }
    }
}
