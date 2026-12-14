package com.solisreel.android

import android.content.res.Configuration
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

data class AndroidLyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String? = null
)

data class AndroidMusicVisual(
    val songName: String,
    val artist: String,
    val album: String = "",
    val posterUrl: String = "",
    val source: String = "fallback",
    val lyrics: List<AndroidLyricLine> = emptyList()
)

private val AUDIO_EXT_REGEX = Regex("\\.(mp3|flac|m4a|aac|wav|ogg|ape|wma)(?:\$|[?#&])", RegexOption.IGNORE_CASE)
private val AUDIO_HINT_REGEX = Regex("(音乐|易听|酷我|网易云|qq音乐|酷狗|听书|有声|电台|戏曲|评书|相声|dj|music|audio)", RegexOption.IGNORE_CASE)
private val VIDEO_OVERRIDE_REGEX = Regex("(mv|演唱会|现场版视频|4k|1080p|蓝光|mkv|mp4)", RegexOption.IGNORE_CASE)

fun isLikelyAndroidAudioRoute(
    sourceKey: String,
    routeName: String,
    title: String,
    episodeName: String,
    url: String
): Boolean {
    if (AUDIO_EXT_REGEX.containsMatchIn(url)) return true
    if (VIDEO_OVERRIDE_REGEX.containsMatchIn("$routeName $episodeName")) return false
    return AUDIO_HINT_REGEX.containsMatchIn("$sourceKey $routeName $title")
}

private fun cleanMusicToken(raw: String): String {
    var s = raw.trim()
    val exts = listOf(".flac", ".mp3", ".m4a", ".wav", ".aac", ".ogg", ".ape", ".wma")
    for (ext in exts) {
        if (s.lowercase().endsWith(ext)) {
            s = s.dropLast(ext.length)
        }
    }
    val sb = StringBuilder(s.length)
    var d1 = 0
    var d2 = 0
    for (ch in s) {
        when (ch) {
            '[' -> d1++
            ']' -> if (d1 > 0) d1--
            '【' -> d2++
            '】' -> if (d2 > 0) d2--
            else -> if (d1 == 0 && d2 == 0) sb.append(ch)
        }
    }
    var cleaned = sb.toString().trim()
    val nonDigit = cleaned.indexOfFirst { !it.isDigit() }
    if (nonDigit in 1..3) {
        val rest = cleaned.substring(nonDigit)
        val stripped = when {
            rest.startsWith(".") -> rest.drop(1)
            rest.startsWith("、") -> rest.drop(1)
            rest.startsWith(" ") -> rest.drop(1)
            else -> null
        }?.trim()
        if (!stripped.isNullOrEmpty()) cleaned = stripped
    }
    return cleaned
}

private fun cleanArtistFromVod(vodName: String): String {
    var s = cleanMusicToken(vodName)
    val suffixes = listOf("热门歌曲", "精选歌曲", "经典歌曲", "代表作", "歌单", "专辑", "音乐", "合集", "全集", "金曲", "单曲")
    for (suf in suffixes) {
        if (s.endsWith(suf)) {
            val head = s.removeSuffix(suf).trim()
            if (head.isNotEmpty()) s = head
        }
    }
    return s
}

private fun extractSongAndArtist(vodName: String, episodeName: String): Pair<String, String> {
    val ep = cleanMusicToken(episodeName)
    val vodArtist = cleanArtistFromVod(vodName)
    val src = ep.ifEmpty { cleanMusicToken(vodName) }
    val seps = listOf(" - ", " － ", " — ", "-", "－", "—")
    for (sep in seps) {
        val idx = src.indexOf(sep)
        if (idx > 0 && idx + sep.length < src.length) {
            val left = src.substring(0, idx).trim()
            val right = src.substring(idx + sep.length).trim()
            if (left.isNotEmpty() && right.isNotEmpty()) {
                if (vodArtist.isNotEmpty() && (left.equals(vodArtist, true) || vodArtist.contains(left) || left.contains(vodArtist))) {
                    return right to left
                }
                if (vodArtist.isNotEmpty() && (right.equals(vodArtist, true) || vodArtist.contains(right) || right.contains(vodArtist))) {
                    return left to right
                }
                return right to left
            }
        }
    }
    return src to vodArtist
}

