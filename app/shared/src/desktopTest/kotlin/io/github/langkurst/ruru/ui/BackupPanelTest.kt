@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.DemoPlatform
import io.github.langkurst.ruru.app.DeskPage
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.PhoneTab
import io.github.langkurst.ruru.app.eq.EqFiles
import io.github.langkurst.ruru.app.eq.PickedText
import io.github.langkurst.ruru.app.settings.BackupModel
import io.github.langkurst.ruru.app.settings.BackupUi
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Backup panel: its two actions are on Settings in the wide layout and on the phone's More tab, a tap on
 * "Restore a backup" shows the preview, and without a [BackupModel] (an iPhone) there is no panel.
 * (The drawing needs the native Skia library; without it the checks that draw are skipped.)
 */
class BackupPanelTest {
    private val file = """{"ruru":"backup","version":1,"settings":{"sleep.plan":"{}","other":"x"}}"""

    private class Pick(var text: String?) : EqFiles {
        override suspend fun pickText(title: String) = text?.let { PickedText("b.json", it) }
        override suspend fun saveText(title: String, suggestedName: String, text: String) = true
    }

    private class Shown(val texts: List<String>, val clickable: Map<String, SemanticsNode>)

    private fun read(scene: ImageComposeScene): Shown {
        val texts = ArrayList<String>()
        val clickable = LinkedHashMap<String, SemanticsNode>()
        fun walk(n: SemanticsNode) {
            val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
            if (text != null) {
                texts += text
                if (n.config.getOrNull(SemanticsActions.OnClick) != null) clickable.putIfAbsent(text, n)
            }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return Shown(texts, clickable)
    }

    private var clock = 600_000_000L
    private fun ImageComposeScene.frames(n: Int = 24) = repeat(n) { render(clock); clock += 50_000_000L }

    private fun <T> withScene(widthDp: Int, withBackup: Boolean, files: Pick = Pick(file), block: (AppModel, BackupModel, ImageComposeScene?) -> T): T {
        Locale.setDefault(Locale.ENGLISH)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val model = AppModel(DemoPlatform(), scope, startInDemo = true)
        val store = MemorySettingsStore()
        val backup = BackupModel(store, files, scope, reload = {}, today = { "2026-12-01" })
        model.start()
        val ui = Executors.newSingleThreadExecutor { Thread(it, "backup-panel-test-ui").apply { isDaemon = true } }
        try {
            runBlocking { withTimeout(20_000) { model.controller.value.state.first { it.phase == Phase.Connected } } }
            return ui.submit<T> {
                val scene = try {
                    ImageComposeScene(width = widthDp, height = 2400, density = Density(1f), coroutineContext = ui.asCoroutineDispatcher()) {
                        RuruTheme(dark = true) { RuruScreen(model, "0.0.0", backup = if (withBackup) backup else null) }
                    }
                } catch (e: UnsatisfiedLinkError) {
                    println("skipped: no native Skia here (${e.message})")
                    null
                }
                try {
                    scene?.frames()
                    block(model, backup, scene)
                } finally {
                    scene?.close()
                }
            }.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } finally {
            ui.shutdown()
            model.stop()
            scope.cancel()
        }
    }

    @Test
    fun `Settings in the wide layout has both actions`() {
        withScene(1100, withBackup = true) { model, _, scene ->
            scene ?: return@withScene
            model.page.value = DeskPage.Settings
            scene.frames()
            val shown = read(scene)
            // A flat section writes its title in capitals (a group label), so compare without case.
            assertTrue(shown.texts.any { it.equals("Backup", ignoreCase = true) }, "the panel title")
            assertTrue("Save a backup" in shown.clickable, "Save a backup is a button: ${shown.texts}")
            assertTrue("Restore a backup" in shown.clickable, "Restore a backup is a button")
        }
    }

    @Test
    fun `the phone's More tab has both actions`() {
        withScene(400, withBackup = true) { model, _, scene ->
            scene ?: return@withScene
            model.tab.value = PhoneTab.More
            scene.frames()
            val shown = read(scene)
            assertTrue("Save a backup" in shown.clickable, "Save a backup is a button: ${shown.texts}")
            assertTrue("Restore a backup" in shown.clickable, "Restore a backup is a button")
        }
    }

    @Test
    fun `without a backup model neither page shows the panel`() {
        withScene(1100, withBackup = false) { model, _, scene ->
            scene ?: return@withScene
            model.page.value = DeskPage.Settings
            scene.frames()
            assertFalse("Save a backup" in read(scene).texts)
        }
        withScene(400, withBackup = false) { model, _, scene ->
            scene ?: return@withScene
            model.tab.value = PhoneTab.More
            scene.frames()
            assertFalse("Restore a backup" in read(scene).texts)
        }
    }

    @Test
    fun `choosing a file shows what will change and asks first`() {
        withScene(400, withBackup = true) { model, backup, scene ->
            scene ?: return@withScene
            model.tab.value = PhoneTab.More
            scene.frames()
            read(scene).clickable.getValue("Restore a backup").config[SemanticsActions.OnClick].action?.invoke()
            runBlocking { withTimeout(10_000) { backup.ui.first { it is BackupUi.Preview } } }
            scene.frames()
            val shown = read(scene)
            assertTrue(shown.texts.any { it.startsWith("Settings in this backup: 1") }, "the count: ${shown.texts}")
            assertTrue(shown.texts.any { it.contains("other") && it.startsWith("Not used by this version") }, "the ignored key")
            assertTrue("Restore" in shown.clickable && "Cancel" in shown.clickable, "a yes and a no")
            assertEquals(1, (backup.ui.value as BackupUi.Preview).count)
        }
    }
}
