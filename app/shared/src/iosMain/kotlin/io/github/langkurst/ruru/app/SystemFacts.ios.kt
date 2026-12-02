package io.github.langkurst.ruru.app

import platform.UIKit.UIDevice

/** iOS gives an app no user name that a report could carry. */
internal actual fun systemUserNames(): List<String> = emptyList()

internal actual fun systemVersion(): String = "iOS ${UIDevice.currentDevice.systemVersion}"
