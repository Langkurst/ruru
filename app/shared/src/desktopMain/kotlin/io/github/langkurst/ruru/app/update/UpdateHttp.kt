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
import java.io.ByteArrayOutputStream
import java.io.InputStream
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
 * The network calls Ruru makes, so tests can stand in for the servers. Ruru's own update, the one-time Equalizer APO download
 * and the equaliser profile library (asked for only when the person presses Browse, and an upvote only when they press Upvote)
 * all go through here, which is why this is the only file that opens a connection.
 * Only HTTPS addresses are used, and a redirect to anything else is refused.
 */
interface UpdateHttp {
    /** The body of [url] as text. Throws [IOException] on any failure, including a status other than 200. */
    fun getText(url: String): String

    /**
     * POSTs [json] to [url] and returns the answer as text. Used for one thing: sending an upvote to the profile library.
     * Throws [IOException] on any failure, including a status other than 200. A stand-in that cannot send says so.
     */
    fun postJson(url: String, json: String): String = throw IOException("This connection cannot send")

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
 *
 * [followRedirects]: the updater and the Equalizer APO download follow HTTPS redirects (GitHub and SourceForge hand files
 * out from other hosts, and each download is checked against its SHA-256). The profile library passes false: its answers
 * never move, so any redirect is a failure and is not followed. [exchange] stands in for the network in tests.
 */
class JdkUpdateHttp internal constructor(
    private val userAgent: String,
    private val followRedirects: Boolean,
    private val exchange: ((HttpRequest) -> HttpResponse<InputStream>)?,
) : UpdateHttp {
    constructor(userAgent: String, followRedirects: Boolean = true) : this(userAgent, followRedirects, null)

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
        .header("Accept", "application/vnd.github+json, application/json, application/octet-stream, text/plain")
        .GET()
        .build()

    override fun getText(url: String): String {
        val response = send(url)
        response.body().use { body ->
            if (response.statusCode() in 300..399) throw IOException("A redirect from $url was refused")
            if (response.statusCode() != 200) throw IOException("HTTP ${response.statusCode()} for $url")
            return String(readCapped(body, MAX_TEXT_BYTES, STALL, url), Charsets.UTF_8)
        }
    }

    override fun postJson(url: String, json: String): String {
        val target = URI.create(url)
        if (!"https".equals(target.scheme, ignoreCase = true)) throw IOException("Only https addresses are used: $target")
        val post = HttpRequest.newBuilder(target)
            .timeout(TIMEOUT)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json, Charsets.UTF_8))
            .build()
        val response = exchange(post)
        // A redirect is not followed for a POST: the answer is read as it comes, and anything other than 200 is a failure.
        response.body().use { body ->
            if (response.statusCode() != 200) throw IOException("HTTP ${response.statusCode()} for $url")
            return String(readCapped(body, MAX_POST_REPLY_BYTES, STALL, url), Charsets.UTF_8)
        }
    }

    override fun download(url: String, to: Path, onProgress: (done: Long, total: Long) -> Unit): String =
        download(url, to, DownloadCancel(), onProgress)

    override fun download(url: String, to: Path, cancel: DownloadCancel, onProgress: (done: Long, total: Long) -> Unit): String {
        cancel.throwIfCancelled()
        val response = send(url)
        if (response.statusCode() != 200) {
            response.body().close()
            if (response.statusCode() in 300..399) throw IOException("A redirect from $url was refused")
            throw IOException("HTTP ${response.statusCode()} for $url")
        }
        val total = response.headers().firstValueAsLong("content-length").orElse(-1L)
        val digest = MessageDigest.getInstance("SHA-256")
        val input = response.body()
        cancel.onCancel { input.close() }
        // The request timeout covers only the wait for the first reply. If the connection then
        // goes quiet, a read would wait for ever, so a watchdog closes the stream after a stall.
        val watchdog = StallWatchdog(input, STALL)
        try {
            DigestInputStream(input, digest).use { stream ->
                Files.newOutputStream(to, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        watchdog.touch()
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
            watchdog.close()
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun exchange(request: HttpRequest): HttpResponse<InputStream> {
        exchange?.let { return it(request) }
        return try {
            client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted", e)
        }
    }

    /**
     * GET [url], following up to [MAX_REDIRECTS] redirects, each of which must be an HTTPS address; without [followRedirects]
     * a redirect comes back as it is (and the caller fails on it).
     */
    private fun send(url: String): HttpResponse<java.io.InputStream> {
        var next = URI.create(url)
        repeat(MAX_REDIRECTS + 1) {
            if (!"https".equals(next.scheme, ignoreCase = true)) throw IOException("Only https addresses are used: $next")
            val response = exchange(request(next.toString()))
            if (!followRedirects || response.statusCode() !in REDIRECTS) return response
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
        const val MAX_POST_REPLY_BYTES = 64 * 1024
        const val MAX_REDIRECTS = 6
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}

/**
 * Closes [input] when no byte has arrived for [stall], so a read that would wait for ever ends with an
 * [IOException] instead. Call [touch] after each read; [close] when finished.
 */
internal class StallWatchdog(private val input: InputStream, private val stall: Duration) : AutoCloseable {
    private val lastRead = AtomicLong(System.nanoTime())
    private val timer = Timer("ruru-update-watchdog", true)

    @Volatile
    var stalled = false
        private set

    init {
        val every = (stall.toMillis() / 4).coerceAtLeast(1)
        timer.schedule(object : TimerTask() {
            override fun run() {
                if (System.nanoTime() - lastRead.get() > stall.toNanos()) {
                    stalled = true
                    runCatching { input.close() }
                }
            }
        }, every, every)
    }

    fun touch() = lastRead.set(System.nanoTime())

    override fun close() = timer.cancel()
}

/** Reads all of [input] (at most [max] bytes) with a stall watchdog; a dead connection ends with an [IOException] saying so. */
internal fun readCapped(input: InputStream, max: Int, stall: Duration, url: String): ByteArray {
    val watchdog = StallWatchdog(input, stall)
    try {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            watchdog.touch()
            out.write(buffer, 0, n)
            if (out.size() > max) throw IOException("The reply from $url is too large")
        }
        return out.toByteArray()
    } catch (e: IOException) {
        if (watchdog.stalled) throw IOException("The connection to $url stopped answering", e)
        throw e
    } finally {
        watchdog.close()
    }
}
