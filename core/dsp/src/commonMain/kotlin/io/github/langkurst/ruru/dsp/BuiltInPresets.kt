package io.github.langkurst.ruru.dsp

/**
 * Presets that ship with the app. All are `isBuiltIn = true` so the repository refuses to
 * delete or overwrite them; users "save as" to make their own copy.
 *
 * Every preset's `preampDb` is derived with [Headroom.recommendedPreampDb] so that no built-in
 * can clip on its own with the limiter off. Gains are deliberately modest: headphones already
 * have a voicing and most listeners want a nudge, not a new pair.
 *
 * Every curve here was set by hand. None is worked out from someone else's measurement of
 * a headphone: a curve like that carries the measurer's terms with it, and those terms have to
 * allow every way Ruru is given out, a paid copy included. Measured profiles belong in the
 * shared library, where each source's terms are checked first (`library/seed/LICENCE-NOTES.md`).
 * The id `qc_ultra` belonged to a preset taken out for that reason; a save that still names it
 * reads as no preset and keeps its bands.
 */
object BuiltInPresets {
    const val FLAT_ID = "flat"
    const val BASS_ID = "bass"
    const val VOCAL_ID = "vocal"
    const val TREBLE_ID = "treble"
    const val PODCAST_ID = "podcast"
    const val LOUDNESS_ID = "loudness"

    val flat: EqPreset = EqPreset(
        id = FLAT_ID,
        name = "Flat",
        bands = GraphicEq.bandsFromGains(List(GraphicEq.BAND_COUNT) { 0.0 }),
        preampDb = 0.0,
        isBuiltIn = true,
        description = "No change — the headphones' own sound.",
    )

    val bassBoost: EqPreset = withHeadroom(
        EqPreset(
            id = BASS_ID,
            name = "Bass boost",
            bands = listOf(
                ParametricBand(frequencyHz = 90.0, gainDb = 5.0, q = 0.7, type = FilterType.LOW_SHELF),
                ParametricBand(frequencyHz = 60.0, gainDb = 1.5, q = 1.0),
                // Pull the upper bass back a touch so the shelf does not thicken male voices.
                ParametricBand(frequencyHz = 250.0, gainDb = -1.0, q = 1.2),
            ),
            isBuiltIn = true,
            description = "Fuller low end without muddying the mids.",
        ),
    )

    val vocalClarity: EqPreset = withHeadroom(
        EqPreset(
            id = VOCAL_ID,
            name = "Vocal clarity",
            bands = listOf(
                ParametricBand(frequencyHz = 120.0, gainDb = -2.0, q = 0.7, type = FilterType.LOW_SHELF),
                ParametricBand(frequencyHz = 300.0, gainDb = -1.5, q = 1.2),
                ParametricBand(frequencyHz = 1200.0, gainDb = 1.0, q = 1.0),
                ParametricBand(frequencyHz = 2800.0, gainDb = 2.5, q = 1.1),
                ParametricBand(frequencyHz = 5500.0, gainDb = 1.0, q = 1.5),
            ),
            isBuiltIn = true,
            description = "Lifts presence around 3 kHz and trims the mud below it.",
        ),
    )

    val trebleSparkle: EqPreset = withHeadroom(
        EqPreset(
            id = TREBLE_ID,
            name = "Treble sparkle",
            bands = listOf(
                ParametricBand(frequencyHz = 6000.0, gainDb = 2.0, q = 1.2),
                ParametricBand(frequencyHz = 9000.0, gainDb = 3.0, q = 0.7, type = FilterType.HIGH_SHELF),
                // Sidestep the 3–4 kHz region so the lift reads as "air", not "harsh".
                ParametricBand(frequencyHz = 3500.0, gainDb = -0.5, q = 1.5),
            ),
            isBuiltIn = true,
            description = "More air and detail in the top octaves.",
        ),
    )

    val podcast: EqPreset = withHeadroom(
        EqPreset(
            id = PODCAST_ID,
            name = "Podcast",
            bands = listOf(
                // Speech lives in 150 Hz–5 kHz; cut the rumble and hiss around it.
                ParametricBand(frequencyHz = 100.0, gainDb = -4.0, q = 0.7, type = FilterType.LOW_SHELF),
                ParametricBand(frequencyHz = 200.0, gainDb = -1.0, q = 1.0),
                ParametricBand(frequencyHz = 1500.0, gainDb = 1.5, q = 1.0),
                ParametricBand(frequencyHz = 3000.0, gainDb = 2.5, q = 1.2),
                ParametricBand(frequencyHz = 8000.0, gainDb = -1.5, q = 0.7, type = FilterType.HIGH_SHELF),
            ),
            isBuiltIn = true,
            description = "Intelligibility first: less rumble, clearer consonants.",
        ),
    )

    val loudness: EqPreset = withHeadroom(
        EqPreset(
            id = LOUDNESS_ID,
            name = "Loudness",
            bands = listOf(
                // Gentle smile: equal-loudness compensation for quiet listening.
                ParametricBand(frequencyHz = 100.0, gainDb = 3.5, q = 0.7, type = FilterType.LOW_SHELF),
                ParametricBand(frequencyHz = 700.0, gainDb = -1.0, q = 0.6),
                ParametricBand(frequencyHz = 8000.0, gainDb = 2.5, q = 0.7, type = FilterType.HIGH_SHELF),
            ),
            isBuiltIn = true,
            description = "Soft smile curve for low-volume listening.",
        ),
    )

    val all: List<EqPreset> = listOf(flat, bassBoost, vocalClarity, trebleSparkle, podcast, loudness)

    fun byId(id: String?): EqPreset? = id?.let { wanted -> all.firstOrNull { it.id == wanted } }

    private fun withHeadroom(preset: EqPreset): EqPreset =
        preset.copy(preampDb = Headroom.recommendedPreampDb(preset.bands))
}
