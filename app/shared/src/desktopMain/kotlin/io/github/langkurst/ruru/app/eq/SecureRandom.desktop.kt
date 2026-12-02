package io.github.langkurst.ruru.app.eq

import java.security.SecureRandom

private val secure = SecureRandom()

actual fun secureRandomBytes(n: Int): ByteArray = ByteArray(n).also { secure.nextBytes(it) }
