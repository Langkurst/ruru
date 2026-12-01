package io.github.langkurst.ruru.sleep.sound

/**
 * Where the bundled recordings live and how long each loop is, shared by Android and the iPhone so the two
 * read the same files the same way. The files are compose resources under `files/sleep/`: `<id>.m4a` for each
 * id in [IDS], and `loops.txt` with one `<id> <loop length in frames>` line per file (written by
 * tools/sleep-sounds/make_loops.py).
 */
object BundledRecordings {
    /** The sound ids with a file: the four recorded sounds and the birdsong alarm ([RecordingLibrary.ALARM_PREFIX] + "birds"). */
    val IDS: Set<String> = setOf("rain", "ocean", "stream", "fire", RecordingLibrary.ALARM_PREFIX + "birds")

    const val DIR = "files/sleep"
    const val LOOPS_PATH = "$DIR/loops.txt"

    /** The resource path of [id]'s file, as `Res.readBytes` takes it. */
    fun path(id: String): String = "$DIR/$id.m4a"

    /** Reads loops.txt: the loop length in frames of each id; lines that are not `<id> <number>` are skipped. */
    fun parseLengths(text: String): Map<String, Int> =
        text.lineSequence()
            .mapNotNull { line -> line.trim().split(' ').takeIf { it.size == 2 }?.let { it[0] to it[1].toIntOrNull() } }
            .mapNotNull { (id, n) -> n?.let { id to it } }
            .toMap()

    /** Frames to decode at most from a file whose loop is [loopFrames] long: the loop plus the padding on both sides and the decoder's slack. */
    fun framesToDecode(loopFrames: Int): Int = loopFrames + 2 * LoopCut.PAD + DECODE_SLACK

    private const val DECODE_SLACK = 16_384
}

/**
 * Cuts the loop out of a decoded file. Each bundled .m4a holds one second of the loop's own end, then the loop,
 * then one second of its own start (tools/sleep-sounds/make_loops.py), because AAC adds a little start-up and
 * tail and a decoder may or may not remove them. The file is therefore periodic inside, and any [frames] frames
 * taken from well inside it are a seamless loop, whatever the decoder trimmed. Pure, so it is tested on the JVM.
 */
object LoopCut {
    /** The padding the script puts on each side, in frames at 48 kHz. */
    const val PAD = 48_000

    /** Frames to keep clear of the file's start (the start-up) and end (the tail). */
    private const val SAFE = 4_096

    /** [decoded] is interleaved stereo; returns [frames] frames from inside it, or null when the file is too short to hold the loop. */
    fun cut(decoded: ShortArray, frames: Int): ShortArray? {
        val total = decoded.size / 2
        if (frames <= 0 || total < frames + 2 * SAFE) return null
        // Half a second in: far from the start-up, far from the tail, whichever way the decoder trimmed.
        val start = (PAD / 2).coerceAtMost(total - frames - SAFE).coerceAtLeast(SAFE)
        return decoded.copyOfRange(start * 2, (start + frames) * 2)
    }
}
