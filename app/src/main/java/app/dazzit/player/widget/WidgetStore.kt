package app.dazzit.player.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A widget that is on a home screen right now. */
internal data class PlacedWidget(val id: Int, val kind: WidgetKind)

internal fun WidgetKind.provider(): Class<out LookWidget> = when (this) {
    WidgetKind.PLAYER -> DazzitPlayerWidgetProvider::class.java
    WidgetKind.LIBRARY -> DazzitLibraryWidgetProvider::class.java
    WidgetKind.CONTROLS -> DazzitVolumeWidgetProvider::class.java
    WidgetKind.STATS -> DazzWazzItWidgetProvider::class.java
    WidgetKind.HOME -> DazzitHomeWidgetProvider::class.java
    WidgetKind.TRIP -> DazzitTripWidgetProvider::class.java
}

/** The look of every placed widget and the presets, kept on the device. */
internal object WidgetStore {
    private const val PREFS = "dazzit_widget_configs"
    private const val KEY_PRESETS = "presets"
    private const val KEY_MIGRATED = "migrated"
    private const val KEY_PIN = "pin_"
    private const val KEY_PIN_AT = "pinned_at"
    private const val PIN_WAIT_MS = 5 * 60_000L
    private const val OLD_LOOKS = "dazzit_widget_prefs"
    private const val OLD_STATS = "dazz_wazz_it_widget_cache"

    private val mutableRevision = MutableStateFlow(0)

    /** Changes whenever a widget or a preset does, so open screens can read again. */
    val revision: StateFlow<Int> = mutableRevision.asStateFlow()

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context, id: Int, kind: WidgetKind): WidgetConfig {
        migrate(context)
        return saved(context, id) ?: WidgetConfigs.default(kind)
    }

    fun saved(context: Context, id: Int): WidgetConfig? =
        WidgetConfigs.decode(prefs(context).getString("w_$id", null))

    fun save(context: Context, id: Int, config: WidgetConfig) {
        prefs(context).edit().putString("w_$id", WidgetConfigs.encode(config)).apply()
        touched()
    }

    fun delete(context: Context, ids: IntArray) {
        val edit = prefs(context).edit()
        ids.forEach { edit.remove("w_$it") }
        edit.apply()
        touched()
    }

    /** A restored launcher gives widgets new ids. Reads everything first, because ids can swap. */
    fun restored(context: Context, oldIds: IntArray, newIds: IntArray) {
        val store = prefs(context)
        val moved = oldIds.toList().zip(newIds.toList()).map { (old, new) -> Triple(old, new, store.getString("w_$old", null)) }
        val edit = store.edit()
        moved.forEach { (old, _, _) -> edit.remove("w_$old") }
        moved.forEach { (_, new, text) -> if (text != null) edit.putString("w_$new", text) }
        edit.apply()
        touched()
    }

    fun presets(context: Context): List<WidgetPreset> =
        WidgetConfigs.decodePresets(prefs(context).getString(KEY_PRESETS, null))

    fun savePreset(context: Context, preset: WidgetPreset) = writePresets(context, WidgetConfigs.withPreset(presets(context), preset))

    fun deletePreset(context: Context, preset: WidgetPreset) =
        writePresets(context, presets(context).filterNot { it.kind == preset.kind && it.name == preset.name })

    private fun writePresets(context: Context, presets: List<WidgetPreset>) {
        prefs(context).edit().putString(KEY_PRESETS, WidgetConfigs.encodePresets(presets)).apply()
        touched()
    }

    /** The look asked for when a widget is added from inside the app, waiting for its id. */
    fun setPending(context: Context, kind: WidgetKind, config: WidgetConfig) {
        prefs(context).edit()
            .putString(KEY_PIN + kind.name, WidgetConfigs.encode(config))
            .putLong(KEY_PIN_AT, System.currentTimeMillis())
            .apply()
    }

    fun takePending(context: Context, kind: WidgetKind): WidgetConfig? {
        val store = prefs(context)
        val text = store.getString(KEY_PIN + kind.name, null) ?: return null
        store.edit().remove(KEY_PIN + kind.name).apply()
        // The person may have turned the launcher's question down and added a widget by hand much later.
        val age = System.currentTimeMillis() - store.getLong(KEY_PIN_AT, 0L)
        return if (age in 0L..PIN_WAIT_MS) WidgetConfigs.decode(text) else null
    }

    fun ids(context: Context, kind: WidgetKind): IntArray = runCatching {
        AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, kind.provider()))
    }.getOrNull() ?: IntArray(0)

    fun placed(context: Context): List<PlacedWidget> =
        WidgetKind.entries.flatMap { kind -> ids(context, kind).map { PlacedWidget(it, kind) } }

    fun touched() {
        mutableRevision.value += 1
    }

    /**
     * Widgets placed before this version had no look of their own. They take the new defaults, and
     * a volume widget stays a volume widget. The old files are cleared once.
     */
    @Synchronized
    fun migrate(context: Context) {
        val store = prefs(context)
        if (store.getBoolean(KEY_MIGRATED, false)) return
        val edit = store.edit()
        if (wasUpdated(context)) {
            val text = WidgetConfigs.encode(WidgetConfigs.oldVolume)
            ids(context, WidgetKind.CONTROLS).forEach { if (!store.contains("w_$it")) edit.putString("w_$it", text) }
        }
        edit.putBoolean(KEY_MIGRATED, true).apply()
        runCatching {
            context.deleteSharedPreferences(OLD_LOOKS)
            context.deleteSharedPreferences(OLD_STATS)
        }
    }

    private fun wasUpdated(context: Context): Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.lastUpdateTime != info.firstInstallTime
    }.getOrDefault(false)
}
