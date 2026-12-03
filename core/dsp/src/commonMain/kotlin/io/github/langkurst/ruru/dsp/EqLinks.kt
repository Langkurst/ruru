package io.github.langkurst.ruru.dsp

/**
 * The links and shared text that carry an equaliser profile into Ruru, read strictly. Nothing here decodes a profile (that is
 * [EqProfileCodec]); it only decides whether some text is a Ruru profile link and, if so, hands back the code.
 *
 * The only link Ruru acts on is `ruru://eq/import?code=RURU-EQ1:<code>`: that scheme, that host, that path, that one query
 * value and nothing else (no user name, port, fragment, second value or other escape). Anything else is ignored.
 */
object EqLinks {
    const val SCHEME = "ruru"
    const val SITE = "https://ruru-app.pages.dev"

    /** The library page on the website. */
    const val LIBRARY_URL = "$SITE/eq/"

    /** A code of the biggest profile (16 KiB) is about 21.9 thousand characters; nothing longer is a profile. */
    const val MAX_CODE_LENGTH = 22_000

    private const val MAX_LINK_LENGTH = MAX_CODE_LENGTH + 64
    private const val PREFIX = "RURU-EQ1:"
    private const val PREFIX_ENCODED = "RURU-EQ1%3A"
    private const val HEAD = "ruru://eq/import?code="

    /** The `RURU-EQ1:` code in [link], or null when [link] is anything other than a Ruru import link. */
    fun parseImportLink(link: String?): String? {
        if (link == null || link.length > MAX_LINK_LENGTH) return null
        // No spaces, line breaks or other control characters anywhere: a link is one clean token.
        if (link.any { it.isWhitespace() || it.isISOControl() }) return null
        if (!link.startsWith(HEAD, ignoreCase = true)) return null
        var value = link.substring(HEAD.length)
        // Browsers and phones may write the colon as %3A; it is the one escape that is allowed, and only there.
        if (value.startsWith(PREFIX_ENCODED, ignoreCase = true)) value = PREFIX + value.substring(PREFIX_ENCODED.length)
        if (!value.startsWith(PREFIX, ignoreCase = true)) return null
        val body = value.substring(PREFIX.length)
        if (body.isEmpty() || !body.all(::isCodeChar)) return null
        val code = PREFIX + body
        return code.takeIf { it.length <= MAX_CODE_LENGTH }
    }

    /**
     * The first `RURU-EQ1:` code in some shared text (a message, a note, an address with the code after a #), or null.
     * Only the start of long text is read.
     */
    fun extractCode(text: String?): String? {
        if (text.isNullOrEmpty()) return null
        val head = if (text.length > MAX_SCAN) text.substring(0, MAX_SCAN) else text
        var from = 0
        while (true) {
            val at = head.indexOf(PREFIX, from, ignoreCase = true)
            if (at < 0) return null
            var end = at + PREFIX.length
            while (end < head.length && isCodeChar(head[end])) end++
            if (end - at > PREFIX.length && end - at <= MAX_CODE_LENGTH) return PREFIX + head.substring(at + PREFIX.length, end)
            from = at + 1
        }
    }

    /** The link that opens Ruru on [code]. */
    fun importLink(code: String): String = HEAD + code

    /**
     * The web page that shares [code]: the code is after the #, so nothing is sent until the person submits there. With [ownerKey]
     * (this install's key, exactly 43 characters of A-Z a-z 0-9 - _) the page also gets `&k=<key>` after the code, so a first upload belongs
     * to this install; the page removes the whole # part from the address bar at once. Any other key text is left out.
     */
    fun shareUrl(code: String, ownerKey: String? = null): String {
        val k = ownerKey?.takeIf { it.length == 43 && it.all { c -> c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' } }
        return "$SITE/eq/share#$code" + if (k != null) "&k=$k" else ""
    }

    /** Whether a dropped or opened file looks like one Ruru can read from its name: a `.ruru-eq` file or an AutoEq text file. */
    fun isProfileFileName(name: String?): Boolean {
        val n = name?.trim()?.lowercase() ?: return false
        return n.endsWith(".${EqProfileCodec.FILE_EXTENSION}") || n.endsWith(".txt")
    }

    private fun isCodeChar(ch: Char): Boolean = ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '='

    private const val MAX_SCAN = 64 * 1024
}
