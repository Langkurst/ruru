package io.github.langkurst.ruru.ios

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.app.night.NightRunner
import io.github.langkurst.ruru.app.settings.createSettingsStore
import io.github.langkurst.ruru.ios.sleep.IosNightReminders
import io.github.langkurst.ruru.ios.sleep.IosSleepServices
import io.github.langkurst.ruru.ui.RuruScreen
import io.github.langkurst.ruru.ui.RuruTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIViewController

private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
// "--demo" on the launch arguments starts in demo mode (CI uses it for the simulator screenshot).
private val model by lazy {
    val demo = NSProcessInfo.processInfo.arguments.any { it == "--demo" }
    AppModel(IosLeHeadsetPlatform(), scope, startInDemo = demo).also { it.start() }
}

// The night schedule while Ruru runs, and the bedtime reminder for when it isn't (see IosNightReminders).
private val nightRunner by lazy { NightRunner(createSettingsStore(), scope, model.nightHeadset()).also { it.start() } }
private val nightReminders by lazy { IosNightReminders(scope, nightRunner.currentSchedule).also { it.start() } }

/** Called from the Swift app (iosApp/Ruru/RuruApp.swift). */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController {
    IosSleepServices.create(scope)
    nightRunner
    nightReminders
    return composeController()
}

private fun composeController(): UIViewController = ComposeUIViewController {
    RuruTheme(reduceMotion = UIAccessibilityIsReduceMotionEnabled()) {
        RuruScreen(model, RURU_VERSION, Modifier.windowInsetsPadding(WindowInsets.safeDrawing))
    }
}
