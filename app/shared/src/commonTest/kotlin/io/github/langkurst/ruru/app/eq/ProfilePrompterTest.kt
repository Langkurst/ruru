package io.github.langkurst.ruru.app.eq

import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.dsp.EqLinks
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.EqSafety
import io.github.langkurst.ruru.dsp.FilterType
import io.github.langkurst.ruru.dsp.ParametricBand
import io.github.langkurst.ruru.link.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Every way a profile arrives (a file, a code, a link, shared text, a drop, the library) ends at one card that shows the curve made
 * safe, and nothing is applied until Add. And whichever way it is added, the sound that plays stays at or under 0 dB.
 */
class ProfilePrompterTest {
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() = scope.cancel()

    private val loud = EqProfile(
        "Loud", "0.3.5", "Sony", "WH-1000XM5",
        EqProfileCurve.Parametric(0.0, listOf(ParametricBand(80.0, 9.0, 0.7, FilterType.LOW_SHELF), ParametricBand(3000.0, 11.0, 1.4, FilterType.PEAK))),
    )

    private fun ready(p: ProfilePrompter): ProfilePrompt.Ready = assertIs<ProfilePrompt.Ready>(p.state.value)

    @Test
    fun `a code shows the safe curve and says it was adjusted`() {
        val p = ProfilePrompter()
        assertNull(p.state.value)
        p.proposeText(loud.toCode())
        val r = ready(p)
        assertTrue(r.safe.adjusted)
        assertTrue(r.safe.preampLowered)
        assertTrue(EqSafety.peakDb(r.safe.bands, r.safe.preampDb) <= 0.0)
        assertEquals("Loud", r.original.name)
        p.dismiss()
        assertNull(p.state.value)
    }

    @Test
    fun `a profile kept after hearing it needs no card, takes its row's name and counts as added`() {
        val p = ProfilePrompter()
        val kept = p.kept(loud.toCode(), "Loud and clear")
        assertEquals("Loud and clear", kept?.name)
        assertEquals(loud.curve, kept?.curve)
        assertNull(p.state.value, "it was heard and drawn already, so no second question")
        assertEquals(1, p.added.value)
        assertNull(p.kept("not a code", "Nothing"))
        assertEquals(1, p.added.value, "what cannot be read adds nothing")
        p.keptOnHeadphones()
        assertEquals(2, p.added.value)
    }

    @Test
    fun `a file by name keeps its name as the source`() {
        val p = ProfilePrompter()
        p.proposeText(loud.toFileText(), "Warm.ruru-eq")
        assertEquals("Warm.ruru-eq", ready(p).source)
    }

    @Test
    fun `an AutoEq file is read, and a gain over 12 dB is reported`() {
        val p = ProfilePrompter()
        p.proposeText("Preamp: -4.0 dB\nFilter 1: ON PK Fc 100 Hz Gain 14.0 dB Q 1.00\n", "Cans ParametricEQ.txt")
        val r = ready(p)
        assertEquals("Cans", r.original.name)
        assertTrue(r.safe.gainsLimited)
        assertTrue(r.safe.bands.all { it.gainDb <= 12.0 })
        assertTrue(EqSafety.peakDb(r.safe.bands, r.safe.preampDb) <= 0.0)
    }

    @Test
    fun `what cannot be read gives one plain sentence and keeps nothing`() {
        val p = ProfilePrompter()
        for (bad in listOf("hello", "{\"format\":\"nope\"}", "RURU-EQ1:%%%", "RURU-EQ2:AAAA", "RURU-EQ1:" + "A".repeat(40_000))) {
            p.dismiss()
            p.proposeText(bad)
            assertIs<ProfilePrompt.Unreadable>(p.state.value, bad.take(30))
        }
        p.proposeText("RURU-EQ2:AAAA")
        assertEquals(Words("eq_profile_newer"), assertIs<ProfilePrompt.Unreadable>(p.state.value).words)
        p.proposeText("   ")
        assertIs<ProfilePrompt.Unreadable>(p.state.value)
    }

