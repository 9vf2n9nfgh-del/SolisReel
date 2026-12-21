package com.solisreel.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import com.solisreel.android.core.SolisNative
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.random.Random

enum class MusicPlayMode {
    SEQUENCE,
    REPEAT_ONE,
    SHUFFLE
}

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val trans: String = ""
)

data class MusicPlaybackState(
    val active: Boolean = false,
    val session: PlayerSession? = null,
    val currentIndex: Int = 0,
    val trackTitle: String = "",
    val artist: String = "",
    val album: String = "",
    val coverUrl: String = "",
    val qualityLabel: String = "",
    val isPlaying: Boolean = false,
    val isResolving: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playMode: MusicPlayMode = MusicPlayMode.SEQUENCE,
    val lyrics: List<LyricLine> = emptyList(),
    val lyricsLoading: Boolean = false,
    val errorMsg: String? = null,
    val autoSwitchToVideoSession: PlayerSession? = null
)

fun isLikelyAudioUrl(url: String): Boolean {
    val clean = url.trim().lowercase().substringBefore('?').substringBefore('#')
    if (clean.startsWith("lxplay://")) return true
    val audioExts = listOf(".mp3", ".flac", ".wav", ".aac", ".m4a", ".ogg", ".opus", ".ape")
    return audioExts.any { clean.endsWith(it) }
}

fun isLikelyVideoUrl(url: String): Boolean {
    val clean = url.trim().lowercase().substringBefore('?').substringBefore('#')
    val videoExts = listOf(".mp4", ".m3u8", ".mkv", ".flv", ".ts", ".webm", ".mov", ".avi", ".m4v")
    return videoExts.any { clean.endsWith(it) }
}

fun isMusicSession(session: PlayerSession): Boolean {
    if (session.isLive) return false
    val epUrl = session.episodes.getOrNull(session.currentIndex)?.url.orEmpty().trim()
    val direct = session.directUrl.trim()
    val urlToCheck = epUrl.ifBlank { direct }.lowercase()
    if (urlToCheck.startsWith("lxplay://")) return true
    val cleanUrl = urlToCheck.substringBefore('?').substringBefore('#')
    val audioExts = listOf(".mp3", ".flac", ".wav", ".aac", ".m4a", ".ogg", ".opus", ".ape")
    if (audioExts.any { cleanUrl.endsWith(it) }) return true
    val route = session.routeName.lowercase()
    val musicKeywords = listOf("音乐", "flac", "无损", "320k", "128k", "音质", "听书", "播客")
    if (musicKeywords.any { route.contains(it) }) return true
    return false
}

private data class ParsedLxMeta(
    val title: String,
    val artist: String,
    val album: String,
    val coverUrl: String,
    val quality: String,
    val platform: String,
    val songId: String
)

private fun normalizeMusicCoverUrl(raw: String): String {
    var u = raw.trim()
    if (u.isEmpty()) return ""
    if (u.startsWith("//")) u = "https:$u"
    if (u.startsWith("https://", ignoreCase = true) && u.contains("kwcdn.kuwo.cn", ignoreCase = true)) {
        u = "http://" + u.substring("https://".length)
    }
    return u
}

private fun parseLxPlayMetadata(rawUrl: String, fallbackTitle: String, fallbackCover: String, routeName: String): ParsedLxMeta {
    val trimmed = rawUrl.trim()
    if (trimmed.startsWith("lxplay://", ignoreCase = true)) {
        runCatching {
            val b64 = trimmed.removePrefix("lxplay://").trim()
            val bytes = Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            val spec = JSONObject(String(bytes, Charsets.UTF_8))
            val info = spec.optJSONObject("musicInfo") ?: JSONObject()
            val name = info.optString("name").ifBlank { fallbackTitle }
            val singer = info.optString("singer").ifBlank { info.optString("artist") }
            val album = info.optString("albumName").ifBlank { info.optString("album") }
            val pic = normalizeMusicCoverUrl(info.optString("pic").ifBlank { fallbackCover })
            val quality = spec.optString("quality").uppercase().ifBlank { routeName }
            val platform = spec.optString("source").ifBlank { info.optString("source") }
            val songId = info.optString("songmid").ifBlank { info.optString("id") }
            return ParsedLxMeta(
                title = name,
                artist = singer,
                album = album,
                coverUrl = pic,
                quality = quality,
                platform = platform,
                songId = songId
            )
        }
    }
    val parts = fallbackTitle.split(" - ", limit = 2)
    val guessedArtist = if (parts.size == 2) parts[0].trim() else ""
    val guessedTitle = if (parts.size == 2) parts[1].trim() else fallbackTitle
    return ParsedLxMeta(
        title = guessedTitle.ifBlank { "未知曲目" },
        artist = guessedArtist,
        album = "",
        coverUrl = normalizeMusicCoverUrl(fallbackCover),
        quality = routeName.ifBlank { "音频" },
        platform = "",
        songId = ""
    )
}

