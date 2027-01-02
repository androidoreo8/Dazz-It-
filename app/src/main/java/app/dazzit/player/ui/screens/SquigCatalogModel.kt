package app.dazzit.player.ui.screens

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.dsp.*
import java.io.File
import kotlinx.coroutines.*

/** One shared model index for source and IEM target, another for reviewer target files. */
internal class SquigCatalogModel : ViewModel() {
    private lateinit var store: SquigCatalogStore
    private lateinit var downloads: SquigDownloads
    private var targets = false
    private lateinit var complete: File
    var downloadsReady by mutableStateOf(false)
        private set
    private val books = linkedMapOf<String, List<SquigPhoneEntry>>()
    var index by mutableStateOf(SquigSearch(emptyList()))
        private set
    var saved by mutableStateOf<Map<String, SquigPhoneEntry>>(emptyMap())
        private set
    var count by mutableStateOf(0)
        private set
    var progress by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf<String?>(null)
        private set

    fun open(context: Context, targetFiles: Boolean) {
        if (::store.isInitialized) return
        targets = targetFiles
        val name = if (targets) "targets" else "measurements"
        val directory = File(context.cacheDir, "squig-index/$name")
        store = SquigCatalogStore(directory)
        complete = File(directory, "complete")
        downloads = SquigDownloads(File(context.filesDir, "squig-downloads/$name"), targets)
        progress = "Opening catalog…"
        viewModelScope.launch {
            saved = withContext(Dispatchers.IO) { downloads.entries().associateBy { it.uniqueId } }
            downloadsReady = true
        }
        viewModelScope.launch {
            books.putAll(withContext(Dispatchers.IO) { store.read().groupBy { it.site.baseUrl } })
            rebuild()
            progress = null
            if (books.isEmpty() || !withContext(Dispatchers.IO) { complete.isFile }) refresh()
        }
    }

    private suspend fun rebuild() {
        val snapshot = books.values.toList()
        val (size, search) = withContext(Dispatchers.Default) {
            val rows = snapshot.flatten().distinctBy { it.uniqueId }
            rows.size to SquigSearch(rows)
        }
        count = size
        index = search
    }

    fun refresh(custom: SquigReviewerSite? = null) {
        if (progress != null || !::store.isInitialized) return
        progress = "Checking reviewers…"
        notice = null
        viewModelScope.launch {
            try {
                val firstLoad = books.isEmpty()
                val previous = books.values.map { it.first().site }
                val sites = if (custom != null) listOf(custom) else {
                    val extras = previous.filter { it.origin == SquigSiteOrigin.CUSTOM_SUBDOMAIN }.map { it.subdomain }
                    (SquigLinkCrawler.discoverAllSites(extras, forceRefresh = true) + previous).distinctBy { it.baseUrl }
                }
                var updated = 0
                var checked = 0
                suspend fun collect(batch: List<SquigReviewerSite>) {
                    batch.chunked(8).forEach { group ->
                        val results = group.map { site ->
                            async(Dispatchers.IO) {
                                val rows = try {
                                    SquigLinkCrawler.fetchCatalogBook(site, targets)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    emptyList()
                                }
                                if (rows.isNotEmpty()) store.save(site, rows)
                                site to rows
                            }
                        }.awaitAll()
                        for ((site, rows) in results) {
                            if (rows.isNotEmpty()) {
                                books[site.baseUrl] = rows
                                updated++
                            }
                        }
                        checked += group.size
                        progress = "Checked $checked databases"
                        if (firstLoad && updated > 0 && (count == 0 || checked % 40 == 0)) rebuild()
                    }
                }
                collect(sites)
                // Include published community links learned from this refresh, never guessed hosts.
                if (custom == null) {
                    val seen = sites.mapTo(hashSetOf()) { it.baseUrl }
                    collect(SquigLinkCrawler.discoverAllSites().filter { it.baseUrl !in seen }.take(128))
                }
                if (updated > 0) {
                    rebuild()
                    if (custom == null) withContext(Dispatchers.IO) { runCatching { complete.createNewFile() } }
                }
                notice = when {
                    updated == 0 && custom != null -> "No entries found for ${custom.host}"
                    updated == 0 -> "No updates available. Check your connection."
                    custom != null -> "Added ${custom.host}"
                    else -> "Updated $updated of $checked databases"
                }
            } finally {
                progress = null
            }
        }
    }

    suspend fun load(entry: SquigPhoneEntry): SquigFrCurve? = withContext(Dispatchers.IO) {
        downloads.load(entry) ?: if (targets) SquigLinkCrawler.fetchTarget(entry)
        else SquigLinkCrawler.fetchMeasurementCurve(entry)
    }

    fun changeDownload(entry: SquigPhoneEntry, remove: Boolean) {
        if (saving != null || !::downloads.isInitialized) return
        saving = entry.uniqueId
        notice = null
        viewModelScope.launch {
            try {
                if (remove) {
                    check(withContext(Dispatchers.IO) { downloads.remove(entry) })
                    saved = saved - entry.uniqueId
                } else {
                    val curve = requireNotNull(load(entry))
                    withContext(Dispatchers.IO) { downloads.save(entry, curve) }
                    saved = saved + (entry.uniqueId to entry)
                }
                notice = if (remove) "Removed offline copy" else "Saved for offline use"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = if (remove) "Couldn’t remove offline copy" else "Couldn’t save graph. Check connection and storage."
            } finally {
                saving = null
            }
        }
    }
}
