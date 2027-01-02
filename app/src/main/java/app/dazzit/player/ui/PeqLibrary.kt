package app.dazzit.player.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.BackupEqualizerSnapshot
import app.dazzit.player.core.dsp.PeqProfiles
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The ViewModel's existing device callback drives refresh, including same-type swaps. */
class PeqLibrary internal constructor(
    context: Context,
    private val route: () -> PeqOutput?,
    private val onActivate: (PeqPreset) -> Unit,
) {
    constructor(context: Context, onActivate: (PeqPreset) -> Unit) :
        this(context, PeqRouteResolver(context.applicationContext)::resolve, onActivate)

    private val prefs = context.getSharedPreferences("peq_library_v1", Context.MODE_PRIVATE)
    private val saved = prefs.all.mapNotNull { (key, raw) ->
        if (!key.startsWith(PROFILE) || raw !is String) return@mapNotNull null
        val name = key.removePrefix(PROFILE)
        runCatching { name to PeqProfiles.parse(name, raw) }.getOrNull()
    }.toMap().toMutableMap()
    private val entries = MutableStateFlow(sortedProfiles())
    private val outputName = MutableStateFlow<String?>(null)
    private val selection = MutableStateFlow<String?>(null)
    internal var outputKey: String? = null
        private set

    val profiles: StateFlow<List<PeqPreset>> = entries.asStateFlow()
    val device: StateFlow<String?> = outputName.asStateFlow()
    val assigned: StateFlow<String?> = selection.asStateFlow()

    internal fun bindings(): Map<String, String> = prefs.all.mapNotNull { (key, value) ->
        if (key.startsWith(BINDING) && value is String) key.removePrefix(BINDING) to value else null
    }.toMap()

    internal fun current(): Pair<Boolean, PeqPreset>? = runCatching {
        val text = prefs.getString("current", null) ?: return null
        prefs.getBoolean("enabled", false) to PeqProfiles.parse("", text)
    }.getOrNull()

    internal fun updateCurrent(enabled: Boolean, preset: PeqPreset) {
        prefs.edit().putBoolean("enabled", enabled).putString("current", PeqProfiles.toJson(preset)).apply()
    }

    internal suspend fun restore(snapshot: BackupEqualizerSnapshot): PeqPreset {
        val active = PeqProfiles.parse("", snapshot.presetJson)
        val profiles = snapshot.profiles.mapValues { (name, raw) ->
            require(name.isNotBlank())
            PeqProfiles.parse(name, raw)
        }
        val editor = prefs.edit().putBoolean("enabled", snapshot.enabled).putString("current", PeqProfiles.toJson(active))
        profiles.forEach { (name, preset) -> editor.putString(PROFILE + name, PeqProfiles.toJson(preset)) }
        snapshot.bindings.forEach { (key, name) ->
            require(key.isNotBlank() && name in profiles)
            editor.putString(BINDING + key, name)
        }
        check(editor.commit())
        withContext(Dispatchers.Main.immediate) {
            saved.putAll(profiles)
            entries.value = sortedProfiles()
            updateSelection()
        }
        return active
    }

    fun start() { refresh() }

    fun refresh(): Boolean {
        val output = route()
        val changed = outputKey != output?.key
        outputKey = output?.key
        outputName.value = output?.label
        updateSelection()
        return changed
    }

    fun activateAssigned(): Boolean {
        refresh()
        val preset = selection.value?.let(saved::get) ?: return false
        onActivate(preset)
        return true
    }

    fun save(preset: PeqPreset): Boolean {
        val name = preset.name.trim()
        if (name.isEmpty()) return false
        val json = runCatching { PeqProfiles.toJson(preset.copy(name = name)) }.getOrNull() ?: return false
        // Use the same validated, detached snapshot for activation and on-disk storage.
        val copy = runCatching { PeqProfiles.parse(name, json) }.getOrNull() ?: return false
        prefs.edit().putString(PROFILE + name, json).apply()
        saved[name] = copy
        entries.value = sortedProfiles()
        return true
    }

    /** Reserve a new local name even if a device binding points to a missing profile. */
    internal fun saveSharedCopy(preset: PeqPreset): String? {
        val reserved = saved.keys + bindings().values + prefs.all.keys
            .filter { it.startsWith(PROFILE) }.map { it.removePrefix(PROFILE) }
        var name = "Shared EQ"
        var suffix = 2
        while (name in reserved) name = "Shared EQ ${suffix++}"
        return name.takeIf { save(preset.copy(name = name)) }
    }

    fun duplicate(name: String): Boolean {
        val preset = saved[name] ?: return false
        var next = "$name copy"
        var suffix = 2
        while (next in saved) next = "$name copy ${suffix++}"
        return save(preset.copy(name = next))
    }

    fun rename(name: String, newName: String): Boolean {
        val target = newName.trim()
        if (target.isEmpty() || target in saved) return false
        return replace(name, target)
    }

    fun delete(name: String): Boolean = replace(name, null)

    /** Change the profile and all its bindings in one preferences transaction. */
    private fun replace(name: String, target: String?): Boolean {
        val old = saved.remove(name) ?: return false
        val editor = prefs.edit().remove(PROFILE + name)
        if (target != null) {
            val renamed = old.copy(name = target)
            saved[target] = renamed
            editor.putString(PROFILE + target, PeqProfiles.toJson(renamed))
        }
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(BINDING) && value == name) {
                if (target == null) editor.remove(key) else editor.putString(key, target)
            }
        }
        editor.apply()
        entries.value = sortedProfiles()
        updateSelection()
        return true
    }

    fun assign(name: String?): Boolean {
        if (refresh()) return false // Output changed while the picker was open.
        val key = outputKey ?: return false
        val preset = name?.let { saved[it] ?: return false }
        prefs.edit().putString(BINDING + key, name).apply()
        selection.value = name
        if (preset != null) onActivate(preset)
        return true
    }

    private fun updateSelection() {
        selection.value = outputKey?.let { prefs.getString(BINDING + it, null) }?.takeIf { it in saved }
    }

    private fun sortedProfiles() = saved.values.sortedBy { it.name.lowercase() }

    private companion object {
        const val PROFILE = "preset:"
        const val BINDING = "device:"
    }
}

