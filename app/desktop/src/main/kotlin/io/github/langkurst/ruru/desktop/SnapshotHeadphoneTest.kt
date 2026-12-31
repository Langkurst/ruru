package io.github.langkurst.ruru.desktop

import io.github.langkurst.ruru.app.HeadsetController
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.app.tools.Heard
import io.github.langkurst.ruru.app.tools.HeadphoneTest
import io.github.langkurst.ruru.app.tools.TestAnswer
import io.github.langkurst.ruru.app.tools.TestHeadset
import io.github.langkurst.ruru.app.tools.TestPhase
import io.github.langkurst.ruru.app.tools.TestSender
import io.github.langkurst.ruru.app.tools.TestUi
import io.github.langkurst.ruru.vendors.HeadsetCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Test my headphones for a picture, brought to [step]: "start", "found", "asking" or "sent". It runs on the
 * demo headphones with a made-up answer from the list, and calls them real so that Send is drawn. Nothing goes online.
 */
internal suspend fun stillHeadphoneTest(step: String, controller: HeadsetController, version: String, system: String, scope: CoroutineScope): HeadphoneTest {
    val headset = object : TestHeadset {
        override val state = controller.state.map { it.copy(demo = false, platformName = system) }.stateIn(scope, SharingStarted.Eagerly, controller.state.value.copy(demo = false, platformName = system))
        override suspend fun send(command: HeadsetCommand) = controller.send(command)
        override suspend fun scan() = controller.scanLab()
    }
    val sender = object : TestSender {
        override suspend fun send(body: String) = TestAnswer(counted = true, testers = 3, needed = 5)
        override suspend fun remove(body: String) = Unit
    }
    val test = HeadphoneTest(headset, MemorySettingsStore(), sender, version, scope)
    suspend fun until(check: (TestUi) -> Boolean) = test.ui.first(check)
    test.watch()
    until { it.canTry }
    if (step == "start") return test
    test.look()
    until { it.phase == TestPhase.Ready && it.result != null }
    if (step == "found") return test
    test.tryChanges()
    val total = (until { it.phase is TestPhase.Trying }.phase as TestPhase.Trying).of
    for (n in 1..total) {
        until { val p = it.phase; p is TestPhase.Trying && p.number == n && p.moment == TestPhase.Moment.ASKING }
        if (step == "asking" && n == 2) return test
        test.answer(Heard.YES)
    }
    until { it.phase == TestPhase.Ready }
    test.send()
    until { it.answer != null }
    return test
}
