package app.dazzit.player.core.dsp

import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.ceil

/** Parse without applying a gain change so the import preview can show both values. */
object PeqProfiles {
    private fun invalid(reason: String): Nothing = throw DazzitException.InvalidPreset(reason)

    fun parse(name: String, text: String): PeqPreset {
        if (text.length > 512 * 1024) invalid("Profile exceeds 512 KiB")
        val source = text.trim().removePrefix("\uFEFF").trimStart()
        val label = name.trim().ifEmpty { "Imported PEQ" }
        if (!source.startsWith('{') && !source.startsWith('[')) {
            return PeqEngine.parseText(label, source)
        }
        val root = try {
            Json.parseToJsonElement(source)
        } catch (_: SerializationException) {
            invalid("Malformed JSON")
        }
        val wrapper = root as? JsonObject
        val profile = wrapper?.get("parametric_eq") ?: wrapper?.get("parametricEq") ?: root
        val obj = profile as? JsonObject
        val filters = profile as? JsonArray
            ?: (obj?.get("filters") ?: obj?.get("bands")) as? JsonArray
            ?: invalid("Expected a filters or bands array")
        val preamp = obj?.number("preamp", "preampDb", "preamp_db") ?: 0f
        if (abs(preamp) > PeqEngine.MAX_ABS_GAIN_DB) invalid("Preamp out of range")
        val dual = when (obj?.field("dualChannel")?.lowercase()) {
            null, "false" -> false
            "true" -> true
            else -> invalid("Invalid dualChannel")
        }
        val leftTrim = PeqPreset.trimDb(obj?.number("leftTrimDb") ?: 0f)
        val rightTrim = PeqPreset.trimDb(obj?.number("rightTrimDb") ?: 0f)
        val right = obj?.get("rightBands")?.let {
            parseBands(it as? JsonArray ?: invalid("Expected a rightBands array"), "Right filter")
        }.orEmpty()
        if (filters.isEmpty() && !dual && leftTrim == 0f && rightTrim == 0f) invalid("Expected filters")
        val embeddedName = obj?.field("name") ?: wrapper?.field("name")
        return PeqPreset(
            name = name.trim().ifBlank { embeddedName?.ifBlank { label } ?: label },
            preampDb = preamp,
            bands = parseBands(filters, "Filter"),
            dualChannel = dual,
            rightBands = right,
            leftTrimDb = leftTrim,
            rightTrimDb = rightTrim,
        )
    }

    private fun parseBands(filters: JsonArray, label: String): List<PeqBand> {
        if (filters.size > PeqEngine.MAX_BANDS) invalid("Too many filters (max ${PeqEngine.MAX_BANDS})")
        return filters.mapIndexed { index, entry ->
            val where = "$label ${index + 1}"
            val filter = entry as? JsonObject ?: invalid("$where must be an object")
            val enabled = when (filter.field("enabled", "active", "on")?.lowercase()) {
                null, "true", "1", "on" -> true
                "false", "0", "off" -> false
                else -> invalid("$where has invalid enabled flag")
            }
            val type = filter.field("type", "kind", "filterType", "filter_type") ?: "PK"
            val kind = PeqEngine.kindFromCode(type) ?: invalid("$where has unsupported type $type")
            val frequency = filter.number("fc", "freq", "freqHz", "frequency", "frequencyHz", "frequency_hz")
                ?: invalid("$where needs a frequency")
            val gain = filter.number("gain", "gainDb", "gain_db", "db") ?: when (kind) {
                FilterKind.PEAKING, FilterKind.LOW_SHELF, FilterKind.HIGH_SHELF -> invalid("$where needs gain")
                else -> 0f
            }
            val q = filter.number("q", "quality", "qualityFactor") ?: PeqEngine.DEFAULT_Q
            if (frequency !in PeqEngine.MIN_FREQ_HZ..40_000f) invalid("$where frequency out of range")
            if (abs(gain) > PeqEngine.MAX_ABS_GAIN_DB) invalid("$where gain out of range")
            if (q !in PeqEngine.MIN_Q..100f) invalid("$where Q out of range")
            PeqBand(enabled, kind, frequency, gain, q)
        }
    }

    private fun JsonObject.field(vararg keys: String): String? {
        val entry = entries.firstOrNull { (k, _) -> keys.any { k.equals(it, ignoreCase = true) } }
            ?: return null
        return (entry.value as? JsonPrimitive)?.content?.trim() ?: invalid("Invalid ${entry.key}")
    }

    private fun JsonObject.number(vararg keys: String): Float? {
        val raw = field(*keys) ?: return null
        return raw.lowercase().removeSuffix("db").removeSuffix("hz").trim().replace(',', '.')
            .toFloatOrNull()?.takeIf { it.isFinite() } ?: invalid("Invalid ${keys.first()}")
    }

    /** Round attenuation away from zero, never lift a deliberately quieter profile. */
    fun safePreamp(preset: PeqPreset, sampleRate: Int): Float {
        val recommended = PeqEngine.recommendedPreampDb(preset, sampleRate.takeIf { it > 0 } ?: 48_000)
        return minOf(preset.preampDb, -ceil(-recommended * 10f) / 10f)
    }

    fun toJson(preset: PeqPreset): String = buildJsonObject {
        put("name", preset.name)
        put("preamp", preset.preampDb)
        put("filters", bandsJson(preset.bands))
        put("dualChannel", preset.dualChannel)
        put("rightBands", bandsJson(preset.rightBands))
        put("leftTrimDb", preset.trimForChannel(0))
        put("rightTrimDb", preset.trimForChannel(1))
    }.toString()

    private fun bandsJson(bands: List<PeqBand>) = JsonArray(bands.map { band ->
        buildJsonObject {
            put("enabled", band.enabled)
            put("type", band.kind.code)
            put("fc", band.freqHz)
            put("gain", band.gainDb)
            put("q", band.q)
        }
    })
}