private fun parseLrcText(rawLrc: String, rawTrans: String = ""): List<LyricLine> {
    if (rawLrc.isBlank()) return emptyList()
    val timeRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    val transMap = HashMap<Long, String>()
    if (rawTrans.isNotBlank()) {
        for (line in rawTrans.lines()) {
            val matches = timeRegex.findAll(line).toList()
            if (matches.isEmpty()) continue
            val content = line.replace(timeRegex, "").trim()
            if (content.isBlank()) continue
            for (m in matches) {
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = m.groupValues[3]
                val ms = when (fracStr.length) {
                    0 -> 0L
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    else -> fracStr.take(3).toLongOrNull() ?: 0L
                }
                transMap[min * 60_000L + sec * 1_000L + ms] = content
            }
        }
    }

    val result = ArrayList<LyricLine>()
    for (line in rawLrc.lines()) {
        val matches = timeRegex.findAll(line).toList()
        if (matches.isEmpty()) continue
        val content = line.replace(timeRegex, "").trim()
        if (content.isBlank()) continue
        for (m in matches) {
            val min = m.groupValues[1].toLongOrNull() ?: 0L
            val sec = m.groupValues[2].toLongOrNull() ?: 0L
            val fracStr = m.groupValues[3]
            val ms = when (fracStr.length) {
                0 -> 0L
                1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                else -> fracStr.take(3).toLongOrNull() ?: 0L
            }
            val ts = min * 60_000L + sec * 1_000L + ms
            result.add(LyricLine(ts, content, transMap[ts].orEmpty()))
        }
    }
    return result.sortedBy { it.timeMs }
}

private data class MusicVisualsData(
    val coverUrl: String = "",
    val album: String = "",
    val lyrics: List<LyricLine> = emptyList()
)

private fun httpGetUtf8(urlStr: String, referer: String? = null, timeoutMs: Int = 6000): String? {
    return runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
        }
        if (conn.responseCode in 200..299) {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } else null
    }.getOrNull()
}

private fun fetchNetEaseDetailAndLyrics(songId: String): MusicVisualsData {
    var cover = ""
    var album = ""
    var lyrics: List<LyricLine> = emptyList()

    httpGetUtf8("https://music.163.com/api/song/detail/?ids=[$songId]", "https://music.163.com/")?.let { body ->
        runCatching {
            val song = JSONObject(body).optJSONArray("songs")?.optJSONObject(0)
            val alb = song?.optJSONObject("album")
            val pic = alb?.optString("picUrl").orEmpty().trim().replace("http://", "https://")
            if (pic.isNotBlank()) cover = pic
            val albName = alb?.optString("name").orEmpty().trim()
            if (albName.isNotBlank()) album = albName
        }
    }

    httpGetUtf8("https://music.163.com/api/song/lyric?id=$songId&lv=1&tv=1", "https://music.163.com/")?.let { body ->
        runCatching {
            val json = JSONObject(body)
            val lrc = json.optJSONObject("lrc")?.optString("lyric").orEmpty()
            val tlyric = json.optJSONObject("tlyric")?.optString("lyric").orEmpty()
            lyrics = parseLrcText(lrc, tlyric)
        }
    }

    return MusicVisualsData(coverUrl = cover, album = album, lyrics = lyrics)
}

