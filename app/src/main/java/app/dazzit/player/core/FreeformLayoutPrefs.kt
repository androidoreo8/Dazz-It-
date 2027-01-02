package app.dazzit.player.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class FreeformModuleId(val label: String) {
    STAGE("Cover"),
    TITLE("Title & Artist"),
    DOCK("Tools Dock"),
    PROGRESS("Progress Bar"),
    CONTROLS("Controls"),
}

data class FreeformModuleState(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val collapsed: Boolean = false,
    val hidden: Boolean = false,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.5f,
    val widthFraction: Float = 0.92f,
    val zOrder: Int = 0,
)

data class FreeformLayoutPreset(
    val name: String,
    val modules: Map<FreeformModuleId, FreeformModuleState>,
    // Older custom presets contain only modules. Keep the current style's mode and order for them.
    val layoutMode: DeckLayoutMode? = null,
    val moduleOrder: List<FreeformModuleId>? = null,
)

enum class DeckLayoutMode(val label: String) {
    STACK("Stack"),
    FREEFORM("Freeform"),
}

data class FreeformLayoutStoreState(
    val activePresetName: String = "Default",
    val layoutMode: DeckLayoutMode = DeckLayoutMode.STACK,
    val modules: Map<FreeformModuleId, FreeformModuleState> = defaultFreeformModules(),
    val moduleOrder: List<FreeformModuleId> = FreeformModuleId.entries.toList(),
    val presets: List<FreeformLayoutPreset> = builtInFreeformPresets(),
)

fun defaultFreeformModules(): Map<FreeformModuleId, FreeformModuleState> =
    FreeformModuleId.entries.associateWith { id ->
        when (id) {
            FreeformModuleId.STAGE -> FreeformModuleState(xFraction = 0.5f, yFraction = 0.28f, widthFraction = 0.94f, zOrder = 1)
            FreeformModuleId.TITLE -> FreeformModuleState(xFraction = 0.5f, yFraction = 0.60f, widthFraction = 0.92f, zOrder = 2)
            FreeformModuleId.DOCK -> FreeformModuleState(xFraction = 0.5f, yFraction = 0.70f, widthFraction = 0.92f, zOrder = 3)
            FreeformModuleId.PROGRESS -> FreeformModuleState(xFraction = 0.5f, yFraction = 0.79f, widthFraction = 0.92f, zOrder = 4)
            FreeformModuleId.CONTROLS -> FreeformModuleState(xFraction = 0.5f, yFraction = 0.90f, widthFraction = 0.94f, zOrder = 5)
        }
    }

fun builtInFreeformPresets(): List<FreeformLayoutPreset> = listOf(
    FreeformLayoutPreset("Default", defaultFreeformModules()),
    FreeformLayoutPreset(
        "Compact",
        FreeformModuleId.entries.associateWith { id ->
            when (id) {
                FreeformModuleId.STAGE -> FreeformModuleState(scale = 0.88f)
                FreeformModuleId.DOCK -> FreeformModuleState(collapsed = true)
                else -> FreeformModuleState()
            }
        },
    ),
    FreeformLayoutPreset(
        "Minimal",
        FreeformModuleId.entries.associateWith { id ->
            when (id) {
                FreeformModuleId.DOCK -> FreeformModuleState(hidden = true)
                FreeformModuleId.TITLE -> FreeformModuleState(offsetY = -8f)
                else -> FreeformModuleState()
            }
        },
    ),
).map { it.copy(layoutMode = DeckLayoutMode.STACK, moduleOrder = FreeformModuleId.entries.toList()) }

/**
 * Persists per-style, per-module drag offsets, scale, collapse/hide flags, and custom layout presets
 * for the intuitive "Edit Layout" mode across all music Player UIs.
 */
object FreeformLayoutPrefs {
    private const val PREFS = "dazzit_freeform_layout_prefs"
    private const val KEY_STYLES = "styles_json"
    private const val LEGACY_KEY_ACTIVE = "active_preset"
    private const val LEGACY_KEY_MODULES = "modules_json"
    private const val LEGACY_KEY_CUSTOM_PRESETS = "custom_presets_json"

    private val _states = MutableStateFlow<Map<String, FreeformLayoutStoreState>>(emptyMap())
    val states: StateFlow<Map<String, FreeformLayoutStoreState>> = _states.asStateFlow()

    private val _editingStyleKey = MutableStateFlow<String?>(null)
    val editingStyleKey: StateFlow<String?> = _editingStyleKey.asStateFlow()

    @Volatile
    private var loaded = false

    fun setEditing(styleKey: String?) {
        _editingStyleKey.value = styleKey
    }