private fun parseSingleLrc(raw: String): List<Pair<Long, String>> {
    val out = mutableListOf<Pair<Long, String>>()
    for (line in raw.lines()) {
        var rest = line.trim()
        val times = mutableListOf<Long>()
        while (rest.startsWith("[")) {
            val end = rest.indexOf(']')
            if (end <= 1) break
            val tag = rest.substring(1, end)
            val colon = tag.indexOf(':')
            if (colon > 0) {
                val m = tag.substring(0, colon).trim().toDoubleOrNull()
                val s = tag.substring(colon + 1).trim().toDoubleOrNull()
                if (m != null && s != null && m >= 0.0 && s >= 0.0 && s < 60.0) {
                    times.add(((m * 60.0 + s) * 1000.0).toLong())
                }
            }
            rest = rest.substring(end + 1).trimStart()
        }
        val text = rest.trim()
        if (times.isNotEmpty() && text.isNotEmpty()) {
            for (t in times) out.add(t to text)
        }
    }
    out.sortBy { it.first }
    return out
}

private fun parseLrcLines(lrcRaw: String, tlyricRaw: String?): List<AndroidLyricLine> {
    val main = parseSingleLrc(lrcRaw)
    if (main.isEmpty()) return emptyList()
    val trans = if (!tlyricRaw.isNullOrBlank()) parseSingleLrc(tlyricRaw) else emptyList()
    return main.map { (t, text) ->
        val tr = trans.firstOrNull { abs(it.first - t) <= 350L }?.second?.takeIf { it != text }
        AndroidLyricLine(timeMs = t, text = text, translation = tr)
    }
}

private fun httpGetText(urlStr: String, referer: String? = null, timeoutMs: Int = 5500): String? {
    return runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
        }
        try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}