private fun fetchMusicVisualsSync(meta: ParsedLxMeta): MusicVisualsData {
    var bestCover = ""
    var bestAlbum = ""
    var bestLyrics: List<LyricLine> = emptyList()

    // 1. Direct NetEase ID lookup when platform is wy
    if (meta.platform.equals("wy", ignoreCase = true) && meta.songId.isNotBlank() && meta.songId.all { it.isDigit() }) {
        val direct = fetchNetEaseDetailAndLyrics(meta.songId)
        bestCover = direct.coverUrl
        bestAlbum = direct.album
        bestLyrics = direct.lyrics
        if (bestCover.isNotBlank() && bestLyrics.isNotEmpty()) {
            return direct
        }
    }

    // 2. Universal NetEase search (covers KuGou/QQ/KuWo/MiGu charts & missing covers/lyrics, domestic direct)
    val cleanTitle = meta.title.replace(Regex("""\s*[(\[（【].*?[)\]）】]"""), "").trim().ifBlank { meta.title.trim() }
    val cleanArtist = meta.artist.split("/", "、", ",").firstOrNull()?.trim().orEmpty()
    val query = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
    if (query.isNotBlank()) {
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        httpGetUtf8("https://music.163.com/api/search/get?s=$encodedQ&type=1&limit=6", "https://music.163.com/")?.let { body ->
            runCatching {
                val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs")
                if (songs != null && songs.length() > 0) {
                    var chosenId = ""
                    val tLower = cleanTitle.lowercase()
                    val aLower = cleanArtist.lowercase()
                    for (i in 0 until songs.length()) {
                        val sObj = songs.optJSONObject(i) ?: continue
                        val sName = sObj.optString("name").lowercase()
                        val artArr = sObj.optJSONArray("artists")
                        val artStr = buildString {
                            if (artArr != null) {
                                for (j in 0 until artArr.length()) {
                                    append(artArr.optJSONObject(j)?.optString("name").orEmpty()).append(' ')
                                }
                            }
                        }.lowercase()
                        if (tLower.isNotBlank() && sName.contains(tLower) && (aLower.isBlank() || artStr.contains(aLower))) {
                            chosenId = sObj.optLong("id", 0L).takeIf { it > 0L }?.toString().orEmpty()
                            if (chosenId.isNotBlank()) break
                        }
                    }
                    if (chosenId.isBlank()) {
                        chosenId = songs.optJSONObject(0)?.optLong("id", 0L)?.takeIf { it > 0L }?.toString().orEmpty()
                    }
                    if (chosenId.isNotBlank()) {
                        val found = fetchNetEaseDetailAndLyrics(chosenId)
                        if (bestCover.isBlank() && found.coverUrl.isNotBlank()) bestCover = found.coverUrl
                        if (bestAlbum.isBlank() && found.album.isNotBlank()) bestAlbum = found.album
                        if (bestLyrics.isEmpty() && found.lyrics.isNotEmpty()) bestLyrics = found.lyrics
                    }
                }
            }
        }
    }

    // 3. Fallback to LRCLib public synced lyrics API if lyrics still empty
    if (bestLyrics.isEmpty() && cleanTitle.isNotBlank()) {
        val q = URLEncoder.encode(
            if (cleanArtist.isNotBlank()) "$cleanTitle $cleanArtist" else cleanTitle,
            "UTF-8"
        )
        httpGetUtf8("https://lrclib.net/api/search?q=$q")?.let { body ->
            runCatching {
                val arr = org.json.JSONArray(body)
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val synced = item.optString("syncedLyrics")
                    if (synced.isNotBlank()) {
                        val parsed = parseLrcText(synced)
                        if (parsed.isNotEmpty()) {
                            bestLyrics = parsed
                            break
                        }
                    }
                }
            }
        }
    }

    return MusicVisualsData(coverUrl = bestCover, album = bestAlbum, lyrics = bestLyrics)
}

