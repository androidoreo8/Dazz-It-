package app.dazzit.player.core.dsp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

enum class SquigSiteOrigin(val label: String) {
    OFFICIAL_INDEXED("Indexed"),
    COMMUNITY_UNINDEXED("Community"),
    CUSTOM_SUBDOMAIN("Custom"),
}

data class SquigReviewerSite(
    val subdomain: String,
    val displayName: String,
    val baseUrl: String,
    val dataPath: String = "data",
    val origin: SquigSiteOrigin,
) {
    val host: String
        get() = baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
}

data class SquigPhoneEntry(
    val site: SquigReviewerSite,
    val brand: String,
    val model: String,
    val fileKey: String,
    val suffix: String = "",
) {
    val displayLabel: String
        get() = if (model.startsWith(brand, ignoreCase = true)) {
            if (suffix.isNotBlank()) "$model ($suffix)" else model
        } else {
            val base = "$brand $model".trim()
            if (suffix.isNotBlank()) "$base ($suffix)" else base
        }

    val uniqueId: String
        get() = "${site.subdomain}|$fileKey|$suffix"
}

data class FrPoint(
    val freqHz: Float,
    val db: Float,
)

data class SquigFrCurve(
    val id: String,
    val name: String,
    val sourceLabel: String,
    val points: List<FrPoint>,
    val isTarget: Boolean = false,
)

/**
 * Crawls official reviewer databases indexed by https://squig.link/ as well as a built-in catalog
 * of unindexed (name).squig.link community databases and user-added custom subdomains.
 */
object SquigLinkCrawler {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val phoneBookCache = ConcurrentHashMap<String, List<SquigPhoneEntry>>()
    private val curveCache = ConcurrentHashMap<String, SquigFrCurve>()
    @Volatile
    private var cachedDiscoveredSites: List<SquigReviewerSite>? = null

