package io.github.langkurst.ruru.ui.dance

import kotlin.math.floor
import kotlin.math.roundToInt

/** A dance: its joints as curves, 16 samples a beat. [beats] long, then it starts again. */
internal class Dance(val id: String, val bpm: Int, val beats: Int, private val per: Int, private val read: () -> Array<FloatArray>) {
    // Read the first time it is danced: together they would be about a megabyte.
    private val curves by lazy(LazyThreadSafetyMode.NONE) { read() }

    /** Writes the pose at [beat] into [out], on a smooth curve through the samples. */
    fun pose(beat: Float, out: FloatArray) {
        val at = beat.mod(beats.toFloat()) * per
        val i = floor(at).toInt().coerceIn(0, beats * per - 1)
        val t = at - i
        for (c in out.indices) {
            val v = curves[c]
            if (v.size == 1) { out[c] = v[0]; continue }
            // The first sample is the one before the start.
            val p = v[i]; val q = v[i + 1]; val r = v[i + 2]; val s = v[i + 3]
            out[c] = q + .5f * t * (r - p + t * (2 * p - 5 * q + 4 * r - s + t * (3 * (q - r) + s - p)))
        }
    }
}

/** What art/live/export.js wrote: how light falls on the fur, and every dance. */
internal class RuruDances(private val data: ByteArray) {
    val light: ByteArray
    val rest: FloatArray
    val all: Map<String, Dance>

    init {
        val r = Reader(0)
        require(r.text() == "RURU1") { "not a dance file" }
        light = data.copyOfRange(r.at, r.at + RuruModel.LIGHT_BYTES)
        r.at += RuruModel.LIGHT_BYTES
        val joints = r.u8()
        require(joints == Joint.COUNT) { "the dances have $joints joints, the model ${Joint.COUNT}" }
        rest = FloatArray(joints) { r.f32() }
        val count = r.u8()
        val per = r.u8()
        val found = LinkedHashMap<String, Dance>()
        repeat(count) {
            val id = r.text()
            r.text() // its name, for people reading the file
            val bpm = r.u16()
            val beats = r.u16()
            val from = r.at
            val n = beats * per + 3
            repeat(joints) { r.skipCurve(n) }
            found[id] = Dance(id, bpm, beats, per) { val c = Reader(from); Array(joints) { c.curve(n) } }
        }
        all = found
    }

    private inner class Reader(var at: Int) {
        fun u8() = data[at++].toInt() and 255
        fun u16() = (u8() shl 8) or u8()
        fun f32() = Float.fromBits((u16() shl 16) or u16())
        fun text(): String { val n = u8(); at += n; return data.decodeToString(at - n, at) }

        fun skipCurve(n: Int) { val kind = u8(); at += when (kind) { 0 -> 4; 1 -> 8 + n; else -> 8 + 2 * n } }

        /** One number for a joint that never moves; otherwise steps from one sample to the next, in one or two bytes. */
        fun curve(n: Int): FloatArray {
            val kind = u8()
            if (kind == 0) return floatArrayOf(f32())
            val low = f32(); val scale = f32()
            val from = at; at += n * kind
            val top = if (kind == 1) 255 else 65535
            var v = 0
            return FloatArray(n) { i ->
                v = (v + if (kind == 1) data[from + i].toInt() and 255 else ((data[from + i].toInt() and 255) shl 8) or (data[from + n + i].toInt() and 255)) and top
                low + v * scale
            }
        }
    }
}

/** The dance for a song's genre as its music player words it ("Drum & Bass", "Hip-Hop/Rap"), or null when it says nothing Ruru knows. */
internal fun danceForGenre(genre: String): String? {
    val g = " " + genre.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ") + " "
    return if (g.isBlank()) null else GENRES.firstOrNull { (words, _) -> words.any { " $it" in g } }?.second
}

/** With no genre to go by, the same song always gets the same one of the dances that suit most music. */
internal fun danceForSong(song: String): String = EVERYDAY[song.hashCode().mod(EVERYDAY.size)]

