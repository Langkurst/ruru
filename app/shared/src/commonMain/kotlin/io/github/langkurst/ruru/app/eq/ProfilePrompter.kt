package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.dsp.AutoEqParser
import io.github.langkurst.ruru.dsp.EqLinks
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.EqProfileError
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.EqSafety
import io.github.langkurst.ruru.dsp.PresetStore
import io.github.langkurst.ruru.dsp.SafeEq
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

/** An AutoEq file read as a profile, and whether any of its filters asked for more than the equaliser allows. */
class AutoEqRead(val profile: EqProfile, val gainsOutOfRange: Boolean)

/** Reading text that may hold a profile, whichever way it reached Ruru. */
object ProfileText {
    private val gainRegex = Regex("""Gain\s+([-+]?\d+(?:\.\d+)?)\s*dB""", RegexOption.IGNORE_CASE)

    /** An AutoEq ParametricEQ file as a profile called [name], or null when it has no usable filter line. Never throws. */
    fun fromAutoEq(text: String, name: String): AutoEqRead? {
        val preset = runCatching { AutoEqParser.parse(text, id = "import", name = PresetStore.cleanName(name) ?: PresetStore.DEFAULT_NAME) }.getOrNull()
            ?: return null
        val outOfRange = text.lineSequence()
            .filter { it.trimStart().startsWith("Filter", ignoreCase = true) }
            .any { line -> gainRegex.find(line)?.groupValues?.get(1)?.toDoubleOrNull()?.let { abs(it) > 12.0 } == true }
        val profile = EqProfile(preset.name, null, null, null, EqProfileCurve.Parametric(preset.preampDb, preset.bands))
        return AutoEqRead(profile, outOfRange)
    }
}

/** What the "Add this sound setting?" card is asking about, or why there is nothing to ask. */
sealed interface ProfilePrompt {
    val id: Long

    /** A profile that was read and made safe: [safe] is what will be added; [source] says where it came from (a library credit, a file name). */
    class Ready(override val id: Long, val safe: SafeEq, val original: EqProfile, val source: String?) : ProfilePrompt

    /** Something was offered that Ruru cannot read; [words] is the plain sentence, and nothing was changed. */
    class Unreadable(override val id: Long, val words: Words) : ProfilePrompt
}

/**
 * The one place every way of adding a profile meets: opening a file, a code, a drop on the window, a link, a file or text from
 * another app, the library. Each calls a `propose` function; the person sees the curve (and any adjustment) in "Add this sound setting?"
 * and nothing changes until they press Add. One of these is shared by the whole app ([shared]), so a file opened before the
 * window exists is waiting for it.
 */
class ProfilePrompter {
    private val current = MutableStateFlow<ProfilePrompt?>(null)
    val state: StateFlow<ProfilePrompt?> = current

    private val addedCount = MutableStateFlow(0)

    /** Goes up each time a person confirms a profile that was proposed with a [source] (a library profile), so the page it came from can react. */
    val added: StateFlow<Int> = addedCount

    /** The person confirmed [ready]; call this when it has been added. */
    fun confirmed(ready: ProfilePrompt.Ready) {
        if (ready.source != null) addedCount.update { it + 1 }
    }

    private var count = 0L

    /**
     * A profile file's text or a code (or, failing that, an AutoEq file named [fileName]). A library row gives its [title], and the
     * profile is added under it: the card and the saved preset then say what the row said (an AutoEq row's code carries another name).
     */
    fun proposeText(text: String, fileName: String? = null, source: String? = null, title: String? = null) {
        if (text.isBlank()) return unreadable("eq_profile_clipboard_none")
        if (EqProfileCodec.looksLikeProfile(text)) {
            when (val r = EqProfileCodec.parse(text)) {
                is EqProfileParse.Refused -> unreadable(refusalKey(r.error))
                is EqProfileParse.Ok -> show(title?.let { nameFrom(it, r.profile.maker) }?.let { r.profile.copy(name = it) } ?: r.profile, false, source ?: fileLabel(fileName))
            }
            return
        }
        val name = (fileName ?: "").substringBeforeLast('.').removeSuffix("ParametricEQ").trim().ifEmpty { PresetStore.DEFAULT_NAME }
        val read = ProfileText.fromAutoEq(text, name)
        if (read == null) unreadable("eq_import_failed") else show(read.profile, read.gainsOutOfRange, source ?: fileLabel(fileName))
    }

