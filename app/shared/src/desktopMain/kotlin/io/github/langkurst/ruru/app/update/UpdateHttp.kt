package io.github.langkurst.ruru.app.update

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Duration
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.atomic.AtomicLong

/** Thrown by a download that [DownloadCancel] stopped. */
class DownloadCancelled : IOException("The download was cancelled")

/**
 * A way to stop a download that is running on another thread. [cancel] makes the next progress step throw
 * [DownloadCancelled] and closes the connection at once, so a stalled read does not hold the stop up.
 */
class DownloadCancel {
    @Volatile
    var isCancelled: Boolean = false
        private set

    @Volatile
    private var closer: (() -> Unit)? = null

    fun cancel() {
        isCancelled = true
        closer?.let { runCatching(it) }
    }

    /** Throws [DownloadCancelled] when [cancel] has been called. */
    fun throwIfCancelled() {
        if (isCancelled) throw DownloadCancelled()
    }

    internal fun onCancel(close: () -> Unit) {
        closer = close
        if (isCancelled) runCatching(close)
    }
}

/**
 * The network calls the updater makes, so tests can stand in for GitHub. Ruru's own update and the one-time
 * Equalizer APO download both go through here, which is why this is the only file that opens a connection.
 * Only HTTPS addresses are used, and a redirect to anything else is refused.
 */
interface UpdateHttp {
    /** The body of [url] as text. Throws [IOException] on any failure, including a status other than 200. */
    fun getText(url: String): String

    /**
     * Saves [url] to [to], calling [onProgress] with the bytes so far and the total (or -1 when not
     * known). Returns the SHA-256 of what was saved, as lower-case hex.
     */
    fun download(url: String, to: Path, onProgress: (done: Long, total: Long) -> Unit): String

    /**
     * The same, stoppable from another thread with [cancel]. A stand-in that only has the plain version stops at the next
     * progress step, which is what this default does.
     */
    fun download(url: String, to: Path, cancel: DownloadCancel, onProgress: (done: Long, total: Long) -> Unit): String =
        download(url, to) { done, total ->
            cancel.throwIfCancelled()
            onProgress(done, total)
        }
}

/**
 * GitHub over the JDK's own HTTP client; nothing else is used. The client is built the first time
 * it is needed, so creating this object opens nothing.
 */
class JdkUpdateHttp(private val userAgent: String) : UpdateHttp {
    private val client: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            // Redirects are followed by hand in send(): each hop must be HTTPS.
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
    }

    private fun request(url: String): HttpRequest = HttpRequest.newBuilder(URI.create(url))
        .timeout(TIMEOUT)
        .header("User-Agent", userAgent)
        .header("Accept", "application/vnd.github+json, application/octet-stream, text/plain")
        .GET()
        .build()

    override fun getText(url: String): String {
        val response = send(url)
        response.body().use { body ->
            if (response.statusCode() != 200) throw IOException("HTTP ${response.statusCode()} for $url")
            val bytes = body.readNBytes(MAX_TEXT_BYTES + 1)
            if (bytes.size > MAX_TEXT_BYTES) throw IOException("The reply from $url is too large")
            return String(bytes, Charsets.UTF_8)
        }
    }

    override fun download(url: String, to: Path, onProgress: (done: Long, total: Long) -> Unit): String =
        download(url, to, DownloadCancel(), onProgress)

    override fun download(url: String, to: Path, cancel: DownloadCancel, onProgress: (done: Long, total: Long) -> Unit): String {
        cancel.throwIfCancelled()
        val response = send(url)
        if (response.statusCode() != 200) {
            response.body().close()
            throw IOException("HTTP ${response.statusCode()} for $url")
        }
        val total = response.headers().firstValueAsLong("content-length").orElse(-1L)
        val digest = MessageDigest.getInstance("SHA-256")
        val lastRead = AtomicLong(System.nanoTime())
        val input = response.body()
        cancel.onCancel { input.close() }
        // The request timeout covers only the wait for the first reply. If the connection then
        // goes quiet, a read would wait for ever, so a watchdog closes the stream after a stall.
        val watchdog = Timer("ruru-update-watchdog", true)
        watchdog.schedule(object : TimerTask() {
            override fun run() {
                if (System.nanoTime() - lastRead.get() > STALL.toNanos()) runCatching { input.close() }
            }
        }, STALL.toMillis() / 4, STALL.toMillis() / 4)
        try {
            DigestInputStream(input, digest).use { stream ->
                Files.newOutputStream(to, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        lastRead.set(System.nanoTime())
                        out.write(buffer, 0, n)
                        done += n
                        cancel.throwIfCancelled()
                        onProgress(done, total)
                    }
                    cancel.throwIfCancelled()
                    if (total >= 0 && done != total) throw IOException("The download stopped early ($done of $total bytes)")
                }
            }
        } catch (e: IOException) {
            // Closing the connection to stop makes the read fail; say what really happened.
            if (cancel.isCancelled && e !is DownloadCancelled) throw DownloadCancelled()
            throw e
        } finally {
            watchdog.cancel()
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** GET [url], following up to [MAX_REDIRECTS] redirects, each of which must be an HTTPS address. */
    private fun send(url: String): HttpResponse<java.io.InputStream> {
        var next = URI.create(url)
        repeat(MAX_REDIRECTS + 1) {
            if (!"https".equals(next.scheme, ignoreCase = true)) throw IOException("Only https addresses are used: $next")
            val response = try {
                client.send(request(next.toString()), HttpResponse.BodyHandlers.ofInputStream())
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Interrupted", e)
            }
            if (response.statusCode() !in REDIRECTS) return response
            val location = response.headers().firstValue("location").orElse(null)
            response.body().close()
            next = next.resolve(location ?: throw IOException("A redirect with no address from $next"))
        }
        throw IOException("Too many redirects from $url")
    }

    private companion object {
        val TIMEOUT: Duration = Duration.ofSeconds(10)
        val STALL: Duration = Duration.ofSeconds(20)
        const val MAX_TEXT_BYTES = 4 * 1024 * 1024
        const val MAX_REDIRECTS = 6
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}
