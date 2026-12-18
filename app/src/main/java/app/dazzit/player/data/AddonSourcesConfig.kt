package app.dazzit.player.data

import kotlinx.serialization.Serializable

/**
 * Declarative HTTPS addon source kinds supported by Dazz It! Streaming settings.
 * Strictly declarative metadata/API connectors — never downloads or executes binary code.
 */
enum class AddonSourceKind(
    val label: String,
) {
    MONOCHROME_API("Monochrome API"),
    MUZO_DATA("Muzo Data"),
    GITHUB_MANIFEST("GitHub Repo"),
    WEB_API("Web / JSON API"),
    WEB_MODULE("Web Module"),
}

@Serializable
data class AddonSourceEntry(
    val id: String,
    val name: String,
    val url: String,
    val kind: AddonSourceKind,
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    val description: String = "",
    val apiEndpointHint: String? = null,
    val manifestVersion: String? = null,
    val originHost: String? = null,
    val declaredDomains: List<String>? = null,
    val searchEndpoint: String? = null,
    val streamEndpoint: String? = null,
    val lyricsEndpoint: String? = null,
    val metadataEndpoint: String? = null,
)

@Serializable
data class AddonSourcesConfig(
    val sources: List<AddonSourceEntry> = DEFAULT_SOURCES,
) {
    fun normalized(): AddonSourcesConfig {
        val existingById = linkedMapOf<String, AddonSourceEntry>()
        sources.forEach { entry ->
            if (entry.id.isNotBlank() && entry.url.isNotBlank()) {
                existingById[entry.id] = entry
            }
        }
        // Preserve user order while guaranteeing built-in Monochrome and Muzo Data exist.
        val merged = mutableListOf<AddonSourceEntry>()
        val seen = mutableSetOf<String>()
        sources.forEach { entry ->
            if (entry.id.isNotBlank() && seen.add(entry.id)) {
                val builtInDefault = DEFAULT_SOURCES.firstOrNull { it.id == entry.id }
                merged += if (builtInDefault != null) {
                    entry.copy(
                        builtIn = true,
                        kind = builtInDefault.kind,
                        url = entry.url.ifBlank { builtInDefault.url },
                        description = entry.description.ifBlank { builtInDefault.description },
                    )
                } else {
                    entry
                }
            }
        }
        DEFAULT_SOURCES.forEach { def ->
            if (seen.add(def.id)) {
                merged += def
            }
        }
        return AddonSourcesConfig(merged)
    }

    fun moveSource(id: String, delta: Int): AddonSourcesConfig {
        val list = normalized().sources.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return normalized()
        val target = (idx + delta).coerceIn(0, list.lastIndex)
        if (target == idx) return normalized()
        val item = list.removeAt(idx)
        list.add(target, item)
        return AddonSourcesConfig(list)
    }

    fun setSourceEnabled(id: String, enabled: Boolean): AddonSourcesConfig {
        val list = normalized().sources.map { entry ->
            if (entry.id == id) entry.copy(enabled = enabled) else entry
        }
        return AddonSourcesConfig(list)
    }

    fun addOrUpdateSource(entry: AddonSourceEntry): AddonSourcesConfig {
        val current = normalized().sources.toMutableList()
        val existingIdx = current.indexOfFirst {
            it.id == entry.id || it.url.equals(entry.url, ignoreCase = true)
        }
        if (existingIdx >= 0) {
            val prev = current[existingIdx]
            current[existingIdx] = entry.copy(
                id = prev.id,
                builtIn = prev.builtIn,
            )
        } else {
            current += entry
        }
        return AddonSourcesConfig(current)
    }

    fun removeSource(id: String): AddonSourcesConfig {
        val list = normalized().sources.filterNot { it.id == id && !it.builtIn }
        return AddonSourcesConfig(list)
    }

    fun enabledSourcesInPriorityOrder(): List<AddonSourceEntry> =
        normalized().sources.filter { it.enabled }

    fun isSourceEnabled(id: String): Boolean =
        normalized().sources.firstOrNull { it.id == id }?.enabled ?: false

    companion object {
        const val ID_MONOCHROME = "monochrome"
        const val ID_MUZO_DATA = "muzo_data"

        val DEFAULT_SOURCES: List<AddonSourceEntry> = listOf(
            AddonSourceEntry(
                id = ID_MONOCHROME,
                name = "Monochrome",
                url = "https://monochrome.st",
                kind = AddonSourceKind.MONOCHROME_API,
                enabled = true,
                builtIn = true,
                description = "Lossless Hi-Fi music catalog & API (monochrome.st)",
                apiEndpointHint = "https://monochrome.st",
            ),
            AddonSourceEntry(
                id = ID_MUZO_DATA,
                name = "Muzo Data",
                url = "https://data.kouzu.in",
                kind = AddonSourceKind.MUZO_DATA,
                enabled = true,
                builtIn = true,
                description = "Listening stats sync & OAuth PKCE data source (data.kouzu.in)",
                apiEndpointHint = "https://data.kouzu.in",
            ),
        )
    }
}