    /**
     * A library profile the person heard in the Library and kept. It is read like any other code and named after its row, but no card
     * is shown: the page it was kept from had already drawn its curve and played it. Returns the profile to add, or null when the code
     * cannot be read or the safety rule cannot hold it at 0 dB. Counts as an added profile ([added]).
     */
    fun kept(code: String, title: String?): EqProfile? {
        val read = (EqProfileCodec.parse(code) as? EqProfileParse.Ok)?.profile ?: return null
        val profile = title?.let { nameFrom(it, read.maker) }?.let { read.copy(name = it) } ?: read
        if (EqSafety.check(profile, false).refused) return null
        addedCount.update { it + 1 }
        return profile
    }

    /** A profile kept in the headphones' own bass, mid and treble, where there was nothing to read: it counts as added too. */
    fun keptOnHeadphones() = addedCount.update { it + 1 }

    /** An already-read profile. */
    fun propose(profile: EqProfile, source: String? = null) = show(profile, false, source)

    /** A `ruru://eq/import?code=...` link. Returns false (and does nothing) when [link] is anything else. */
    fun proposeLink(link: String?): Boolean {
        val code = EqLinks.parseImportLink(link) ?: return false
        proposeText(code)
        return true
    }

    /** Text shared from another app: the first Ruru code in it. Returns false when there is none. */
    fun proposeShared(text: String?): Boolean {
        val code = EqLinks.extractCode(text) ?: return false
        proposeText(code)
        return true
    }

    fun dismiss() = current.update { null }

    private fun show(profile: EqProfile, gainsOutOfRange: Boolean, source: String?) {
        val safe = EqSafety.check(profile, gainsOutOfRange)
        // A curve the safety rule cannot hold at 0 dB is never offered.
        if (safe.refused) return unreadable("eq_profile_range")
        current.value = ProfilePrompt.Ready(++count, safe, profile, source)
    }

    private fun unreadable(key: String) {
        current.value = ProfilePrompt.Unreadable(++count, Words(key))
    }

    /**
     * A row's title as a preset name, within the name's length. A longer one loses the headphones' [maker] first, because the model is what tells
     * two names apart ("Neutral sound for Bose QuietComfort Ultra" keeps "Ultra"), and then its last words, never half a word.
     */
    internal fun nameFrom(title: String, maker: String? = null): String? {
        val spaces = Regex("""\s+""")
        var t = title.trim().replace(spaces, " ")
        if (t.length > PresetStore.MAX_NAME_LENGTH && !maker.isNullOrBlank()) t = " $t ".replace(" ${maker.trim()} ", " ", ignoreCase = true).trim().ifEmpty { t }
        if (t.length <= PresetStore.MAX_NAME_LENGTH) return t.takeIf { it.isNotEmpty() }
        val cut = t.take(PresetStore.MAX_NAME_LENGTH + 1).substringBeforeLast(' ', "").trim()
        return cut.ifEmpty { t.take(PresetStore.MAX_NAME_LENGTH) }
    }

    private fun fileLabel(name: String?): String? = name?.trim()?.takeIf { it.isNotEmpty() }

    private fun refusalKey(e: EqProfileError): String = when (e) {
        EqProfileError.NEWER_VERSION -> "eq_profile_newer"
        EqProfileError.TOO_BIG -> "eq_profile_big"
        EqProfileError.TOO_MANY_BANDS -> "eq_profile_bands"
        EqProfileError.OUT_OF_RANGE -> "eq_profile_range"
        EqProfileError.NOT_A_PROFILE, EqProfileError.DAMAGED -> "eq_profile_bad"
    }

    companion object {
        /** The app's own. Platform entry points (a file opened from the desktop, an Android intent, an iPhone link) feed this one. */
        val shared = ProfilePrompter()
    }
}
