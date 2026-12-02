package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.dsp.ProEqState
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.flow.StateFlow

/**
 * What the Pro EQ backend of this system can do right now. The page shows it as a status row with at
 * most one button ([NeedsSetup.action]); nothing is hidden behind a failure.
 */
sealed interface EqBackendStatus {
    /** The equaliser cannot run here, for [reason]. No button: nothing the person can press fixes it. */
    data class Unavailable(val reason: Words) : EqBackendStatus

    /** One step from the person is needed first. */
    data class NeedsSetup(val action: EqSetupAction) : EqBackendStatus

    /** Everything is in place and the equaliser is off. */
    data object Ready : EqBackendStatus

    /** The equaliser is running. */
    data object On : EqBackendStatus

    /** Whether the on/off switch can be used: it can unless the backend needs something first (a request for consent counts as switchable: switching on asks for it). */
    val switchable: Boolean
        get() = when (this) {
            Ready, On -> true
            is NeedsSetup -> action.kind == EqSetupKind.ALLOW || action.kind == EqSetupKind.OPEN_SELECTOR
            is Unavailable -> false
        }
}

/** The kind of button a [EqSetupAction] is: what the page does when it is pressed. */
enum class EqSetupKind {
    /** Open [EqSetupAction.url] in the browser (the person goes online, Ruru does not). */
    OPEN_WEBSITE,

    /** The person agrees to what [EqSetupAction.message] says; the backend carries on. */
    ALLOW,

    /** Look again: the person has done what the message asks. */
    CHECK_AGAIN,

    /** Download and install the program from inside Ruru (the backend's [EqBackend.installer]); [EqSetupAction.url] stays its website. */
    INSTALL,

    /** Open the program's own device chooser (as administrator, the person approves Windows' prompt) so the headphones' output can be ticked. */
    OPEN_SELECTOR,
}

/** The one thing the person can do about a [EqBackendStatus.NeedsSetup]: a sentence and a button. */
data class EqSetupAction(
    val kind: EqSetupKind,
    val message: Words,
    val button: Words,
    val url: String? = null,
    /** The equaliser is already running and only this step is left (the page says so instead of "Off"). */
    val running: Boolean = false,
)

/**
 * The part of the system that filters the sound: Equalizer APO on Windows, later PipeWire on Linux and
 * Android's own effect. The page and [ProEqModel] only know this interface.
 */
interface EqBackend {
    val status: StateFlow<EqBackendStatus>

    /** Whether the backend has a limiter. Without one the preamp is held at the headroom the bands need. */
    val hasLimiter: Boolean

    /** A plain note shown under the status row (for example how to set the backend up), or null. */
    val setupNote: Words?

    /** Run [state] (switching on when [ProEqState.enabled], off when not). Never throws; a failure becomes [status]. */
    suspend fun apply(state: ProEqState)

    /** Stop filtering and undo what [apply] set up. Never throws. */
    suspend fun off()

    /** The person pressed the button of [action] (except [EqSetupKind.OPEN_WEBSITE], which the page opens itself). */
    fun perform(action: EqSetupAction)

    /** The headphones now connected (their name; null for none), for a backend that has to find their output. */
    fun setHeadphone(name: String?) {}

    /** Look again at the system (the person may have installed or fixed something). */
    fun refresh()

    /** What downloads and installs the program this backend needs, or null when Ruru does not do that here. */
    val installer: EqInstaller? get() = null
}

/** The statuses more than one backend uses. */
object EqStatuses {
    const val APO_URL = "https://equalizerapo.com/"

    /**
     * Equalizer APO is not installed. With an installer ([canInstall]) the button downloads and installs it
     * (the person presses it; Ruru goes online for nothing else), and its website stays a second button.
     * Without one the button just opens the website.
     */
    fun apoNotInstalled(canInstall: Boolean = false): EqBackendStatus = EqBackendStatus.NeedsSetup(
        if (canInstall) EqSetupAction(EqSetupKind.INSTALL, Words("eq_apo_not_installed"), Words("eq_apo_install"), APO_URL)
        else EqSetupAction(EqSetupKind.OPEN_WEBSITE, Words("eq_apo_not_installed"), Words("eq_apo_get"), APO_URL),
    )
}