    @Test
    fun `a link is taken only in its exact form`() {
        val p = ProfilePrompter()
        assertFalse(p.proposeLink("ruru://eq/export?code=${loud.toCode()}"))
        assertFalse(p.proposeLink("https://ruru-app.pages.dev/eq?code=${loud.toCode()}"))
        assertFalse(p.proposeLink("ruru://eq/import?code=${loud.toCode()}&evil=1"))
        assertFalse(p.proposeLink(null))
        assertNull(p.state.value, "a link that is not ours puts nothing on the screen")
        assertTrue(p.proposeLink(EqLinks.importLink(loud.toCode())))
        assertEquals("Loud", ready(p).original.name)
    }

    @Test
    fun `text shared from another app gives the code in it`() {
        val p = ProfilePrompter()
        assertFalse(p.proposeShared("see you at 5"))
        assertNull(p.state.value)
        assertTrue(p.proposeShared("Try this one: ${loud.toCode()} it is great"))
        assertEquals("Loud", ready(p).original.name)
    }

    @Test
    fun `the newest profile replaces the one on the card`() {
        val p = ProfilePrompter()
        p.proposeText(loud.toCode())
        val first = ready(p).id
        p.propose(loud.copy(name = "Second"), "the library")
        val r = ready(p)
        assertNotEquals(first, r.id)
        assertEquals("Second", r.original.name)
        assertEquals("the library", r.source)
    }

    @Test
    fun `a library row is added under its own title, and a long one keeps the model`() {
        val p = ProfilePrompter()
        val bose = loud.copy(maker = "Bose", model = "QuietComfort Ultra Headphones").toCode()
        p.proposeText(bose, source = "AutoEq, measured by Someone", title = "Neutral sound for Bose QuietComfort Ultra")
        assertEquals("Neutral sound for QuietComfort Ultra", ready(p).original.name)
        assertEquals("Neutral sound for QuietComfort Ultra", ready(p).safe.profile.name)
        p.proposeText(bose, title = "Neutral sound for Bose QuietComfort 45 and SE")
        assertEquals("Neutral sound for QuietComfort 45 and SE", ready(p).original.name)
        // Still too long, or nothing to say whose they are: whole words only.
        assertEquals("One two three four five six seven eight", p.nameFrom("One two three four five six seven eight nine ten"))
        assertEquals("Neutral sound for Bose QuietComfort", p.nameFrom("Neutral sound for Bose QuietComfort Ultra"))
        p.proposeText(loud.toCode(), source = "Shared by Sam", title = "  Warm   evening ")
        assertEquals("Warm evening", ready(p).original.name)
        // Without a title (a pasted code, a file) the profile keeps the name it came with.
        p.proposeText(loud.toCode())
        assertEquals(loud.name, ready(p).original.name)
    }

    @Test
    fun `nothing changes in the equaliser until Add, and then it is safe whichever way it came`() {
        val eq = ProEqModel(MemorySettingsStore(), scope, FakeEqBackend(), demoBackend = { FakeEqBackend() }, debounceMs = 0, saveMs = 0)
        val before = eq.ui.value.eq
        val p = ProfilePrompter()
        p.proposeText(loud.toCode())
        p.proposeText("Preamp: 0.0 dB\nFilter 1: ON PK Fc 100 Hz Gain 14.0 dB Q 1.00\n", "Cans.txt")
        assertEquals(before, eq.ui.value.eq, "the card changes nothing by itself")
        assertTrue(eq.ui.value.presets.saved.isEmpty())
        // Add on the card: the profile the card showed.
        eq.addProfile(ready(p).safe.profile)
        fun peak() = EqSafety.peakDb(eq.ui.value.eq.activeBands(), eq.ui.value.eq.preampDb)
        assertTrue(peak() <= 0.0, "peak ${peak()}")
        assertEquals(1, eq.ui.value.presets.saved.size)
        // The direct paths the model still has (a pasted code, an AutoEq file) are made safe as well.
        eq.importProfile(loud.toCode())
        assertTrue(peak() <= 0.0, "peak ${peak()}")
        eq.importAutoEq("Hot ParametricEQ.txt", "Preamp: 0.0 dB\nFilter 1: ON PK Fc 1000 Hz Gain 12.0 dB Q 1.00\nFilter 2: ON PK Fc 1200 Hz Gain 12.0 dB Q 1.00\n")
        assertTrue(peak() <= 0.0, "peak ${peak()}")
        assertEquals(3, eq.ui.value.presets.saved.size)
        eq.close()
    }
}
