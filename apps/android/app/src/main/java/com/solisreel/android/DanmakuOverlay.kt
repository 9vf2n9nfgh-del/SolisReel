package com.solisreel.android

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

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
    private const val MAX_DANMAKU_COUNT = 1500
    private const val TIMEOUT_MS = 3000
    private const val BASE_URL = "https://" + "api.dandanplay.net/api/v2"
    private val cache = ConcurrentHashMap<String, DanmakuFetchResult>()

    fun fetchDanmaku(
        rawTitle: String,
        episodeTitle: String,
        customApiBase: String = ""
    ): DanmakuFetchResult {
        val (apiBase, source) = resolveApiBase(customApiBase)
        return try {
            val cleanTitle = MetadataScraper.cleanTitleForSearch(rawTitle).trim()
            if (cleanTitle.isEmpty()) return DanmakuFetchResult(emptyList(), source)

            val episodeNum = extractEpisodeNumber(episodeTitle)
            val cacheKey = "$apiBase|$cleanTitle#$episodeNum"
            cache[cacheKey]?.let { return it }

            val episodeId = searchEpisodeId(apiBase, cleanTitle, episodeNum)
            if (episodeId <= 0L) {
                val empty = DanmakuFetchResult(emptyList(), source)
                putCache(cacheKey, empty)
                return empty
            }

            val items = fetchComments(apiBase, episodeId)
            val result = DanmakuFetchResult(items = items, source = source)
            putCache(cacheKey, result)
            result
        } catch (_: Throwable) {
            DanmakuFetchResult(emptyList(), source)
        }
    }

    private fun resolveApiBase(customApiBase: String): Pair<String, String> {
        val trimmed = customApiBase.trim().trimEnd('/')
        return if (trimmed.startsWith("http", ignoreCase = true)) {
            val normalized = if (trimmed.endsWith("/api/v2", ignoreCase = true)) {
                trimmed
            } else {
                "$trimmed/api/v2"
            }
            normalized to "自定义弹幕API"
        } else {
            BASE_URL to "弹弹play"
        }
    }

    private fun putCache(key: String, value: DanmakuFetchResult) {
        if (cache.size >= MAX_CACHE_EPISODES && !cache.containsKey(key)) {
            cache.keys.firstOrNull()?.let { cache.remove(it) }
        }
        cache[key] = value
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

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "SolisReel/1.0")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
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

@Composable
fun PlayerDanmakuLayer(
    items: List<DanmakuItem>,
    positionMs: Long,
    enabled: Boolean,
    isPlaying: Boolean = true,
    modifier: Modifier = Modifier
) {
    var renderPosMs by remember { mutableStateOf(positionMs) }

    LaunchedEffect(positionMs, isPlaying, enabled, items) {
        renderPosMs = positionMs
        if (!isPlaying || !enabled || items.isEmpty()) return@LaunchedEffect
        val startWallMs = System.currentTimeMillis()
        val basePosMs = positionMs
        while (isActive) {
            delay(33L)
            renderPosMs = basePosMs + (System.currentTimeMillis() - startWallMs)
        }
    }

    if (!enabled || items.isEmpty()) return

    val windowMs = 7000L
    val trackCount = 6
    val trackHeight = 26.dp
    val windowStart = renderPosMs - windowMs

    val activeItems = remember(items, renderPosMs) {
        items.asSequence()
            .filter { it.timeMs in windowStart..renderPosMs }
            .take(18)
            .toList()
    }

    if (activeItems.isEmpty()) return

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        val density = LocalDensity.current
        val containerWidthPx = constraints.maxWidth.toFloat()
        if (containerWidthPx <= 0f) return@BoxWithConstraints

        val trackHeightPx = with(density) { trackHeight.toPx() }
        val charWidthPx = with(density) { 16.sp.toPx() }
        val horizontalPaddingPx = with(density) { 24.dp.toPx() }

        activeItems.forEach { item ->
            val progress = ((renderPosMs - item.timeMs).toFloat() / windowMs.toFloat()).coerceIn(0f, 1f)
            val estimatedWidthPx = item.text.length * charWidthPx + horizontalPaddingPx
            val totalDistance = containerWidthPx + estimatedWidthPx
            val xPx = containerWidthPx - progress * totalDistance
            val trackHash = ((item.timeMs * 31L) + item.text.hashCode().toLong()) and 0x7FFFFFFFL
            val trackIndex = (trackHash % trackCount).toInt()
            val yPx = trackIndex * trackHeightPx

            Text(
                text = item.text,
                color = Color(item.colorInt),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(
                    shadow = Shadow(
                        color = Color.Black,
                        offset = Offset(1.5f, 1.5f),
                        blurRadius = 3f
                    )
                ),
                modifier = Modifier.graphicsLayer {
                    translationX = xPx
                    translationY = yPx
                }
            )
        }
    }
}