/** Every dance, in the order a press on Ruru goes through them: neighbours look nothing alike. */
internal val DANCES = listOf(
    "pop", "shuffle", "jazz", "metal", "salsa", "dnb", "disco", "hiphop", "irish", "house", "rock", "reggae", "hardstyle", "country", "kpop", "techno",
    "swing", "trap", "bhangra", "lofi", "edm", "classical", "ska", "dubstep", "funk", "punk", "rnb", "jumpstyle", "afrobeats", "garage", "reggaeton", "ambient",
)

internal val EVERYDAY = listOf("pop", "disco", "funk", "house", "edm")

// The first line that fits wins, so the narrower words come before the wider ones ("melodic dubstep" is no "step" of house). A word matches its beginning.
private val GENRES: List<Pair<List<String>, String>> = listOf(
    listOf("melbourne", "shuffle") to "shuffle",
    listOf("hardstyle", "hard style", "rawstyle", "hardcore techno", "gabber", "happy hardcore", "frenchcore") to "hardstyle",
    listOf("jumpstyle") to "jumpstyle",
    listOf("drum and bass", "drum n bass", "drum bass", "drumandbass", "dnb", "d n b", "d b ", "jungle", "neurofunk", "liquid funk", "breakcore") to "dnb",
    listOf("uk garage", "ukg", "2 step", "speed garage", "bassline", "grime") to "garage",
    listOf("dubstep", "brostep", "riddim", "bass music") to "dubstep",
    listOf("trap", "drill", "phonk") to "trap",
    listOf("lo fi", "lofi", "chillhop", "study beats") to "lofi",
    listOf("trip hop", "ambient", "new age", "chillout", "chill out", "downtempo", "drone", "meditation", "sleep", "relax", "nature", "spa ") to "ambient",
    listOf("k pop", "kpop", "j pop", "jpop", "korean", "mandopop", "cantopop") to "kpop",
    listOf("reggaeton", "dembow", "urbano", "latin urban", "perreo") to "reggaeton",
    listOf("bhangra", "punjabi", "bollywood", "desi", "indian") to "bhangra",
    listOf("irish", "celtic", "jig", "ceilidh") to "irish",
    listOf("afrobeat", "afro", "amapiano", "highlife", "african") to "afrobeats",
    listOf("salsa", "latin", "bachata", "merengue", "cumbia", "bossa", "samba", "mambo", "tango", "tropical") to "salsa",
    listOf("ska") to "ska",
    listOf("reggae", "dub ", "dancehall", "roots") to "reggae",
    listOf("metal", "djent", "grindcore", "deathcore") to "metal",
    listOf("punk", "hardcore", "emo") to "punk",
    listOf("psytrance", "techno", "minimal", "industrial", "acid") to "techno",
    listOf("trance", "edm", "electro house", "big room", "festival", "future bass") to "edm",
    listOf("disco", "nu disco") to "disco",
    listOf("house") to "house",
    listOf("hip hop", "hiphop", "rap", "boom bap") to "hiphop",
    listOf("r b ", "rnb", "r n b", "rhythm and blues", "soul", "neo soul", "slow jam") to "rnb",
    listOf("funk", "motown", "boogie") to "funk",
    listOf("swing", "big band", "electro swing", "charleston", "rockabilly", "rock and roll", "rock n roll") to "swing",
    listOf("jazz", "blues", "bebop", "lounge") to "jazz",
    listOf("classical", "orchestra", "opera", "baroque", "symphon", "piano", "soundtrack", "score", "choral", "chamber", "instrumental") to "classical",
    listOf("country", "bluegrass", "americana", "folk", "honky") to "country",
    listOf("rock", "grunge", "indie", "alternative", "shoegaze") to "rock",
    listOf("dance", "electronic", "electronica", "electro", "techn") to "edm",
    listOf("pop", "synth", "schlager", "singer") to "pop",
)
