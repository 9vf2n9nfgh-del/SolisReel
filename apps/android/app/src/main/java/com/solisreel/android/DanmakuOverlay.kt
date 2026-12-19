package com.solisreel.android

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

data class DanmakuItem(
    val timeMs: Long,
    val text: String,
    val colorInt: Int = 0xFFFFFFFF.toInt()
)

data class DanmakuFetchResult(
    val items: List<DanmakuItem>,
    val source: String
)

private val SIZE_AND_SPEC_REGEX = Regex(
    """(?i)(?:\[\s*\d+(?:\.\d+)?\s*(?:TB|GB|MB|KB)\s*\]|\b\d+(?:\.\d+)?\s*(?:TB|GB|MB|KB)\b|\b(?:4320|2160|1440|1080|720|540|480|360)[pi]\b|\b[248]k\b|\b[xh]\.?26[45]\b|\bhevc\b|\bav1\b|\b(?:8|10|12)\s*-?bit\b|\b(?:24|25|30|50|60|120)\s*fps\b|\bhdr\d*\b|\bdolby\b|\batmos\b|\baac\b|\bflac\b|\bopus\b|\bddp?\d*(?:\.\d+)?\b|\bdts(?:-hd)?\b)"""
)
private val EP_SEASON_REGEX = Regex("""S\d+E0*(\d+)""", RegexOption.IGNORE_CASE)
private val EP_TAG_REGEX = Regex("""(?:^|[^a-z0-9])E[Pp]?0*(\d+)""", RegexOption.IGNORE_CASE)
private val EP_CN_REGEX = Regex("""第\s*0*(\d+)\s*[集话話期]""")
private val FALLBACK_NUMBER_REGEX = Regex("""\d+""")
private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
private val RANGE_REGEX = Regex("""(\d+)\s*[-~—至到]\s*(\d+)""")
private val BILI_XML_ITEM_REGEX = Regex("""<d\s+p="([^"]+)">([^<]+)</d>""")

fun extractEpisodeNumber(episodeTitle: String): Int {
    val sanitized = SIZE_AND_SPEC_REGEX.replace(episodeTitle, " ")

    EP_SEASON_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
        if (it > 0) return it
    }
    EP_TAG_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
        if (it > 0) return it
    }
    EP_CN_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
        if (it > 0) return it
    }

    return FALLBACK_NUMBER_REGEX.findAll(sanitized)
        .mapNotNull { it.value.toIntOrNull() }
        .filter { it in 1..2000 }
        .lastOrNull() ?: 1
}

object DanmakuFetcher {
    private const val MAX_CACHE_EPISODES = 30
    private const val MAX_DANMAKU_COUNT = 2000
    private const val MAX_TENCENT_SEGMENTS = 45
    private const val TIMEOUT_MS = 5000
    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private const val TENCENT_API_HOST = "https://" + "pbaccess.video.qq.com"
    private const val TENCENT_DM_HOST = "https://" + "dm.video.qq.com"
    private const val TENCENT_ORIGIN = "https://" + "v.qq.com"
    private const val BILI_API_HOST = "https://" + "api.bilibili.com"
    private const val BILI_COMMENT_HOST = "https://" + "comment.bilibili.com"
    private const val BILI_REFERER = "https://" + "www.bilibili.com/"

    private val cache = ConcurrentHashMap<String, DanmakuFetchResult>()

    fun fetchDanmaku(
        rawTitle: String,
        episodeTitle: String,
        customApiBase: String = ""
    ): DanmakuFetchResult {
        val cleanTitle = MetadataScraper.cleanTitleForSearch(rawTitle).trim()
        if (cleanTitle.isEmpty()) return DanmakuFetchResult(emptyList(), "内置弹幕")

        val episodeNum = extractEpisodeNumber(episodeTitle)
        val trimmedCustom = customApiBase.trim().trimEnd('/')
        val cacheKey = "$trimmedCustom|$cleanTitle#$episodeNum"
        cache[cacheKey]?.let { return it }

        if (trimmedCustom.startsWith("http", ignoreCase = true)) {
            val normalizedBase = if (trimmedCustom.endsWith("/api/v2", ignoreCase = true)) {
                trimmedCustom
            } else {
                "$trimmedCustom/api/v2"
            }
            val customItems = runCatching {
                fetchFromDandanCompatible(normalizedBase, cleanTitle, episodeNum)
            }.getOrDefault(emptyList())
            if (customItems.isNotEmpty()) {
                val res = DanmakuFetchResult(items = customItems, source = "自定义弹幕API")
                putCache(cacheKey, res)
                return res
            }
        }

        val tencentItems = runCatching {
            fetchFromTencent(cleanTitle, episodeNum)
        }.getOrDefault(emptyList())
        if (tencentItems.isNotEmpty()) {
            val res = DanmakuFetchResult(items = tencentItems, source = "腾讯视频")
            putCache(cacheKey, res)
            return res
        }

        val biliItems = runCatching {
            fetchFromBilibili(cleanTitle, episodeNum)
        }.getOrDefault(emptyList())
        if (biliItems.isNotEmpty()) {
            val res = DanmakuFetchResult(items = biliItems, source = "B站")
            putCache(cacheKey, res)
            return res
        }

        return DanmakuFetchResult(emptyList(), "内置弹幕(腾讯/B站)")
    }

