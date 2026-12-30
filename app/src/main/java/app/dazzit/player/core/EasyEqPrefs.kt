package app.dazzit.player.core

import android.content.Context
import app.dazzit.player.core.dsp.SoundIntent
import app.dazzit.player.core.dsp.SoundCopy
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import org.json.JSONObject

enum class EasyEqOutputRoute(val label: String) {
    SPEAKER("Speaker"),
    WIRED("Wired"),
    BLUETOOTH("Bluetooth"),
}

enum class EasyEqCompressorMode(val label: String) {
    OFF("Off"),
    LIGHT("Light"),
    NIGHT("Night"),
}

enum class EasyEqPreset(
    val title: String,
    val bassDepth: Float,
    val clarityAir: Float,
    val roomWidth: Float,
    val loudnessComfort: Float,
    val compressorMode: EasyEqCompressorMode,
) {
    BALANCED("Balanced", 0.0f, 0.0f, 0.0f, 0.0f, EasyEqCompressorMode.OFF),
    BASS_PUNCH("Bass Punch", 0.65f, 0.15f, 0.10f, 0.25f, EasyEqCompressorMode.LIGHT),
    VOCAL_FOCUS("Vocal Focus", 0.10f, 0.55f, 0.15f, 0.30f, EasyEqCompressorMode.LIGHT),
    WARM_SMOOTH("Warm & Smooth", 0.42f, -0.15f, 0.28f, 0.20f, EasyEqCompressorMode.LIGHT),
    BRIGHT_AIRY("Bright & Airy", 0.05f, 0.70f, 0.40f, 0.15f, EasyEqCompressorMode.OFF),
    LATE_NIGHT("Late Night", 0.25f, 0.10f, 0.20f, 0.78f, EasyEqCompressorMode.NIGHT),
    PODCAST("Podcast / Clear", 0.0f, 0.65f, 0.0f, 0.55f, EasyEqCompressorMode.LIGHT),
}

@Serializable
data class EasyEqRouteProfile(
    val enabled: Boolean = false,
    val presetName: String = EasyEqPreset.BALANCED.name,
    val bassDepth: Float = 0f,
    val clarityAir: Float = 0f,
    val roomWidth: Float = 0f,
    val loudnessComfort: Float = 0f,
    val outputLimiter: Boolean = true,
    val loudnessLevelingAgc: Boolean = false,
    val compressorMode: EasyEqCompressorMode = EasyEqCompressorMode.OFF,
    val irConvolverLabel: String = "",
    val intent: SoundIntent = SoundIntent.FULLER,
    val strength: Int = 0,
    val baseline: Boolean = false,
    val converted: SoundCopy? = null,
    val useCopy: Boolean = false,
) {
    val activeCopy get() = converted?.takeIf { useCopy && it.valid() }
    val dialActive get() = activeCopy?.let { copy ->
        copy.preamp != 0f || copy.filters.any { it.gain != 0f } || copy.graphic.any { kotlin.math.abs(it) > .01f }
    } ?: ((strength > 0 && (!baseline || intent.db > 0f)) ||
        (enabled && (kotlin.math.abs(bassDepth) > .01f || kotlin.math.abs(clarityAir) > .01f ||
            roomWidth > .01f || loudnessComfort > .01f || loudnessLevelingAgc)))
}

@Serializable
data class EasyEqState(
    val autoSwitchByDevice: Boolean = true,
    val activeRoute: EasyEqOutputRoute = EasyEqOutputRoute.SPEAKER,
    val profiles: Map<EasyEqOutputRoute, EasyEqRouteProfile> = EasyEqOutputRoute.entries.associateWith { EasyEqRouteProfile() },
) {
    internal fun routeFor(device: OutputDeviceType): EasyEqOutputRoute =
        if (!autoSwitchByDevice) activeRoute else when (device) {
            OutputDeviceType.SPEAKER -> EasyEqOutputRoute.SPEAKER
            OutputDeviceType.USB_DAC, OutputDeviceType.HEADSET -> EasyEqOutputRoute.WIRED
            OutputDeviceType.BLUETOOTH -> EasyEqOutputRoute.BLUETOOTH
            OutputDeviceType.OTHER -> activeRoute
        }

    val activeProfile: EasyEqRouteProfile
        get() = profiles[activeRoute] ?: EasyEqRouteProfile()
}

/**
 * Clean-room, consumer-friendly EasyEQ settings with per-device auto-switching profiles
 * (Speaker / Wired / Bluetooth). All preferences persist across updates in SharedPreferences.
 */
object EasyEqPrefs {
    private const val PREFS = "dazzit_easy_eq_prefs"
    private const val KEY_AUTO_SWITCH = "auto_switch_device"
    private const val KEY_ACTIVE_ROUTE = "active_route"
    private const val KEY_PROFILES = "route_profiles_json"

