package io.github.langkurst.ruru.app.eq

/** [n] bytes from the system's secure random source (Java SecureRandom; SecRandomCopyBytes on iPhone). */
expect fun secureRandomBytes(n: Int): ByteArray