    /**
     * Core reviewers indexed on squig.link (seed list augmented dynamically by crawling squig.link).
     */
    val officialIndexedSeedSites: List<SquigReviewerSite> = listOf(
        site("crinacle", "Crinacle", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("hbb", "HBB (Bad Guy Good Audio)", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("precog", "Precogvision", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("timmyv", "Timmy (Gizaudio)", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("superreview", "Super* Review", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("listener", "Listener", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("mrsmyth", "Mrs. Myth", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("paulwasabii", "Paul Wasabii", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("jaytiss", "Jaytiss", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("tonedeafmonk", "ToneDeafMonk", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("akros", "Akros", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("eliseaudio", "Elise Audio", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("banbeucmas", "Banbeucmas", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("ianfann", "Ian Fann", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("jaysaudio", "Jay's Audio", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("kr0mka", "kr0mka", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("kuulokenurkka", "Kuulokenurkka", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("mmagtech", "MMAGTech", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("regancipher", "Regan Cipher", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("rikudougoku", "RikudouGoku", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("vortexreviews", "Vortex Reviews", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("harpo", "Harpo", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("dunu", "DUNU", SquigSiteOrigin.OFFICIAL_INDEXED),
        site("kefine", "Kefine", SquigSiteOrigin.OFFICIAL_INDEXED),
    )

    /**
     * Built-in curated catalog of well-known community (name).squig.link sites not indexed on the
     * main squig.link directory.
     */
    val unindexedCommunitySites: List<SquigReviewerSite> = listOf(
        site("aftersound", "Aftersound", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("ankramutt", "Ankramutt", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("atechreviews", "Atech Reviews", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("audioamigo", "Audio Amigo", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("audioreviews", "AudioReviews", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("auribus", "Auribus Acoustics", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("bakkwaphile", "Bakkwaphile", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("boizoff", "Boizoff", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("dhrme", "DHRME", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("earphonesarchive", "Earphones Archive", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("gadgetrytech", "GadgetryTech", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("hifigo", "HiFiGo", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("hobbytalk", "Hobby Talk", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("ish", "ISH", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("mobileaudiophile", "Mobile Audiophile", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("oratory", "Oratory Mirror", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("peqdb", "PEQdb", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("sai", "SAI", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("tanchjim", "Tanchjim", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("theheadphonelist", "The Headphone List", SquigSiteOrigin.COMMUNITY_UNINDEXED),
        site("vsg", "VSG (TechPowerUp)", SquigSiteOrigin.COMMUNITY_UNINDEXED),
    )

    private fun site(
        subdomain: String,
        displayName: String,
        origin: SquigSiteOrigin,
        dataPath: String = "data",
    ): SquigReviewerSite = SquigReviewerSite(
        subdomain = subdomain.lowercase(Locale.US),
        displayName = displayName,
        baseUrl = "https://${subdomain.lowercase(Locale.US)}.squig.link",
        dataPath = dataPath,
        origin = origin,
    )

    /**
     * Normalizes a custom user input like `"myreviewer"`, `"myreviewer.squig.link"`, or
     * `"https://myreviewer.squig.link/"` into a valid [SquigReviewerSite].
     */
    fun buildCustomSubdomainSite(rawInput: String): SquigReviewerSite? {
        val cleaned = rawInput
            .trim()
            .lowercase(Locale.US)
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .removeSuffix(".squig.link")
            .trim('.')
        if (cleaned.isEmpty() || !Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$").matches(cleaned)) {
            return null
        }
        val title = cleaned.replaceFirstChar { it.uppercase(Locale.US) }
        return SquigReviewerSite(
            subdomain = cleaned,
            displayName = "$title (Custom)",
            baseUrl = "https://$cleaned.squig.link",
            dataPath = "data",
            origin = SquigSiteOrigin.CUSTOM_SUBDOMAIN,
        )
    }

    /**
     * Crawls https://squig.link/ for all indexed reviewer subdomains and merges them with the
     * curated official seeds, community unindexed list, and any custom user subdomains.
     */
    suspend fun discoverAllSites(
        customSubdomains: List<String> = emptyList(),
        forceRefresh: Boolean = false,
    ): List<SquigReviewerSite> = withContext(Dispatchers.IO) {
        val baseSites = if (!forceRefresh && cachedDiscoveredSites != null) {
            cachedDiscoveredSites!!
        } else {
            val discovered = LinkedHashMap<String, SquigReviewerSite>()
            officialIndexedSeedSites.forEach { discovered[it.subdomain] = it }

            // Crawl squig.link index page + JSON endpoints to pick up newly added indexed reviewers
            val scrapedSubdomains = scrapeSquigDirectorySubdomains()
            scrapedSubdomains.forEach { (sub, label) ->
                if (!discovered.containsKey(sub)) {
                    discovered[sub] = site(sub, label, SquigSiteOrigin.OFFICIAL_INDEXED)
                }
            }

            // Append built-in unindexed community sites if not already present
            unindexedCommunitySites.forEach { community ->
                if (!discovered.containsKey(community.subdomain)) {
                    discovered[community.subdomain] = community
                }
            }

            discovered.values.toList().also { cachedDiscoveredSites = it }
        }

        if (customSubdomains.isEmpty()) return@withContext baseSites

        val merged = LinkedHashMap<String, SquigReviewerSite>()
        baseSites.forEach { merged[it.subdomain] = it }
        customSubdomains.mapNotNull { buildCustomSubdomainSite(it) }.forEach { custom ->
            if (!merged.containsKey(custom.subdomain)) {
                merged[custom.subdomain] = custom
            }
        }
        merged.values.toList()
    }

    private fun scrapeSquigDirectorySubdomains(): List<Pair<String, String>> {
        val found = LinkedHashMap<String, String>()
        val urls = listOf(
            "https://squig.link/squigsites.json",
            "https://squig.link/data/sites.json",
            "https://squig.link/",
        )
        val subdomainRegex = Regex("""https?://([a-z0-9][a-z0-9-]{0,40})\.squig\.link""", RegexOption.IGNORE_CASE)
        for (url in urls) {
            val body = fetchString(url) ?: continue
            // Try JSON first
            if (body.trimStart().startsWith("[") || body.trimStart().startsWith("{")) {
                runCatching {
                    val arr = if (body.trimStart().startsWith("[")) {
                        JSONArray(body)
                    } else {
                        JSONObject(body).optJSONArray("sites") ?: JSONArray()
                    }
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val rawUrl = obj.optString("url", obj.optString("link", ""))
                        val name = obj.optString("name", obj.optString("username", "")).trim()
                        val match = subdomainRegex.find(rawUrl)
                        val sub = match?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
                            ?: obj.optString("username", "").lowercase(Locale.US).takeIf { it.isNotBlank() }
                        if (!sub.isNullOrBlank() && sub != "www" && sub != "api") {
                            found.putIfAbsent(sub, name.ifBlank { sub.replaceFirstChar { it.uppercase(Locale.US) } })
                        }
                    }
                }
            }
            // Regex fallback across HTML/JSON text
            subdomainRegex.findAll(body).forEach { m ->
                val sub = m.groupValues[1].lowercase(Locale.US)
                if (sub != "www" && sub != "api" && sub != "cdn") {
                    found.putIfAbsent(sub, sub.replaceFirstChar { it.uppercase(Locale.US) })
                }
            }
        }
        return found.entries.map { it.key to it.value }
    }

    /**
     * Fetches and parses `phone_book.json` from a specific reviewer site.
     */
    suspend fun fetchSitePhoneBook(
        site: SquigReviewerSite,
        forceRefresh: Boolean = false,
    ): List<SquigPhoneEntry> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            phoneBookCache[site.subdomain]?.let { return@withContext it }
        }
        val candidatePaths = listOf(
            "${site.baseUrl}/${site.dataPath}/phone_book.json",
            "${site.baseUrl}/data_5128/phone_book.json",
            "${site.baseUrl}/lab/data/phone_book.json",
        )
        for (url in candidatePaths) {
            val raw = fetchString(url) ?: continue
            val parsed = parsePhoneBookJson(site, raw)
            if (parsed.isNotEmpty()) {
                phoneBookCache[site.subdomain] = parsed
                return@withContext parsed
            }
        }
        emptyList()
    }

    /**
     * Crawls multiple reviewer databases in parallel (bounded concurrency) and searches for matching
     * IEMs/headphones across official indexed sites, community unindexed sites, and custom subdomains.
     */
    suspend fun crawlAndSearch(
        query: String,
        sites: List<SquigReviewerSite>,
        maxSitesToCrawl: Int = 18,
    ): List<SquigPhoneEntry> = coroutineScope {
        val tokens = query.trim().lowercase(Locale.US).split(Regex("\\s+")).filter { it.isNotBlank() }
        val targetSites = sites.take(maxSitesToCrawl)
        val semaphore = Semaphore(6)
        val books = targetSites.map { targetSite ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    runCatching { fetchSitePhoneBook(targetSite) }.getOrDefault(emptyList())
                }
            }
        }.awaitAll().flatten()

        if (tokens.isEmpty()) {
            books.take(80)
        } else {
            books.filter { entry ->
                val haystack = "${entry.brand} ${entry.model} ${entry.suffix} ${entry.site.displayName} ${entry.site.subdomain}"
                    .lowercase(Locale.US)
                tokens.all { token -> haystack.contains(token) }
            }.sortedWith(
                compareByDescending<SquigPhoneEntry> {
                    it.displayLabel.lowercase(Locale.US).startsWith(tokens.first())
                }.thenBy { it.displayLabel.length }
            ).take(120)
        }
    }

    /**
     * Parses a standard CrinGraph / Squig.link `phone_book.json` array.
     */
    fun parsePhoneBookJson(site: SquigReviewerSite, jsonText: String): List<SquigPhoneEntry> {
        val out = mutableListOf<SquigPhoneEntry>()
        val root = runCatching { JSONArray(jsonText.trim().trimStart('\uFEFF')) }.getOrNull() ?: return emptyList()
        for (i in 0 until root.length()) {
            val brandObj = root.optJSONObject(i) ?: continue
            val brandName = brandObj.optString("name", "").trim()
            val phones = brandObj.optJSONArray("phones") ?: continue
            for (j in 0 until phones.length()) {
                val phoneObj = phones.optJSONObject(j) ?: continue
                val modelName = phoneObj.optString("name", "").trim()
                if (modelName.isEmpty()) continue
                val fileAny = phoneObj.opt("file")
                val suffixAny = phoneObj.opt("suffix")
                when (fileAny) {
                    is String -> {
                        if (fileAny.isNotBlank()) {
                            out.add(
                                SquigPhoneEntry(
                                    site = site,
                                    brand = brandName,
                                    model = modelName,
                                    fileKey = fileAny.trim(),
                                    suffix = (suffixAny as? String).orEmpty().trim(),
                                ),
                            )
                        }
                    }
                    is JSONArray -> {
                        val suffixArr = suffixAny as? JSONArray
                        for (k in 0 until fileAny.length()) {
                            val fk = fileAny.optString(k, "").trim()
                            if (fk.isNotBlank()) {
                                val suf = suffixArr?.optString(k, "").orEmpty().trim()
                                out.add(
                                    SquigPhoneEntry(
                                        site = site,
                                        brand = brandName,
                                        model = modelName,
                                        fileKey = fk,
                                        suffix = suf,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    /**
     * Fetches a measurement curve (averaging L/R channels when available, otherwise single `.txt`)
     * and normalizes it to 0 dB at 1000 Hz.
     */
    suspend fun fetchMeasurementCurve(entry: SquigPhoneEntry): SquigFrCurve? = withContext(Dispatchers.IO) {
        curveCache[entry.uniqueId]?.let { return@withContext it }

        val encodedBase = encodeFileSegment(entry.fileKey)
        val encodedL = encodeFileSegment("${entry.fileKey} L")
        val encodedR = encodeFileSegment("${entry.fileKey} R")
        val prefix = "${entry.site.baseUrl}/${entry.site.dataPath}"

        val leftRaw = fetchString("$prefix/$encodedL.txt")
        val rightRaw = fetchString("$prefix/$encodedR.txt")
        val leftPts = leftRaw?.let(::parseFrText).orEmpty()
        val rightPts = rightRaw?.let(::parseFrText).orEmpty()

        val merged = when {
            leftPts.isNotEmpty() && rightPts.isNotEmpty() -> averageCurves(leftPts, rightPts)
            leftPts.isNotEmpty() -> leftPts
            rightPts.isNotEmpty() -> rightPts
            else -> fetchString("$prefix/$encodedBase.txt")?.let(::parseFrText).orEmpty()
        }
        if (merged.size < 8) return@withContext null

        val normalized = normalizeCurveAt1kHz(merged)
        SquigFrCurve(
            id = entry.uniqueId,
            name = entry.displayLabel,
            sourceLabel = "${entry.site.subdomain}.squig.link",
            points = normalized,
            isTarget = false,
        ).also { curveCache[entry.uniqueId] = it }
    }

    /**
     * Parses tab-, space-, or comma-separated FR `.txt` files (`freqHz db`).
     */
    fun parseFrText(rawText: String): List<FrPoint> {
        val points = mutableListOf<FrPoint>()
        val splitRegex = Regex("[\\s,;]+")
        rawText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim().trimStart('\uFEFF')
            if (line.isEmpty() || line.startsWith("*") || line.startsWith("#") || line.startsWith("Freq", ignoreCase = true)) {
                return@forEach
            }
            val parts = line.split(splitRegex)
            if (parts.size < 2) return@forEach
            val freq = parts[0].toFloatOrNull() ?: return@forEach
            val db = parts[1].toFloatOrNull() ?: return@forEach
            if (freq.isFinite() && db.isFinite() && freq in 1f..40_000f && db in -120f..160f) {
                points.add(FrPoint(freq, db))
            }
        }
        return points.sortedBy { it.freqHz }.distinctBy { it.freqHz }
    }

    fun normalizeCurveAt1kHz(points: List<FrPoint>): List<FrPoint> {
        if (points.isEmpty()) return emptyList()
        val refDb = SquigAutoEq.interpolateDb(points, 1000f)
        return points.map { FrPoint(it.freqHz, it.db - refDb) }
    }

    private fun averageCurves(left: List<FrPoint>, right: List<FrPoint>): List<FrPoint> {
        return left.map { pt ->
            val rDb = SquigAutoEq.interpolateDb(right, pt.freqHz)
            FrPoint(pt.freqHz, (pt.db + rDb) * 0.5f)
        }
    }

    private fun encodeFileSegment(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    private fun fetchString(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Dazzit-SquigCrawler/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            resp.body?.string()
        }
    }.getOrNull()

    /**
     * Built-in canonical audiophile target curves normalized to 0 dB @ 1 kHz so users always have
     * instant graph previews and AutoEQ targets alongside crawled reviewer curves.
     */
    val builtInTargets: List<SquigFrCurve> = listOf(
        makeTarget(
            id = "harman_ie_2019v2",
            name = "Harman IE 2019v2",
            anchors = listOf(
                20f to 6.8f, 30f to 7.4f, 45f to 7.6f, 60f to 7.2f, 80f to 6.3f,
                100f to 5.0f, 150f to 2.7f, 200f to 1.2f, 300f to 0.3f, 500f to 0.0f,
                1000f to 0.0f, 1500f to 2.2f, 2000f to 5.4f, 2500f to 8.2f, 3000f to 9.8f,
                3500f to 9.4f, 4000f to 8.2f, 5000f to 7.1f, 6000f to 6.0f, 8000f to 5.2f,
                10000f to 3.4f, 12500f to 1.8f, 16000f to -1.2f, 20000f to -4.5f,
            ),
        ),
        makeTarget(
            id = "ief_neutral_2023",
            name = "IEF Neutral 2023",
            anchors = listOf(
                20f to 0.8f, 40f to 0.8f, 80f to 0.6f, 150f to 0.3f, 300f to 0.1f,
                500f to 0.0f, 1000f to 0.0f, 1500f to 1.8f, 2000f to 4.2f, 2500f to 6.8f,
                3000f to 8.0f, 3500f to 7.6f, 4000f to 6.8f, 5000f to 6.0f, 6000f to 5.4f,
                8000f to 4.2f, 10000f to 2.8f, 13000f to 1.2f, 16000f to -0.8f, 20000f to -3.0f,
            ),
        ),
        makeTarget(
            id = "jm1_meta_5128",
            name = "JM-1 / Meta (DF Tilted)",
            anchors = listOf(
                20f to 5.2f, 40f to 4.9f, 80f to 4.1f, 150f to 2.6f, 250f to 1.4f,
                500f to 0.5f, 1000f to 0.0f, 1500f to 1.5f, 2000f to 3.8f, 2500f to 6.0f,
                3000f to 7.2f, 3500f to 7.0f, 4000f to 6.2f, 5000f to 5.1f, 6000f to 4.4f,
                8000f to 3.2f, 10000f to 1.6f, 14000f to -0.8f, 20000f to -3.6f,
            ),
        ),
        makeTarget(
            id = "harman_oe_2018",
            name = "Harman OE 2018",
            anchors = listOf(
                20f to 5.5f, 40f to 5.6f, 80f to 4.7f, 120f to 3.1f, 200f to 1.2f,
                400f to 0.2f, 1000f to 0.0f, 1500f to 1.9f, 2000f to 4.7f, 2800f to 7.8f,
                3200f to 8.4f, 4000f to 7.2f, 5000f to 5.8f, 6500f to 4.6f, 8000f to 3.8f,
                10000f to 2.2f, 15000f to -1.5f, 20000f to -5.0f,
            ),
        ),
        makeTarget(
            id = "flat_0db",
            name = "Flat Reference (0 dB)",
            anchors = listOf(
                1f to 0f, 20f to 0f, 100f to 0f, 1000f to 0f, 10000f to 0f, 20000f to 0f, 28000f to 0f,
            ),
        ),
    )

    private fun makeTarget(id: String, name: String, anchors: List<Pair<Float, Float>>): SquigFrCurve {
        val raw = anchors.map { FrPoint(it.first, it.second) }
        return SquigFrCurve(
            id = id,
            name = name,
            sourceLabel = "Squig.link Target",
            points = normalizeCurveAt1kHz(raw),
            isTarget = true,
        )
    }
}
