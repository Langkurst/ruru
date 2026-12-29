package io.github.langkurst.ruru.ui.dance

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.langkurst.ruru.app.settings.SettingsStore
import io.github.langkurst.ruru.app.settings.createSettingsStore
import io.github.langkurst.ruru.ui.Panel
import io.github.langkurst.ruru.ui.SettingRow
import io.github.langkurst.ruru.ui.Toggle
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.ruru_dances
import io.github.langkurst.ruru.ui.res.ruru_dances_hint
import io.github.langkurst.ruru.ui.res.ruru_idles
import io.github.langkurst.ruru.ui.res.ruru_idles_hint
import org.jetbrains.compose.resources.stringResource

/** The two switches for Ruru on the Sound page, both on until the person turns them off. With both off Ruru sits still and costs nothing. */
class RuruMoves(private val store: SettingsStore) {
    private var danceState by mutableStateOf(store.getBoolean(DANCE, true))
    private var idleState by mutableStateOf(store.getBoolean(IDLE, true))

    /** Ruru dances while music plays. */
    var dance: Boolean
        get() = danceState
        set(on) { danceState = on; store.putBoolean(DANCE, on) }

    /** Ruru breathes, looks round and naps when nothing plays. */
    var idle: Boolean
        get() = idleState
        set(on) { idleState = on; store.putBoolean(IDLE, on) }

    companion object {
        const val DANCE = "ruru.dance"
        const val IDLE = "ruru.idle"
        val shared by lazy { RuruMoves(createSettingsStore()) }
    }
}

/** The switches, on the Settings page of a computer and the More tab of a phone. */
@Composable
internal fun RuruMovesPanel(moves: RuruMoves = RuruMoves.shared) = Panel("Ruru") {
    val dances = stringResource(Res.string.ruru_dances)
    SettingRow(dances, stringResource(Res.string.ruru_dances_hint)) { Toggle(moves.dance, { moves.dance = it }, dances) }
    val idles = stringResource(Res.string.ruru_idles)
    SettingRow(idles, stringResource(Res.string.ruru_idles_hint)) { Toggle(moves.idle, { moves.idle = it }, idles) }
}