suspend fun fetchAndroidMusicVisuals(
    vodName: String,
    episodeName: String,
    fallbackPoster: String
): AndroidMusicVisual = withContext(Dispatchers.IO) {
    val (songName, artist) = extractSongAndArtist(vodName, episodeName)
    var result = AndroidMusicVisual(
        songName = songName.ifBlank { episodeName.ifBlank { vodName } },
        artist = artist,
        posterUrl = fallbackPoster.trim()
    )
    val query = when {
        artist.isNotBlank() && songName.isNotBlank() && artist != songName -> "$artist $songName"
        songName.isNotBlank() -> songName
        else -> artist
    }.trim()
    if (query.isEmpty()) return@withContext result

    val encQ = URLEncoder.encode(query, "UTF-8")
    val searchRaw = httpGetText(
        "https://music.163.com/api/search/get?s=$encQ&type=1&limit=5",
        referer = "https://music.163.com/"
    )
    if (!searchRaw.isNullOrBlank()) {
        runCatching {
            val songs = JSONObject(searchRaw).optJSONObject("result")?.optJSONArray("songs")
            if (songs != null && songs.length() > 0) {
                var chosen: JSONObject? = null
                for (i in 0 until songs.length()) {
                    val item = songs.optJSONObject(i) ?: continue
                    val n = item.optString("name", "")
                    val artsArr = item.optJSONArray("artists")
                    val arts = buildString {
                        if (artsArr != null) {
                            for (j in 0 until artsArr.length()) {
                                append(artsArr.optJSONObject(j)?.optString("name", "").orEmpty()).append(' ')
                            }
                        }
                    }
                    if (songName.isNotBlank() && n.contains(songName, true) && (artist.isBlank() || arts.contains(artist, true))) {
                        chosen = item
                        break
                    }
                }
                val song = chosen ?: songs.optJSONObject(0)
                val sid = song?.optLong("id", 0L) ?: 0L
                if (song != null && sid > 0L) {
                    val matchedName = song.optString("name", "").trim().ifEmpty { result.songName }
                    val artsArr = song.optJSONArray("artists")
                    val artList = mutableListOf<String>()
                    if (artsArr != null) {
                        for (j in 0 until artsArr.length()) {
                            val an = artsArr.optJSONObject(j)?.optString("name", "")?.trim().orEmpty()
                            if (an.isNotEmpty()) artList.add(an)
                        }
                    }
                    val matchedArtist = artList.joinToString(" / ").ifEmpty { result.artist }
                    val matchedAlbum = song.optJSONObject("album")?.optString("name", "")?.trim().orEmpty()

                    var poster = result.posterUrl
                    val detailRaw = httpGetText(
                        "https://music.163.com/api/song/detail/?ids=[$sid]",
                        referer = "https://music.163.com/",
                        timeoutMs = 5000
                    )
                    if (!detailRaw.isNullOrBlank()) {
                        val pic = JSONObject(detailRaw)
                            .optJSONArray("songs")
                            ?.optJSONObject(0)
                            ?.optJSONObject("album")
                            ?.optString("picUrl", "")
                            ?.trim()
                            ?.replace("http://", "https://")
                            .orEmpty()
                        if (pic.isNotEmpty()) poster = pic
                    }

                    val lyricRaw = httpGetText(
                        "https://music.163.com/api/song/lyric?id=$sid&lv=1&tv=1",
                        referer = "https://music.163.com/",
                        timeoutMs = 5000
                    )
                    val parsedLyrics = if (!lyricRaw.isNullOrBlank()) {
                        val lj = JSONObject(lyricRaw)
                        val lrc = lj.optJSONObject("lrc")?.optString("lyric", "").orEmpty()
                        val tlrc = lj.optJSONObject("tlyric")?.optString("lyric", "")
                        parseLrcLines(lrc, tlrc)
                    } else emptyList()

                    result = result.copy(
                        songName = matchedName,
                        artist = matchedArtist,
                        album = matchedAlbum,
                        posterUrl = poster,
                        source = if (parsedLyrics.isNotEmpty()) "netease" else result.source,
                        lyrics = parsedLyrics
                    )
                    if (parsedLyrics.isNotEmpty()) return@withContext result
                }
            }
        }
    }

    // LrcLib 兜底
    val lrcLibRaw = httpGetText("https://lrclib.net/api/search?q=$encQ", timeoutMs = 5000)
    if (!lrcLibRaw.isNullOrBlank()) {
        runCatching {
            val arr = JSONArray(lrcLibRaw)
            for (i in 0 until arr.length()) {
                val synced = arr.optJSONObject(i)?.optString("syncedLyrics", "").orEmpty()
                if (synced.isNotBlank()) {
                    val parsed = parseLrcLines(synced, null)
                    if (parsed.isNotEmpty()) {
                        result = result.copy(source = "lrclib", lyrics = parsed)
                        break
                    }
                }
            }
        }
    }
    result
}

