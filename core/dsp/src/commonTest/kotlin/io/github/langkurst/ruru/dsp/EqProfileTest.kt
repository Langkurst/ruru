package io.github.langkurst.ruru.dsp

import kotlin.io.encoding.Base64
import kotlin.io.encoding.Base64.PaddingOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class EqProfileTest {
    private val bands = listOf(
        ParametricBand(60.0, 3.5, 0.7, FilterType.LOW_SHELF),
        ParametricBand(1000.0, -2.5, 1.41, FilterType.PEAK),
        ParametricBand(3150.5, 1.2, 2.35, FilterType.PEAK, enabled = false),
        ParametricBand(10000.0, 4.0, 0.71, FilterType.HIGH_SHELF),
    )
    private val profile = EqProfile(
        name = "Warm and clear",
        appVersion = "0.3.0",
        maker = "Sony",
        model = "WH-1000XM5",
        curve = EqProfileCurve.Parametric(-5.5, bands),
    )

    private fun parsed(text: String): EqProfile {
        val r = EqProfileCodec.parse(text)
        assertIs<EqProfileParse.Ok>(r, "expected ok but got $r for $text")
        return r.profile
    }

    private fun refused(text: String): EqProfileError {
        val r = EqProfileCodec.parse(text)
        assertIs<EqProfileParse.Refused>(r, "expected refusal for $text")
        return r.error
    }

    private fun json(body: String) = """{"format":"ruru-eq","version":1,$body}"""

    // ---------------------------------------------------------------- round trips

    @Test
    fun fileRoundTripIsExact() {
        assertEquals(profile, parsed(profile.toFileText()))
    }

    @Test
    fun codeRoundTripIsExact() {
        val code = profile.toCode()
        assertTrue(code.startsWith("RURU-EQ1:"))
        assertEquals(profile, parsed(code))
    }

    @Test
    fun fileAndCodeAreTheSameJson() {
        val body = profile.toCode().removePrefix("RURU-EQ1:")
        val decoded = Base64.UrlSafe.withPadding(PaddingOption.ABSENT).decode(body).decodeToString()
        assertEquals(profile.toJson(), decoded)
        assertEquals(parsed(profile.toFileText()), parsed(profile.toCode()))
    }

    @Test
    fun deviceProfileRoundTrips() {
        val p = EqProfile("Bass up", "0.3.0", "Bose", "QuietComfort Ultra", EqProfileCurve.Device(4, -1, 0))
        assertEquals(p, parsed(p.toFileText()))
        assertEquals(p, parsed(p.toCode()))
    }

    @Test
    fun aProfileWithNoNameOrHeadphonesRoundTrips() {
        val p = EqProfile(null, null, null, null, EqProfileCurve.Parametric(0.0, emptyList()))
        assertEquals(p, parsed(p.toCode()))
        assertEquals(p, parsed(p.toFileText()))
        assertEquals(null, p.madeOn)
    }

    @Test
    fun fromStateRoundTripsAnyState() {
        val state = ProEqState(mode = ProEqMode.PARAMETRIC, bands = bands, preampDb = -4.0, autoPreamp = false)
        val p = EqProfile.fromState(state, state.effectivePreampDb(), "Mine", "0.3.0", "Bose", "QC Ultra")
        assertEquals(p, parsed(p.toCode()))
        // the file carries the sound: applying it gives the same bands and preamp back
        val back = EqProfiles.applyTo(parsed(p.toFileText()), ProEqState())
        assertEquals(ProEq.quantise(bands[1]), back.bands[1])
        assertEquals(state.effectivePreampDb(), back.preampDb, 0.05)
        assertEquals(ProEqMode.PARAMETRIC, back.mode)
    }

    @Test
    fun aGraphicProfileOpensOnTheSliders() {
        val gains = listOf(4.0, 3.5, 2.0, 0.0, -1.5, 0.0, 1.0, 2.5, 3.0, 1.5)
        val state = ProEqState(mode = ProEqMode.GRAPHIC10, graphicGainsDb = gains, autoPreamp = false, preampDb = -3.0)
        val p = EqProfile.fromState(state, -3.0, "Sliders", "0.3.0", null, null)
        val back = EqProfiles.applyTo(parsed(p.toCode()), ProEqState(mode = ProEqMode.PARAMETRIC))
        assertEquals(ProEqMode.GRAPHIC10, back.mode)
        assertEquals(gains, back.graphicGainsDb)
        assertEquals(-3.0, back.preampDb)
    }

    @Test
    fun codeIsCompactAndUrlSafe() {
        val code = profile.toCode()
        assertTrue(code.length < 520, "code is ${code.length} characters")
        assertTrue(code.removePrefix("RURU-EQ1:").all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertFalse(code.contains('\n'))
    }

    @Test
    fun aCodeReadsTheSameWhateverTheSystem() {
        // A code written on one system is plain ASCII over UTF-8 JSON: this literal is what Windows writes for the profile below,
        // and every other system must read it to the very same curve.
        val literal = "RURU-EQ1:" + Base64.UrlSafe.withPadding(PaddingOption.ABSENT).encode(
            """{"format":"ruru-eq","version":1,"name":"Café","app":"0.3.0","maker":"Sony","model":"WH-1000XM5","preamp":-2.5,"bands":[{"type":"peak","freq":1000,"gain":2.5,"q":1.41}]}""".encodeToByteArray(),
        )
        val p = parsed(literal)
        assertEquals("Café", p.name)
        assertEquals("Sony WH-1000XM5", p.madeOn)
        assertEquals(EqProfileCurve.Parametric(-2.5, listOf(ParametricBand(1000.0, 2.5, 1.41, FilterType.PEAK))), p.curve)
        assertEquals(p, parsed(p.toCode()))
    }

    @Test
    fun aCodeCopiedOverSeveralLinesStillReads() {
        val code = profile.toCode()
        val wrapped = "  " + code.chunked(40).joinToString("\r\n") + "  \n"
        assertEquals(profile, parsed(wrapped))
    }

    @Test
    fun paddedBase64IsAccepted() {
        val body = Base64.UrlSafe.withPadding(PaddingOption.PRESENT).encode(profile.toJson().encodeToByteArray())
        assertEquals(profile, parsed("RURU-EQ1:$body"))
    }

    // ---------------------------------------------------------------- refusals

    @Test
    fun notAProfileIsRefused() {
        for (t in listOf("", "   ", "hello", "Preamp: -3 dB", "[1,2]", "{}", """{"format":"other","version":1}""", "null", "RURU", "RURU-EQ:abc", "RURU-EQ1")) {
            assertIs<EqProfileParse.Refused>(EqProfileCodec.parse(t), "should refuse: $t")
        }
    }

    @Test
    fun unknownVersionIsRefused() {
        assertEquals(EqProfileError.NEWER_VERSION, refused("""{"format":"ruru-eq","version":2,"preamp":0,"bands":[]}"""))
        assertEquals(EqProfileError.NEWER_VERSION, refused("RURU-EQ2:" + profile.toCode().removePrefix("RURU-EQ1:")))
        assertEquals(EqProfileError.DAMAGED, refused("""{"format":"ruru-eq","version":0,"bands":[]}"""))
        assertEquals(EqProfileError.DAMAGED, refused("""{"format":"ruru-eq","bands":[]}"""))
        assertEquals(EqProfileError.DAMAGED, refused("""{"format":"ruru-eq","version":"1","bands":[]}"""))
        assertEquals(EqProfileError.DAMAGED, refused("""{"format":"ruru-eq","version":1.5,"bands":[]}"""))
    }

    @Test
    fun tooManyBandsIsRefused() {
        val band = """{"type":"peak","freq":1000,"gain":1,"q":1}"""
        val ok = List(ProEq.MAX_BANDS) { band }.joinToString(",")
        assertIs<EqProfileParse.Ok>(EqProfileCodec.parse(json("\"bands\":[$ok]")))
        val tooMany = List(ProEq.MAX_BANDS + 1) { band }.joinToString(",")
        assertEquals(EqProfileError.TOO_MANY_BANDS, refused(json("\"bands\":[$tooMany]")))
    }

    @Test
    fun outOfRangeValuesAreRefused() {
        fun band(freq: Any = 1000, gain: Any = 1, q: Any = 1) = """{"type":"peak","freq":$freq,"gain":$gain,"q":$q}"""
        for (b in listOf(band(freq = 19.9), band(freq = 20001), band(gain = 12.1), band(gain = -12.1), band(q = 0.09), band(q = 10.1), band(freq = -5))) {
            assertEquals(EqProfileError.OUT_OF_RANGE, refused(json("\"bands\":[$b]")), b)
        }
        assertEquals(EqProfileError.OUT_OF_RANGE, refused(json("\"preamp\":0.1,\"bands\":[]")))
        assertEquals(EqProfileError.OUT_OF_RANGE, refused(json("\"preamp\":-30.5,\"bands\":[]")))
        assertEquals(EqProfileError.OUT_OF_RANGE, refused(json("\"device\":{\"bass\":11,\"mid\":0,\"treble\":0}")))
        assertEquals(EqProfileError.OUT_OF_RANGE, refused(json("\"device\":{\"bass\":0,\"mid\":-11,\"treble\":0}")))
        assertEquals(EqProfileError.OUT_OF_RANGE, refused(json("\"device\":{\"bass\":1.5,\"mid\":0,\"treble\":0}")))
        // the limits themselves are fine
        assertIs<EqProfileParse.Ok>(EqProfileCodec.parse(json("\"preamp\":-30,\"bands\":[${band(freq = 20, gain = -12, q = 0.1)},${band(freq = 20000, gain = 12, q = 10)}]")))
        assertIs<EqProfileParse.Ok>(EqProfileCodec.parse(json("\"device\":{\"bass\":-10,\"mid\":0,\"treble\":10}")))
    }

    @Test
    fun wrongTypesAndMissingPartsAreRefused() {
        for (t in listOf(
            json("\"bands\":[{\"type\":\"bell\",\"freq\":1000,\"gain\":1,\"q\":1}]"),
            json("\"bands\":[{\"type\":\"peak\",\"freq\":\"1000\",\"gain\":1,\"q\":1}]"),
            json("\"bands\":[{\"type\":\"peak\",\"gain\":1,\"q\":1}]"),
            json("\"bands\":[{\"type\":\"peak\",\"freq\":1000,\"gain\":null,\"q\":1}]"),
            json("\"bands\":[{\"type\":\"peak\",\"freq\":1000,\"gain\":1,\"q\":1,\"on\":\"yes\"}]"),
            json("\"bands\":[5]"),
            json("\"bands\":\"none\""),
            json("\"preamp\":\"-3\",\"bands\":[]"),
            json("\"device\":{\"bass\":1,\"mid\":2}"),
            json("\"device\":[1,2,3]"),
            json("\"name\":5,\"bands\":[]"),
            json("\"name\":\"\",\"x\":1"), // no curve at all
            json("\"bands\":[],\"device\":{\"bass\":0,\"mid\":0,\"treble\":0}"), // two curves
        )) {
            assertIs<EqProfileParse.Refused>(EqProfileCodec.parse(t), "should refuse: $t")
        }
    }

    @Test
    fun overlongOrOddTextFieldsAreRefused() {
        assertIs<EqProfileParse.Refused>(EqProfileCodec.parse(json("\"name\":\"${"a".repeat(PresetStore.MAX_NAME_LENGTH + 1)}\",\"bands\":[]")))
        assertIs<EqProfileParse.Ok>(EqProfileCodec.parse(json("\"name\":\"${"a".repeat(PresetStore.MAX_NAME_LENGTH)}\",\"bands\":[]")))
        assertIs<EqProfileParse.Refused>(EqProfileCodec.parse(json("\"maker\":\"${"a".repeat(EqProfileCodec.MAX_MAKER_LENGTH + 1)}\",\"bands\":[]")))
        assertIs<EqProfileParse.Refused>(EqProfileCodec.parse(json("\"name\":\"a\\u0000b\",\"bands\":[]")))
    }

    @Test
    fun hugeTextIsRefusedBeforeItIsRead() {
        assertEquals(EqProfileError.TOO_BIG, refused("RURU-EQ1:" + "A".repeat(EqProfileCodec.MAX_TEXT_LENGTH)))
        assertEquals(EqProfileError.TOO_BIG, refused("{" + " ".repeat(EqProfileCodec.MAX_TEXT_LENGTH) + "x}"))
    }

    @Test
    fun brokenCodesAreRefused() {
        val good = profile.toCode()
        for (t in listOf(
            good.dropLast(7), // cut short: not valid JSON any more
            "RURU-EQ1:", "RURU-EQ1:!!!!", "RURU-EQ1:@@@@@@@@", "RURU-EQ1:" + "a".repeat(5),
            "RURU-EQ1:" + Base64.UrlSafe.withPadding(PaddingOption.ABSENT).encode(byteArrayOf(0xC3.toByte(), 0x28)), // not UTF-8
            "RURU-EQ1:" + Base64.UrlSafe.withPadding(PaddingOption.ABSENT).encode("not json".encodeToByteArray()),
            "RURU-EQ1:" + Base64.UrlSafe.withPadding(PaddingOption.ABSENT).encode("""{"format":"ruru-eq","version":1}""".encodeToByteArray()),
        )) {
            assertIs<EqProfileParse.Refused>(EqProfileCodec.parse(t), "should refuse: $t")
        }
    }

    @Test
    fun nanAndInfinityAreRefused() {
        assertIs<EqProfileParse.Refused>(EqProfileCodec.parse(json("\"preamp\":NaN,\"bands\":[]")))
        assertIs<EqProfileParse.Refused>(EqProfileCodec.parse(json("\"bands\":[{\"type\":\"peak\",\"freq\":Infinity,\"gain\":1,\"q\":1}]")))
        assertIs<EqProfileParse.Refused>(EqProfileCodec.parse(json("\"bands\":[{\"type\":\"peak\",\"freq\":1e999,\"gain\":1,\"q\":1}]")))
    }

    @Test
    fun parsingNeverThrowsOnNoise() {
        val seeds = listOf("{", "{\"", "[[[[[", "RURU-EQ1:{", "\u0000\u0001", "{\"format\":\"ruru-eq\",\"version\":1,\"bands\":[{", "RURU-EQ99999999999:AAAA")
        for (s in seeds) EqProfileCodec.parse(s)
        var x = 12345
        repeat(300) {
            val chars = CharArray(1 + (x % 60)) { i -> x = (x * 1103515245 + 12345) and 0x7fffffff; "{}[]\":,.-0123456789abcdefRURUEQ=_ ".let { s -> s[(x + i) % s.length] } }
            EqProfileCodec.parse(String(chars))
        }
    }

    // ---------------------------------------------------------------- applying

    @Test
    fun missingOptionalPartsGetDefaults() {
        val p = parsed(json("\"bands\":[{\"type\":\"low_shelf\",\"freq\":100,\"gain\":2}]"))
        assertEquals(EqProfileCurve.Parametric(0.0, listOf(ParametricBand(100.0, 2.0, ProEq.GRAPHIC_Q, FilterType.LOW_SHELF))), p.curve)
        assertEquals(null, p.name)
    }

    @Test
    fun unknownExtraKeysAreIgnored() {
        val p = parsed(json("\"future\":{\"a\":1},\"bands\":[]"))
        assertEquals(EqProfileCurve.Parametric(0.0, emptyList()), p.curve)
    }

    @Test
    fun deviceProfileBecomesThreeBandsAndBack() {
        val p = EqProfile("x", null, null, null, EqProfileCurve.Device(5, -3, 2))
        val bands = p.bands()
        assertEquals(3, bands.size)
        assertEquals(5.0, bands[0].gainDb)
        assertEquals(FilterType.LOW_SHELF, bands[0].type)
        assertEquals(Triple(5, -3, 2), p.deviceValues())
        // a Pro EQ curve built from those three bands reads back as the same three values, and so does any other
        for (own in listOf(Triple(5, -3, 2), Triple(3, 0, 0), Triple(1, 0, 0), Triple(-10, 10, -10), Triple(0, 0, -4))) {
            val curve = EqProfileCurve.Parametric(0.0, EqProfiles.deviceBands(own.first, own.second, own.third))
            assertEquals(own, EqProfile("y", null, null, null, curve).deviceValues())
        }
    }

    /** A gentle low shelf below the headphones' own bass control must not come out as next to nothing. */
    @Test
    fun aGentleBassLiftIsStillHeardOnTheHeadphonesOwnControls() {
        val gentle = EqProfileCurve.Parametric(-3.6, listOf(ParametricBand(100.0, 3.5, 0.7, FilterType.LOW_SHELF)))
        val (bass, mid, treble) = EqProfile("Gentle bass boost", null, null, null, gentle).deviceValues()
        assertTrue(bass in 2..4, "bass $bass")
        assertTrue(mid in -1..0 && treble == 0, "mid $mid, treble $treble")
    }

    @Test
    fun deviceEstimateStaysInRange() {
        val loud = EqProfileCurve.Parametric(0.0, List(5) { ParametricBand(100.0 * (it + 1), 12.0, 0.2) })
        val (b, m, t) = EqProfile("x", null, null, null, loud).deviceValues()
        for (v in listOf(b, m, t)) assertTrue(v in -10..10)
        assertEquals(Triple(0, 0, 0), EqProfile("flat", null, null, null, EqProfileCurve.Parametric(0.0, emptyList())).deviceValues())
    }

    @Test
    fun applyingKeepsTheSwitchAndLimiter() {
        val cur = ProEqState(enabled = true, limiterEnabled = false, activePresetId = "bass")
        val out = EqProfiles.applyTo(profile, cur)
        assertTrue(out.enabled)
        assertFalse(out.limiterEnabled)
        assertEquals(null, out.activePresetId)
        assertFalse(out.autoPreamp)
        assertEquals(-5.5, out.preampDb)
        assertEquals(4, out.bands.size)
        assertFalse(out.bands[2].enabled)
    }

    @Test
    fun importingAsAPresetKeepsTheHeadphonesItWasMadeOn() {
        val (store, preset) = PresetStore().importProfile(profile)
        assertEquals("Warm and clear", preset.name)
        assertEquals("Sony WH-1000XM5", preset.madeOn)
        assertEquals(1, store.saved.size)
        assertEquals("Sony WH-1000XM5", PresetStore.decode(store.encode()).saved.single().madeOn)
        val unnamed = PresetStore().importProfile(profile.copy(name = null)).second
        assertEquals(PresetStore.DEFAULT_NAME, unnamed.name)
    }

    @Test
    fun savedPresetsKeepWorkingFromAnOlderSave() {
        val old = """{"saved":[{"id":"user-1","name":"Old","mode":"PARAMETRIC","bands":[],"preampDb":0.0,"autoPreamp":false,"isBuiltIn":false}],"perHeadset":{}}"""
        val store = PresetStore.decode(old)
        assertEquals("Old", store.saved.single().name)
        assertEquals(null, store.saved.single().madeOn)
    }

    @Test
    fun saveNewRecordsTheHeadphones() {
        val (_, p) = PresetStore().saveNew("Mine", ProEqState(), "Bose", "QuietComfort Ultra Headphones")
        assertEquals("Bose QuietComfort Ultra Headphones", p.madeOn)
        assertEquals("JBL Tune 770NC", EqProfile.madeOnText("JBL", "JBL Tune 770NC"))
        // The library's general profiles were made on no headphones in particular.
        assertEquals(null, EqProfile.madeOnText("Any", "All headphones"))
        assertEquals("Any Model", EqProfile.madeOnText("Any", "Model"))
        assertNotEquals(null, p.maker)
    }

    @Test
    fun `only plain JSON numbers and words are read, as on the website (finding D1)`() {
        val band = """"bands":[{"type":"peak","freq":1000,"gain":GAIN,"q":1}]"""
        assertEquals(-2.0, parsed(json(band.replace("GAIN", "-2"))).bands().single().gainDb)
        assertEquals(1.5, parsed(json(band.replace("GAIN", "15e-1"))).bands().single().gainDb)
        for (bad in listOf("0x10", ".5", "5.", "1_0", "5f", "5d", "+5", "05", "0x1p3", "NaN", "Infinity", "five", "'5'", "1.0e")) {
            assertEquals(EqProfileError.NOT_A_PROFILE, refused(json(band.replace("GAIN", bad))), bad)
        }
        // A bad value is refused even where it is not used: an unknown key, or a key a later duplicate replaces.
        assertEquals(EqProfileError.NOT_A_PROFILE, refused(json(""""x":0x10,""" + band.replace("GAIN", "2"))))
        assertEquals(EqProfileError.NOT_A_PROFILE, refused(json(band.replace("\"gain\":GAIN", "\"gain\":.5,\"gain\":2"))))
        // A raw control character inside a string, and nesting deeper than 32 levels.
        assertEquals(EqProfileError.NOT_A_PROFILE, refused(json(""""x":"a${1.toChar()}b",""" + band.replace("GAIN", "2"))))
        assertEquals(EqProfileError.NOT_A_PROFILE, refused(json(""""x":${"[".repeat(32)}${"]".repeat(32)},""" + band.replace("GAIN", "2"))))
        parsed(json(""""x":${"[".repeat(30)}${"]".repeat(30)},""" + band.replace("GAIN", "2")))
    }

    @Test
    fun `codes - padding must be right when present, and only ASCII digits name the version`() {
        val good = parsed(json(""""bands":[{"type":"peak","freq":1000,"gain":2,"q":1}]""")).toCode()
        val body = good.removePrefix(EqProfileCodec.CODE_PREFIX)
        val needed = (4 - body.length % 4) % 4
        assertIs<EqProfileParse.Ok>(EqProfileCodec.parse(good + "=".repeat(needed)))
        assertEquals(EqProfileError.DAMAGED, refused(good + "=".repeat(needed + 1)))
        assertEquals(EqProfileError.NOT_A_PROFILE, refused("RURU-EQ${0x661.toChar()}:$body"))
    }
}