    private fun putCache(key: String, value: DanmakuFetchResult) {
        if (cache.size >= MAX_CACHE_EPISODES && !cache.containsKey(key)) {
            cache.keys.firstOrNull()?.let { cache.remove(it) }
        }
        cache[key] = value
    }

    private fun fetchFromDandanCompatible(
        apiBase: String,
        animeTitle: String,
        episodeNum: Int
    ): List<DanmakuItem> {
        val episodeId = searchEpisodeId(apiBase, animeTitle, episodeNum)
        if (episodeId <= 0L) return emptyList()
        return fetchComments(apiBase, episodeId)
    }

    private fun searchEpisodeId(apiBase: String, animeTitle: String, episodeNum: Int): Long {
        val encodedAnime = URLEncoder.encode(animeTitle, "UTF-8")
        val encodedEpisode = URLEncoder.encode(episodeNum.toString(), "UTF-8")
        val url = "$apiBase/search/episodes?anime=$encodedAnime&episode=$encodedEpisode"
        val body = httpGet(url) ?: return 0L
        val root = JSONObject(body)
        val animes = root.optJSONArray("animes") ?: return 0L
        if (animes.length() == 0) return 0L

        var fallbackEpisodeId = 0L
        for (a in 0 until animes.length()) {
            val anime = animes.optJSONObject(a) ?: continue
            val episodes = anime.optJSONArray("episodes") ?: continue
            for (e in 0 until episodes.length()) {
                val ep = episodes.optJSONObject(e) ?: continue
                val epId = ep.optLong("episodeId", 0L)
                if (epId <= 0L) continue
                if (fallbackEpisodeId == 0L) fallbackEpisodeId = epId

                val epNumField = ep.optString("episodeNumber", "").trim().toIntOrNull()
                if (epNumField == episodeNum) return epId

                val epTitle = ep.optString("episodeTitle", "")
                if (epTitle.isNotBlank() && extractEpisodeNumber(epTitle) == episodeNum) {
                    return epId
                }
            }
        }
        return fallbackEpisodeId
    }

    private fun fetchComments(apiBase: String, episodeId: Long): List<DanmakuItem> {
        val url = "$apiBase/comment/$episodeId?withRelated=true"
        val body = httpGet(url) ?: return emptyList()
        val root = JSONObject(body)
        val comments = root.optJSONArray("comments") ?: return emptyList()
        val result = ArrayList<DanmakuItem>(minOf(comments.length(), MAX_DANMAKU_COUNT))
        for (i in 0 until comments.length()) {
            val obj = comments.optJSONObject(i) ?: continue
            val text = obj.optString("m", "").trim()
            if (text.isEmpty()) continue
            val p = obj.optString("p", "")
            val parts = p.split(",")
            val timeSec = parts.getOrNull(0)?.toDoubleOrNull() ?: continue
            val timeMs = (timeSec * 1000.0).toLong().coerceAtLeast(0L)
            val rawColor = parts.getOrNull(2)?.toLongOrNull()
            val colorInt = if (rawColor != null) {
                (0xFF000000L or (rawColor and 0xFFFFFFL)).toInt()
            } else {
                0xFFFFFFFF.toInt()
            }
            result.add(DanmakuItem(timeMs = timeMs, text = text, colorInt = colorInt))
        }
        return result.sortedBy { it.timeMs }.take(MAX_DANMAKU_COUNT)
    }

    private fun fetchFromTencent(cleanTitle: String, episodeNum: Int): List<DanmakuItem> {
        val cid = searchTencentCid(cleanTitle) ?: return emptyList()
        val vid = fetchTencentVid(cid, episodeNum) ?: return emptyList()
        return fetchTencentBarrage(vid)
    }

