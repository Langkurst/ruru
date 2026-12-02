package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.dsp.EqLinks
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a launch, a second launch, a macOS open event or a drop hands Ruru, and that only a profile file or an exact link gets through. */
class OpenedProfilesTest {
    private val dir = Files.createTempDirectory("ruru-opened").toFile()
    private val profile = EqProfile("Warm", "0.3.5", "Sony", "WH-1000XM5", EqProfileCurve.Parametric(-3.0, listOf(ParametricBand(100.0, 3.0, 0.7, FilterType.LOW_SHELF))))

    private fun file(name: String, text: String): File = File(dir, name).also { it.writeText(text) }

    @Test
    fun `a profile file and an exact link are taken and everything else is left alone`() {
        val good = file("Warm.ruru-eq", profile.toFileText())
        val p = ProfilePrompter()
        assertEquals(1, OpenedProfiles.handle(listOf(good.path), p))
        val r = assertIs<ProfilePrompt.Ready>(p.state.value)
        assertEquals("Warm", r.original.name)
        assertEquals("Warm.ruru-eq", r.source)

        val q = ProfilePrompter()
        assertEquals(1, OpenedProfiles.handle(listOf(EqLinks.importLink(profile.toCode())), q))
        assertIs<ProfilePrompt.Ready>(q.state.value)
    }

    @Test
    fun `switches, other files, a hostile link and a missing file do nothing`() {
        val photo = file("photo.png", "not a profile")
        val program = file("run.exe", "MZ")
        val big = file("big.ruru-eq", "x".repeat((DropRules.MAX_FILE_BYTES + 1).toInt()))
        val p = ProfilePrompter()
        val taken = OpenedProfiles.handle(
            listOf(
                "--hidden", "--demo", "", "  ", photo.path, program.path, big.path, File(dir, "missing.ruru-eq").path,
                "ruru://eq/import?code=${profile.toCode()}&x=1", "ruru://settings/x", "ruru:", "https://example.com/a.ruru-eq", "javascript:alert(1)",
                "..\\..\\Windows\\win.ini", "C:\\Windows\\System32\\drivers\\etc\\hosts",
            ),
            p,
        )
        assertEquals(0, taken)
        assertNull(p.state.value, "nothing was put on the screen")
    }

    @Test
    fun `a text file that is not a profile gets the one plain sentence and changes nothing`() {
        val notes = file("notes.txt", "buy milk")
        val p = ProfilePrompter()
        assertEquals(1, OpenedProfiles.handle(listOf(notes.path), p))
        assertIs<ProfilePrompt.Unreadable>(p.state.value)
    }

    @Test
    fun `an AutoEq text file opened with Ruru is read`() {
        val auto = file("Cans ParametricEQ.txt", "Preamp: -4.0 dB\nFilter 1: ON PK Fc 100 Hz Gain 3.0 dB Q 1.00\n")
        val p = ProfilePrompter()
        assertEquals(1, OpenedProfiles.handle(listOf(auto.path), p))
        assertEquals("Cans", assertIs<ProfilePrompt.Ready>(p.state.value).original.name)
    }

    @Test
    fun `dropping a file takes a profile file and shows the quiet message for the rest`() {
        val good = file("Drop.ruru-eq", profile.toFileText())
        val photo = file("photo.png", "x")
        val p = ProfilePrompter()
        val drop = WindowFileDrop(FileDropState(), p)
        assertTrue(drop.accept(files(photo, good)), "the profile file among them is taken")
        assertEquals("Warm", assertIs<ProfilePrompt.Ready>(p.state.value).original.name)
        p.dismiss()
        assertFalse(drop.accept(files(photo)), "only a photo: nothing taken")
        assertNull(p.state.value)
        assertEquals(listOf("Drop.ruru-eq", "photo.png"), drop.namesOf(files(good, photo)))
    }

    @Test
    fun `dropped text with a code or a link is taken, other text is not`() {
        val p = ProfilePrompter()
        val drop = WindowFileDrop(FileDropState(), p)
        assertTrue(drop.accept(text(EqLinks.importLink(profile.toCode()))))
        assertIs<ProfilePrompt.Ready>(p.state.value)
        p.dismiss()
        assertTrue(drop.accept(text("here you go ${profile.toCode()}")))
        p.dismiss()
        assertFalse(drop.accept(text("hello")))
        assertNull(p.state.value)
    }

    @Test
    fun `what is dragged decides the zone`() {
        assertEquals(DropHover.None, DropRules.classify(emptyList()))
        assertEquals(DropHover.Profile, DropRules.classify(listOf("a.ruru-eq")))
        assertEquals(DropHover.Profile, DropRules.classify(listOf("photo.png", "Cans ParametricEQ.txt")))
        assertEquals(DropHover.Other, DropRules.classify(listOf("photo.png", "movie.mp4")))
        assertEquals(DropHover.Other, DropRules.classify(listOf("a.ruru-eq.exe")))
        assertEquals(listOf("a.ruru-eq"), DropRules.addable(listOf("x.png", "a.ruru-eq", "b.ruru-eq")))
    }

    private fun files(vararg f: File) = object : Transferable {
        override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.javaFileListFlavor
        override fun getTransferData(flavor: DataFlavor): Any = f.toList()
    }

    private fun text(t: String) = object : Transferable {
        override fun getTransferDataFlavors() = arrayOf(DataFlavor.stringFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.stringFlavor
        override fun getTransferData(flavor: DataFlavor): Any = t
    }
}
