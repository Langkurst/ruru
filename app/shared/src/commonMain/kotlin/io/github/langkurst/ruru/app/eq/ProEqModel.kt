package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.dsp.AutoEqParser
import io.github.langkurst.ruru.dsp.EqPreset
import io.github.langkurst.ruru.dsp.EqSafety
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileError
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.EqProfiles
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.dsp.PresetStore
import io.github.langkurst.ruru.dsp.ProEq
import io.github.langkurst.ruru.dsp.ProEqMode
import io.github.langkurst.ruru.dsp.ProEqPreset
import io.github.langkurst.ruru.dsp.ProEqState
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/** Everything the Equaliser page draws. */
data class ProEqUi(
    val eq: ProEqState = ProEqState(),
    val presets: PresetStore = PresetStore(),
    val status: EqBackendStatus = EqBackendStatus.Ready,
    val hasLimiter: Boolean = false,
    val setupNote: Words? = null,
    /** The headphones the presets are remembered for (their name), or null when none are connected. */
    val headphone: String? = null,
    /** A sentence about something that did not work (an unreadable preset file), until dismissed. */
    val notice: Words? = null,
    val canImportExport: Boolean = false,
    /** Where "Download and install" the filtering program has got to (always Idle where there is no installer). */
    val install: EqInstallState = EqInstallState.Idle,
    /** The sound as it was before the last Reset, for [UNDO_MS] after the press; null when there is nothing to undo. */
    val undoReset: ProEqState? = null,
    /** The last import, so the page can ease the curve and sliders from [ImportAnim.from] to the new sound. */
    val importAnim: ImportAnim? = null,
    /** The small "Imported" message, until it has been shown for [ProEqModel.TOAST_MS]. */
    val toast: ImportToast? = null,
    /** Set when saving or importing would go past [PresetStore.MAX_SAVED]: asks whether to replace the preset used longest ago. */
    val replaceAsk: ReplaceAsk? = null,
    /** A profile being tried for a short time (not saved); null when none is. */
    val preview: PreviewUi? = null,
) {
    /** Whether a profile can be tried here: the equaliser can run now (set up, off or on). Where it cannot, the Library shows no Try action. */
    val canPreview: Boolean get() = status == EqBackendStatus.Ready || status == EqBackendStatus.On

    /** The preset the sound currently is, or null for "Custom". */
    val activePreset: ProEqPreset? get() = presets.byId(eq.activePresetId)

    /** The preamp the backend really runs, which the page shows: the limiter's value, or the headroom-held one without a limiter. */
    val shownPreampDb: Double get() = if (hasLimiter) eq.effectivePreampDb() else eq.desktopPreampDb()
}

/** The profile being tried: its [title], its [code] (what Keep proposes adding) and the whole seconds left. */
data class PreviewUi(val title: String, val code: String, val secondsLeft: Int)

/** The question shown when the store is full: replace the preset called [name] (the one used longest ago), or cancel. */
data class ReplaceAsk(val name: String)

/** One import: [id] tells imports apart, [from] is the sound just before it (what the curve eases away from). */
data class ImportAnim(val id: Long, val from: ProEqState)

/** The "Imported" message: the profile name, and [madeOn] when it was made on different headphones than the connected ones. */
data class ImportToast(val id: Long, val name: String?, val madeOn: String?)

/**
 * The Pro EQ state, its presets and its backend, for the Equaliser page. Edits show at once, are
 * written to the settings store a moment after the last one, and reach the backend after a short
 * pause ([debounceMs]) so dragging a slider does not rewrite a file for every pixel. Switching it
 * on or off goes to the backend straight away.
 *
 * Settings keys: `eq.state` (the [ProEqState] as text), `eq.presets` (one entry: the [PresetStore],
 * which is also what a backup carries) and `eq.headphone` (the name last used). Which preset a pair of
 * headphones uses is kept in the preset store, by the headphones' name, never an address.
 *
 * Demo mode ([setDemo]) swaps in [demoBackend] and an in-memory store, so nothing the person tries in
 * the demo changes their real settings or their real system.
 */
