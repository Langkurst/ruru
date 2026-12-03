package io.github.langkurst.ruru.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EqLinksTest {
    private val code = EqProfile("Warm", "0.3.5", "Sony", "WH-1000XM5", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0)))).toCode()

    @Test
    fun `the one link shape is read and gives the code back`() {
        assertEquals(code, EqLinks.parseImportLink(EqLinks.importLink(code)))
        assertEquals(code, EqLinks.parseImportLink("ruru://eq/import?code=" + code.replace(":", "%3A")))
        assertEquals(code, EqLinks.parseImportLink("RURU://EQ/import?code=$code".replaceFirst("EQ/", "eq/")))
        // The link carries a code the codec can read.
        assertTrue(EqProfileCodec.parse(EqLinks.parseImportLink(EqLinks.importLink(code))!!) is EqProfileParse.Ok)
    }

    @Test
    fun `anything that is not exactly that link is ignored`() {
        val hostile = listOf(
            null,
            "",
            " ",
            "ruru://",
            "ruru://eq/import",
            "ruru://eq/import?",
            "ruru://eq/import?code=",
            "ruru://eq/import?code=RURU-EQ1:",
            "ruru://eq/import?code=hello",
            "ruru://eq/import?code=RURU-EQ2:abc",
            "ruru://eq/export?code=$code",
            "ruru://eq/import/?code=$code",
            "ruru://eq/import/../import?code=$code",
            "ruru://eq/importer?code=$code",
            "ruru://eq/other?code=$code",
            "ruru://settings/import?code=$code",
            "ruru://evil@eq/import?code=$code",
            "ruru://eq:80/import?code=$code",
            "ruru://eq/import?code=$code&x=1",
            "ruru://eq/import?x=1&code=$code",
            "ruru://eq/import?code=$code#frag",
            "ruru://eq/import?code=$code&code=$code",
            "ruru://eq/import?code=$code/../..",
            "ruru://eq/import?code=${code}%0Aevil",
            "ruru://eq/import?code=${code}%00",
            "ruru://eq/import?code=${code} ",
            "ruru://eq/import?code=$code\n",
            "ruru://eq/import?code=\t$code",
            "ruru://eq/import?code=RURU-EQ1%3A%3A$code",
            "ruru://eq/import?code=RURU-EQ1:ab<script>",
            "ruru://eq/import?code=RURU-EQ1:ab\"cd",
            "ruru://eq/import?code=RURU-EQ1:ab+cd",
            "ruru://eq/import?code=RURU-EQ1:ab%2Bcd",
            "ruru://eq/import?code=RURU-EQ1:ab\u0000cd",
            "ruru://eq/import?code=RURU-EQ1:ab\u202Ecd",
            "ruru:eq/import?code=$code",
            "ruru:///eq/import?code=$code",
            "ruru//eq/import?code=$code",
            "xruru://eq/import?code=$code",
            "https://ruru-app.pages.dev/eq/import?code=$code",
            "javascript:alert(1)",
            "file:///C:/Windows/win.ini",
            "http://eq/import?code=$code",
            "data:text/plain;base64,AAAA",
            "-- ruru://eq/import?code=$code",
        )
        for (link in hostile) assertNull(EqLinks.parseImportLink(link), "must ignore: $link")
    }

    @Test
    fun `a code over the size cap is ignored, and one at the cap is read`() {
        val tooBig = "ruru://eq/import?code=RURU-EQ1:" + "A".repeat(EqLinks.MAX_CODE_LENGTH)
        assertNull(EqLinks.parseImportLink(tooBig))
        val huge = "ruru://eq/import?code=RURU-EQ1:" + "A".repeat(10_000_000)
        assertNull(EqLinks.parseImportLink(huge))
        val fits = "ruru://eq/import?code=RURU-EQ1:" + "A".repeat(EqLinks.MAX_CODE_LENGTH - "RURU-EQ1:".length)
        assertEquals(EqLinks.MAX_CODE_LENGTH, EqLinks.parseImportLink(fits)!!.length)
    }

    @Test
    fun `shared text gives the first code in it`() {
        assertEquals(code, EqLinks.extractCode("My profile: $code thanks"))
        assertEquals(code, EqLinks.extractCode(code))
        assertEquals(code, EqLinks.extractCode("https://ruru-app.pages.dev/eq/share#$code"))
        assertEquals(code, EqLinks.extractCode("see\n$code\nbye"))
        assertNull(EqLinks.extractCode(null))
        assertNull(EqLinks.extractCode(""))
        assertNull(EqLinks.extractCode("no code here"))
        assertNull(EqLinks.extractCode("RURU-EQ1: nothing after it"))
        assertNull(EqLinks.extractCode("RURU-EQ1:"))
        assertNull(EqLinks.extractCode("RURU-EQ1:" + "A".repeat(EqLinks.MAX_CODE_LENGTH + 5)))
    }

    @Test
    fun `the share address keeps the code after the hash`() {
        val url = EqLinks.shareUrl(code)
        assertTrue(url.startsWith("https://ruru-app.pages.dev/eq/share#RURU-EQ1:"))
        assertFalse('?' in url, "nothing may go in the query, which is what reaches a server")
        assertEquals(code, url.substringAfter('#'))
    }

    @Test
    fun `the share address can carry the owner key after the code, still inside the hash`() {
        val key = "A".repeat(43)
        val url = EqLinks.shareUrl(code, key)
        assertEquals("https://ruru-app.pages.dev/eq/share#$code&k=$key", url)
        assertFalse('?' in url)
        assertEquals(code, EqLinks.extractCode(url), "the code is still found, and the key is not taken for part of it")
        assertEquals(EqLinks.shareUrl(code), EqLinks.shareUrl(code, null))
        assertEquals(EqLinks.shareUrl(code), EqLinks.shareUrl(code, "not a key & more"), "text that is not shaped like a key is left out")
        assertEquals(EqLinks.shareUrl(code), EqLinks.shareUrl(code, "A".repeat(42)), "only a key of exactly 43 characters is carried")
        assertEquals(EqLinks.shareUrl(code), EqLinks.shareUrl(code, "A".repeat(44)))
        assertEquals(EqLinks.shareUrl(code), EqLinks.shareUrl(code, "A".repeat(16)))
    }

    @Test
    fun `file names that can hold a profile`() {
        assertTrue(EqLinks.isProfileFileName("Warm.ruru-eq"))
        assertTrue(EqLinks.isProfileFileName("WARM.RURU-EQ"))
        assertTrue(EqLinks.isProfileFileName("Sony ParametricEQ.txt"))
        assertFalse(EqLinks.isProfileFileName("photo.png"))
        assertFalse(EqLinks.isProfileFileName("run.exe"))
        assertFalse(EqLinks.isProfileFileName("a.ruru-eq.exe"))
        assertFalse(EqLinks.isProfileFileName(null))
        assertFalse(EqLinks.isProfileFileName(""))
    }
}
