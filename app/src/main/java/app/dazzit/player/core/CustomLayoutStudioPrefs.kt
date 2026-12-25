package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

data class CustomLayoutElement(
    val id: String,
    val label: String,
    val xFraction: Float,
    val yFraction: Float,
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
    val visible: Boolean = true,
)

data class CustomLayoutConfig(
    val locked: Boolean = true,
    val snapToGrid: Boolean = true,
    val elements: List<CustomLayoutElement> = defaultElements(),
) {
    companion object {
        fun defaultElements(): List<CustomLayoutElement> = listOf(
            CustomLayoutElement("artwork", "Artwork", 0.5f, 0.28f),
            CustomLayoutElement("metadata", "Title & Artist", 0.5f, 0.56f),
            CustomLayoutElement("vu_meter", "VU Meter", 0.5f, 0.66f),
            CustomLayoutElement("seekbar", "Seekbar", 0.5f, 0.74f),
            CustomLayoutElement("transport", "Transport", 0.5f, 0.86f),
        )
    }
}

/**
 * Persistent state for the lockable Custom Now Playing Layout Studio
 * (drag / scale / rotate / grid-snap widgets & VU meter).
 */
object CustomLayoutStudioPrefs {
    private const val PREFS = "dazzit_custom_layout_studio"
    private const val KEY_JSON = "layout_json"

    fun load(context: Context): CustomLayoutConfig {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, null)
            ?: return CustomLayoutConfig()
        return runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("elements") ?: JSONArray()
            val elems = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        CustomLayoutElement(
                            id = o.optString("id"),
                            label = o.optString("label"),
                            xFraction = o.optDouble("x", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                            yFraction = o.optDouble("y", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                            scale = o.optDouble("scale", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                            rotationDeg = o.optDouble("rot", 0.0).toFloat().coerceIn(-45f, 45f),
                            visible = o.optBoolean("visible", true),
                        ),
                    )
                }
            }.ifEmpty { CustomLayoutConfig.defaultElements() }
            CustomLayoutConfig(
                locked = obj.optBoolean("locked", true),
                snapToGrid = obj.optBoolean("snapToGrid", true),
                elements = elems,
            )
        }.getOrDefault(CustomLayoutConfig())
    }

    fun save(context: Context, config: CustomLayoutConfig) {
        val arr = JSONArray()
        config.elements.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("label", e.label)
                    .put("x", e.xFraction.toDouble())
                    .put("y", e.yFraction.toDouble())
                    .put("scale", e.scale.toDouble())
                    .put("rot", e.rotationDeg.toDouble())
                    .put("visible", e.visible),
            )
        }
        val obj = JSONObject()
            .put("locked", config.locked)
            .put("snapToGrid", config.snapToGrid)
            .put("elements", arr)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_JSON, obj.toString())
        }
    }
}
