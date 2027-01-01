package io.github.langkurst.ruru.app.update

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * The public halves of the keys that may sign a Ruru release. The private halves are kept off GitHub and off every
 * server, so somebody who takes over the GitHub account still can't make an update that Ruru will install.
 *
 * There are two: the one in use, and a spare for the day the first is lost. `packaging/signing/ruru-signing.ps1` makes
 * both and prints the lines to put here. A key can only be added or dropped by an update signed with one that is already
 * here. While the list is empty Ruru refuses every update, and the build refuses to make a release.
 */
object UpdateKeys {
    val TRUSTED: List<String> = listOf(
        // One "ssh-ed25519 AAAA..." line per key, in quotes. The release build counts them.
    )
}

/**
 * Checks the signature on a release's SHA256SUMS.txt. The format is OpenSSH's own (`ssh-keygen -Y sign`, described in
 * OpenSSH's PROTOCOL.sshsig), so Ruru has no signing format of its own and anybody can check a release by hand.
 *
 * The version needs no separate check: the updater asks the signed list for a file whose name holds the version, so an old
 * list handed out under a newer version number has no such line.
 */
object UpdateSignature {
    /** Goes into every signature, so something signed with the same key for another purpose is never taken for a release. */
    const val NAMESPACE = "ruru-update"

    private const val BEGIN = "-----BEGIN SSH SIGNATURE-----"
    private const val END = "-----END SSH SIGNATURE-----"
    private const val KEY_TYPE = "ssh-ed25519"
    private val MAGIC = "SSHSIG".toByteArray(Charsets.US_ASCII)

    /** What comes before the 32 bytes of an Ed25519 public key in the form Java reads (RFC 8410). */
    private val X509_PREFIX = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)

    /**
     * True only when [armored] is a signature of [signed] by one of [trusted] (lines as in an OpenSSH `.pub` file). Anything
     * unreadable is false. A runtime without Ed25519 throws, which the updater reports as a failed update.
     */
    fun isValid(signed: ByteArray, armored: String, trusted: List<String>): Boolean {
        val keys = trusted.mapNotNull { rawKey(it) }
        return try {
            val text = armored.trim()
            if (!text.startsWith(BEGIN) || !text.endsWith(END)) return false
            val blob = Reader(Base64.getDecoder().decode(text.removePrefix(BEGIN).removeSuffix(END).filterNot { it.isWhitespace() }))
            if (!blob.bytes(MAGIC.size).contentEquals(MAGIC) || blob.int() != 1) return false
            val signer = keyBytes(blob.field()) ?: return false
            if (keys.none { it.contentEquals(signer) }) return false
            val namespace = blob.field()
            val reserved = blob.field()
            val hashName = blob.field()
            val signature = Reader(blob.field())
            if (!blob.atEnd || namespace.decodeToString() != NAMESPACE) return false
            val hash = when (hashName.decodeToString()) {
                "sha512" -> "SHA-512"
                "sha256" -> "SHA-256"
                else -> return false
            }
            if (signature.field().decodeToString() != KEY_TYPE) return false
            val proof = signature.field()
            if (!signature.atEnd || proof.size != 64) return false

            val message = MAGIC + field(namespace) + field(reserved) + field(hashName) + field(MessageDigest.getInstance(hash).digest(signed))
            val check = Signature.getInstance("Ed25519")
            check.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(X509_PREFIX + signer)))
            check.update(message)
            check.verify(proof)
        } catch (_: IllegalArgumentException) {
            false // not base64, or a length that runs past the end
        } catch (e: NoSuchAlgorithmException) {
            throw e
        } catch (_: GeneralSecurityException) {
            false
        }
    }

    /** The 32 bytes in an OpenSSH public key line, or null when the line isn't an Ed25519 key. */
    fun rawKey(line: String): ByteArray? {
        val parts = line.trim().split(' ')
        if (parts.size < 2 || parts[0] != KEY_TYPE) return null
        return try {
            keyBytes(Base64.getDecoder().decode(parts[1]))
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun keyBytes(blob: ByteArray): ByteArray? {
        val r = Reader(blob)
        if (r.field().decodeToString() != KEY_TYPE) return null
        return r.field().takeIf { it.size == 32 && r.atEnd }
    }

    private fun field(bytes: ByteArray): ByteArray = ByteBuffer.allocate(4 + bytes.size).putInt(bytes.size).put(bytes).array()

    /** Reads SSH's "length, then that many bytes" fields. Throws [IllegalArgumentException] rather than read past the end. */
    private class Reader(private val data: ByteArray) {
        private var at = 0
        val atEnd get() = at == data.size

        fun bytes(n: Int): ByteArray {
            require(n >= 0 && n <= data.size - at) { "The signature is cut short" }
            return data.copyOfRange(at, at + n).also { at += n }
        }

        fun int(): Int = ByteBuffer.wrap(bytes(4)).int
        fun field(): ByteArray = bytes(int())
    }
}
