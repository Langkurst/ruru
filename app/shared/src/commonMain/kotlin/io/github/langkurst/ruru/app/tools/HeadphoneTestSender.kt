package io.github.langkurst.ruru.app.tools

import io.github.langkurst.ruru.app.eq.LibraryClient
import io.github.langkurst.ruru.app.eq.LibraryException
import io.github.langkurst.ruru.app.eq.LibraryTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Hands a result to the public list, or takes it off again. Both throw on any failure. */
interface TestSender {
    suspend fun send(body: String): TestAnswer
    suspend fun remove(body: String)
}

/**
 * [TestSender] over the app's one [LibraryTransport], at the project's own https address. Only [HeadphoneTest.send] and
 * [HeadphoneTest.takeBack] call it, each from its own button.
 */
class TransportTestSender(private val transport: LibraryTransport) : TestSender {
    override suspend fun send(body: String): TestAnswer = withContext(Dispatchers.Default) {
        TestWire.parseAnswer(transport.post(TestWire.TEST_URL, body, TestWire.MAX_BYTES)) ?: throw LibraryException("The answer to the test could not be read")
    }

    override suspend fun remove(body: String): Unit = withContext(Dispatchers.Default) {
        if (!LibraryClient.parseOk(transport.post(TestWire.REMOVE_URL, body, TestWire.MAX_BYTES))) throw LibraryException("The answer to taking the test back could not be read")
    }
}
