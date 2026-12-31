package io.github.langkurst.ruru.ui.pages

import androidx.compose.runtime.Composable
import io.github.langkurst.ruru.app.eq.LibraryProfile
import io.github.langkurst.ruru.app.eq.ProEqModel
import io.github.langkurst.ruru.app.eq.ProEqUi
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.library_manage
import io.github.langkurst.ruru.ui.res.library_try
import org.jetbrains.compose.resources.stringResource

/**
 * What the Library page's "Try for 30 seconds" does, or null where it cannot (the Pro EQ is missing or cannot run here), in which
 * case the page shows no such action. Trying plays the profile without saving anything; see [ProEqModel.startPreview].
 */
fun tryAction(proEq: ProEqModel?, ui: ProEqUi?): ((LibraryProfile) -> Unit)? =
    if (proEq == null || ui == null || !ui.canPreview) null else { p -> proEq.startPreview(p.code, p.title) }

/** The words of the Library row's "Try for 30 seconds" action (the page draws the button; this is its translated text). */
@Composable
fun tryLabel(): String = stringResource(Res.string.library_try)

/** The words of the Library row's action for the person's own profiles. */
@Composable
fun manageLabel(): String = stringResource(Res.string.library_manage)