    private fun tencentHeaders(): Map<String, String> = mapOf(
        "User-Agent" to WEB_UA,
        "Origin" to TENCENT_ORIGIN,
        "Referer" to "$TENCENT_ORIGIN/",
        "Accept" to "application/json"
    )

    private fun searchTencentCid(cleanTitle: String): String? {
        val payload = JSONObject().apply {
            put("version", "24072901")
            put("clientType", 1)
            put("filterValue", "")
            put("uuid", UUID.randomUUID().toString())
            put("retry", 0)
            put("query", cleanTitle)
            put("pagenum", 0)
            put("pagesize", 10)
            put("queryFrom", 0)
            put("searchDatakey", "")
            put("transInfo", "")
            put("isneedQc", true)
            put("preQid", "")
            put("adClientInfo", "")
            put("extraInfo", JSONObject().apply {
                put("isNewMarkLabel", "1")
                put("multi_terminal_pc", "1")
            })
        }
        val url = "$TENCENT_API_HOST/trpc.videosearch.mobile_search.MultiTerminalSearch/MbSearch?vplatform=2"
        val body = httpPostJson(url, payload.toString(), tencentHeaders()) ?: return null
        val root = JSONObject(body)
        val areaBoxList = root.optJSONObject("data")?.optJSONArray("areaBoxList") ?: return null

        val targetNorm = normalizeForMatch(cleanTitle)
        var bestCid: String? = null
        var bestScore = -1

        for (b in 0 until areaBoxList.length()) {
            val box = areaBoxList.optJSONObject(b) ?: continue
            val itemList = box.optJSONArray("itemList") ?: continue
            for (i in 0 until itemList.length()) {
                val item = itemList.optJSONObject(i) ?: continue
                val cid = item.optJSONObject("doc")?.optString("id", "").orEmpty().trim()
                if (cid.length < 8 || cid.contains("http", ignoreCase = true)) continue
                val rawItemTitle = item.optJSONObject("videoInfo")?.optString("title", "").orEmpty()
                val itemTitle = normalizeForMatch(stripHtml(rawItemTitle))
                if (itemTitle.isEmpty()) continue

                val score = when {
                    itemTitle == targetNorm -> 100
                    itemTitle.contains(targetNorm) || targetNorm.contains(itemTitle) -> 60
                    else -> 10
                }
                if (score > bestScore) {
                    bestScore = score
                    bestCid = cid
                }
            }
        }
        return bestCid
    }

    private fun fetchTencentVid(cid: String, episodeNum: Int): String? {
        val url =
            "$TENCENT_API_HOST/trpc.universal_backend_service.page_server_rpc.PageServer/GetPageData?video_appid=3000010&vplatform=2&vversion_name=8.2.96"

        fun buildBody(pageContext: String): String {
            return JSONObject().apply {
                put("page_params", JSONObject().apply {
                    put("req_from", "web_vsite")
                    put("page_id", "vsite_episode_list")
                    put("page_type", "detail_operation")
                    put("id_type", "1")
                    put("page_size", "")
                    put("cid", cid)
                    put("vid", "")
                    put("lid", "")
                    put("page_num", "")
                    put("page_context", pageContext)
                    put("detail_page_type", "1")
                })
                put("has_cache", 1)
            }.toString()
        }

        val firstResp = httpPostJson(url, buildBody(""), tencentHeaders()) ?: return null
        val firstRoot = JSONObject(firstResp)
        val firstModule = extractLastTencentModule(firstRoot) ?: return null
        val firstItems = firstModule.optJSONObject("item_data_lists")?.optJSONArray("item_datas")

        val firstMatch = matchTencentEpisode(firstItems, episodeNum)
        if (firstMatch.exactVid != null) return firstMatch.exactVid

        val tabsRaw = firstModule.optJSONObject("module_params")?.optString("tabs", "").orEmpty()
        if (tabsRaw.startsWith("[")) {
            val tabs = runCatching { JSONArray(tabsRaw) }.getOrNull()
            if (tabs != null && tabs.length() > 1) {
                val candidateContexts = ArrayList<String>()
                val fallbackContexts = ArrayList<String>()
                for (t in 1 until tabs.length()) {
                    val tab = tabs.optJSONObject(t) ?: continue
                    val pageCtx = tab.optString("page_context", "")
                    if (pageCtx.isBlank()) continue
                    val tabText = tab.optString("text", "")
                    val rangeMatch = RANGE_REGEX.find(tabText)
                    val start = rangeMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                    val end = rangeMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
                    if (start != null && end != null && episodeNum in start..end) {
                        candidateContexts.add(pageCtx)
                    } else {
                        fallbackContexts.add(pageCtx)
                    }
                }
                val toFetch = if (candidateContexts.isNotEmpty()) {
                    candidateContexts
                } else {
                    fallbackContexts.take(3)
                }
                for (ctx in toFetch) {
                    val resp = httpPostJson(url, buildBody(ctx), tencentHeaders()) ?: continue
                    val mod = extractLastTencentModule(JSONObject(resp)) ?: continue
                    val items = mod.optJSONObject("item_data_lists")?.optJSONArray("item_datas")
                    val match = matchTencentEpisode(items, episodeNum)
                    if (match.exactVid != null) return match.exactVid
                }
            }
        }
        return firstMatch.fallbackVid
    }

