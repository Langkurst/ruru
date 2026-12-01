package io.github.langkurst.ruru.ios.sleep

import io.github.langkurst.ruru.sleep.sound.LoopMaker
import io.github.langkurst.ruru.sleep.sound.LoopPcm
import io.github.langkurst.ruru.sleep.sound.RecordingLibrary
import io.github.langkurst.ruru.sleep.sound.SleepSounds
import io.github.langkurst.ruru.ui.res.Res
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.get
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned
import platform.AVFAudio.AVAudioFile
import platform.AVFAudio.AVAudioPCMBuffer
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.writeToFile
import kotlin.concurrent.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** A decoded sound: interleaved 16-bit PCM. */
internal class DecodedAudio(val samples: ShortArray, val channels: Int, val rate: Int)

/** Decodes AAC (.m4a), MP3, WAV and the like through AVAudioFile, which handles every format iOS plays. */
@OptIn(ExperimentalForeignApi::class)
internal object IosAudioDecoder {
    private val counter = AtomicInt(0)

    /** At most [maxFrames] frames of [bytes] (a file of type [extension]); null when it can't be read. */
    fun decode(bytes: ByteArray, extension: String, maxFrames: Int): DecodedAudio? {
        val path = NSTemporaryDirectory() + "ruru-decode-${counter.incrementAndGet()}.$extension"
        try {
            val written = bytes.usePinned { pinned ->
                NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong()).writeToFile(path, atomically = true)
            }
            if (!written) return null
            return memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                val file = AVAudioFile(forReading = NSURL.fileURLWithPath(path), error = error.ptr)
                val format = file.processingFormat
                val frames = minOf(file.length, maxFrames.toLong())
                if (frames <= 0L) return@memScoped null
                val buffer = AVAudioPCMBuffer(pCMFormat = format, frameCapacity = frames.toUInt())
                if (!file.readIntoBuffer(buffer, frameCount = frames.toUInt(), error = error.ptr)) return@memScoped null
                val count = buffer.frameLength.toInt()
                val channels = format.channelCount.toInt()
                val data = buffer.floatChannelData ?: return@memScoped null
                val out = ShortArray(count * channels)
                for (c in 0 until channels) {
                    val channel = data[c] ?: return@memScoped null
                    for (i in 0 until count) {
                        out[i * channels + c] = (channel[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    }
                }
                DecodedAudio(out, channels, format.sampleRate.toInt())
            }
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(path, error = null)
        }
    }
}

/**
 * The sleep sounds' recordings on an iPhone: the .m4a files bundled as compose resources,
 * decoded ahead of the night into 48 kHz stereo loops. [loop] only reads what is already decoded,
 * as [RecordingLibrary] requires, so [prepare] must finish before a mix is rendered.
 *
 * [ids] are the sound ids a file exists for (`SleepSound.storedId`, or `alarm_` plus an alarm
 * tone's id); [readBytes] gets a file's bytes by id (by default `files/<id>.m4a` in the app's resources).
 */
@OptIn(ExperimentalAtomicApi::class)
class IosRecordingLibrary(
    override val ids: Set<String>,
    private val readBytes: suspend (String) -> ByteArray? = { id -> runCatching { Res.readBytes("files/$id.m4a") }.getOrNull() },
) : RecordingLibrary {
    private val decoded = AtomicReference<Map<String, LoopPcm>>(emptyMap())

    override fun loop(id: String): LoopPcm? = decoded.load()[id]

    /** Decodes the recordings among [wanted] that aren't decoded yet. Run it off the main thread (it is slow). */
    suspend fun prepare(wanted: Collection<String>) {
        for (id in wanted) {
            if (id !in ids || decoded.load().containsKey(id)) continue
            val bytes = readBytes(id) ?: continue
            val loop = toLoop(bytes, "m4a") ?: continue
            decoded.store(decoded.load() + (id to loop))
        }
    }

    /** Adds the person's own sound (see [LoopMaker]); null when the file is too short, silent or unreadable. */
    fun addCustom(id: String, bytes: ByteArray, extension: String): LoopPcm? {
        val loop = toLoop(bytes, extension) ?: return null
        decoded.store(decoded.load() + (id to loop))
        return loop
    }

    private fun toLoop(bytes: ByteArray, extension: String): LoopPcm? {
        val audio = IosAudioDecoder.decode(bytes, extension, LoopMaker.framesNeeded(MAX_SOURCE_RATE)) ?: return null
        // The bundled loops are already seamless 48 kHz stereo; anything else is made into one.
        if (audio.channels == 2 && audio.rate == SleepSounds.SAMPLE_RATE && extension == "m4a") {
            return LoopPcm(audio.samples, audio.rate)
        }
        return LoopMaker.make(audio.samples, audio.channels, audio.rate)
    }

    private companion object {
        const val MAX_SOURCE_RATE = 48_000
    }
}