@Composable
fun MusicVisualOverlay(
    vodName: String,
    episodeName: String,
    fallbackPoster: String,
    currentPosMs: Long,
    isPlaying: Boolean,
    hasPrev: Boolean = false,
    hasNext: Boolean = false,
    onPrev: () -> Unit = {},
    onTogglePlay: () -> Unit = {},
    onNext: () -> Unit = {},
    onBackgroundTap: () -> Unit = {},
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val fetchKey = "$vodName|$episodeName|$fallbackPoster"
    var visual by remember(fetchKey) {
        mutableStateOf(
            AndroidMusicVisual(
                songName = episodeName.ifBlank { vodName },
                artist = vodName,
                posterUrl = fallbackPoster
            )
        )
    }
    var loadingLyrics by remember(fetchKey) { mutableStateOf(true) }

    LaunchedEffect(fetchKey) {
        loadingLyrics = true
        visual = fetchAndroidMusicVisuals(vodName, episodeName, fallbackPoster)
        loadingLyrics = false
    }

    val activeIdx = remember(currentPosMs / 200L, visual.lyrics) {
        val pos = currentPosMs + 150L
        var idx = -1
        for (i in visual.lyrics.indices) {
            if (visual.lyrics[i].timeMs <= pos) idx = i else break
        }
        idx
    }

    val listState = rememberLazyListState()
    LaunchedEffect(activeIdx) {
        if (activeIdx >= 0 && activeIdx < visual.lyrics.size) {
            runCatching {
                listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
            }
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "discSpin")
    val spinDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 22000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "discAngle"
    )
    var frozenAngle by remember { mutableStateOf(0f) }
    val displayAngle = if (isPlaying) {
        frozenAngle = spinDeg
        spinDeg
    } else {
        frozenAngle
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A1117))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onBackgroundTap
            )
    ) {
        if (visual.posterUrl.isNotBlank()) {
            AsyncImage(
                model = visual.posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(36.dp)
                    .graphicsLayer { alpha = 0.42f }
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xA6070D12),
                            Color(0xBF0B151D),
                            Color(0xD9070C10)
                        )
                    )
                )
        )

        val discSection: @Composable (Modifier) -> Unit = { m ->
            Column(
                modifier = m,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isLandscape) 168.dp else 188.dp)
                        .graphicsLayer { rotationZ = displayAngle }
                        .clip(CircleShape)
                        .background(Color(0xFF14181E))
                        .border(2.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (visual.posterUrl.isNotBlank()) {
                        AsyncImage(
                            model = visual.posterUrl,
                            contentDescription = visual.songName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0D1217))
                            .border(2.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = visual.songName.ifBlank { vodName },
                    color = Color(0xFFF5FAFF),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                val sub = listOf(visual.artist, visual.album).filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = sub,
                        color = Color(0xFFD2E4F2).copy(alpha = 0.78f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF10B981).copy(alpha = 0.18f)
                ) {
                    Text(
                        text = when {
                            loadingLyrics -> "音频模式 · 匹配歌词中"
                            visual.lyrics.isNotEmpty() -> "音频模式 · 同步歌词"
                            else -> "音频模式"
                        },
                        color = Color(0xFF7EE8C8),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onPrev,
                        enabled = hasPrev,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (hasPrev) 0.12f else 0.05f))
                            .border(1.dp, Color.White.copy(alpha = if (hasPrev) 0.22f else 0.08f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipPrevious,
                            contentDescription = "上一曲",
                            tint = Color.White.copy(alpha = if (hasPrev) 0.96f else 0.32f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    IconButton(
                        onClick = onTogglePlay,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF10B981).copy(alpha = 0.92f))
                            .border(1.5.dp, Color(0xFFA7F3D0).copy(alpha = 0.55f), CircleShape)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = Color(0xFF052017),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    IconButton(
                        onClick = onNext,
                        enabled = hasNext,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (hasNext) 0.12f else 0.05f))
                            .border(1.dp, Color.White.copy(alpha = if (hasNext) 0.22f else 0.08f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipNext,
                            contentDescription = "下一曲",
                            tint = Color.White.copy(alpha = if (hasNext) 0.96f else 0.32f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        val lyricsSection: @Composable (Modifier) -> Unit = { m ->
            if (visual.lyrics.isEmpty()) {
                Box(modifier = m, contentAlignment = Alignment.Center) {
                    Text(
                        text = if (loadingLyrics) "正在匹配专辑海报与同步歌词..." else "纯音乐 / 暂无在线歌词，尽情聆听",
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 56.dp, horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = m
                ) {
                    itemsIndexed(visual.lyrics) { idx, line ->
                        val isActive = idx == activeIdx
                        Column(
                            horizontalAlignment = if (isLandscape) Alignment.Start else Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSeekTo(line.timeMs) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = line.text,
                                color = if (isActive) Color.White else Color.White.copy(alpha = 0.45f),
                                fontSize = if (isActive) 18.sp else 14.sp,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center
                            )
                            if (!line.translation.isNullOrBlank()) {
                                Text(
                                    text = line.translation,
                                    color = Color.White.copy(alpha = if (isActive) 0.78f else 0.36f),
                                    fontSize = 12.sp,
                                    textAlign = if (isLandscape) TextAlign.Start else TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 40.dp, vertical = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp)
            ) {
                discSection(Modifier.weight(0.42f).fillMaxHeight())
                lyricsSection(Modifier.weight(0.58f).fillMaxHeight())
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 56.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                discSection(Modifier.fillMaxWidth().padding(bottom = 16.dp))
                lyricsSection(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}
