package io.github.langkurst.ruru.app.settings

import io.github.langkurst.ruru.app.eq.FakeEqBackend
import io.github.langkurst.ruru.app.eq.LibraryApi
import io.github.langkurst.ruru.app.eq.LibraryException
import io.github.langkurst.ruru.app.eq.LibraryModel
import io.github.langkurst.ruru.app.eq.LibraryQuery
import io.github.langkurst.ruru.app.eq.OwnerIdentity
import io.github.langkurst.ruru.app.eq.ProEqModel
import io.github.langkurst.ruru.app.night.NightHeadset
import io.github.langkurst.ruru.app.night.NightRunner
import io.github.langkurst.ruru.app.sleep.FakeSleepEngine
import io.github.langkurst.ruru.app.sleep.SleepModel
import io.github.langkurst.ruru.core.HeadphoneState
import io.github.langkurst.ruru.sleep.SleepStorage
import io.github.langkurst.ruru.vendors.HeadsetCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The backup's key list against the app itself: the real models write into one store, and every key a backup
 * carries must be one of the keys they wrote, under the type the backup reads it as. A key renamed in the app,
 * or one that was never written (a favourites list the app keeps on the headphones, say), fails here.
 */
class BackupKeysTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val zone = TimeZone.UTC

    @AfterTest
    fun stop() = scope.cancel()

    /** Uses the app's own models to change one thing of each kind, as a person would, into [store]. */
    private fun useTheApp(store: SettingsStore) {
        val eq = ProEqModel(store, scope, FakeEqBackend(), debounceMs = 0, saveMs = 0)
        eq.setGraphicGain(3, 4.0)
        eq.saveAs("My sound")
        eq.setEnabled(true)
        eq.flushSave()
        eq.close()

        val sleep = SleepModel(store, FakeSleepEngine(clock = { 1_800_000_000_000L }), { 1_800_000_000_000L }, { zone })
        sleep.addSound("rain")
        sleep.setVolume(0.4f)
        sleep.saveMix("Rain")
        sleep.saveAlarm(sleep.newAlarm(6, 45))

        val night = NightRunner(store, scope, object : NightHeadset {
            override val headset: Flow<HeadphoneState> = emptyFlow()
            override suspend fun send(command: HeadsetCommand) = true
        })
        night.update { it.copy(on = true, bedtime = LocalTime(21, 15)) }

        val owner = OwnerIdentity(store)
        owner.key()
        owner.nickname = "Kiwi"

        // Saving and hiding are kept on the phone without asking the library, so a library that cannot be reached is enough here.
        val offline = object : LibraryApi {
            override suspend fun list(query: LibraryQuery) = throw LibraryException("offline")
            override suspend fun vote(id: String, install: String) = throw LibraryException("offline")
        }
        val library = LibraryModel(offline, store, scope)
        library.toggleSaved("p-saved")
        library.hide("p-hidden")
    }

    @Test
    fun `every key in a backup is one the app writes, with the type the backup reads it as`() {
        val store = MemorySettingsStore()
        useTheApp(store)
        for (k in BackupKeys.all) {
            assertTrue(store.contains(k.key), "${k.key} is in the backup list but the app never wrote it")
            when (k.type) {
                SettingType.STRING -> assertTrue(!store.getString(k.key).isNullOrEmpty(), "${k.key} should be a text")
                SettingType.STRING_LIST -> assertTrue(store.getStringList(k.key).isNotEmpty(), "${k.key} should be a list")
                else -> error("${k.key}: the app keeps no ${k.type} among the backed up settings; add a check for it")
            }
        }
        assertEquals(BackupKeys.all.size, BackupKeys.all.map { it.key }.toSet().size, "a key is listed twice")
    }

    @Test
    fun `no address, serial number, window position, trust key or consent can be in a backup`() {
        val banned = listOf("address", "serial", "window", "bounds", "trust", "consent", "bragi", "peripheral", "pid", "armed", "restore", "progress", "headphone")
        for (k in BackupKeys.all) assertFalse(banned.any { k.key.lowercase().contains(it) }, "${k.key} looks like something that must not be backed up")
    }

    @Test
    fun `what the app saved comes back the same on a fresh store, and the models read it`() {
        val store = MemorySettingsStore()
        useTheApp(store)
        val text = Backup.export(store)

        val fresh = MemorySettingsStore()
        val applied = assertIs<BackupImport.Valid>(Backup.import(fresh, text))
        assertEquals(BackupKeys.all.size, applied.values.size, "every key the app wrote was in the file")
        assertEquals(Backup.read(store), Backup.read(fresh))

        // The models, made on the new store, show the same equaliser, plan, alarms, mixes and schedule.
        val eq = ProEqModel(fresh, scope, FakeEqBackend(), debounceMs = 0, saveMs = 0)
        val eqBefore = ProEqModel(store, scope, FakeEqBackend(), debounceMs = 0, saveMs = 0)
        assertEquals(eqBefore.ui.value.eq, eq.ui.value.eq)
        assertEquals(eqBefore.ui.value.presets.saved.map { it.name }, eq.ui.value.presets.saved.map { it.name })
        assertTrue("My sound" in eq.ui.value.presets.saved.map { it.name })
        val a = SleepModel(store, FakeSleepEngine(), zone = { zone })
        val b = SleepModel(fresh, FakeSleepEngine(), zone = { zone })
        assertEquals(a.plan.value, b.plan.value)
        assertEquals(a.alarms.value, b.alarms.value)
        assertEquals(a.mixes.value, b.mixes.value)
        assertEquals(1, b.alarms.value.size)
        assertEquals(LocalTime(21, 15), SleepStorage.decodeSchedule(fresh.getString("night.schedule")).bedtime)
        eq.close()
        eqBefore.close()
    }

    @Test
    fun `the owner key is in a backup and comes back, so uploads stay manageable on a new install`() {
        val store = MemorySettingsStore()
        val key = OwnerIdentity(store).key()
        val fresh = MemorySettingsStore()
        assertIs<BackupImport.Valid>(Backup.import(fresh, Backup.export(store)))
        assertEquals(key, OwnerIdentity(fresh).key())
        assertEquals(OwnerIdentity(store).tag(), OwnerIdentity(fresh).tag())
    }

    @Test
    fun `a backup made before the owner key existed still imports and leaves a key already there alone`() {
        val old = Backup.encode(mapOf(ProEqModel.KEY_STATE to "x"), keys = BackupKeys.all.filter { it.key == ProEqModel.KEY_STATE })
        val store = MemorySettingsStore()
        val key = OwnerIdentity(store).key()
        assertIs<BackupImport.Valid>(Backup.import(store, old))
        assertEquals(key, OwnerIdentity(store).key())
    }

    @Test
    fun `restoring a backup with a different owner key keeps the backup's key and says so`() {
        val other = MemorySettingsStore()
        val theirs = OwnerIdentity(other).key()
        val mine = MemorySettingsStore()
        val had = OwnerIdentity(mine).key()
        val r = assertIs<BackupImport.Valid>(Backup.import(mine, Backup.export(other)))
        assertTrue(r.ownerKeyChanged)
        assertEquals(theirs, OwnerIdentity(mine).key())
        assertTrue(had != theirs)
    }

    @Test
    fun `restoring the same key, or onto an install with no key yet, reports no change`() {
        val a = MemorySettingsStore()
        OwnerIdentity(a).key()
        assertFalse(assertIs<BackupImport.Valid>(Backup.import(a, Backup.export(a))).ownerKeyChanged)
        val fresh = MemorySettingsStore()
        assertFalse(assertIs<BackupImport.Valid>(Backup.import(fresh, Backup.export(a))).ownerKeyChanged)
    }

    @Test
    fun `an empty store gives a backup with no settings`() {
        val text = Backup.export(MemorySettingsStore())
        val r = assertIs<BackupImport.Valid>(Backup.decode(text))
        assertTrue(r.values.isEmpty())
    }
}
