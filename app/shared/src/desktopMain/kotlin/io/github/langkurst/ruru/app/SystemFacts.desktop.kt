package io.github.langkurst.ruru.app

/** The user's name, the home folder's name and the computer's name: none of them may reach a report. */
internal actual fun systemUserNames(): List<String> = listOfNotNull(
    System.getProperty("user.name"),
    System.getProperty("user.home")?.trimEnd('/', '\\')?.substringAfterLast('/')?.substringAfterLast('\\'),
    System.getenv("USERNAME"),
    System.getenv("COMPUTERNAME"),
    System.getenv("HOSTNAME"),
).filter { it.isNotBlank() }.distinct()

internal actual fun systemVersion(): String =
    listOfNotNull(System.getProperty("os.name"), System.getProperty("os.version")).joinToString(" ").ifBlank { "unknown" }