internal data class PeqOutput(val key: String, val label: String)

private class PeqRouteResolver(context: Context) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val music = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    fun resolve(): PeqOutput? {
        val audio = manager ?: return null
        val routed = if (Build.VERSION.SDK_INT >= 33) {
            runCatching { audio.getAudioDevicesForAttributes(music) }.getOrNull()
        } else null
        // Before Android 13, follow AudioProbe's USB / wired / Bluetooth preference.
        val outputs = routed?.takeIf { it.isNotEmpty() }
            ?: runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }.getOrNull()
            ?: return null
        val info = outputs.minByOrNull { priority(it.type) } ?: return null
        val category = when (priority(info.type)) {
            0 -> "USB DAC"
            1 -> "Wired"
            2 -> "Bluetooth"
            else -> return null
        }
        val product = info.productName?.toString()?.trim().orEmpty()
        // USB card numbers and Android port IDs change on reconnect. A passive wired
        // jack cannot identify individual headphones. Keep Bluetooth addresses private.
        val address = if (category == "Bluetooth" && Build.VERSION.SDK_INT >= 28) {
            runCatching { info.address }.getOrNull()?.takeUnless {
                it.isBlank() || it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00"
            }
        } else null
        val identity = "$category:${address ?: product}"
        val key = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        return PeqOutput(key, if (product.isBlank() || product == category) category else "$category, $product")
    }

    private fun priority(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> 0
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_LINE_ANALOG -> 1
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID -> 2
        else -> 3
    }
}
