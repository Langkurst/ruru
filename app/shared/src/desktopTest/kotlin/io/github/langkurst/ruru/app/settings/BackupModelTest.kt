package io.github.langkurst.ruru.app.settings

import io.github.langkurst.ruru.app.eq.EqFiles
import io.github.langkurst.ruru.app.eq.PickedText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun stop() = scope.cancel()

    private class FakeFiles(var toPick: PickedText? = null) : EqFiles {
        var savedName: String? = null
        var saved: String? = null
        var picks = 0
        override suspend fun pickText(title: String): PickedText? = toPick.also { picks++ }
        override suspend fun saveText(title: String, suggestedName: String, text: String): Boolean {
            savedName = suggestedName
            saved = text
            return true
        }
    }

    private val good = """{"ruru":"backup","version":1,"app":"x","settings":{"sleep.plan":"{}","night.schedule":"{}","future.thing":"x"}}"""

    private fun model(store: SettingsStore, files: EqFiles, reloaded: IntArray = IntArray(1)) =
        BackupModel(store, files, scope, reload = { reloaded[0]++ }, today = { "2026-12-01" })

    private fun BackupModel.await(match: (BackupUi) -> Boolean): BackupUi = runBlocking { withTimeout(10_000) { ui.first(match) } }

    @Test
    fun `a backup is saved under a dated name`() {
        val store = MemorySettingsStore().also { it.putString("sleep.plan", "{\"x\":1}") }
        val files = FakeFiles()
        val m = model(store, files)
        assertEquals("ruru-backup-2026-12-01.json", m.suggestedName())
        m.save("Save a backup")
        assertEquals(BackupUi.Saved, m.await { it == BackupUi.Saved })
        assertEquals("ruru-backup-2026-12-01.json", files.savedName)
        assertTrue(files.saved!!.contains("\"sleep.plan\""))
    }

    @Test
    fun `a file is previewed first and nothing is written until it is confirmed`() {
        val store = MemorySettingsStore().also { it.putString("sleep.plan", "old") }
        val reloaded = IntArray(1)
        val m = model(store, FakeFiles(PickedText("b.json", good)), reloaded)
        m.chooseRestore("Restore a backup")
        val p = assertIs<BackupUi.Preview>(m.await { it is BackupUi.Preview })
        assertEquals(2, p.count)
        assertEquals(listOf("future.thing"), p.ignored)
        assertEquals("old", store.getString("sleep.plan"), "still the old value before the yes")
        assertFalse(store.contains("night.schedule"))
        assertEquals(0, reloaded[0])

        m.confirm()
        assertIs<BackupUi.Restored>(m.ui.value)
        assertEquals("{}", store.getString("sleep.plan"))
        assertTrue(store.contains("night.schedule"))
        assertFalse(store.contains("future.thing"))
        assertEquals(1, reloaded[0], "the app is told to read its settings again")
    }

    @Test
    fun `a restore that replaces the owner key says so in its result`() {
        val other = MemorySettingsStore()
        io.github.langkurst.ruru.app.eq.OwnerIdentity(other).key()
        val store = MemorySettingsStore()
        io.github.langkurst.ruru.app.eq.OwnerIdentity(store).key()
        val m = model(store, FakeFiles(PickedText("b.json", Backup.export(other))), IntArray(1))
        m.chooseRestore("Restore a backup")
        m.await { it is BackupUi.Preview }
        m.confirm()
        assertTrue(assertIs<BackupUi.Restored>(m.ui.value).ownerKeyChanged)
    }

    @Test
    fun `cancelling the preview changes nothing`() {
        val store = MemorySettingsStore().also { it.putString("sleep.plan", "old") }
        val reloaded = IntArray(1)
        val m = model(store, FakeFiles(PickedText("b.json", good)), reloaded)
        m.chooseRestore("Restore a backup")
        m.await { it is BackupUi.Preview }
        m.dismiss()
        assertEquals(BackupUi.Idle, m.ui.value)
        m.confirm()
        assertEquals(BackupUi.Idle, m.ui.value, "nothing is waiting to be confirmed")
        assertEquals("old", store.getString("sleep.plan"))
        assertEquals(0, reloaded[0])
    }

    @Test
    fun `an invalid file shows the codec's words and applies nothing`() {
        val store = MemorySettingsStore().also { it.putString("sleep.plan", "old") }
        val reloaded = IntArray(1)
        val bad = """{"ruru":"backup","version":1,"settings":{"sleep.plan":42}}"""
        for ((text, words) in listOf("not json" to "This is not a Wubwob backup file.", bad to "\"sleep.plan\" should be string.")) {
            val m = model(store, FakeFiles(PickedText("b.json", text)), reloaded)
            m.chooseRestore("Restore a backup")
            val invalid = assertIs<BackupUi.Invalid>(m.await { it is BackupUi.Invalid })
            assertEquals(listOf(words), invalid.errors)
            m.confirm()
            assertIs<BackupUi.Invalid>(m.ui.value, "an invalid file cannot be confirmed")
        }
        assertEquals("old", store.getString("sleep.plan"))
        assertEquals(0, reloaded[0])
    }

    @Test
    fun `a backup with none of the settings Ruru keeps is said so`() {
        val m = model(MemorySettingsStore(), FakeFiles(PickedText("b.json", """{"ruru":"backup","version":1,"settings":{"other":"x"}}""")))
        m.chooseRestore("Restore a backup")
        assertEquals(BackupUi.Empty, m.await { it == BackupUi.Empty })
    }

    @Test
    fun `cancelling the file dialog leaves the screen alone`() {
        val files = FakeFiles(null)
        val m = model(MemorySettingsStore(), files)
        m.chooseRestore("Restore a backup")
        runBlocking { withTimeout(10_000) { while (files.picks == 0) kotlinx.coroutines.delay(10) } }
        assertEquals(BackupUi.Idle, m.ui.value)
        assertNull(files.saved)
    }
}