class ProEqModel(
    realSettings: SettingsStore,
    private val scope: CoroutineScope,
    private val real: EqBackend?,
    private val demoBackend: () -> EqBackend = { FakeEqBackend() },
    val files: EqFiles? = null,
    private val debounceMs: Long = 150,
    private val saveMs: Long = 250,
    private val undoMs: Long = UNDO_MS,
    private val appVersion: String = RURU_VERSION,
    private val toastMs: Long = TOAST_MS,
    private val previewMs: Long = PREVIEW_MS,
    private val previewTickMs: Long = 1_000,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val realStore: SettingsStore = realSettings
    private var settings: SettingsStore = realStore
    private var backend: EqBackend? = real
    private var demo = false
    private var statusJob: Job? = null
    private var applyJob: Job? = null
    private val applyMutex = kotlinx.coroutines.sync.Mutex()
    private var saveJob: Job? = null
    private var installJob: Job? = null
    private var undoJob: Job? = null
    private var toastJob: Job? = null
    private var importCount = 0L
    private var previewJob: Job? = null

    /**
     * Guards every change to the trial ([previewBefore], [previewJob], [previewGen]): the page, the timer and the screen leaving can
     * all end or start one from different threads. Only short work that never suspends happens inside it; it is taken by trying
     * (never by waiting in a coroutine), so no suspending call can be made while holding it.
     */
    private val previewLock = kotlinx.coroutines.sync.Mutex()
    private var previewGen = 0

    /** Bumped on every start and end; [reconcilePreview] uses it to see that another caller moved on while it was writing. */
    private var previewVersion = 0

    /** What the page should show for the latest start or end (written under the lock, applied to the page after it is released). */
    private var wantedEq: ProEqState? = null
    private var wantedPreview: PreviewUi? = null

    /** How many [reconcilePreview] calls are writing right now; the wanted sound is only forgotten by the last one out. */
    private var reconciling = 0

    private inline fun <T> withPreviewLock(block: () -> T): T {
        while (!previewLock.tryLock()) { /* another thread is in its short critical section */ }
        try {
            return block()
        } finally {
            previewLock.unlock()
        }
    }

    /** The sound as it was when a preview began (curve, preamp, on or off); non-null exactly while a preview runs. */
    private var previewBefore: ProEqState? = null

    /** What to do once the person agrees to replace the oldest preset (a save or an import that was waiting). */
    private var waitingForRoom: (() -> Unit)? = null
    private var maker: String? = null
    private var model: String? = null

    private val current = MutableStateFlow(load(settings, null))
    val ui: StateFlow<ProEqUi> = current

    init {
        attach(real)
        // What was on when Ruru last closed is running again (a file written by Ruru stays in place while Ruru is closed).
        if (current.value.eq.enabled) scheduleApply(immediate = true)
        // Ruru closed or crashed while a profile was being tried, so the backend may still be playing it: put it back to what was saved.
        else if (settings.getBoolean(KEY_PREVIEWING, false)) scheduleApply(immediate = true)
    }

    // ---------------------------------------------------------------- switch and refresh

    fun setEnabled(on: Boolean) = edit(keepPreset = true, immediate = true) { it.copy(enabled = on) }

    /** Look at the system again (the page does this when it opens and while a step is waiting for the person). */
    fun refresh() {
        backend?.refresh()
    }

    /** The person pressed the button of the status row (except "open the website", which the page opens). */
    fun perform(action: EqSetupAction) {
        backend?.perform(action)
    }

    /** Demo mode swaps the backend and the settings; leaving it brings the real ones back and runs what was on. */
    fun setDemo(on: Boolean) {
        if (on == demo) return
        flushSave()
        val old = backend
        val oldStore = settings
        // The tried sound is on the system that is being left: put the original back on it before the swap.
        endPreview(restore = false)?.let { original -> restoreOn(old, original, oldStore) }
        demo = on
        cancelReplace()
        settings = if (on) MemorySettingsStore() else realStore
        current.update { load(settings, it.headphone) }
        attach(if (on) demoBackend() else real)
        if (current.value.eq.enabled) scheduleApply(immediate = true)
    }

    /**
     * Read the saved equaliser state and presets again, as after a restored backup. Edits still waiting to be
     * saved are dropped. In demo mode nothing changes now (the real values load when the demo ends).
     */
    fun reloadFromStore() {
        saveJob?.cancel()
        endPreview(restore = false)
        if (demo) return
        val was = current.value.eq.enabled
        current.update { load(settings, it.headphone) }
        if (was || current.value.eq.enabled) scheduleApply(immediate = true)
    }

    // ---------------------------------------------------------------- reset

    /**
     * Put the curve back to flat: every gain and the preamp at 0 dB, the parametric list back to its default
     * bands (see [ProEqState.flattened]). Saved presets and the on/off switch are left alone. [ProEqUi.undoReset]
     * holds the sound as it was for [undoMs]; [undoReset] brings it back. Does nothing when it is flat already.
     */
    fun resetToFlat() {
        endPreview(restore = true)
        val before = current.value.eq
        if (before.isFlat()) return
        edit { it.flattened() }
        undoJob?.cancel()
        current.update { it.copy(undoReset = before) }
        undoJob = scope.launch {
            delay(undoMs)
            current.update { it.copy(undoReset = null) }
        }
    }

    /** Bring back the sound from before the last Reset, if its time has not run out. The switch stays as it is now. */
    fun undoReset() {
        val before = current.value.undoReset ?: return
        undoJob?.cancel()
        edit(keepPreset = true) { before.copy(enabled = it.enabled) }
        current.update { it.copy(undoReset = null) }
    }

    /** Hide the Undo bar without undoing. */
    fun dismissUndo() {
        undoJob?.cancel()
        current.update { it.copy(undoReset = null) }
    }

    // ---------------------------------------------------------------- try a profile for a short time

    /**
     * Play the profile in [code] for [previewMs] (30 seconds) without saving anything: the curve, preamp and switch go to the
     * backend and the page, but the settings and the presets keep the sound from before, which comes back exactly on [undoPreview],
     * [keepPreview], any edit, [stopPreview] and when the time runs out. A second try while one runs starts from the same
     * original, not from the first profile. Returns false (and changes nothing) when the equaliser cannot run now or the
     * code cannot be read or made safe. The profile goes through [EqSafety] first, like every way of adding one.
     */
    fun startPreview(code: String, title: String): Boolean {
        if (!current.value.canPreview) return false
        val profile = (EqProfileCodec.parse(code) as? EqProfileParse.Ok)?.profile ?: return false
        val safe = EqSafety.check(profile, false)
        if (safe.refused) return false
        // Inside the lock: only plain reads and writes of the trial's fields. Everything that can run other code (the page
        // state, the backend, the timer) happens after it is released, so an eager dispatcher cannot come back into the lock.
        var mine = 0
        var old: Job? = null
        val timer = scope.launch(start = CoroutineStart.LAZY) {
            var left = previewMs
            while (left > 0) {
                val step = minOf(previewTickMs, left)
                delay(step)
                left -= step
                if (left > 0) current.update { ui -> ui.preview?.let { ui.copy(preview = it.copy(secondsLeft = secondsFor(left))) } ?: ui }
            }
            // Only the trial this timer was started for: a later trial has its own timer.
            endPreview(restore = true, onlyGen = mine)
        }
        withPreviewLock {
            // A restore another caller has decided but not yet put on the page is still the sound the person has.
            val original = previewBefore ?: wantedEq ?: current.value.eq
            previewBefore = original
            mine = ++previewGen
            previewVersion++
            wantedEq = EqProfiles.applyTo(safe.profile, original).copy(enabled = true)
            wantedPreview = PreviewUi(title, code, secondsFor(previewMs))
            old = previewJob
            previewJob = timer
        }
        // Written first: if Ruru is killed during the trial, the next start sees it and puts the backend back.
        settings.putBoolean(KEY_PREVIEWING, true)
        reconcilePreview()
        scheduleApply(immediate = true)
        old?.cancel()
        timer.start()
        return true
    }

    /** Undo: the sound from before the preview comes back and nothing was saved. */
    fun undoPreview() {
        endPreview(restore = true)
    }

    /** The person left the screen the preview was started from: the same as [undoPreview]. */
    fun stopPreview() {
        endPreview(restore = true)
    }

    /** Keep: the sound from before comes back and [onKeep] is given the profile's code and title, to go through the same "Add this sound setting?" card as the library's Add. */
    fun keepPreview(onKeep: (code: String, title: String) -> Unit) {
        val p = current.value.preview ?: return
        // Only the caller that really ended the trial hands it over, so two presses at once propose it once.
        if (endPreview(restore = true) != null) onKeep(p.code, p.title)
    }

    /** The sound the person has: while a profile is being tried, the one from before (so Copy, Share and "Update to my current curve" never carry the trial). */
    private fun ownSound(): ProEqUi = withPreviewLock { previewBefore }?.let { current.value.copy(eq = it, preview = null) } ?: current.value

    /** Whether the person's own sound is running through the full equaliser now, leaving out a trial. */
    fun ownSoundOn(): Boolean = ownSound().let { it.canPreview && it.eq.enabled }

    /** Puts [state] on [b] by itself (the model has already moved on to another backend), then forgets the trial marker in [store]. */
    private fun restoreOn(b: EqBackend?, state: ProEqState, store: SettingsStore) {
        if (b == null) return
        scope.launch {
            if (state.enabled) b.apply(state) else b.off()
            store.remove(KEY_PREVIEWING)
        }
    }

    private fun secondsFor(ms: Long): Int = ((ms + 999) / 1000).toInt()

    /** Ends a preview: with [restore] the sound from before is put back (in the page and in the backend); without, the sound now is left as it is. */
    private fun endPreview(restore: Boolean, onlyGen: Int? = null): ProEqState? {
        var before: ProEqState? = null
        var job: Job? = null
        withPreviewLock {
            val b = previewBefore
            if (b != null && (onlyGen == null || onlyGen == previewGen)) {
                before = b
                job = previewJob
                previewBefore = null
                previewJob = null
                previewVersion++
                wantedEq = if (restore) b else null
                wantedPreview = null
            }
        }
        val ended = before ?: return null
        job?.cancel()
        reconcilePreview()
        if (restore) scheduleApply(immediate = true)
        return ended
    }

    /**
     * Puts what the latest start or end wants on the page. Nothing here holds the lock while the page changes; if another
     * caller started or ended a trial meanwhile, it is written again, so the last transition always decides what is shown.
     */
    private fun reconcilePreview() {
        withPreviewLock { reconciling++ }
        while (true) {
            var version = 0
            var eq: ProEqState? = null
            var preview: PreviewUi? = null
            withPreviewLock {
                version = previewVersion
                eq = wantedEq
                preview = wantedPreview
            }
            current.update { ui -> ui.copy(eq = eq ?: ui.eq, preview = preview) }
            var settled = false
            withPreviewLock {
                if (version == previewVersion) {
                    // A write that is still going on may land after ours, so only the last one out forgets the wanted sound.
                    if (reconciling == 1) wantedEq = null
                    reconciling--
                    settled = true
                }
            }
            if (settled) return
        }
    }

    // ---------------------------------------------------------------- download and install of the filtering program

    /** The person pressed Download and install Equalizer APO (or Try again). Does nothing where there is no installer. */
    fun startInstall() {
        backend?.installer?.start()
    }

    /** The person pressed Cancel on the download. */
    fun cancelInstall() {
        backend?.installer?.cancel()
    }

    /** The person pressed OK on an error or on the "installer is open" note. */
    fun dismissInstall() {
        backend?.installer?.dismiss()
    }

    // ---------------------------------------------------------------- per-headphone presets

    /**
     * The headphones now connected (their name; null for none). A pair that has a preset remembered
     * gets it as soon as they appear, unless they are the pair used last time (then the sound is left as the
     * person had it, edits included).
     */
    fun setHeadphone(name: String?) {
        backend?.setHeadphone(name)
        val key = name?.let { PresetStore.headsetKey(it) }
        if (key == current.value.headphone?.let { PresetStore.headsetKey(it) }) return
        current.update { it.copy(headphone = name) }
        if (name == null || key == null) return
        val last = settings.getString(KEY_HEADPHONE)?.let { PresetStore.headsetKey(it) }
        settings.putString(KEY_HEADPHONE, key)
        if (key == last) return
        val ui = current.value
        val preset = ui.presets.presetIdFor(name)?.let { ui.presets.byId(it) } ?: return
        edit(keepPreset = true, remember = false) { preset.applyTo(it) }
    }

    // ---------------------------------------------------------------- editor

    fun setMode(mode: ProEqMode) = edit(keepPreset = mode == ProEqMode.PARAMETRIC) {
        if (it.mode == mode) it else if (mode == ProEqMode.PARAMETRIC) it.toParametric() else it.copy(mode = mode)
    }

    fun setGraphicGain(index: Int, gainDb: Double) = edit { it.withGraphicGain(index, gainDb) }

    fun setBand(index: Int, band: ParametricBand) = edit { s ->
        if (index !in s.bands.indices) s else s.copy(bands = s.bands.mapIndexed { i, b -> if (i == index) ProEq.clampBand(band) else b })
    }

    fun addBand() = edit { s ->
        if (s.bands.size >= ProEq.MAX_BANDS) s else s.copy(bands = s.bands + ParametricBand(1000.0, 0.0, ProEq.GRAPHIC_Q, FilterType.PEAK))
    }

    fun removeBand(index: Int) = edit { s ->
        if (index !in s.bands.indices) s else s.copy(bands = s.bands.filterIndexed { i, _ -> i != index })
    }

    fun setAutoPreamp(auto: Boolean) = edit { it.copy(autoPreamp = auto, preampDb = if (auto) it.preampDb else it.effectivePreampDb()) }

    fun setPreampDb(db: Double) = edit { it.copy(preampDb = ProEq.clampPreamp(db), autoPreamp = false) }

    fun setLimiter(on: Boolean) = edit(keepPreset = true) { it.copy(limiterEnabled = on) }

    // ---------------------------------------------------------------- presets

    /** Play a built-in or saved preset, and remember it for the connected headphones. */
    fun applyPreset(id: String) {
        val preset = current.value.presets.byId(id) ?: return
        edit(keepPreset = true) { preset.applyTo(it) }
        // Playing the one that is already on is a use too, which edit() does not see as a change.
        current.update { it.copy(presets = it.presets.touch(id, now())) }
        scheduleSave()
    }

    /** Save the sound as a new preset called [name] and make it the current one. */
    fun saveAs(name: String) = whenThereIsRoom {
        endPreview(restore = true)
        val (store, preset) = current.value.presets.saveNew(name, current.value.eq, maker, model)
        current.update { it.copy(presets = store.touch(preset.id, now())) }
        edit(keepPreset = true) { it.copy(activePresetId = preset.id) }
    }

    /**
     * Runs [action] now when another preset can be saved. When 50 are saved already it asks first ([ProEqUi.replaceAsk]) and runs
     * [action] only after [confirmReplace], which removes the preset used longest ago; [cancelReplace] drops it.
     */
    private fun whenThereIsRoom(action: () -> Unit) {
        val store = current.value.presets
        val oldest = if (store.isFull) store.leastRecentlyUsed() else null
        if (oldest == null) {
            action()
            return
        }
        waitingForRoom = action
        current.update { it.copy(replaceAsk = ReplaceAsk(oldest.name)) }
    }

    /** The person agreed to replace the preset named in [ProEqUi.replaceAsk]: it goes, and what was waiting goes ahead. */
    fun confirmReplace() {
        val action = waitingForRoom ?: return
        waitingForRoom = null
        current.value.presets.leastRecentlyUsed()?.let { delete(it.id) }
        current.update { it.copy(replaceAsk = null) }
        action()
    }

    /** The person kept everything: nothing is saved or imported. */
    fun cancelReplace() {
        waitingForRoom = null
        if (current.value.replaceAsk != null) current.update { it.copy(replaceAsk = null) }
    }

    fun rename(id: String, name: String) {
        current.update { it.copy(presets = it.presets.rename(id, name)) }
        scheduleSave()
    }

    fun delete(id: String) {
        current.update { ui ->
            ui.copy(presets = ui.presets.delete(id), eq = if (ui.eq.activePresetId == id) ui.eq.copy(activePresetId = null) else ui.eq)
        }
        scheduleSave()
    }

    /** Import AutoEq text as a new preset called after [fileName] and play it. A file that is not one gives a [ProEqUi.notice]. */
    fun importAutoEq(fileName: String, text: String) {
        val name = fileName.substringBeforeLast('.').removeSuffix("ParametricEQ").trim().ifEmpty { PresetStore.DEFAULT_NAME }
        val read = ProfileText.fromAutoEq(text, name)
        if (read == null) {
            current.update { it.copy(notice = Words("eq_import_failed")) }
            return
        }
        addProfile(read.profile, read.gainsOutOfRange)
    }

    /**
     * Import text from a file or the clipboard: a Ruru profile (a `.ruru-eq` file or a code) or, failing that, an AutoEq file.
     * Anything that cannot be read changes nothing and gives a [ProEqUi.notice].
     */
    fun importText(fileName: String?, text: String) {
        if (EqProfileCodec.looksLikeProfile(text)) importProfile(text) else importAutoEq(fileName ?: "", text)
    }

    /** Import what the person pasted (null or blank when the clipboard has no text). */
    fun importClipboard(text: String?) {
        if (text.isNullOrBlank() || !EqProfileCodec.looksLikeProfile(text)) {
            current.update { it.copy(notice = Words("eq_profile_clipboard_none")) }
            return
        }
        importProfile(text)
    }

    /** Import one profile (file text or code) as a new saved preset and play it. Refused text changes nothing. */
    fun importProfile(text: String) {
        when (val r = EqProfileCodec.parse(text)) {
            is EqProfileParse.Refused -> current.update { it.copy(notice = Words(refusalKey(r.error))) }
            is EqProfileParse.Ok -> addProfile(r.profile)
        }
    }

    /**
     * Add [profile] as a new saved preset and play it, the way every import ends (a file, a code, a drop, a link, the library).
     * It goes through [EqSafety] first, so no profile can lift the sound above 0 dB, push a band past 12 dB or bring more than 20 bands.
     */
    fun addProfile(profile: EqProfile, gainsWereOutOfRange: Boolean = false) {
        val safe = EqSafety.check(profile, gainsWereOutOfRange)
        if (safe.refused) {
            // The safety rule could not hold it at 0 dB: nothing is added or played.
            current.update { it.copy(notice = Words("eq_profile_range")) }
            return
        }
        // Every import ends here, so the 50-profile limit applies to all of them (file, code, drop, link, library).
        whenThereIsRoom {
            val (store, preset) = current.value.presets.importProfile(safe.profile)
            val here = EqProfile.madeOnText(maker, model)
            val there = profile.madeOn
            val note = there?.takeIf { here == null || !it.equals(here, ignoreCase = true) }
            applyImported(store, preset, note)
        }
    }

    private fun applyImported(store: PresetStore, preset: ProEqPreset, madeOn: String?) {
        val before = current.value.eq
        current.update { it.copy(presets = store.touch(preset.id, now()), notice = null) }
        edit(keepPreset = true) { preset.applyTo(it) }
        val id = ++importCount
        current.update { it.copy(importAnim = ImportAnim(id, before), toast = ImportToast(id, preset.name, madeOn)) }
        toastJob?.cancel()
        toastJob = scope.launch {
            // A note about other headphones needs a little longer to read.
            delay(if (madeOn != null) toastMs * 2 else toastMs)
            current.update { ui ->
                if (ui.toast?.id == id) ui.copy(toast = null, importAnim = ui.importAnim?.takeIf { a -> a.id != id }) else ui
            }
        }
    }

    /** The page has finished easing import [id]; coming back to the page later must not play it again. */
    fun animationDone(id: Long) = current.update { if (it.importAnim?.id == id) it.copy(importAnim = null) else it }

    private fun refusalKey(e: EqProfileError): String = when (e) {
        EqProfileError.NEWER_VERSION -> "eq_profile_newer"
        EqProfileError.TOO_BIG -> "eq_profile_big"
        EqProfileError.TOO_MANY_BANDS -> "eq_profile_bands"
        EqProfileError.OUT_OF_RANGE -> "eq_profile_range"
        EqProfileError.NOT_A_PROFILE, EqProfileError.DAMAGED -> "eq_profile_bad"
    }

    /** The headphones the person is using (their maker and model, never an address), kept in profiles made now. */
    fun setHeadphoneIdentity(maker: String?, model: String?) {
        this.maker = maker
        this.model = model
    }

    /** The sound as a profile, named after the preset it is (or null for Custom). */
    fun currentProfile(): EqProfile {
        val ui = ownSound()
        val preset = ui.activePreset
        val here = EqProfile.madeOnText(maker, model)
        // Made on the connected headphones; with none connected, on whatever the preset says.
        return EqProfile.fromState(
            ui.eq,
            ui.shownPreampDb,
            preset?.name,
            appVersion,
            if (here != null) maker else preset?.maker,
            if (here != null) model else preset?.model,
        )
    }

    /** The short text code of the sound, to copy. */
    fun exportCode(): String = currentProfile().toCode()

    /** Ask where to save the sound as a `.ruru-eq` file and write it. */
    fun exportProfileToFile(title: String) {
        val files = files ?: return
        val profile = currentProfile()
        val base = (profile.name ?: PresetStore.DEFAULT_NAME)
            .map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_') it else '_' }
            .joinToString("").trim().ifEmpty { "profile" }
        scope.launch { files.saveText(title, "$base.${EqProfileCodec.FILE_EXTENSION}", profile.toFileText()) }
    }

    /** Pick a profile file and hand its name and text to [onPicked] (the "Add this sound setting?" card). Does nothing where there are no file dialogs. */
    fun pickProfile(title: String, onPicked: (fileName: String, text: String) -> Unit) {
        val files = files ?: return
        scope.launch {
            val picked = files.pickText(title)
            if (picked != null) onPicked(picked.fileName, picked.text)
        }
    }

    /** Pick a file and import it. Does nothing where there are no file dialogs. */
    fun importFromFile(title: String) {
        val files = files ?: return
        scope.launch {
            val picked = files.pickText(title)
            if (picked != null) importText(picked.fileName, picked.text)
        }
    }

    /** The sound as an AutoEq ParametricEQ file. */
    fun exportText(): String {
        val s = ownSound().eq
        return AutoEqParser.export(EqPreset(id = "export", name = "export", bands = s.outputBands(), preampDb = s.desktopPreampDb()))
    }

    /** Ask where to save it and write it. */
    fun exportToFile(title: String) {
        val files = files ?: return
        val ui = ownSound()
        val name = (ui.activePreset?.name ?: PresetStore.DEFAULT_NAME) + ".txt"
        scope.launch { files.saveText(title, name, exportText()) }
    }

    fun dismissNotice() = current.update { it.copy(notice = null) }

    // ---------------------------------------------------------------- plumbing

    /** Wait until the backend has run the latest edit (tests, and leaving the app). */
    suspend fun settle() {
        applyJob?.join()
    }

    /** Write what is pending to the settings store now. */
    fun flushSave() {
        saveJob?.cancel()
        save()
    }

    fun close() {
        flushSave()
        previewJob?.cancel()
        // A trial that is running ends here and its restore (the original, or off) must still reach the backend, so that apply is not cancelled.
        val restoring = endPreview(restore = true) != null
        statusJob?.cancel()
        if (!restoring) applyJob?.cancel()
        installJob?.cancel()
        undoJob?.cancel()
        toastJob?.cancel()
    }

    private fun attach(next: EqBackend?) {
        statusJob?.cancel()
        applyJob?.cancel()
        installJob?.cancel()
        backend = next
        current.update {
            it.copy(
                status = next?.status?.value ?: EqBackendStatus.Unavailable(Words("eq_unavailable_here")),
                hasLimiter = next?.hasLimiter ?: false,
                setupNote = next?.setupNote,
                canImportExport = files != null,
            )
        }
        statusJob = next?.let { b -> scope.launch { b.status.collect { s -> current.update { it.copy(status = s) }; switchOnAfterInstall(b) } } }
        current.update { it.copy(install = next?.installer?.state?.value ?: EqInstallState.Idle) }
        installJob = next?.let { b -> b.installer?.let { i -> scope.launch { i.state.collect { s -> current.update { it.copy(install = s) }; switchOnAfterInstall(b) } } } }
    }

    /**
     * The person pressed "Download and install" here and the installer has ended: that press was their consent, so the
     * equaliser switches itself on once the program is ready (no second Allow). People who already had the program are
     * not in this path; they get the Allow card as before.
     */
    private fun switchOnAfterInstall(b: EqBackend) {
        val s = current.value.status
        val ready = s == EqBackendStatus.Ready || (s is EqBackendStatus.NeedsSetup && (s.action.kind == EqSetupKind.ALLOW || s.action.kind == EqSetupKind.OPEN_SELECTOR))
        if (!ready || b.installer?.takeAutoSwitchOn() != true) return
        if (current.value.eq.enabled) scheduleApply(immediate = true) else setEnabled(true)
    }

    /**
     * Change the sound. Edits that change what is heard drop the preset name ("Custom") unless [keepPreset];
     * [remember] stores a chosen preset as the one for the connected headphones.
     */
    private fun edit(keepPreset: Boolean = false, immediate: Boolean = false, remember: Boolean = true, change: (ProEqState) -> ProEqState) {
        // Editing while a profile is being tried puts the original back first, so the edit is to the person's own sound and nothing of the trial is saved.
        endPreview(restore = true)
        var changed = false
        current.update { ui ->
            val before = ui.eq
            var after = change(before).sanitized()
            if (!keepPreset && after != before && after.activePresetId == before.activePresetId) after = after.copy(activePresetId = null)
            changed = after != before
            if (!changed) return@update ui
            var presets = ui.presets
            val id = after.activePresetId
            if (remember && id != null && id != before.activePresetId && ui.headphone != null) presets = presets.withPresetFor(ui.headphone, id)
            if (id != null && id != before.activePresetId) presets = presets.touch(id, now())
            // A later edit of the curve means the sound before Reset is no longer what Undo should bring back
            // (the on/off switch is not an edit of the curve).
            val onlySwitched = after.copy(enabled = before.enabled) == before
            ui.copy(eq = after, presets = presets, undoReset = if (onlySwitched) ui.undoReset else null)
        }
        if (changed) {
            scheduleSave()
            scheduleApply(immediate)
        }
    }

    private fun scheduleApply(immediate: Boolean) {
        val b = backend ?: return
        applyJob?.cancel()
        applyJob = scope.launch {
            if (!immediate && debounceMs > 0) delay(debounceMs)
            // One backend write at a time, and the sound is read inside the turn: whichever job writes last carries the newest
            // state, so the backend can never end on an older sound than the screen. (The preview lock is never held here.)
            applyMutex.withLock {
                val s = current.value.eq
                if (s.enabled) b.apply(s) else b.off()
                // The status flow reaches the screen a moment later on its own; this makes it true as soon as the backend has answered.
                current.update { it.copy(status = b.status.value) }
                // The crash marker follows the trial as it is now, whatever order callers wrote it in.
                val trial = withPreviewLock { previewBefore } != null
                if (trial) settings.putBoolean(KEY_PREVIEWING, true) else if (settings.getBoolean(KEY_PREVIEWING, false)) settings.remove(KEY_PREVIEWING)
            }
        }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            if (saveMs > 0) delay(saveMs)
            save()
        }
    }

    private fun save() {
        val ui = current.value
        // While a profile is being tried, what is on screen is not saved: the sound from before is.
        settings.putString(KEY_STATE, (withPreviewLock { previewBefore } ?: ui.eq).encode())
        settings.putStringList(KEY_PRESETS, listOf(ui.presets.encode()))
    }

    companion object {
        const val KEY_STATE = "eq.state"
        const val KEY_PRESETS = "eq.presets"
        const val KEY_HEADPHONE = "eq.headphone"

        /** Set while a profile is being tried and cleared once the original is back on the backend; never part of a backup. */
        const val KEY_PREVIEWING = "eq.previewing"

        /** How long the Undo bar after a Reset stays. */
        const val UNDO_MS = 4_000L

        /** How long the "Imported" message stays. */
        const val TOAST_MS = 2_000L

        /** How long a profile is tried before the sound goes back. */
        const val PREVIEW_MS = 30_000L

        private fun load(settings: SettingsStore, headphone: String?): ProEqUi = ProEqUi(
            eq = ProEqState.decode(settings.getString(KEY_STATE)),
            presets = PresetStore.decode(settings.getStringList(KEY_PRESETS).firstOrNull()),
            headphone = headphone,
        )
    }
}
