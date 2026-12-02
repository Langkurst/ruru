package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.dsp.EqLinks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What is being dragged over the window: nothing, a file Ruru can add, or something else. */
enum class DropHover { None, Profile, Other }

/**
 * Where the window's drag and drop hands its state to the Equaliser page. The window (desktop only) calls [set] as a file
 * is dragged in and out; the page draws its drop zone from [hover].
 */
class FileDropState {
    private val current = MutableStateFlow(DropHover.None)
    val hover: StateFlow<DropHover> = current

    fun set(value: DropHover) {
        current.value = value
    }
}

/** The rules for what a drop may carry. Pure, so they hold the same on every system and are tested without a window. */
object DropRules {
    /** A profile file is a few hundred bytes; this only stops a wrong file (a video) from being read. */
    const val MAX_FILE_BYTES = 256 * 1024L

    /** Which zone to show for files with these [names]: Profile when any can be added, Other when none can, None for nothing. */
    fun classify(names: List<String>): DropHover = when {
        names.isEmpty() -> DropHover.None
        names.any { EqLinks.isProfileFileName(it) } -> DropHover.Profile
        else -> DropHover.Other
    }

    /** The names (in order) that can be added, at most [limit] of them. */
    fun addable(names: List<String>, limit: Int = 1): List<String> = names.filter { EqLinks.isProfileFileName(it) }.take(limit)
}