    fun stateFor(map: Map<String, FreeformLayoutStoreState>, styleKey: String): FreeformLayoutStoreState =
        map[styleKey] ?: FreeformLayoutStoreState()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val parsed = parseAllStyles(prefs.getString(KEY_STYLES, null)).toMutableMap()
            if (parsed.isEmpty()) {
                val legacyActive = prefs.getString(LEGACY_KEY_ACTIVE, null)
                val legacyMods = parseModules(prefs.getString(LEGACY_KEY_MODULES, null))
                val legacyCustom = parsePresets(prefs.getString(LEGACY_KEY_CUSTOM_PRESETS, null))
                if (legacyActive != null || legacyMods != null || legacyCustom.isNotEmpty()) {
                    parsed["DEFAULT"] = FreeformLayoutStoreState(
                        activePresetName = legacyActive ?: "Default",
                        modules = legacyMods ?: defaultFreeformModules(),
                        presets = builtInFreeformPresets() + legacyCustom,
                    )
                }
            }
            _states.value = parsed
            loaded = true
        }
    }

    internal fun encodeStyles(nextMap: Map<String, FreeformLayoutStoreState>): String {
        val root = JSONObject()
        nextMap.forEach { (styleKey, s) ->
            val customOnly = s.presets - builtInFreeformPresets().toSet()
            val presetsArr = JSONArray().apply {
                customOnly.forEach { p ->
                    put(
                        JSONObject().apply {
                            put("name", p.name)
                            put("modules", encodeModules(p.modules))
                            p.layoutMode?.let { put("mode", it.name) }
                            p.moduleOrder?.let { put("order", JSONArray(it.map { id -> id.name })) }
                        },
                    )
                }
            }
            root.put(
                styleKey,
                JSONObject().apply {
                    put("active", s.activePresetName)
                    put("mode", s.layoutMode.name)
                    put("modules", encodeModules(s.modules))
                    put("order", JSONArray().apply { s.moduleOrder.forEach { put(it.name) } })
                    put("custom_presets", presetsArr)
                },
            )
        }
        return root.toString()
    }

    private fun persist(context: Context, nextMap: Map<String, FreeformLayoutStoreState>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STYLES, encodeStyles(nextMap))
            .apply()
    }

    private fun mutateStyle(
        context: Context,
        styleKey: String,
        transform: (FreeformLayoutStoreState) -> FreeformLayoutStoreState,
    ) {
        ensureLoaded(context)
        val curMap = _states.value
        val cur = stateFor(curMap, styleKey)
        val nextMap = curMap + (styleKey to transform(cur))
        _states.value = nextMap
        persist(context, nextMap)
    }

    fun updateModule(
        context: Context,
        styleKey: String,
        id: FreeformModuleId,
        transform: (FreeformModuleState) -> FreeformModuleState,
    ) = mutateStyle(context, styleKey) { cur ->
        val existing = cur.modules[id] ?: FreeformModuleState()
        val updated = transform(existing).let {
            it.copy(
                offsetX = it.offsetX.coerceIn(-280f, 280f),
                offsetY = it.offsetY.coerceIn(-360f, 360f),
                scale = it.scale.coerceIn(0.65f, 1.35f),
                xFraction = it.xFraction.coerceIn(0.08f, 0.92f),
                yFraction = it.yFraction.coerceIn(0.06f, 0.94f),
                widthFraction = it.widthFraction.coerceIn(0.45f, 1.0f),
            )
        }
        cur.copy(modules = cur.modules + (id to updated))
    }

    fun bringToFront(context: Context, styleKey: String, id: FreeformModuleId) =
        mutateStyle(context, styleKey) { cur ->
            val maxZ = cur.modules.values.maxOfOrNull { it.zOrder } ?: 0
            val existing = cur.modules[id] ?: FreeformModuleState()
            if (existing.zOrder == maxZ && maxZ > 0) return@mutateStyle cur
            cur.copy(modules = cur.modules + (id to existing.copy(zOrder = maxZ + 1)))
        }

    fun setLayoutMode(
        context: Context,
        styleKey: String,
        mode: DeckLayoutMode,
    ) = mutateStyle(context, styleKey) { cur ->
        cur.copy(layoutMode = mode)
    }

    fun moveModule(
        context: Context,
        styleKey: String,
        id: FreeformModuleId,
        delta: Int,
    ) = mutateStyle(context, styleKey) { cur ->
        val list = cur.moduleOrder.toMutableList()
        val idx = list.indexOf(id)
        if (idx == -1) return@mutateStyle cur
        val target = (idx + delta).coerceIn(0, list.lastIndex)
        if (target == idx) return@mutateStyle cur
        list.removeAt(idx)
        list.add(target, id)
        cur.copy(moduleOrder = list)
    }

    fun applyPreset(context: Context, styleKey: String, preset: FreeformLayoutPreset) =
        mutateStyle(context, styleKey) { cur ->
            cur.copy(
                activePresetName = preset.name,
                modules = defaultFreeformModules() + preset.modules,
                layoutMode = preset.layoutMode ?: cur.layoutMode,
                moduleOrder = preset.moduleOrder ?: cur.moduleOrder,
            )
        }

    fun saveCustomPreset(context: Context, styleKey: String, name: String) {
        val clean = name.trim().take(24).ifBlank { return }
        mutateStyle(context, styleKey) { cur ->
            val newPreset = FreeformLayoutPreset(clean, cur.modules, cur.layoutMode, cur.moduleOrder)
            val nextPresets = cur.presets.filterNot { it.name.equals(clean, ignoreCase = true) } + newPreset
            cur.copy(activePresetName = clean, presets = nextPresets)
        }
    }

    fun resetToDefault(context: Context, styleKey: String) {
        mutateStyle(context, styleKey) { FreeformLayoutStoreState(presets = it.presets) }
    }

    fun restoreState(context: Context, styleKey: String, snapshot: FreeformLayoutStoreState) {
        mutateStyle(context, styleKey) { snapshot }
    }

    internal fun parseAllStyles(raw: String?): Map<String, FreeformLayoutStoreState> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val result = mutableMapOf<String, FreeformLayoutStoreState>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = root.optJSONObject(k) ?: continue
                val active = o.optString("active", "Default").ifBlank { "Default" }
                val mode = DeckLayoutMode.entries.firstOrNull { it.name == o.optString("mode") } ?: DeckLayoutMode.STACK
                val mods = parseModules(o.optJSONObject("modules")?.toString()) ?: defaultFreeformModules()
                val order = parseOrder(o.optJSONArray("order"))
                val custom = parsePresets(o.optJSONArray("custom_presets")?.toString())
                result[k] = FreeformLayoutStoreState(
                    activePresetName = active,
                    layoutMode = mode,
                    modules = mods,
                    moduleOrder = order,
                    presets = builtInFreeformPresets().filterNot { builtIn ->
                        custom.any { it.name.equals(builtIn.name, ignoreCase = true) }
                    } + custom,
                )
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun encodeModules(map: Map<FreeformModuleId, FreeformModuleState>): JSONObject =
        JSONObject().apply {
            map.forEach { (id, m) ->
                put(
                    id.name,
                    JSONObject().apply {
                        put("x", m.offsetX.toDouble())
                        put("y", m.offsetY.toDouble())
                        put("s", m.scale.toDouble())
                        put("c", m.collapsed)
                        put("h", m.hidden)
                        put("xf", m.xFraction.toDouble())
                        put("yf", m.yFraction.toDouble())
                        put("wf", m.widthFraction.toDouble())
                        put("z", m.zOrder)
                    },
                )
            }
        }

    private fun parseModules(raw: String?): Map<FreeformModuleId, FreeformModuleState>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val obj = JSONObject(raw)
            val result = defaultFreeformModules().toMutableMap()
            FreeformModuleId.entries.forEach { id ->
                val m = obj.optJSONObject(id.name) ?: return@forEach
                val def = result[id] ?: FreeformModuleState()
                result[id] = FreeformModuleState(
                    offsetX = m.optDouble("x", def.offsetX.toDouble()).toFloat(),
                    offsetY = m.optDouble("y", def.offsetY.toDouble()).toFloat(),
                    scale = m.optDouble("s", def.scale.toDouble()).toFloat().coerceIn(0.65f, 1.35f),
                    collapsed = m.optBoolean("c", def.collapsed),
                    hidden = m.optBoolean("h", def.hidden),
                    xFraction = m.optDouble("xf", def.xFraction.toDouble()).toFloat().coerceIn(0.08f, 0.92f),
                    yFraction = m.optDouble("yf", def.yFraction.toDouble()).toFloat().coerceIn(0.06f, 0.94f),
                    widthFraction = m.optDouble("wf", def.widthFraction.toDouble()).toFloat().coerceIn(0.45f, 1.0f),
                    zOrder = m.optInt("z", def.zOrder),
                )
            }
            result
        }.getOrNull()
    }

    private fun parseOrder(arr: JSONArray?): List<FreeformModuleId> {
        val defaults = FreeformModuleId.entries.toList()
        if (arr == null || arr.length() == 0) return defaults
        return runCatching {
            val seen = mutableListOf<FreeformModuleId>()
            for (i in 0 until arr.length()) {
                val id = FreeformModuleId.entries.firstOrNull { it.name == arr.optString(i) } ?: continue
                if (id !in seen) seen.add(id)
            }
            defaults.forEach { if (it !in seen) seen.add(it) }
            seen
        }.getOrDefault(defaults)
    }

    private fun parsePresets(raw: String?): List<FreeformLayoutPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val name = o.optString("name").trim()
                    val mods = parseModules(o.optJSONObject("modules")?.toString()) ?: continue
                    val mode = DeckLayoutMode.entries.firstOrNull { it.name == o.optString("mode") }
                    val order = o.optJSONArray("order")?.let(::parseOrder)
                    if (name.isNotBlank()) add(FreeformLayoutPreset(name, mods, mode, order))
                }
            }
        }.getOrDefault(emptyList())
    }
}
