@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.RURU_VERSION
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.NSEC_PER_SEC
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time
import platform.posix.memcpy

/** iPhone: NSURLSession, the only place on the iPhone that opens a connection. Called only after Browse or Upvote is pressed. */
actual fun systemLibraryTransport(): LibraryTransport = IosLibraryTransport

private object IosLibraryTransport : LibraryTransport {
    private const val TIMEOUT_S = 10.0
    private const val WAIT_S = 25L

    override fun get(url: String, maxBytes: Int): String = call(url, null, maxBytes)

    override fun post(url: String, json: String, maxBytes: Int): String = call(url, json, maxBytes)

    private fun call(url: String, body: String?, maxBytes: Int): String {
        // https, on the project's own address, and nothing else.
        if (!url.startsWith(LibraryClient.BASE + "/")) throw LibraryException("Only the library's own https address is used")
        val target = NSURL.URLWithString(url) ?: throw LibraryException("Not an address")
        val request = NSMutableURLRequest.requestWithURL(target)
        request.setTimeoutInterval(TIMEOUT_S)
        request.setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
        request.setValue("Ruru/$RURU_VERSION", forHTTPHeaderField = "User-Agent")
        request.setValue("application/json", forHTTPHeaderField = "Accept")
        if (body != null) {
            request.setHTTPMethod("POST")
            request.setValue("application/json", forHTTPHeaderField = "Content-Type")
            request.setHTTPBody(body.encodeToByteArray().toNSData())
        }
        // No cookies, no cache, short timeouts: the session is made for this one request and let go.
        val config = NSURLSessionConfiguration.ephemeralSessionConfiguration
        config.timeoutIntervalForRequest = TIMEOUT_S
        config.timeoutIntervalForResource = TIMEOUT_S * 2
        // Redirects are refused before they are followed (a 307/308 would send the vote body on to the new address); the
        // 3xx answer itself then fails the status check below.
        val session = NSURLSession.sessionWithConfiguration(config, delegate = NoRedirects(), delegateQueue = null)
        val done = dispatch_semaphore_create(0)
        var data: NSData? = null
        var status = -1L
        var finalHost: String? = null
        var failed = true
        val task = session.dataTaskWithRequest(request) { d, response, error ->
            data = d
            val http = response as? NSHTTPURLResponse
            status = http?.statusCode ?: -1L
            finalHost = http?.URL?.host
            failed = error != null
            dispatch_semaphore_signal(done)
        }
        task.resume()
        val timedOut = dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, WAIT_S * NSEC_PER_SEC.toLong())) != 0L
        session.finishTasksAndInvalidate()
        if (timedOut) {
            task.cancel()
            throw LibraryException("The library did not answer")
        }
        if (failed || status != 200L) throw LibraryException("HTTP $status")
        if (finalHost != LibraryClient.HOST) throw LibraryException("The answer came from somewhere else")
        val bytes = (data ?: throw LibraryException("No answer")).toByteArray()
        if (bytes.size > maxBytes) throw LibraryException("The library's answer is too large")
        return bytes.decodeToString()
    }

    /**
     * Answers every redirect with "do not follow". A class, not a private object: Kotlin/Native cannot allocate a
     * private subclass of an Objective-C class (the iPhone link step fails).
     */
    internal class NoRedirects : NSObject(), NSURLSessionTaskDelegateProtocol {
        override fun URLSession(
            session: NSURLSession,
            task: NSURLSessionTask,
            willPerformHTTPRedirection: NSHTTPURLResponse,
            newRequest: NSURLRequest,
            completionHandler: (NSURLRequest?) -> Unit,
        ) = completionHandler(null)
    }

    private fun ByteArray.toNSData(): NSData = usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }

    private fun NSData.toByteArray(): ByteArray {
        val n = length.toInt()
        val out = ByteArray(n)
        if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
        return out
    }
}
