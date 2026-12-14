package io.github.langkurst.ruru.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.core.ListeningMode
import io.github.langkurst.ruru.core.ModeMeaning
import io.github.langkurst.ruru.core.ModeResolver

/**
 * What happened in the app that the device owl (the one by the headphones' name) should react to. Anything can ask with [hop], [squint] or [nod]
 * (it goes up by one); the owl sees the count change and plays the move once. A reaction that is asked for when no owl is on screen is simply lost.
 */
@Stable
class OwlReactions {
    var hops by mutableIntStateOf(0)
        private set
    var squints by mutableIntStateOf(0)
        private set
    var nods by mutableIntStateOf(0)
        private set

    /** An upvote, or a profile added. */
    fun hop() { hops++ }

    /** A favourite saved. */
    fun squint() { squints++ }

    /** A change the headphones confirmed. */
    fun nod() { nods++ }
}

/** The reactions of this window. Without a provider (a test, a preview) they go nowhere. */
val LocalOwlReactions = staticCompositionLocalOf { OwlReactions() }

/**
 * The mood the owl by the headphones' name is in: looking for the headphones while the app starts or connects, asleep when none are there, and
 * once connected it follows the listening mode (Quiet, Aware, Immersion; any other mode is the plain Awake owl).
 * Asleep (headphones connected but in standby) is not chosen here: the app does not know that state, see docs/DESIGN.md.
 */
internal fun owlMoodFor(phase: Phase, modes: List<ListeningMode>, currentModeIndex: Int?): OwlMood = when (phase) {
    Phase.Starting, is Phase.Connecting -> OwlMood.Searching
    Phase.Unsupported, is Phase.NoHeadset, is Phase.Failed -> OwlMood.Sleeping
    Phase.Connected -> {
        val current = modes.firstOrNull { it.index == currentModeIndex }
        when {
            current == null -> OwlMood.Awake
            ModeResolver.meaningOf(current) == ModeMeaning.QUIET -> OwlMood.Quiet
            ModeResolver.meaningOf(current) == ModeMeaning.AWARE -> OwlMood.Aware
            current.name.trim().equals("Immersion", ignoreCase = true) -> OwlMood.Immersion
            else -> OwlMood.Awake
        }
    }
}

internal fun owlMoodFor(state: AppState): OwlMood = owlMoodFor(state.phase, state.headset.modes, state.headset.currentModeIndex)

/** The owl for the headphones: its mood follows the app's state and it reacts to [LocalOwlReactions]. */
@Composable
internal fun DeviceOwl(size: Dp, state: AppState, modifier: Modifier = Modifier) {
    val reactions = LocalOwlReactions.current
    val playing = MusicVisuals.enabled && state.headset.playback?.state == io.github.langkurst.ruru.core.PlaybackState.PLAYING
    RuruOwl(size, modifier, mood = owlMoodFor(state), hop = reactions.hops, squint = reactions.squints, nod = reactions.nods, groove = playing)
}
