package io.github.langkurst.ruru.ui.dance

/** The dance for a song's genre as its music player words it ("Drum & Bass", "Hip-Hop/Rap"), or null when none of them fits it. */
internal fun danceForGenre(genre: String): String? {
    val g = " " + genre.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ") + " "
    return if (g.isBlank()) null else GENRES.firstOrNull { (words, _) -> words.any { " $it" in g } }?.second
}

/** With no genre to go by, the same song always gets the same one of the dances that suit most music. */
internal fun danceForSong(song: String): String = EVERYDAY[song.hashCode().mod(EVERYDAY.size)]

/** Every dance, in the order a press goes through them: neighbours look nothing alike. */
internal val DANCES = listOf("disco", "hardstyle", "pop", "metal", "hiphop", "house", "lofi", "dnb")

internal val EVERYDAY = listOf("disco", "pop", "house")

/** Beats a minute each kind of music is danced at. */
internal val TEMPO = mapOf("pop" to 116, "house" to 124, "disco" to 118, "hiphop" to 92, "dnb" to 174, "hardstyle" to 150, "metal" to 140, "lofi" to 78)

/** The dance after [now] in the list, for a press. */
internal fun nextDance(now: String): String = DANCES[(DANCES.indexOf(now) + 1) % DANCES.size]

// Only music one of the eight really fits: for anything else the goose listens, which suits everything. The first line that fits wins, so the narrower words
// come first, and a genre with no dance of its own is named as well, or "melodic dubstep" would be read as something else. A word matches its beginning.
private val GENRES: List<Pair<List<String>, String?>> = listOf(
    listOf("hardstyle", "hard style", "rawstyle", "hardcore techno", "gabber", "happy hardcore", "frenchcore", "jumpstyle") to "hardstyle",
    listOf("drum and bass", "drum n bass", "drum bass", "drumandbass", "dnb", "d n b", "d b ", "jungle", "neurofunk", "liquid funk", "breakcore") to "dnb",
    listOf("dubstep", "brostep", "riddim", "ambient", "sleep", "meditation", "classical", "country", "jazz", "folk", "latin", "reggae", "ska ") to null,
    listOf("lo fi", "lofi", "chillhop", "study beats", "trip hop", "downtempo", "chillout", "chill out") to "lofi",
    listOf("hard rock", "metal", "djent", "grindcore", "deathcore", "metalcore") to "metal",
    listOf("disco", "nu disco", "funk", "boogie", "motown") to "disco",
    listOf("house", "uk garage", "techno", "trance", "electro house", "big room", "edm", "electronic", "electro ", "amapiano", "afro house", "eurodance") to "house",
    listOf("hip hop", "hiphop", "rap", "boom bap", "trap", "drill", "phonk", "grime", "r b ", "rnb") to "hiphop",
    listOf("pop", "k pop", "kpop", "j pop", "jpop", "synth", "dance") to "pop",
)
