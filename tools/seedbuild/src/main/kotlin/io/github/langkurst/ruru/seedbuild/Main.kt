package io.github.langkurst.ruru.seedbuild

import io.github.langkurst.ruru.dsp.AutoEqParser
import io.github.langkurst.ruru.dsp.EqProfile
import io.github.langkurst.ruru.dsp.EqProfileCodec
import io.github.langkurst.ruru.dsp.EqProfileCurve
import io.github.langkurst.ruru.dsp.EqProfileParse
import io.github.langkurst.ruru.dsp.ProEq
import java.io.File
import kotlin.math.abs
import kotlin.system.exitProcess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Input (written by library/seed/build-seed.mjs): an array of
 * {title, maker, model, generation, credit, source, file} where `file` is a downloaded AutoEq ParametricEQ.txt.
 * Output: library/seed/autoeq.json, one entry per input with the `.ruru-eq` code.
 * The downloaded text is only parsed (by [AutoEqParser]), never run.
 */
fun main(args: Array<String>) {
    if (args.size != 2) {
        System.err.println("usage: seedbuild <input.json> <autoeq.json>")
        exitProcess(2)
    }
    val input = Json.parseToJsonElement(File(args[0]).readText()).jsonArray
    val dir = File(args[0]).parentFile
    val out = buildJsonArray {
        for (item in input) {
            val o = item.jsonObject
            val text = File(dir, o.getValue("file").jsonPrimitive.content).readText()
            val built = SeedConvert.convert(
                text = text,
                title = o.str("title"),
                maker = o.str("maker"),
                model = o.str("model"),
                generation = o["generation"]?.jsonPrimitive?.contentOrNull,
            )
            built.notes.forEach { System.err.println("${o.str("maker")} ${o.str("model")} (${o.str("source")}): $it") }
            add(
                buildJsonObject {
                    put("title", o.str("title"))
                    put("maker", o.str("maker"))
                    put("model", o.str("model"))
                    put("generation", o["generation"]?.jsonPrimitive?.contentOrNull?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("code", built.code)
                    put("credit", o.str("credit"))
                    put("source", o.str("source"))
                },
            )
        }
    }
    File(args[1]).writeText(prettyJson.encodeToString(JsonArray.serializer(), out) + "\n")
    println("wrote ${out.size} profiles to ${args[1]}")
}

private val prettyJson = Json { prettyPrint = true }

private fun JsonObject.str(key: String): String = getValue(key).jsonPrimitive.content

class SeedResult(val code: String, val profile: EqProfile, val notes: List<String>)

object SeedConvert {
    /** The safety rule: every band within -12..+12 dB, and a preamp that puts the loudest point of the curve at or below 0 dB. */
    fun convert(text: String, title: String, maker: String, model: String, generation: String?): SeedResult {
        val preset = AutoEqParser.parse(text, id = "seed", name = title)
        val notes = ArrayList<String>()
        val bands = preset.bands.filter { it.enabled }.map { b ->
            val q = ProEq.quantise(b)
            if (abs(b.gainDb) > ProEq.MAX_GAIN_DB) notes += "gain ${b.gainDb} dB at ${b.frequencyHz} Hz limited to ${q.gainDb} dB"
            q
        }
        require(bands.isNotEmpty() && bands.size <= ProEq.MAX_BANDS) { "$maker $model: ${bands.size} bands" }
        // AutoEq's own preamp, or the one the curve needs, whichever is lower: never louder than either says.
        val needed = ProEq.autoPreampDb(bands)
        val preamp = kotlin.math.floor(ProEq.clampPreamp(minOf(preset.preampDb, needed)) * 10.0 + 0.5) / 10.0 + 0.0
        val profileModel = (if (generation != null) "$model ($generation)" else model).take(EqProfileCodec.MAX_MAKER_LENGTH)
        val profile = EqProfile(
            name = title,
            appVersion = null,
            maker = maker,
            model = profileModel,
            curve = EqProfileCurve.Parametric(preamp, bands),
        )
        val code = profile.toCode()
        val back = EqProfileCodec.parse(code)
        check(back is EqProfileParse.Ok && back.profile == profile) { "$maker $model: the code does not read back to the same profile" }
        return SeedResult(code, profile, notes)
    }
}
