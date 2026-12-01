package io.github.langkurst.ruru.app.night

import java.text.DateFormatSymbols
import java.util.Locale

/**
 * The person's own clock setting, as the operating system keeps it: a time pattern ("HH:mm", "h:mm tt")
 * and the words for morning and afternoon. Windows fills this in at start (Main reads it with GetLocaleInfoEx).
 *
 * Java alone cannot tell: the packaged runtime leaves out jdk.localedata (about 29 MB), so `DateFormat`
 * writes 12-hour times for en_GB and every other locale outside US English.
 */
class OsClock(val pattern: String, val am: String, val pm: String)

object OsClockSource {
    /** Set once at start by a system that can say; null elsewhere, where [clockOf] goes by the region. */
    @Volatile var read: (() -> OsClock?)? = null
}

private val osClock: OsClock? by lazy { runCatching { OsClockSource.read?.invoke() }.getOrNull() }

actual fun uses24HourClock(): Boolean = clockOf(osClock, Locale.getDefault()).let { uses24Hours(it.pattern) }

actual fun formatClockTime(hour: Int, minute: Int): String = clockOf(osClock, Locale.getDefault()).let { formatTime(it.pattern, hour, minute, it.am, it.pm) }

/** The OS setting when there is one, else a pattern from the language and region (no locale data needed). */
internal fun clockOf(os: OsClock?, locale: Locale): OsClock {
    if (os != null) return os
    val symbols = DateFormatSymbols.getInstance(locale).amPmStrings
    val pattern = if (regionUses12Hours(locale.language, locale.country)) "h:mm tt" else "HH:mm"
    return OsClock(pattern, symbols.getOrElse(0) { "AM" }, symbols.getOrElse(1) { "PM" })
}

private val TWELVE_HOUR_ENGLISH = setOf("US", "CA", "AU", "NZ", "IN", "PH", "PK", "BD", "MY", "SG", "HK", "IE", "ZA")
private val TWELVE_HOUR_SPANISH = setOf("US", "MX", "CO", "VE", "PE", "EC", "PR")

/** Where people write 12-hour times by default (CLDR's choice for the language and region). */
internal fun regionUses12Hours(language: String, country: String): Boolean = when (language) {
    "en" -> country.isEmpty() || country in TWELVE_HOUR_ENGLISH
    "es" -> country in TWELVE_HOUR_SPANISH
    "ko", "hi", "ar", "bn", "ur", "fil", "tl" -> true
    else -> false
}

/** True when [pattern] (Windows or Java style) shows the hour as 0 to 23. Text in quotes is ignored. */
internal fun uses24Hours(pattern: String): Boolean = unquoted(pattern).any { it == 'H' || it == 'k' }

private fun unquoted(pattern: String): String {
    val out = StringBuilder()
    var quoted = false
    for (ch in pattern) {
        if (ch == '\'') quoted = !quoted else if (!quoted) out.append(ch)
    }
    return out.toString()
}

/**
 * Writes a time with a Windows-style [pattern]: h or hh (1 to 12), H or HH (0 to 23), m or mm, t or tt
 * (the am or pm word; t alone is its first letter), anything else as it stands, 'quoted' text as written.
 */
internal fun formatTime(pattern: String, hour: Int, minute: Int, am: String, pm: String): String {
    val out = StringBuilder()
    var i = 0
    var quoted = false
    while (i < pattern.length) {
        val ch = pattern[i]
        if (ch == '\'') { quoted = !quoted; i++; continue }
        if (quoted || ch !in "hHmt") { out.append(ch); i++; continue }
        var j = i
        while (j < pattern.length && pattern[j] == ch) j++
        val width = j - i
        val twelve = when (hour % 12) { 0 -> 12; else -> hour % 12 }
        when (ch) {
            'h' -> out.append(if (width >= 2) twelve.toString().padStart(2, '0') else twelve.toString())
            'H' -> out.append(if (width >= 2) hour.toString().padStart(2, '0') else hour.toString())
            'm' -> out.append(if (width >= 2) minute.toString().padStart(2, '0') else minute.toString())
            else -> (if (hour < 12) am else pm).let { out.append(if (width >= 2) it else it.take(1)) }
        }
        i = j
    }
    return out.toString().trim()
}
