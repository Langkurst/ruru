package io.github.langkurst.ruru.app

import android.os.Build

/** Android keeps no user name that a report could carry. */
internal actual fun systemUserNames(): List<String> = emptyList()

internal actual fun systemVersion(): String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