    private fun extractLastTencentModule(root: JSONObject): JSONObject? {
        val moduleList = root.optJSONObject("data")?.optJSONArray("module_list_datas") ?: return null
        if (moduleList.length() == 0) return null
        val lastGroup = moduleList.optJSONObject(moduleList.length() - 1) ?: return null
        val moduleDatas = lastGroup.optJSONArray("module_datas") ?: return null
        if (moduleDatas.length() == 0) return null
        return moduleDatas.optJSONObject(moduleDatas.length() - 1)
    }

    private data class EpisodeMatch(val exactVid: String?, val fallbackVid: String?)

    private fun matchTencentEpisode(items: JSONArray?, episodeNum: Int): EpisodeMatch {
        if (items == null) return EpisodeMatch(null, null)
        var fallbackVid: String? = null
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val vid = item.optString("item_id", "").trim()
            if (vid.isEmpty()) continue
            val params = item.optJSONObject("item_params")
            val unionTitle = params?.optString("union_title", "").orEmpty()
            val title = params?.optString("title", "").orEmpty()
            val cTitle = params?.optString("c_title_output", "").orEmpty()
            val combined = "$title $unionTitle $cTitle"
            if (isTrailerTitle(combined)) continue

            if (fallbackVid == null) fallbackVid = vid

            val directNum = title.trim().toIntOrNull() ?: cTitle.trim().toIntOrNull()
            if (directNum == episodeNum) return EpisodeMatch(vid, fallbackVid)
            if (unionTitle.isNotBlank() && extractEpisodeNumber(unionTitle) == episodeNum) {
                return EpisodeMatch(vid, fallbackVid)
            }
        }
        return EpisodeMatch(null, fallbackVid)
    }

    private fun fetchTencentBarrage(vid: String): List<DanmakuItem> {
        val baseUrl = "$TENCENT_DM_HOST/barrage/base/$vid"
        val baseBody = httpGet(baseUrl, tencentHeaders()) ?: return emptyList()
        val baseJson = JSONObject(baseBody)
        val segIndex = baseJson.optJSONObject("segment_index") ?: return emptyList()

        val allSegments = ArrayList<Pair<Long, String>>()
        val keys = segIndex.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val segObj = segIndex.optJSONObject(key) ?: continue
            val segName = segObj.optString("segment_name", "").trim()
            if (segName.isEmpty()) continue
            val segStart = key.toLongOrNull() ?: segObj.optString("segment_start", "").toLongOrNull() ?: 0L
            allSegments.add(segStart to segName)
        }
        if (allSegments.isEmpty()) return emptyList()
        allSegments.sortBy { it.first }

        val selectedSegments = if (allSegments.size <= MAX_TENCENT_SEGMENTS) {
            allSegments
        } else {
            val step = allSegments.size.toDouble() / MAX_TENCENT_SEGMENTS.toDouble()
            (0 until MAX_TENCENT_SEGMENTS).map { idx ->
                allSegments[(idx * step).toInt().coerceAtMost(allSegments.lastIndex)]
            }
        }

        val headers = tencentHeaders()
        val executor = Executors.newFixedThreadPool(6)
        val collected = ArrayList<DanmakuItem>()
        try {
            val tasks = selectedSegments.map { (_, segName) ->
                Callable<List<DanmakuItem>> {
                    val segUrl = "$TENCENT_DM_HOST/barrage/segment/$vid/$segName"
                    val segBody = httpGet(segUrl, headers) ?: return@Callable emptyList()
                    parseTencentSegment(segBody)
                }
            }
            val futures = executor.invokeAll(tasks, 12, TimeUnit.SECONDS)
            for (f in futures) {
                if (!f.isCancelled) {
                    runCatching { f.get() }.getOrNull()?.let { collected.addAll(it) }
                }
            }
        } finally {
            executor.shutdownNow()
        }

        if (collected.isEmpty()) return emptyList()
        return dedupeAndCap(collected)
    }

    private fun parseTencentSegment(segBody: String): List<DanmakuItem> {
        val root = runCatching { JSONObject(segBody) }.getOrNull() ?: return emptyList()
        val list = root.optJSONArray("barrage_list") ?: return emptyList()
        val out = ArrayList<DanmakuItem>(list.length())
        for (i in 0 until list.length()) {
            val obj = list.optJSONObject(i) ?: continue
            val text = obj.optString("content", "").trim()
            if (text.isEmpty()) continue
            val timeMs = obj.optString("time_offset", "").toLongOrNull()
                ?: obj.optLong("time_offset", -1L)
            if (timeMs < 0L) continue
            val colorInt = parseTencentColor(obj.optString("content_style", ""))
            out.add(DanmakuItem(timeMs = timeMs, text = text, colorInt = colorInt))
        }
        return out
    }

    private fun parseTencentColor(styleRaw: String): Int {
        if (styleRaw.isBlank()) return 0xFFFFFFFF.toInt()
        val styleObj = runCatching { JSONObject(styleRaw) }.getOrNull() ?: return 0xFFFFFFFF.toInt()
        val hex = styleObj.optString("color", "").trim().removePrefix("#")
        if (hex.length == 6) {
            val rgb = hex.toLongOrNull(16)
            if (rgb != null) return (0xFF000000L or rgb).toInt()
        }
        return 0xFFFFFFFF.toInt()
    }

    private fun fetchFromBilibili(cleanTitle: String, episodeNum: Int): List<DanmakuItem> {
        val seasonId = searchBilibiliSeasonId(cleanTitle) ?: return emptyList()
        val cid = fetchBilibiliCid(seasonId, episodeNum) ?: return emptyList()
        return fetchBilibiliXmlDanmaku(cid)
    }

    private fun biliHeaders(): Map<String, String> = mapOf(
        "User-Agent" to WEB_UA,
        "Referer" to BILI_REFERER,
        "Accept" to "application/json, text/xml, */*",
        "Cookie" to "buvid3=${UUID.randomUUID()}infoc;"
    )

    private fun searchBilibiliSeasonId(cleanTitle: String): Long? {
        val encoded = URLEncoder.encode(cleanTitle, "UTF-8")
        val targetNorm = normalizeForMatch(cleanTitle)
        val headers = biliHeaders()

        for (searchType in listOf("media_bangumi", "media_ft")) {
            val url = "$BILI_API_HOST/x/web-interface/search/type?search_type=$searchType&keyword=$encoded"
            val body = httpGet(url, headers) ?: continue
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val results = root.optJSONObject("data")?.optJSONArray("result") ?: continue
            if (results.length() == 0) continue

            var bestSeasonId: Long? = null
            var bestScore = -1
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val sid = item.optLong("season_id", 0L)
                if (sid <= 0L) continue
                val title = normalizeForMatch(stripHtml(item.optString("title", "")))
                val score = when {
                    title == targetNorm -> 100
                    title.contains(targetNorm) || targetNorm.contains(title) -> 60
                    else -> 10
                }
                if (score > bestScore) {
                    bestScore = score
                    bestSeasonId = sid
                }
            }
            if (bestSeasonId != null) return bestSeasonId
        }
        return null
    }

    private fun fetchBilibiliCid(seasonId: Long, episodeNum: Int): Long? {
        val url = "$BILI_API_HOST/pgc/web/season/section?season_id=$seasonId"
        val body = httpGet(url, biliHeaders()) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val resultObj = root.optJSONObject("result") ?: return null
        val episodes = resultObj.optJSONObject("main_section")?.optJSONArray("episodes")
            ?: resultObj.optJSONArray("section")?.optJSONObject(0)?.optJSONArray("episodes")
            ?: return null
        if (episodes.length() == 0) return null

        var fallbackCid: Long? = null
        for (i in 0 until episodes.length()) {
            val ep = episodes.optJSONObject(i) ?: continue
            val cid = ep.optLong("cid", 0L)
            if (cid <= 0L) continue
            val title = ep.optString("title", "")
            val longTitle = ep.optString("long_title", "")
            if (isTrailerTitle("$title $longTitle")) continue

            if (fallbackCid == null) fallbackCid = cid

            if (title.trim().toIntOrNull() == episodeNum) return cid
            if (title.isNotBlank() && extractEpisodeNumber(title) == episodeNum) return cid
        }
        val byIndex = episodes.optJSONObject(episodeNum - 1)?.optLong("cid", 0L) ?: 0L
        if (byIndex > 0L) return byIndex
        return fallbackCid
    }

    private fun fetchBilibiliXmlDanmaku(cid: Long): List<DanmakuItem> {
        val url = "$BILI_COMMENT_HOST/$cid.xml"
        val xml = httpGetXmlDecompressed(url, biliHeaders()) ?: return emptyList()
        val items = ArrayList<DanmakuItem>()
        for (m in BILI_XML_ITEM_REGEX.findAll(xml)) {
            val pAttr = m.groupValues[1]
            val rawText = unescapeXml(m.groupValues[2]).trim()
            if (rawText.isEmpty()) continue
            val parts = pAttr.split(",")
            val timeSec = parts.getOrNull(0)?.toDoubleOrNull() ?: continue
            val timeMs = (timeSec * 1000.0).toLong().coerceAtLeast(0L)
            val rawColor = parts.getOrNull(3)?.toLongOrNull()
            val colorInt = if (rawColor != null) {
                (0xFF000000L or (rawColor and 0xFFFFFFL)).toInt()
            } else {
                0xFFFFFFFF.toInt()
            }
            items.add(DanmakuItem(timeMs = timeMs, text = rawText, colorInt = colorInt))
        }
        if (items.isEmpty()) return emptyList()
        return dedupeAndCap(items)
    }

    private fun dedupeAndCap(raw: List<DanmakuItem>): List<DanmakuItem> {
        val sorted = raw.sortedBy { it.timeMs }
        val seen = HashSet<String>(minOf(sorted.size, MAX_DANMAKU_COUNT))
        val out = ArrayList<DanmakuItem>(minOf(sorted.size, MAX_DANMAKU_COUNT))
        for (item in sorted) {
            val key = "${item.timeMs / 1000L}|${item.text}"
            if (seen.add(key)) {
                out.add(item)
                if (out.size >= MAX_DANMAKU_COUNT) break
            }
        }
        return out
    }

    private fun stripHtml(text: String): String = HTML_TAG_REGEX.replace(text, "").trim()

    private fun normalizeForMatch(text: String): String {
        return text.lowercase()
            .replace(Regex("""[\s\-_:：·,，.。!！?？()（）\[\]【】《》]"""), "")
    }

    private fun isTrailerTitle(text: String): Boolean {
        return text.contains("预告") || text.contains("花絮") || text.contains("彩蛋") ||
            text.contains("抢先看") || text.contains("特辑") || text.contains("片花")
    }

    private fun unescapeXml(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
    }

    private fun httpGet(urlStr: String, extraHeaders: Map<String, String> = emptyMap()): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", WEB_UA)
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            if (conn.responseCode !in 200..299) return null
            val encoding = conn.contentEncoding?.lowercase().orEmpty()
            val stream = when {
                encoding.contains("gzip") -> GZIPInputStream(conn.inputStream)
                else -> conn.inputStream
            }
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun httpPostJson(
        urlStr: String,
        jsonBody: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", WEB_UA)
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            conn.outputStream.use { it.write(bodyBytes) }
            if (conn.responseCode !in 200..299) return null
            val encoding = conn.contentEncoding?.lowercase().orEmpty()
            val stream = when {
                encoding.contains("gzip") -> GZIPInputStream(conn.inputStream)
                else -> conn.inputStream
            }
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun httpGetXmlDecompressed(
        urlStr: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept-Encoding", "deflate, gzip")
                setRequestProperty("User-Agent", WEB_UA)
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            if (conn.responseCode !in 200..299) return null
            val rawBytes = conn.inputStream.use { it.readBytes() }
            val encoding = conn.contentEncoding?.lowercase().orEmpty()
            when {
                encoding.contains("gzip") ||
                    (rawBytes.size >= 2 && rawBytes[0] == 0x1F.toByte() && rawBytes[1] == 0x8B.toByte()) -> {
                    GZIPInputStream(ByteArrayInputStream(rawBytes)).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                encoding.contains("deflate") -> {
                    runCatching {
                        InflaterInputStream(ByteArrayInputStream(rawBytes), Inflater(true))
                            .bufferedReader(Charsets.UTF_8).use { it.readText() }
                    }.getOrElse {
                        InflaterInputStream(ByteArrayInputStream(rawBytes), Inflater(false))
                            .bufferedReader(Charsets.UTF_8).use { it.readText() }
                    }
                }
                else -> String(rawBytes, Charsets.UTF_8)
            }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}

object LocalSubtitleHelper {
    private val SUPPORTED_EXTENSIONS = setOf("srt", "ass", "ssa", "vtt")

    fun copyUriToCache(context: Context, uri: Uri): String? {
        return try {
            val displayName = resolveDisplayName(context, uri)
            val ext = displayName
                ?.substringAfterLast('.', "")
                ?.lowercase()
                ?.takeIf { it in SUPPORTED_EXTENSIONS }
                ?: return null
            val subtitleDir = File(context.cacheDir, "subtitles").apply {
                if (!exists()) mkdirs()
            }
            val safeBaseName = displayName
                .substringBeforeLast('.', "subtitle")
                .replace(Regex("""[^a-zA-Z0-9_\-\u4e00-\u9fa5]"""), "_")
                .take(48)
                .ifBlank { "subtitle" }
            val targetFile = File(subtitleDir, "${safeBaseName}_${System.currentTimeMillis()}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            targetFile.takeIf { it.exists() && it.length() > 0L }?.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "content") {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) {
                        return cursor.getString(nameIndex)
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}

private class ActiveDanmaku(
    val text: String,
    val colorInt: Int,
    val lane: Int,
    val startTimeMs: Double,
    val widthPx: Float,
    val speedPxPerMs: Float,
    val endTimeMs: Double
)

private class DanmakuEngineState {
    var clockMs: Double = 0.0
    var initialized: Boolean = false
    var nextIndex: Int = 0
    var lastContainerWidthPx: Float = 0f
    var lastLaneCount: Int = 0
    val activeItems: MutableList<ActiveDanmaku> = ArrayList(32)
    var lastInLane: Array<ActiveDanmaku?> = arrayOfNulls(10)

    fun reset(newClockMs: Double, sortedItems: List<DanmakuItem>) {
        clockMs = newClockMs
        initialized = true
        activeItems.clear()
        lastInLane.fill(null)
        // Binary search to first item with timeMs >= newClockMs - 300
        val target = (newClockMs - 300.0).toLong()
        var lo = 0
        var hi = sortedItems.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sortedItems[mid].timeMs < target) lo = mid + 1 else hi = mid
        }
        nextIndex = lo
    }
}

@Composable
fun PlayerDanmakuLayer(
    items: List<DanmakuItem>,
    positionMs: Long,
    enabled: Boolean,
    isPlaying: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (!enabled || items.isEmpty()) return

    val sortedItems = remember(items) {
        items.asSequence()
            .filter { it.text.isNotBlank() }
            .sortedBy { it.timeMs }
            .toList()
    }
    if (sortedItems.isEmpty()) return

    val density = LocalDensity.current
    val textSizePx = with(density) { 16.sp.toPx() }
    val strokeWidthPx = with(density) { 2.2.dp.toPx() }
    val topMarginPx = with(density) { 10.dp.toPx() }
    val laneHeightPx = textSizePx * 1.48f
    val minGapPx = with(density) { 44.dp.toPx() }

    val fillPaint = remember(textSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = textSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.FILL
            isSubpixelText = true
        }
    }
    val strokePaint = remember(textSizePx, strokeWidthPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = textSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = strokeWidthPx
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = 0xCC000000.toInt()
            isSubpixelText = true
        }
    }
    val textBaselineOffset = remember(fillPaint) {
        val fm = fillPaint.fontMetrics
        -fm.ascent
    }

    val engine = remember(sortedItems) { DanmakuEngineState() }
    val latestPosMs by rememberUpdatedState(positionMs)
    val latestPlaying by rememberUpdatedState(isPlaying)
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(enabled, sortedItems) {
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                val targetPos = latestPosMs.toDouble()
                if (!engine.initialized || abs(targetPos - engine.clockMs) > 650.0) {
                    engine.reset(targetPos, sortedItems)
                    lastFrameNanos = frameNanos
                } else if (latestPlaying) {
                    val dtMs = if (lastFrameNanos == 0L) 16.67 else ((frameNanos - lastFrameNanos) / 1_000_000.0).coerceIn(0.0, 50.0)
                    lastFrameNanos = frameNanos
                    val drift = targetPos - engine.clockMs
                    // Gentle PLL rate adjustment (±4% max) keeps motion 100% monotonic & jitter-free
                    val rate = 1.0 + (drift / 1500.0).coerceIn(-0.04, 0.04)
                    engine.clockMs += dtMs * rate
                } else {
                    lastFrameNanos = frameNanos
                }
                frameTick = frameNanos
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        // Read frameTick strictly inside draw phase to avoid Compose recomposition
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick

        val widthPx = size.width
        val heightPx = size.height
        if (widthPx <= 0f || heightPx <= 0f) return@Canvas

        // Occupy top ~48% of video area so danmaku never crowds subtitles/controls
        val laneCount = (((heightPx * 0.48f) - topMarginPx) / laneHeightPx).toInt().coerceIn(4, 10)
        if (engine.lastLaneCount != laneCount) {
            engine.lastLaneCount = laneCount
            if (engine.lastInLane.size < laneCount) {
                engine.lastInLane = arrayOfNulls(laneCount)
            }
        }
        engine.lastContainerWidthPx = widthPx

        val nowMs = engine.clockMs

        // 1. Prune exited items
        var i = engine.activeItems.size - 1
        while (i >= 0) {
            val act = engine.activeItems[i]
            if (nowMs >= act.endTimeMs || nowMs < act.startTimeMs - 1000.0) {
                if (act.lane < engine.lastInLane.size && engine.lastInLane[act.lane] === act) {
                    engine.lastInLane[act.lane] = null
                }
                engine.activeItems.removeAt(i)
            }
            i--
        }

        // 2. Spawn newly due items with strict collision-free lane scheduling
        val maxActive = laneCount * 4
        val baseDurationMs = 7800.0
        while (engine.nextIndex < sortedItems.size) {
            val item = sortedItems[engine.nextIndex]
            if (item.timeMs > nowMs) break
            engine.nextIndex++

            // Skip stale items that were missed by > 900ms
            if (nowMs - item.timeMs > 900.0) continue
            if (engine.activeItems.size >= maxActive) continue

            val textW = fillPaint.measureText(item.text)
            val speed = ((widthPx + textW * 0.65f) / baseDurationMs).toFloat().coerceAtLeast(0.08f)

            var chosenLane = -1
            for (lane in 0 until laneCount) {
                val prev = engine.lastInLane[lane]
                if (prev == null || nowMs >= prev.endTimeMs) {
                    chosenLane = lane
                    break
                }
                // Condition A: prev's right edge must have cleared the entry gap
                val prevRightX = widthPx - ((nowMs - prev.startTimeMs).toFloat() * prev.speedPxPerMs) + prev.widthPx
                if (prevRightX > widthPx - minGapPx) continue

                // Condition B: new item must not rear-end prev before prev exits left edge
                val remainingPrevMs = (prev.endTimeMs - nowMs).coerceAtLeast(0.0)
                val newLeftAtPrevExit = widthPx - (remainingPrevMs.toFloat() * speed)
                if (newLeftAtPrevExit < minGapPx) continue

                chosenLane = lane
                break
            }

            if (chosenLane >= 0) {
                val startMs = nowMs
                val endMs = startMs + ((widthPx + textW) / speed).toDouble()
                val active = ActiveDanmaku(
                    text = item.text,
                    colorInt = item.colorInt,
                    lane = chosenLane,
                    startTimeMs = startMs,
                    widthPx = textW,
                    speedPxPerMs = speed,
                    endTimeMs = endMs
                )
                engine.activeItems.add(active)
                engine.lastInLane[chosenLane] = active
            }
        }

        // 3. Draw all active items directly onto native Canvas (zero allocation)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            for (idx in 0 until engine.activeItems.size) {
                val act = engine.activeItems[idx]
                val elapsedMs = (nowMs - act.startTimeMs).toFloat()
                val x = widthPx - elapsedMs * act.speedPxPerMs
                if (x > widthPx || x + act.widthPx < 0f) continue
                val y = topMarginPx + act.lane * laneHeightPx + textBaselineOffset
                fillPaint.color = (0xE6000000.toInt()) or (act.colorInt and 0x00FFFFFF)
                native.drawText(act.text, x, y, strokePaint)
                native.drawText(act.text, x, y, fillPaint)
            }
        }
    }
}
