package io.github.langkurst.ruru.app.update

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Signs the way `ssh-keygen -Y sign` does, with a key made for one test and forgotten after it. */
internal class TestSigner {
    private val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val keyBlob = blob { text("ssh-ed25519"); field(pair.public.encoded.takeLast(32).toByteArray()) }

    val publicLine: String = "ssh-ed25519 ${Base64.getEncoder().encodeToString(keyBlob)} test"

    fun sign(data: ByteArray, namespace: String = UpdateSignature.NAMESPACE, extra: ByteArray = ByteArray(0)): String {
        val digest = MessageDigest.getInstance("SHA-512").digest(data)
        val message = blob { write("SSHSIG".toByteArray()); text(namespace); text(""); text("sha512"); field(digest) }
        val proof = Signature.getInstance("Ed25519").run { initSign(pair.private); update(message); sign() }
        val whole = blob {
            write("SSHSIG".toByteArray()); writeInt(1); field(keyBlob); text(namespace); text(""); text("sha512")
            field(blob { text("ssh-ed25519"); field(proof) }); write(extra)
        }
        return "-----BEGIN SSH SIGNATURE-----\n${Base64.getMimeEncoder(70, "\n".toByteArray()).encodeToString(whole)}\n-----END SSH SIGNATURE-----\n"
    }

    private fun blob(build: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { DataOutputStream(it).build() }.toByteArray()

    private fun DataOutputStream.field(bytes: ByteArray) { writeInt(bytes.size); write(bytes) }
    private fun DataOutputStream.text(value: String) = field(value.toByteArray())
}

class UpdateSignatureTest {
    private val sums = "${"0".repeat(64)}  Ruru-0.2.1-setup.exe\n".toByteArray()

    // Made by OpenSSH 9.6 itself: ssh-keygen -Y sign -n ruru-update -f <a throwaway key> SHA256SUMS.txt
    private val opensshKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHMEjoCSPXFkgqcMo7kCNFAq2xsUMLzgRuyhGFA6zViU test"
    private val opensshSignature = """
        -----BEGIN SSH SIGNATURE-----
        U1NIU0lHAAAAAQAAADMAAAALc3NoLWVkMjU1MTkAAAAgcwSOgJI9cWSCpwyjuQI0UCrbGx
        QwvOBG7KEYUDrNWJQAAAALcnVydS11cGRhdGUAAAAAAAAABnNoYTUxMgAAAFMAAAALc3No
        LWVkMjU1MTkAAABAooSpxIcsJ97B33a5oEWzbqABHWg3OyE3nuD6tGQiSPR4s5ld/cOF7q
        d/+CQ1BhBKUuztMJBlMBHxRRnEI6d0Cg==
        -----END SSH SIGNATURE-----
    """.trimIndent() + "\n"

    @Test
    fun `a signature made by OpenSSH itself is accepted, with either kind of line ending`() {
        assertTrue(UpdateSignature.isValid(sums, opensshSignature, listOf(opensshKey)))
        assertTrue(UpdateSignature.isValid(sums, opensshSignature.replace("\n", "\r\n"), listOf(opensshKey)))
        assertTrue(UpdateSignature.isValid(sums, opensshSignature, listOf(TestSigner().publicLine, opensshKey)), "the spare key counts too")
    }

    @Test
    fun `one changed letter in the list breaks the signature`() {
        val changed = sums.copyOf().also { it[0] = '1'.code.toByte() }
        assertFalse(UpdateSignature.isValid(changed, opensshSignature, listOf(opensshKey)))
        assertFalse(UpdateSignature.isValid(sums + '\n'.code.toByte(), opensshSignature, listOf(opensshKey)))
    }

    @Test
    fun `a good signature by a key Ruru doesn't know is refused, and so is any signature when it knows none`() {
        assertFalse(UpdateSignature.isValid(sums, opensshSignature, listOf(TestSigner().publicLine)))
        assertFalse(UpdateSignature.isValid(sums, opensshSignature, emptyList()))
    }

    @Test
    fun `a signature made for something else is refused`() {
        val signer = TestSigner()
        assertTrue(UpdateSignature.isValid(sums, signer.sign(sums), listOf(signer.publicLine)))
        for (other in listOf("file", "git", "", "ruru-update2")) {
            assertFalse(UpdateSignature.isValid(sums, signer.sign(sums, namespace = other), listOf(signer.publicLine)), other)
        }
    }

    @Test
    fun `a damaged, cut short or padded signature is refused and never crashes`() {
        val signer = TestSigner()
        val keys = listOf(signer.publicLine)
        val good = signer.sign(sums)
        assertFalse(UpdateSignature.isValid(sums, signer.sign(sums, extra = byteArrayOf(0)), keys), "bytes after the end")
        for (bad in listOf("", "hello", "<html>404</html>", good.replace("BEGIN SSH", "BEGIN PGP"), good.replace("U1NI", "!!!!"))) {
            assertFalse(UpdateSignature.isValid(sums, bad, keys), bad.take(30))
        }
        val begin = "-----BEGIN SSH SIGNATURE-----"
        val end = "-----END SSH SIGNATURE-----"
        val raw = Base64.getMimeDecoder().decode(good.trim().removePrefix(begin).removeSuffix(end))
        fun wrap(bytes: ByteArray) = "$begin\n${Base64.getEncoder().encodeToString(bytes)}\n$end"
        assertTrue(UpdateSignature.isValid(sums, wrap(raw), keys))
        for (n in raw.indices) assertFalse(UpdateSignature.isValid(sums, wrap(raw.copyOf(n)), keys), "cut to $n bytes")
        for (n in raw.indices) {
            val flipped = raw.copyOf().also { it[n] = (it[n].toInt() xor 0x80).toByte() }
            assertFalse(UpdateSignature.isValid(sums, wrap(flipped), keys), "byte $n changed")
        }
    }

    @Test
    fun `every key built into Ruru can be read, and none is there twice`() {
        val keys = UpdateKeys.TRUSTED.map { assertNotNull(UpdateSignature.rawKey(it), "Not an Ed25519 public key: $it").toList() }
        assertEquals(keys.size, keys.toSet().size)
    }
}