@OptIn(UnstableApi::class)
object MusicPlaybackManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(MusicPlaybackState())
    val state: StateFlow<MusicPlaybackState> = _state.asStateFlow()

    @Volatile
    private var appContext: Context? = null
    private var exoPlayer: ExoPlayer? = null
    private var resolveJob: Job? = null
    private var lyricJob: Job? = null
    private var tickerJob: Job? = null
    private var coverBitmap: Bitmap? = null
    private var coverBitmapUrl: String = ""
    @Volatile
    private var forceAudioMode: Boolean = false

    internal var onServiceUpdate: (() -> Unit)? = null

    private fun ensurePlayer(context: Context): ExoPlayer {
        val ctx = context.applicationContext
        appContext = ctx
        exoPlayer?.let { return it }
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val player = ExoPlayer.Builder(ctx)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                onServiceUpdate?.invoke()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val dur = player.duration.coerceAtLeast(0L)
                    _state.update { it.copy(durationMs = dur, isResolving = false, errorMsg = null) }
                    onServiceUpdate?.invoke()
                } else if (playbackState == Player.STATE_ENDED) {
                    handleTrackEnded()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isResolving = false,
                        errorMsg = "音频播放失败: ${error.errorCodeName}"
                    )
                }
                onServiceUpdate?.invoke()
            }
        })
        exoPlayer = player
        startProgressTicker()
        return player
    }

    private fun startProgressTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (true) {
                val p = exoPlayer
                if (p != null && _state.value.active) {
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    val dur = p.duration.coerceAtLeast(0L)
                    if (pos != _state.value.positionMs || (dur > 0L && dur != _state.value.durationMs)) {
                        _state.update {
                            it.copy(
                                positionMs = pos,
                                durationMs = if (dur > 0L) dur else it.durationMs
                            )
                        }
                    }
                }
                delay(250L)
            }
        }
    }

    fun startSession(context: Context, session: PlayerSession, forceAudio: Boolean = false) {
        appContext = context.applicationContext
        forceAudioMode = forceAudio
        val idx = session.currentIndex.coerceIn(0, (session.episodes.size - 1).coerceAtLeast(0))
        _state.update {
            it.copy(
                active = true,
                session = session.copy(currentIndex = idx),
                currentIndex = idx,
                errorMsg = null,
                autoSwitchToVideoSession = null
            )
        }
        startForegroundService(context.applicationContext)
        playIndex(idx)
    }

    fun appendToQueue(context: Context, ep: VodEpisode, sourceKey: String = "", poster: String = ""): Boolean {
        val current = _state.value
        val existingSession = current.session
        if (current.active && existingSession != null) {
            val dup = existingSession.episodes.any { it.url == ep.url && ep.url.isNotBlank() }
            if (dup) return false
            val updated = existingSession.episodes + ep
            _state.update {
                it.copy(session = existingSession.copy(episodes = updated))
            }
            return true
        }
        startSession(
            context = context,
            session = PlayerSession(
                title = ep.name,
                isLive = false,
                sourceKey = sourceKey,
                routeName = "播放队列",
                episodes = listOf(ep),
                currentIndex = 0,
                directUrl = ep.url,
                poster = poster
            ),
            forceAudio = true
        )
        return true
    }

    fun clearAutoSwitchToVideo() {
        _state.update { it.copy(autoSwitchToVideoSession = null) }
    }

    fun playIndex(index: Int) {
        val ctx = appContext ?: return
        val session = _state.value.session ?: return
        val episodes = session.episodes
        val safeIdx = if (episodes.isNotEmpty()) index.coerceIn(0, episodes.lastIndex) else 0
        val ep = episodes.getOrNull(safeIdx)
        val rawUrl = ep?.url?.ifBlank { session.directUrl } ?: session.directUrl
        val rawTitle = ep?.name?.ifBlank { session.title } ?: session.title
        val meta = parseLxPlayMetadata(rawUrl, rawTitle, session.poster, session.routeName)

        _state.update {
            it.copy(
                active = true,
                session = session.copy(currentIndex = safeIdx, directUrl = rawUrl),
                currentIndex = safeIdx,
                trackTitle = meta.title,
                artist = meta.artist,
                album = meta.album,
                coverUrl = meta.coverUrl,
                qualityLabel = meta.quality,
                isResolving = true,
                positionMs = 0L,
                durationMs = 0L,
                lyrics = emptyList(),
                lyricsLoading = true,
                errorMsg = null
            )
        }
        onServiceUpdate?.invoke()
        loadCoverAsync(meta.coverUrl)
        if (meta.platform.equals("kw", ignoreCase = true) && meta.songId.isNotBlank()) {
            scope.launch {
                val resolved = withContext(Dispatchers.IO) {
                    runCatching {
                        val conn = URL("http://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=${URLEncoder.encode(meta.songId, "UTF-8")}").openConnection() as HttpURLConnection
                        conn.connectTimeout = 5000
                        conn.readTimeout = 5000
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
                        if (conn.responseCode == 200) {
                            conn.inputStream.bufferedReader().use { it.readText() }.trim()
                        } else ""
                    }.getOrDefault("")
                }
                val clean = normalizeMusicCoverUrl(resolved)
                if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
                    if (_state.value.currentIndex == safeIdx) {
                        _state.update { it.copy(coverUrl = clean) }
                        loadCoverAsync(clean)
                    }
                }
            }
        }
        loadLyricsAsync(meta)

        resolveJob?.cancel()
        resolveJob = scope.launch {
            try {
                var playUrl = rawUrl.trim()
                val headers = LinkedHashMap<String, String>(session.headers)
                val needsResolve = playUrl.startsWith("lxplay://", ignoreCase = true) ||
                    (!playUrl.startsWith("http://", ignoreCase = true) && !playUrl.startsWith("https://", ignoreCase = true)) ||
                    session.sourceKey.isNotBlank()

                if (needsResolve && session.sourceKey.isNotBlank()) {
                    val res = withContext(Dispatchers.IO) {
                        SolisNative.call("resolve_play", JSONObject().apply {
                            put("sourceKey", session.sourceKey)
                            put("vodId", session.vodId)
                            put("flag", session.routeName)
                            put("url", rawUrl)
                        })
                    }
                    val obj = when (res) {
                        is JSONObject -> res
                        is String -> runCatching { JSONObject(res) }.getOrNull()
                        else -> null
                    }
                    val resolved = obj?.optString("url").orEmpty().trim()
                    if (resolved.isNotBlank()) {
                        playUrl = resolved
                    }
                    val hdrObj = obj?.optJSONObject("headers") ?: obj?.optJSONObject("header")
                    if (hdrObj != null) {
                        val keys = hdrObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = hdrObj.optString(k)
                            if (v.isNotBlank()) headers[k] = v
                        }
                    }
                }

                if (!playUrl.startsWith("http://", ignoreCase = true) && !playUrl.startsWith("https://", ignoreCase = true)) {
                    _state.update { it.copy(isResolving = false, errorMsg = "未能解析到有效的音频播放地址") }
                    onServiceUpdate?.invoke()
                    return@launch
                }

                // Auto-switch to video mode if resolved stream is actually video (unless user manually forced audio)
                if (!forceAudioMode && isLikelyVideoUrl(playUrl)) {
                    val videoSession = session.copy(
                        currentIndex = safeIdx,
                        directUrl = playUrl,
                        headers = headers
                    )
                    exoPlayer?.stop()
                    exoPlayer?.clearMediaItems()
                    _state.update {
                        it.copy(
                            active = false,
                            isPlaying = false,
                            isResolving = false,
                            autoSwitchToVideoSession = videoSession
                        )
                    }
                    appContext?.let { c ->
                        runCatching { c.stopService(Intent(c, MusicPlaybackService::class.java)) }
                    }
                    return@launch
                }

                val player = ensurePlayer(ctx)
                val ua = headers["User-Agent"] ?: headers["user-agent"]
                    ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(ua)
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(15_000)
                    .setReadTimeoutMs(15_000)
                if (headers.isNotEmpty()) {
                    httpFactory.setDefaultRequestProperties(headers)
                }
                val mediaSource = DefaultMediaSourceFactory(httpFactory)
                    .createMediaSource(MediaItem.fromUri(playUrl))

                player.stop()
                player.setMediaSource(mediaSource)
                player.prepare()
                player.playWhenReady = true
                onServiceUpdate?.invoke()
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isResolving = false,
                        isPlaying = false,
                        errorMsg = t.message ?: "音频解析失败"
                    )
                }
                onServiceUpdate?.invoke()
            }
        }
    }

    private fun loadLyricsAsync(meta: ParsedLxMeta) {
        lyricJob?.cancel()
        val targetIndex = _state.value.currentIndex
        val targetTitle = meta.title
        lyricJob = scope.launch {
            val visuals = withContext(Dispatchers.IO) { fetchMusicVisualsSync(meta) }
            if (_state.value.currentIndex != targetIndex || _state.value.trackTitle != targetTitle) return@launch
            _state.update { st ->
                st.copy(
                    lyrics = visuals.lyrics,
                    lyricsLoading = false,
                    coverUrl = if (visuals.coverUrl.isNotBlank()) visuals.coverUrl else st.coverUrl,
                    album = if (st.album.isBlank() && visuals.album.isNotBlank()) visuals.album else st.album
                )
            }
            if (visuals.coverUrl.isNotBlank()) {
                loadCoverAsync(visuals.coverUrl)
            }
        }
    }

    private fun loadCoverAsync(url: String) {
        if (url.isBlank() || url == coverBitmapUrl) return
        scope.launch(Dispatchers.IO) {
            val bmp = runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            if (bmp != null) {
                coverBitmapUrl = url
                coverBitmap = bmp
                mainHandler.post { onServiceUpdate?.invoke() }
            }
        }
    }

    internal fun currentCoverBitmap(): Bitmap? = coverBitmap

    fun togglePlayPause() {
        val p = exoPlayer ?: return
        if (p.isPlaying) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_ENDED) {
                p.seekTo(0L)
            }
            p.play()
        }
    }

    fun seekTo(posMs: Long) {
        val p = exoPlayer ?: return
        val clamped = posMs.coerceIn(0L, p.duration.coerceAtLeast(0L))
        p.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
        onServiceUpdate?.invoke()
    }

    fun skipNext() {
        val st = _state.value
        val count = st.session?.episodes?.size ?: 0
        if (count <= 1) {
            seekTo(0L)
            return
        }
        val nextIdx = when (st.playMode) {
            MusicPlayMode.SHUFFLE -> {
                var candidate = Random.nextInt(count)
                if (candidate == st.currentIndex) candidate = (st.currentIndex + 1) % count
                candidate
            }
            else -> (st.currentIndex + 1) % count
        }
        playIndex(nextIdx)
    }

    fun skipPrevious() {
        val st = _state.value
        val count = st.session?.episodes?.size ?: 0
        if (count <= 1 || st.positionMs > 5_000L) {
            seekTo(0L)
            return
        }
        val prevIdx = if (st.currentIndex > 0) st.currentIndex - 1 else count - 1
        playIndex(prevIdx)
    }

    fun cyclePlayMode() {
        _state.update {
            val next = when (it.playMode) {
                MusicPlayMode.SEQUENCE -> MusicPlayMode.REPEAT_ONE
                MusicPlayMode.REPEAT_ONE -> MusicPlayMode.SHUFFLE
                MusicPlayMode.SHUFFLE -> MusicPlayMode.SEQUENCE
            }
            it.copy(playMode = next)
        }
    }

    fun switchRoute(route: VodRoute) {
        val st = _state.value
        val session = st.session ?: return
        if (route.episodes.isEmpty()) return
        val safeIdx = st.currentIndex.coerceIn(0, route.episodes.lastIndex)
        _state.update {
            it.copy(
                session = session.copy(
                    routeName = route.name,
                    episodes = route.episodes,
                    currentIndex = safeIdx
                )
            )
        }
        playIndex(safeIdx)
    }

    fun retryCurrent() {
        playIndex(_state.value.currentIndex)
    }

    private fun handleTrackEnded() {
        val st = _state.value
        if (st.playMode == MusicPlayMode.REPEAT_ONE) {
            seekTo(0L)
            exoPlayer?.play()
        } else {
            skipNext()
        }
    }

    fun stopAndDismiss() {
        resolveJob?.cancel()
        lyricJob?.cancel()
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _state.value = MusicPlaybackState()
        appContext?.let { ctx ->
            runCatching { ctx.stopService(Intent(ctx, MusicPlaybackService::class.java)) }
        }
    }

    private fun startForegroundService(context: Context) {
        val intent = Intent(context, MusicPlaybackService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}

class MusicPlaybackService : Service() {

    companion object {
        private const val CHANNEL_ID = "solisreel_music_playback"
        private const val NOTIFICATION_ID = 4108
        const val ACTION_PLAY_PAUSE = "com.solisreel.android.music.PLAY_PAUSE"
        const val ACTION_NEXT = "com.solisreel.android.music.NEXT"
        const val ACTION_PREV = "com.solisreel.android.music.PREV"
        const val ACTION_STOP = "com.solisreel.android.music.STOP"
    }

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        mediaSession = MediaSession(this, "SolisReelMusicSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = MusicPlaybackManager.togglePlayPause()
                override fun onPause() = MusicPlaybackManager.togglePlayPause()
                override fun onSkipToNext() = MusicPlaybackManager.skipNext()
                override fun onSkipToPrevious() = MusicPlaybackManager.skipPrevious()
                override fun onSeekTo(pos: Long) = MusicPlaybackManager.seekTo(pos)
                override fun onStop() = MusicPlaybackManager.stopAndDismiss()
            })
            isActive = true
        }
        MusicPlaybackManager.onServiceUpdate = { updateSessionAndNotification() }
        startForegroundCompat(buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> MusicPlaybackManager.togglePlayPause()
            ACTION_NEXT -> MusicPlaybackManager.skipNext()
            ACTION_PREV -> MusicPlaybackManager.skipPrevious()
            ACTION_STOP -> {
                MusicPlaybackManager.stopAndDismiss()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        updateSessionAndNotification()
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        MusicPlaybackManager.stopAndDismiss()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        MusicPlaybackManager.onServiceUpdate = null
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "曜影音乐播放",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "后台音频播放与锁屏媒体控制"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateSessionAndNotification() {
        val st = MusicPlaybackManager.state.value
        if (!st.active) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_STOP
        val pbState = PlaybackState.Builder()
            .setActions(actions)
            .setState(
                if (st.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                st.positionMs,
                if (st.isPlaying) 1f else 0f
            )
            .build()
        mediaSession?.setPlaybackState(pbState)

        val metaBuilder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, st.trackTitle.ifBlank { "曜影音乐" })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, st.artist.ifBlank { st.qualityLabel })
            .putString(MediaMetadata.METADATA_KEY_ALBUM, st.album)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, st.durationMs)
        MusicPlaybackManager.currentCoverBitmap()?.let {
            metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it)
        }
        mediaSession?.setMetadata(metaBuilder.build())

        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, MusicPlaybackService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this, reqCode, intent, flags)
    }

    private fun buildNotification(): Notification {
        val st = MusicPlaybackManager.state.value
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        builder.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(st.trackTitle.ifBlank { "曜影音乐" })
            .setContentText(
                listOf(st.artist, st.qualityLabel).filter { it.isNotBlank() }.joinToString(" · ")
                    .ifBlank { "正在播放" }
            )
            .setContentIntent(contentPi)
            .setOngoing(st.isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        MusicPlaybackManager.currentCoverBitmap()?.let { builder.setLargeIcon(it) }

        val prevAction = Notification.Action.Builder(
            android.R.drawable.ic_media_previous,
            "上一曲",
            servicePendingIntent(ACTION_PREV, 1)
        ).build()
        val playPauseAction = Notification.Action.Builder(
            if (st.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            if (st.isPlaying) "暂停" else "播放",
            servicePendingIntent(ACTION_PLAY_PAUSE, 2)
        ).build()
        val nextAction = Notification.Action.Builder(
            android.R.drawable.ic_media_next,
            "下一曲",
            servicePendingIntent(ACTION_NEXT, 3)
        ).build()

        builder.addAction(prevAction)
        builder.addAction(playPauseAction)
        builder.addAction(nextAction)

        val mediaStyle = Notification.MediaStyle()
            .setShowActionsInCompactView(0, 1, 2)
        mediaSession?.sessionToken?.let { mediaStyle.setMediaSession(it) }
        builder.setStyle(mediaStyle)

        return builder.build()
    }
}