    private val _state = MutableStateFlow(EasyEqState())
    val state: StateFlow<EasyEqState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val autoSwitch = prefs.getBoolean(KEY_AUTO_SWITCH, true)
            val route = EasyEqOutputRoute.entries.firstOrNull {
                it.name == prefs.getString(KEY_ACTIVE_ROUTE, null)
            } ?: EasyEqOutputRoute.SPEAKER
            val parsed = parseProfiles(prefs.getString(KEY_PROFILES, null))
            _state.value = EasyEqState(
                autoSwitchByDevice = autoSwitch,
                activeRoute = route,
                profiles = parsed,
            )
            loaded = true
        }
    }

    internal fun restore(context: Context, next: EasyEqState) {
        require(next.profiles.keys == EasyEqOutputRoute.entries.toSet())
        require(next.profiles.values.all {
            it.bassDepth in -1f..1f && it.clarityAir in -1f..1f &&
                it.roomWidth in 0f..1f && it.loudnessComfort in 0f..1f &&
                it.strength in 0..100 && it.converted?.valid() != false
        })
        persist(context, next, sync = true)
        _state.value = next
        loaded = true
    }

    private fun persist(context: Context, next: EasyEqState, sync: Boolean = false) {
        val obj = JSONObject()
        next.profiles.forEach { (route, prof) ->
            obj.put(
                route.name,
                JSONObject().apply {
                    put("intent", prof.intent.name)
                    put("strength", prof.strength)
                    put("baseline", prof.baseline)
                    put("useCopy", prof.useCopy)
                    prof.converted?.let { put("converted", Json.encodeToString(it)) }
                    put("en", prof.enabled)
                    put("pr", prof.presetName)
                    put("bass", prof.bassDepth.toDouble())
                    put("air", prof.clarityAir.toDouble())
                    put("room", prof.roomWidth.toDouble())
                    put("loud", prof.loudnessComfort.toDouble())
                    put("lim", prof.outputLimiter)
                    put("agc", prof.loudnessLevelingAgc)
                    put("cmp", prof.compressorMode.name)
                    put("ir", prof.irConvolverLabel)
                },
            )
        }
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SWITCH, next.autoSwitchByDevice)
            .putString(KEY_ACTIVE_ROUTE, next.activeRoute.name)
            .putString(KEY_PROFILES, obj.toString())
        if (sync) check(edit.commit()) else edit.apply()
    }

    fun updateActiveProfile(context: Context, transform: (EasyEqRouteProfile) -> EasyEqRouteProfile) {
        ensureLoaded(context)
        val cur = _state.value
        val updatedProfile = transform(cur.activeProfile)
        val next = cur.copy(profiles = cur.profiles + (cur.activeRoute to updatedProfile))
        _state.value = next
        persist(context, next)
    }

    fun selectRoute(context: Context, route: EasyEqOutputRoute) {
        ensureLoaded(context)
        val next = _state.value.copy(activeRoute = route)
        _state.value = next
        persist(context, next)
    }

    fun setAutoSwitch(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        val next = _state.value.copy(autoSwitchByDevice = enabled)
        _state.value = next
        persist(context, next)
    }

    internal fun followOutput(context: Context, device: OutputDeviceType) {
        ensureLoaded(context)
        val cur = _state.value
        val route = cur.routeFor(device)
        if (route != cur.activeRoute) selectRoute(context, route)
    }

    fun applyPreset(context: Context, preset: EasyEqPreset) {
        updateActiveProfile(context) {
            it.copy(
                enabled = true,
                useCopy = false,
                presetName = preset.name,
                bassDepth = preset.bassDepth,
                clarityAir = preset.clarityAir,
                roomWidth = preset.roomWidth,
                loudnessComfort = preset.loudnessComfort,
                compressorMode = preset.compressorMode,
            )
        }
    }

    fun resetActiveProfile(context: Context) {
        updateActiveProfile(context) { EasyEqRouteProfile() }
    }

    private fun parseProfiles(raw: String?): Map<EasyEqOutputRoute, EasyEqRouteProfile> {
        val defaults = EasyEqOutputRoute.entries.associateWith { EasyEqRouteProfile() }.toMutableMap()
        if (raw.isNullOrBlank()) return defaults
        runCatching {
            val root = JSONObject(raw)
            EasyEqOutputRoute.entries.forEach { route ->
                val p = root.optJSONObject(route.name) ?: return@forEach
                defaults[route] = EasyEqRouteProfile(
                    intent = SoundIntent.entries.firstOrNull { it.name == p.optString("intent") } ?: SoundIntent.FULLER,
                    strength = p.optInt("strength", 0).coerceIn(0, 100),
                    baseline = p.optBoolean("baseline", false),
                    useCopy = p.optBoolean("useCopy", false),
                    converted = p.optString("converted").takeIf { it.isNotBlank() }?.let {
                        runCatching { Json.decodeFromString<SoundCopy>(it) }.getOrNull()?.takeIf { copy -> copy.valid() }
                    },
                    enabled = p.optBoolean("en", false),
                    presetName = p.optString("pr", EasyEqPreset.BALANCED.name),
                    bassDepth = p.optDouble("bass", 0.0).toFloat().coerceIn(-1f, 1f),
                    clarityAir = p.optDouble("air", 0.0).toFloat().coerceIn(-1f, 1f),
                    roomWidth = p.optDouble("room", 0.0).toFloat().coerceIn(0f, 1f),
                    loudnessComfort = p.optDouble("loud", 0.0).toFloat().coerceIn(0f, 1f),
                    outputLimiter = p.optBoolean("lim", true),
                    loudnessLevelingAgc = p.optBoolean("agc", false),
                    compressorMode = EasyEqCompressorMode.entries.firstOrNull {
                        it.name == p.optString("cmp")
                    } ?: EasyEqCompressorMode.OFF,
                    irConvolverLabel = p.optString("ir", ""),
                )
            }
        }
        return defaults
    }
}
