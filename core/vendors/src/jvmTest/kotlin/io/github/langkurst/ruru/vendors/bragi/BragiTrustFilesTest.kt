package io.github.langkurst.ruru.vendors.bragi

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pairing keys live in one owner-only file in the app-data folder, and nothing is left in the settings store. */
class BragiTrustFilesTest {
    private fun tempDir(): File = Files.createTempDirectory("ruru-trust").toFile().also { it.deleteOnExit() }

    private val server1 = BragiHandshake.generateIdentity().publicPoint
    private val server2 = BragiHandshake.generateIdentity().publicPoint

    @Test fun `a pairing round-trips through the file in a new folder`() {
        val dir = File(tempDir(), "Ruru/trust")
        val a = BragiTrustFiles.open(dir, null)
        val identity = a.identity().publicPoint
        a.trust(server1)
        val b = BragiTrustFiles.open(dir, null) // a new run of the app
        assertContentEquals(identity, b.identity().publicPoint)
        assertContentEquals(server1, b.trustedServer(BragiHandshake.identityKeyId(server1)))
        assertNull(b.trustedServer(BragiHandshake.identityKeyId(server2)))
        assertTrue(File(dir, BragiTrustFiles.FILE_NAME).isFile)
    }

    @Test fun `the file and its folder are owner only where the system has POSIX permissions`() {
        val dir = File(tempDir(), "trust")
        BragiTrustFiles.open(dir, null).identity()
        val file = File(dir, BragiTrustFiles.FILE_NAME)
        val posix = runCatching { Files.getPosixFilePermissions(file.toPath()) }.getOrNull() ?: return // Windows: the profile folder's ACL
        assertEquals(PosixFilePermissions.fromString("rw-------"), posix)
        assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(dir.toPath()))
    }

    @Test fun `keys an earlier build kept in the settings are moved to the file and deleted there`() {
        val settings = MapBragiKeyStorage()
        settings.put("window.width", "900") // an unrelated setting stays
        val old = StoredBragiTrustStore(settings)
        val identity = old.identity().publicPoint
        old.trust(server1)
        old.trust(server2)
        val dir = tempDir()
        val moved = BragiTrustFiles.open(dir, settings)
        assertContentEquals(identity, moved.identity().publicPoint)
        assertContentEquals(server1, moved.trustedServer(BragiHandshake.identityKeyId(server1)))
        assertContentEquals(server2, moved.trustedServer(BragiHandshake.identityKeyId(server2)))
        assertEquals(setOf("window.width"), settings.values.keys, "no key material is left in the settings store")
        // The next start finds the file and has nothing to move.
        assertContentEquals(identity, BragiTrustFiles.open(dir, settings).identity().publicPoint)
        assertEquals(setOf("window.width"), settings.values.keys)
    }

    @Test fun `with nothing to move and nothing paired no file is made and the settings are untouched`() {
        val settings = MapBragiKeyStorage()
        val dir = File(tempDir(), "none")
        BragiTrustFiles.open(dir, settings)
        assertFalse(dir.exists())
        assertTrue(settings.values.isEmpty())
    }

    @Test fun `each system has its own app-data folder`() {
        val none: (String) -> String? = { null }
        assertEquals(File("C:/Users/x/AppData/Local/Ruru/trust"), BragiTrustFiles.desktopDir("Windows 11", { if (it == "LOCALAPPDATA") "C:/Users/x/AppData/Local" else null }, "C:/Users/x"))
        assertEquals(File("/Users/x/Library/Application Support/Ruru/trust"), BragiTrustFiles.desktopDir("Mac OS X", none, "/Users/x"))
        assertEquals(File("/home/x/.local/share/ruru/trust"), BragiTrustFiles.desktopDir("Linux", none, "/home/x"))
        assertEquals(File("/data/ruru/trust"), BragiTrustFiles.desktopDir("Linux", { if (it == "XDG_DATA_HOME") "/data" else null }, "/home/x"))
        assertEquals(File("/tmp/t"), BragiTrustFiles.desktopDir("Linux", { if (it == "RURU_TRUST_DIR") "/tmp/t" else null }, "/home/x"))
    }
}
