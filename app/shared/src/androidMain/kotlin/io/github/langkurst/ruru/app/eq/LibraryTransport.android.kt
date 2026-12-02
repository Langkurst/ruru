package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.RURU_VERSION
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Android: HttpsURLConnection, the only place on Android that opens a connection. Called only after Browse or Upvote is pressed. */
actual fun systemLibraryTransport(): LibraryTransport = AndroidLibraryTransport

private object AndroidLibraryTransport : LibraryTransport {
    private const val TIMEOUT_MS = 10_000

    override fun get(url: String, maxBytes: Int): String = call(url, null, maxBytes)

    override fun post(url: String, json: String, maxBytes: Int): String = call(url, json, maxBytes)

    private fun call(url: String, body: String?, maxBytes: Int): String {
        // https, on the project's own address, and nothing else.
        if (!url.startsWith(LibraryClient.BASE + "/")) throw LibraryException("Only the library's own https address is used")
        var connection: HttpsURLConnection? = null
        try {
            connection = URL(url).openConnection() as? HttpsURLConnection ?: throw LibraryException("Only https is used")
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "Ruru/$RURU_VERSION")
            connection.setRequestProperty("Accept", "application/json")
            if (body == null) {
                connection.requestMethod = "GET"
            } else {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            if (connection.responseCode != 200) throw LibraryException("HTTP ${connection.responseCode}")
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            connection.inputStream.use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > maxBytes) throw LibraryException("The library's answer is too large")
                }
            }
            return out.toString(Charsets.UTF_8.name())
        } catch (e: IOException) {
            throw LibraryException("The library could not be reached", e)
        } finally {
            connection?.disconnect()
        }
    }
}
