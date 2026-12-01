package io.github.langkurst.ruru.vendors.logitech

/**
 * The resource keys of Logitech's words in the app's `strings_logitech.xml` (one file per language
 * next to `strings.xml`), so the screen can show them in the person's language. A control's title is
 * `vendor_` plus its id and its hint that key plus `_hint`. The English text in the file is the same
 * as the code's, and `LogitechStringsTest` checks that it stays so.
 */
object LogitechStrings {
    val TITLE: Map<String, String> = mapOf(LogitechStateMapping.SIDETONE to "vendor_logitech_sidetone")
    val HINT: Map<String, String> = mapOf(LogitechStateMapping.SIDETONE to "vendor_logitech_sidetone_hint")

    /** The notes shown for these headphones, by their English text ([LogitechStateMapping]). */
    val NOTES: Map<String, String> = mapOf(
        LogitechStateMapping.SUPPORT_NOTE to "logitech_note_experimental",
        LogitechStateMapping.UNKNOWN_NOTE to "logitech_note_unknown_model",
        LogitechStateMapping.OFF_NOTE to "logitech_note_headset_off",
    )

    /** The refusals a connect can end in, as [io.github.langkurst.ruru.link.Words] keys (shown as sentences). */
    const val MESSAGE_NO_ANSWER = "logitech_message_no_answer"
    const val MESSAGE_OLD_PROTOCOL = "logitech_message_old_protocol"
    const val MESSAGE_NO_FEATURES = "logitech_message_no_features"
    const val MESSAGE_NOT_HEADSET = "logitech_message_not_headset"

    /** Linux only: the headset's hidraw node isn't open to this user (the platform throws it). */
    const val MESSAGE_HIDRAW_PERMISSION = "logitech_message_hidraw_permission"
}
