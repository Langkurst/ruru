package io.github.langkurst.ruru.app.update

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Optional
import javax.net.ssl.SSLSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Finding N1 (library/THREATS.md): the profile library's desktop connection treats any redirect as a failure and does not follow
 * it, while the updater (which GitHub and SourceForge send on to their file hosts) still follows https redirects.
 */
class RedirectTest {
    private class Answer(private val req: HttpRequest, private val status: Int, private val location: String?, private val text: String) : HttpResponse<InputStream> {
        override fun statusCode() = status
        override fun request() = req
        override fun previousResponse(): Optional<HttpResponse<InputStream>> = Optional.empty()
        override fun headers(): HttpHeaders = HttpHeaders.of(if (location != null) mapOf("location" to listOf(location)) else emptyMap()) { _, _ -> true }
        override fun body(): InputStream = ByteArrayInputStream(text.toByteArray())
        override fun sslSession(): Optional<SSLSession> = Optional.empty()
        override fun uri(): URI = req.uri()
        override fun version() = HttpClient.Version.HTTP_1_1
    }

    /** example.test/start redirects to elsewhere.test/file, which answers 200. */
    private fun rig(follow: Boolean): Pair<JdkUpdateHttp, MutableList<String>> {
        val asked = mutableListOf<String>()
        val http = JdkUpdateHttp("Ruru/test", follow) { req ->
            asked += req.uri().toString()
            if (req.uri().host == "example.test") Answer(req, 302, "https://elsewhere.test/file", "") else Answer(req, 200, null, "moved here")
        }
        return http to asked
    }

    @Test
    fun `the library connection refuses a redirect without following it`() {
        val (http, asked) = rig(follow = false)
        val e = assertFailsWith<IOException> { http.getText("https://example.test/start") }
        assertTrue("redirect" in e.message.orEmpty(), e.message)
        assertEquals(listOf("https://example.test/start"), asked, "the new address is never asked")
        assertFailsWith<IOException> { http.postJson("https://example.test/start", "{}") }
        assertEquals(2, asked.size)
    }

    @Test
    fun `the updater still follows an https redirect`() {
        val (http, asked) = rig(follow = true)
        assertEquals("moved here", http.getText("https://example.test/start"))
        assertEquals(listOf("https://example.test/start", "https://elsewhere.test/file"), asked)
    }

    @Test
    fun `the library transports refuse redirects and the install id is securely random`() {
        val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val desktop = File(root, "app/shared/src/desktopMain/kotlin/io/github/langkurst/ruru/app/eq/LibraryTransport.desktop.kt").readText()
        assertTrue("followRedirects = false" in desktop)
        val ios = File(root, "app/shared/src/iosMain/kotlin/io/github/langkurst/ruru/app/eq/LibraryTransport.ios.kt").readText()
        assertTrue("willPerformHTTPRedirection" in ios && "completionHandler(null)" in ios && "delegate = NoRedirects" in ios, "iPhone refuses redirects before following them")
        val lib = File(root, "app/shared/src/commonMain/kotlin/io/github/langkurst/ruru/app/eq/Library.kt").readText()
        assertTrue("secureRandomBytes(" in lib && "kotlin.random" !in lib, "the install id comes from a secure random source")
    }
}
