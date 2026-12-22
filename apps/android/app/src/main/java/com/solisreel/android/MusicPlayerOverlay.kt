package com.solisreel.android

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subject
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

import com.solisreel.android.core.SolisNative
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import android.widget.Toast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke

private fun Modifier.musicTvFocusable(
    enabled: Boolean = true,
    cornerRadius: androidx.compose.ui.unit.Dp = 14.dp,
    focusedScale: Float = 1.04f,
    focusedBorderColor: Color = Color(0xFF00E5B0),
    onClick: () -> Unit
): Modifier = composed {
    val context = LocalContext.current
    val isTv = remember(context) { com.solisreel.android.tv.TvMode.isTv(context) }
    if (!isTv) {
        this.clickable(enabled = enabled, onClick = onClick)
    } else {
        var focusedMod by remember { mutableStateOf(false) }
        val interactionSource = remember { MutableInteractionSource() }
        val focusedInt by interactionSource.collectIsFocusedAsState()
        val focused = enabled && (focusedMod || focusedInt)
        val scaleVal by animateFloatAsState(
            targetValue = if (focused) focusedScale else 1f,
            animationSpec = tween(durationMillis = 120),
            label = "musicTvFocusScale"
        )
        val shape = RoundedCornerShape(cornerRadius)
        this
            .scale(scaleVal)
            .onFocusChanged { focusedMod = it.isFocused || it.hasFocus }
            .then(
                if (focused) {
                    Modifier.border(2.5.dp, focusedBorderColor, shape)
                } else {
                    Modifier
                }
            )
            .onKeyEvent { ev ->
                if (enabled && ev.type == KeyEventType.KeyUp &&
                    (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
                ) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    }
}

private fun Modifier.musicTvFocusRing(
    cornerRadius: androidx.compose.ui.unit.Dp = 999.dp,
    focusedScale: Float = 1.12f,
    focusedBorderColor: Color = Color(0xFF00E5B0)
): Modifier = composed {
    val context = LocalContext.current
    val isTv = remember(context) { com.solisreel.android.tv.TvMode.isTv(context) }
    if (!isTv) {
        this
    } else {
        var focused by remember { mutableStateOf(false) }
        val scaleVal by animateFloatAsState(
            targetValue = if (focused) focusedScale else 1f,
            animationSpec = tween(durationMillis = 120),
            label = "musicTvIconFocusScale"
        )
        val shape = RoundedCornerShape(cornerRadius)
        this
            .scale(scaleVal)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .then(
                if (focused) {
                    Modifier.border(2.5.dp, focusedBorderColor, shape)
                } else {
                    Modifier
                }
            )
    }
}

private data class MusicThemePalette(
    val isDark: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val surfaceSubtle: Color,
    val borderSubtle: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val navBarBg: Color,
    val navBarBorder: Color,
    val navSelectedBg: Color,
    val playerAccentOnDark: Color,
)

@Composable
private fun rememberMusicThemePalette(): MusicThemePalette {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val bgTop = if (isDark) {
        scheme.surfaceVariant.copy(alpha = 0.65f).compositeOver(scheme.background)
    } else {
        scheme.primaryContainer.copy(alpha = 0.42f).compositeOver(scheme.background)
    }
    val playerAccentOnDark = if (scheme.primary.luminance() < 0.28f) {
        scheme.primaryContainer.copy(alpha = 0.95f)
    } else {
        scheme.primary
    }
    return MusicThemePalette(
        isDark = isDark,
        bgTop = bgTop,
        bgMid = scheme.background,
        bgBottom = if (isDark) scheme.background else scheme.surface,
        surfaceCard = if (isDark) scheme.surfaceVariant.copy(alpha = 0.52f) else scheme.surface.copy(alpha = 0.92f),
        surfaceElevated = if (isDark) scheme.surfaceVariant.copy(alpha = 0.88f) else scheme.surface,
        surfaceSubtle = if (isDark) scheme.onSurface.copy(alpha = 0.09f) else scheme.primary.copy(alpha = 0.08f),
        borderSubtle = scheme.outlineVariant.copy(alpha = if (isDark) 0.45f else 0.72f),
        accent = scheme.primary,
        accentSoft = scheme.primary.copy(alpha = if (isDark) 0.22f else 0.14f),
        onAccent = scheme.onPrimary,
        textPrimary = scheme.onSurface,
        textSecondary = scheme.onSurfaceVariant,
        textMuted = scheme.onSurfaceVariant.copy(alpha = 0.72f),
        navBarBg = if (isDark) scheme.surfaceVariant.copy(alpha = 0.94f) else scheme.surface.copy(alpha = 0.96f),
        navBarBorder = scheme.outlineVariant.copy(alpha = 0.68f),
        navSelectedBg = scheme.primaryContainer.copy(alpha = if (isDark) 0.85f else 0.92f),
        playerAccentOnDark = playerAccentOnDark,
    )
}




data class SavedMusicTrack(
    val name: String,
    val url: String,
    val artist: String = "",
    val coverUrl: String = "",
    val sourceKey: String = "",
    val vodId: String = "",
    val routeName: String = ""
)

data class CustomMusicPlaylist(
    val id: String,
    val name: String,
    val tracks: List<SavedMusicTrack>
)

data class MusicLibrarySnapshot(
    val favorites: List<SavedMusicTrack> = emptyList(),
    val playlists: List<CustomMusicPlaylist> = emptyList()
)

object MusicLibraryStore {
    private const val PREF_NAME = "solis_music_library_v1"
    private const val KEY_FAVORITES = "favorites_json"
    private const val KEY_PLAYLISTS = "playlists_json"

    private var loaded = false
    private val _state = MutableStateFlow(MusicLibrarySnapshot())
    val state: StateFlow<MusicLibrarySnapshot> = _state.asStateFlow()

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val favs = parseTracks(prefs.getString(KEY_FAVORITES, "[]").orEmpty())
        val pls = parsePlaylists(prefs.getString(KEY_PLAYLISTS, "[]").orEmpty())
        _state.value = MusicLibrarySnapshot(favorites = favs, playlists = pls)
    }

    private fun save(context: Context, snapshot: MusicLibrarySnapshot) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_FAVORITES, serializeTracks(snapshot.favorites).toString())
            .putString(KEY_PLAYLISTS, serializePlaylists(snapshot.playlists).toString())
            .apply()
        _state.value = snapshot
    }

    fun isFavorite(url: String): Boolean {
        val u = url.trim()
        if (u.isEmpty()) return false
        return _state.value.favorites.any { it.url == u }
    }

    fun toggleFavorite(context: Context, track: SavedMusicTrack): Boolean {
        ensureLoaded(context)
        val u = track.url.trim()
        if (u.isEmpty()) return false
        val cur = _state.value
        val exists = cur.favorites.any { it.url == u }
        val updated = if (exists) {
            cur.favorites.filterNot { it.url == u }
        } else {
            listOf(track.copy(url = u)) + cur.favorites
        }
        save(context, cur.copy(favorites = updated))
        return !exists
    }

    fun createPlaylist(context: Context, rawName: String): CustomMusicPlaylist? {
        ensureLoaded(context)
        val clean = rawName.trim()
        if (clean.isEmpty()) return null
        val cur = _state.value
        val created = CustomMusicPlaylist(
            id = UUID.randomUUID().toString(),
            name = clean,
            tracks = emptyList()
        )
        save(context, cur.copy(playlists = listOf(created) + cur.playlists))
        return created
    }

    fun deletePlaylist(context: Context, playlistId: String) {
        ensureLoaded(context)
        val cur = _state.value
        save(context, cur.copy(playlists = cur.playlists.filterNot { it.id == playlistId }))
    }

    fun addTrackToPlaylist(context: Context, playlistId: String, track: SavedMusicTrack): Boolean {
        ensureLoaded(context)
        val u = track.url.trim()
        if (u.isEmpty()) return false
        val cur = _state.value
        var added = false
        val updated = cur.playlists.map { pl ->
            if (pl.id == playlistId) {
                if (pl.tracks.any { it.url == u }) {
                    pl
                } else {
                    added = true
                    pl.copy(tracks = pl.tracks + track.copy(url = u))
                }
            } else {
                pl
            }
        }
        if (added) {
            save(context, cur.copy(playlists = updated))
        }
        return added
    }

    fun removeTrackFromPlaylist(context: Context, playlistId: String, trackUrl: String) {
        ensureLoaded(context)
        val cur = _state.value
        val updated = cur.playlists.map { pl ->
            if (pl.id == playlistId) pl.copy(tracks = pl.tracks.filterNot { it.url == trackUrl }) else pl
        }
        save(context, cur.copy(playlists = updated))
    }

    fun toPlayerSession(title: String, tracks: List<SavedMusicTrack>, startIndex: Int): PlayerSession {
        val safeIdx = startIndex.coerceIn(0, (tracks.size - 1).coerceAtLeast(0))
        val first = tracks.getOrNull(safeIdx)
        val episodes = tracks.map { t ->
            val label = if (t.artist.isNotBlank() && !t.name.contains(t.artist)) "${t.name} - ${t.artist}" else t.name
            VodEpisode(name = label, url = t.url)
        }
        return PlayerSession(
            title = title,
            isLive = false,
            sourceKey = first?.sourceKey.orEmpty(),
            vodId = first?.vodId.orEmpty(),
            routeName = first?.routeName?.ifBlank { title } ?: title,
            episodes = episodes,
            currentIndex = safeIdx,
            directUrl = first?.url.orEmpty(),
            poster = first?.coverUrl.orEmpty()
        )
    }

    private fun parseTracks(raw: String): List<SavedMusicTrack> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<SavedMusicTrack>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isEmpty()) continue
            out.add(
                SavedMusicTrack(
                    name = o.optString("name").ifBlank { "未知曲目" },
                    url = url,
                    artist = o.optString("artist"),
                    coverUrl = o.optString("coverUrl"),
                    sourceKey = o.optString("sourceKey"),
                    vodId = o.optString("vodId"),
                    routeName = o.optString("routeName")
                )
            )
        }
        return out
    }

    private fun serializeTracks(list: List<SavedMusicTrack>): JSONArray {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().apply {
                put("name", t.name)
                put("url", t.url)
                put("artist", t.artist)
                put("coverUrl", t.coverUrl)
                put("sourceKey", t.sourceKey)
                put("vodId", t.vodId)
                put("routeName", t.routeName)
            })
        }
        return arr
    }

    private fun parsePlaylists(raw: String): List<CustomMusicPlaylist> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<CustomMusicPlaylist>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val name = o.optString("name").trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val tracksArr = o.optJSONArray("tracks")
            val tracks = parseTracks(tracksArr?.toString() ?: "[]")
            out.add(CustomMusicPlaylist(id = id, name = name, tracks = tracks))
        }
        return out
    }

    private fun serializePlaylists(list: List<CustomMusicPlaylist>): JSONArray {
        val arr = JSONArray()
        list.forEach { pl ->
            arr.put(JSONObject().apply {
                put("id", pl.id)
                put("name", pl.name)
                put("tracks", serializeTracks(pl.tracks))
            })
        }
        return arr
    }
}

@Composable
private fun AddToPlaylistDialog(
    track: SavedMusicTrack,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lib by MusicLibraryStore.state.collectAsState()
    var newListName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1813),
        title = {
            Text(
                text = "添加到播放列表",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = track.name,
                    color = Color(0xCCF5C463),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0x2AF3B848),
                    modifier = Modifier
                        .fillMaxWidth()
                        .musicTvFocusable {
                            val epLabel = if (track.artist.isNotBlank() && !track.name.contains(track.artist)) {
                                "${track.name} - ${track.artist}"
                            } else {
                                track.name
                            }
                            val ok = MusicPlaybackManager.appendToQueue(
                                context = context,
                                ep = VodEpisode(name = epLabel, url = track.url),
                                sourceKey = track.sourceKey,
                                poster = track.coverUrl
                            )
                            Toast.makeText(
                                context,
                                if (ok) "已加入当前播放队列" else "该歌曲已在当前播放队列中",
                                Toast.LENGTH_SHORT
                            ).show()
                            onDismiss()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = Color(0xFFF5C463),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "加入当前播放队列",
                            color = Color(0xFFF5C463),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = newListName,
                        onValueChange = { newListName = it },
                        singleLine = true,
                        placeholder = { Text("新建歌单名称", color = Color(0x66FFFFFF), fontSize = 12.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFFF3B848),
                            unfocusedBorderColor = Color(0x33FFFFFF)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val pl = MusicLibraryStore.createPlaylist(context, newListName)
                            if (pl != null) {
                                MusicLibraryStore.addTrackToPlaylist(context, pl.id, track)
                                Toast.makeText(context, "已创建「${pl.name}」并加入", Toast.LENGTH_SHORT).show()
                                newListName = ""
                                onDismiss()
                            }
                        },
                        enabled = newListName.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFF3B848),
                            contentColor = Color(0xFF1A140E)
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text("新建", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (lib.playlists.isNotEmpty()) {
                    Text("我的歌单", color = Color(0x99FFFFFF), fontSize = 12.sp)
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((lib.playlists.size.coerceAtMost(4) * 48).dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(lib.playlists) { pl ->
                            val exists = pl.tracks.any { it.url == track.url }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0x16FFFFFF),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .musicTvFocusable {
                                        val added = MusicLibraryStore.addTrackToPlaylist(context, pl.id, track)
                                        Toast.makeText(
                                            context,
                                            if (added) "已加入歌单「${pl.name}」" else "已在歌单「${pl.name}」中",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        onDismiss()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LibraryMusic,
                                        contentDescription = null,
                                        tint = Color(0xFFF5C463),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${pl.name} (${pl.tracks.size})",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (exists) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "已添加",
                                            tint = Color(0xFF66BB6A),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = Color(0xCCFFFFFF))
            }
        }
    )
}

private fun formatMusicDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return "%02d:%02d".format(m, s)
}

private fun activeLyricIndex(lyrics: List<LyricLine>, posMs: Long): Int {
    if (lyrics.isEmpty()) return -1
    var lo = 0
    var hi = lyrics.lastIndex
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lyrics[mid].timeMs <= posMs + 150L) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}


enum class MusicVisualizerStyle(val label: String) {
    BARS("律动"),
    RING("环波"),
    WAVE("波浪"),
    PARTICLES("星尘"),
    OFF("关");

    fun next(): MusicVisualizerStyle {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

private fun loadVisualizerStyle(context: Context): MusicVisualizerStyle {
    val saved = context.getSharedPreferences("solis_music_prefs", Context.MODE_PRIVATE)
        .getString("visualizer_style", MusicVisualizerStyle.BARS.name)
    return runCatching { MusicVisualizerStyle.valueOf(saved ?: "") }.getOrDefault(MusicVisualizerStyle.BARS)
}

private fun saveVisualizerStyle(context: Context, style: MusicVisualizerStyle) {
    context.getSharedPreferences("solis_music_prefs", Context.MODE_PRIVATE)
        .edit()
        .putString("visualizer_style", style.name)
        .apply()
}

@Composable
private fun rememberVisualizerPhase(isPlaying: Boolean): Pair<Float, Float> {
    var phase by remember { mutableFloatStateOf(0f) }
    var energy by remember { mutableFloatStateOf(0f) }
    var lastNanos by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying) {
        lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now
                val targetEnergy = if (isPlaying) 1f else 0f
                energy += (targetEnergy - energy) * (dt * 6f).coerceAtMost(1f)
                if (energy > 0.005f) {
                    phase += dt * (2.6f + 0.4f * energy)
                }
            }
            if (!isPlaying && energy < 0.005f) {
                energy = 0f
                break
            }
        }
    }
    return phase to energy
}

private fun bandValue(index: Int, total: Int, phase: Float, seed: Int): Float {
    val norm = index.toFloat() / total.coerceAtLeast(1).toFloat()
    val s = (seed % 97) * 0.13f
    val bass = 0.55f + 0.45f * sin(phase * 1.9f + norm * 3.1f + s)
    val mid = 0.5f + 0.5f * sin(phase * 3.4f - norm * 7.8f + s * 1.7f)
    val treble = 0.5f + 0.5f * cos(phase * 5.2f + norm * 14.5f - s * 0.9f)
    val envelope = 0.45f + 0.55f * sin(norm * PI.toFloat()).coerceAtLeast(0.15f)
    return ((bass * 0.48f + mid * 0.34f + treble * 0.18f) * envelope).coerceIn(0.08f, 1f)
}

@Composable
private fun MusicSpectrumOverlay(
    style: MusicVisualizerStyle,
    isPlaying: Boolean,
    seed: Int,
    modifier: Modifier = Modifier
) {
    if (style == MusicVisualizerStyle.OFF || style == MusicVisualizerStyle.RING) return
    val (phase, energy) = rememberVisualizerPhase(isPlaying)
    val peakLevels = remember { FloatArray(32) { 0f } }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        when (style) {
            MusicVisualizerStyle.BARS -> {
                val count = 32
                val gap = 4.dp.toPx()
                val barW = ((w - gap * (count - 1)) / count).coerceAtLeast(3f)
                for (i in 0 until count) {
                    val v = bandValue(i, count, phase, seed) * energy
                    val curH = (h * 0.10f + h * 0.82f * v).coerceAtMost(h)
                    val prevPeak = peakLevels[i]
                    val nextPeak = if (curH >= prevPeak) curH else (prevPeak - h * 0.018f).coerceAtLeast(curH)
                    peakLevels[i] = nextPeak

                    val x = i * (barW + gap)
                    val topY = h - curH
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color(0xFFFFDE7D), Color(0xFFF3B848), Color(0x55F3B848)),
                            startY = topY,
                            endY = h
                        ),
                        topLeft = Offset(x, topY),
                        size = Size(barW, curH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                    if (energy > 0.02f) {
                        val capY = (h - nextPeak - 4.dp.toPx()).coerceAtLeast(0f)
                        drawRoundRect(
                            color = Color(0xEEFFF2C2),
                            topLeft = Offset(x, capY),
                            size = Size(barW, 2.5.dp.toPx()),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                    }
                }
            }

            MusicVisualizerStyle.WAVE -> {
                val layers = listOf(
                    Triple(Color(0xAAF5C463), 1.0f, 0f),
                    Triple(Color(0x66FF9E44), 1.45f, 1.8f),
                    Triple(Color(0x44FFE699), 0.72f, 3.5f)
                )
                val centerY = h * 0.56f
                for ((color, freqScale, phaseOff) in layers) {
                    val path = Path()
                    val steps = 48
                    for (i in 0..steps) {
                        val t = i.toFloat() / steps
                        val x = t * w
                        val edgeFade = sin(t * PI.toFloat())
                        val amp = h * 0.38f * energy * edgeFade
                        val y = centerY +
                            sin(t * 9.5f * freqScale + phase * 1.6f + phaseOff) * amp * 0.65f +
                            cos(t * 17f * freqScale - phase * 2.3f + phaseOff) * amp * 0.35f
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            MusicVisualizerStyle.PARTICLES -> {
                val count = 28
                for (i in 0 until count) {
                    val frac = (i + 0.5f) / count
                    val drift = (phase * (0.28f + (i % 5) * 0.07f) + i * 0.37f) % 1f
                    val y = h * (1f - drift)
                    val sway = sin(phase * 1.4f + i * 1.3f) * 14.dp.toPx() * energy
                    val x = (frac * w + sway).coerceIn(4f, w - 4f)
                    val pulse = bandValue(i, count, phase, seed) * energy
                    val radius = (2.2.dp.toPx() + 3.8.dp.toPx() * pulse) * (1f - drift * 0.55f)
                    val alpha = ((1f - drift) * (0.25f + 0.75f * energy)).coerceIn(0f, 1f)
                    drawCircle(
                        color = if (i % 3 == 0) Color(0xFFFFE7A3).copy(alpha = alpha) else Color(0xFFF3B848).copy(alpha = alpha),
                        radius = radius,
                        center = Offset(x, y)
                    )
                }
            }

            else -> {}
        }
    }
}

@Composable
private fun MusicRingSpectrumCanvas(
    isPlaying: Boolean,
    seed: Int,
    modifier: Modifier = Modifier
) {
    val (phase, energy) = rememberVisualizerPhase(isPlaying)
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val baseRadius = size.minDimension * 0.40f
        val maxBarLen = size.minDimension * 0.10f
        val count = 64
        for (i in 0 until count) {
            val angle = (i.toFloat() / count) * (2.0 * PI) - PI / 2.0
            val v = bandValue(i, count, phase, seed) * energy
            val len = 3.dp.toPx() + maxBarLen * v
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            val start = Offset(cx + cosA * baseRadius, cy + sinA * baseRadius)
            val end = Offset(cx + cosA * (baseRadius + len), cy + sinA * (baseRadius + len))
            drawLine(
                color = if (i % 2 == 0) Color(0xFFF5C463).copy(alpha = 0.45f + 0.55f * v)
                else Color(0xFFFF9E44).copy(alpha = 0.35f + 0.55f * v),
                start = start,
                end = end,
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPlayerScreen(
    onMinimize: () -> Unit,
    onSwitchToVideoMode: (PlayerSession) -> Unit
) {
    val context = LocalContext.current
    val state by MusicPlaybackManager.state.collectAsState()
    var showFullLyrics by remember { mutableStateOf(false) }
    var vizStyle by remember { mutableStateOf(loadVisualizerStyle(context)) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var playlistPickerTrack by remember { mutableStateOf<SavedMusicTrack?>(null) }
    val libState by MusicLibraryStore.state.collectAsState()
    LaunchedEffect(Unit) { MusicLibraryStore.ensureLoaded(context) }
    val currentEp = state.session?.episodes?.getOrNull(state.currentIndex)
    val currentUrl = currentEp?.url?.ifBlank { state.session?.directUrl.orEmpty() } ?: state.session?.directUrl.orEmpty()
    val currentSavedTrack = remember(currentUrl, state.trackTitle, state.artist, state.coverUrl, state.session) {
        if (currentUrl.isBlank()) null else SavedMusicTrack(
            name = state.trackTitle.ifBlank { currentEp?.name.orEmpty() }.ifBlank { "未知曲目" },
            url = currentUrl,
            artist = state.artist,
            coverUrl = state.coverUrl.ifBlank { state.session?.poster.orEmpty() },
            sourceKey = state.session?.sourceKey.orEmpty(),
            vodId = state.session?.vodId.orEmpty(),
            routeName = state.session?.routeName.orEmpty()
        )
    }
    val isCurrentFav = currentUrl.isNotBlank() && libState.favorites.any { it.url == currentUrl }
    var showQualitySheet by remember { mutableStateOf(false) }
    var draggingSlider by remember { mutableStateOf(false) }
    var sliderDraftMs by remember { mutableFloatStateOf(0f) }

    BackHandler { onMinimize() }

    val activeIdx = remember(state.lyrics, state.positionMs) {
        activeLyricIndex(state.lyrics, state.positionMs)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF120E0B))
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.MediaPlayPause, Key.Spacebar -> {
                        if (!state.isResolving) MusicPlaybackManager.togglePlayPause()
                        true
                    }
                    Key.MediaNext, Key.ChannelUp -> {
                        MusicPlaybackManager.skipNext()
                        true
                    }
                    Key.MediaPrevious, Key.ChannelDown -> {
                        MusicPlaybackManager.skipPrevious()
                        true
                    }
                    Key.MediaFastForward -> {
                        val target = (state.positionMs + 10_000L).coerceAtMost(state.durationMs.coerceAtLeast(0L))
                        MusicPlaybackManager.seekTo(target)
                        true
                    }
                    Key.MediaRewind -> {
                        val target = (state.positionMs - 10_000L).coerceAtLeast(0L)
                        MusicPlaybackManager.seekTo(target)
                        true
                    }
                    else -> false
                }
            }
    ) {
        if (state.coverUrl.isNotBlank()) {
            AsyncImage(
                model = state.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(10.dp)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x6614100C),
                            Color(0x88100C09),
                            Color(0xCC0A0806)
                        )
                    )
                )
        )

        val playerPalette = rememberMusicThemePalette()
        val playerAccent = playerPalette.playerAccentOnDark
        val playerCfg = androidx.compose.ui.platform.LocalConfiguration.current
        val isLandscapePlayer = playerCfg.screenWidthDp > playerCfg.screenHeightDp
        val coverRotation = remember { Animatable(0f) }
        LaunchedEffect(state.isPlaying, state.trackTitle) {
            if (state.isPlaying) {
                while (true) {
                    val start = coverRotation.value % 360f
                    coverRotation.snapTo(start)
                    coverRotation.animateTo(
                        targetValue = start + 360f,
                        animationSpec = tween(durationMillis = 22000, easing = LinearEasing)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = if (isLandscapePlayer) 24.dp else 20.dp, vertical = if (isLandscapePlayer) 6.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(modifier = Modifier.musicTvFocusRing(), onClick = onMinimize) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "收起",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = state.trackTitle.ifBlank { "曜影音乐" },
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sub = listOf(state.artist, state.album).filter { it.isNotBlank() }.joinToString(" · ")
                    if (sub.isNotBlank()) {
                        Text(
                            text = sub,
                            color = Color(0xCCFFFFFF),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (showFullLyrics) playerAccent.copy(alpha = 0.28f) else Color(0x22FFFFFF),
                    modifier = Modifier.musicTvFocusable { showFullLyrics = !showFullLyrics }
                ) {
                    Text(
                        text = if (showFullLyrics) "退出全屏" else "全屏歌词",
                        color = if (showFullLyrics) playerAccent else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
            }

            // Quality / Route pill
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
            ) {
                val routes = state.session?.routes.orEmpty()
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0x28F3B848),
                    modifier = Modifier.musicTvFocusable(enabled = routes.size > 1) { showQualitySheet = true }
                ) {
                    Text(
                        text = state.qualityLabel.ifBlank { "标准音质" } + if (routes.size > 1) " ▾" else "",
                        color = Color(0xFFF5C463),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                val totalTracks = state.session?.episodes?.size ?: 0
                if (totalTracks > 1) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0x1EFFFFFF)
                    ) {
                        Text(
                            text = "${state.currentIndex + 1} / $totalTracks",
                            color = Color(0xCCFFFFFF),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (vizStyle != MusicVisualizerStyle.OFF) Color(0x28F3B848) else Color(0x1EFFFFFF),
                    modifier = Modifier.musicTvFocusable {
                        val next = vizStyle.next()
                        vizStyle = next
                        saveVisualizerStyle(context, next)
                    }
                ) {
                    Text(
                        text = "频谱·${vizStyle.label}",
                        color = if (vizStyle != MusicVisualizerStyle.OFF) Color(0xFFF5C463) else Color(0xAAFFFFFF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }

            // Main center stage: Full-screen lyrics OR Landscape split (Left dynamic cover + Right scrolling lyrics) OR Portrait cover
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = Pair(showFullLyrics, isLandscapePlayer),
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "music_stage_toggle"
                ) { (fullLyrics, landscapeMode) ->
                    if (fullLyrics) {
                        val listState = rememberLazyListState()
                        LaunchedEffect(activeIdx, state.lyrics.size) {
                            if (activeIdx >= 0 && activeIdx < state.lyrics.size) {
                                listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
                            }
                        }
                        if (state.lyrics.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .musicTvFocusable { showFullLyrics = false },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (state.lyricsLoading) "正在匹配同步歌词..." else "暂无歌词（点击或按确认键退出全屏）",
                                    color = Color(0xBBFFFFFF),
                                    fontSize = 16.sp
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = if (landscapeMode) 36.dp else 56.dp),
                                verticalArrangement = Arrangement.spacedBy(if (landscapeMode) 16.dp else 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                itemsIndexed(state.lyrics) { idx, line ->
                                    val isCurrent = idx == activeIdx
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .fillMaxWidth(if (landscapeMode) 0.86f else 1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .musicTvFocusable { MusicPlaybackManager.seekTo(line.timeMs) }
                                            .padding(horizontal = 16.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = line.text,
                                            color = if (isCurrent) playerAccent else Color(0x88FFFFFF),
                                            fontSize = if (isCurrent) (if (landscapeMode) 23.sp else 20.sp) else (if (landscapeMode) 16.sp else 14.sp),
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                            textAlign = TextAlign.Center
                                        )
                                        if (line.trans.isNotBlank()) {
                                            Text(
                                                text = line.trans,
                                                color = if (isCurrent) Color(0xDDFFFFFF) else Color(0x55FFFFFF),
                                                fontSize = if (landscapeMode) 14.sp else 12.sp,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(top = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (landscapeMode) {
                        // 横屏双栏：左侧动态旋转封面 + 右侧同步滚动歌词
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(0.42f)
                                    .fillMaxHeight(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxHeight(if (vizStyle != MusicVisualizerStyle.OFF && vizStyle != MusicVisualizerStyle.RING) 0.74f else 0.88f)
                                        .aspectRatio(1f)
                                        .musicTvFocusable(cornerRadius = 999.dp) { showFullLyrics = true }
                                ) {
                                    if (vizStyle == MusicVisualizerStyle.RING) {
                                        MusicRingSpectrumCanvas(
                                            isPlaying = state.isPlaying,
                                            seed = state.trackTitle.hashCode(),
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxSize(if (vizStyle == MusicVisualizerStyle.RING) 0.74f else 0.92f)
                                            .clip(CircleShape)
                                            .background(Color(0xFF1A1614))
                                            .border(3.dp, playerAccent.copy(alpha = if (state.isPlaying) 0.72f else 0.3f), CircleShape)
                                            .graphicsLayer { rotationZ = coverRotation.value }
                                    ) {
                                        if (state.coverUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = state.coverUrl,
                                                contentDescription = state.trackTitle,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.GraphicEq,
                                                contentDescription = null,
                                                tint = playerAccent,
                                                modifier = Modifier.size(64.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xCC120E0B))
                                                .border(2.dp, Color(0x55FFFFFF), CircleShape)
                                        )
                                    }
                                }
                                if (vizStyle != MusicVisualizerStyle.OFF && vizStyle != MusicVisualizerStyle.RING) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    MusicSpectrumOverlay(
                                        style = vizStyle,
                                        isPlaying = state.isPlaying,
                                        seed = state.trackTitle.hashCode(),
                                        modifier = Modifier
                                            .fillMaxWidth(0.85f)
                                            .height(34.dp)
                                    )
                                }
                            }

                            val landLyricListState = rememberLazyListState()
                            LaunchedEffect(activeIdx, state.lyrics.size) {
                                if (activeIdx >= 0 && activeIdx < state.lyrics.size) {
                                    landLyricListState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .weight(0.58f)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (state.lyrics.isEmpty()) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.musicTvFocusable { showFullLyrics = true }
                                    ) {
                                        Text(
                                            text = if (state.lyricsLoading) "正在匹配同步歌词..." else "暂无同步歌词",
                                            color = Color(0xAAFFFFFF),
                                            fontSize = 15.sp
                                        )
                                        Text(
                                            text = "可点右上角「全屏歌词」切换视图",
                                            color = Color(0x66FFFFFF),
                                            fontSize = 12.sp
                                        )
                                    }
                                } else {
                                    LazyColumn(
                                        state = landLyricListState,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(vertical = 32.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        horizontalAlignment = Alignment.Start
                                    ) {
                                        itemsIndexed(state.lyrics) { idx, line ->
                                            val isCurrent = idx == activeIdx
                                            Column(
                                                horizontalAlignment = Alignment.Start,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .musicTvFocusable { MusicPlaybackManager.seekTo(line.timeMs) }
                                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    text = line.text,
                                                    color = if (isCurrent) playerAccent else Color(0x88FFFFFF),
                                                    fontSize = if (isCurrent) 19.sp else 14.sp,
                                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                                )
                                                if (line.trans.isNotBlank()) {
                                                    Text(
                                                        text = line.trans,
                                                        color = if (isCurrent) Color(0xCCFFFFFF) else Color(0x55FFFFFF),
                                                        fontSize = 12.sp,
                                                        modifier = Modifier.padding(top = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // 竖屏：动态旋转封面 + 频谱 + 2行同步歌词预览
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .musicTvFocusable { showFullLyrics = true },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth(if (vizStyle == MusicVisualizerStyle.RING) 0.84f else 0.72f)
                                    .aspectRatio(1f)
                            ) {
                                if (vizStyle == MusicVisualizerStyle.RING) {
                                    MusicRingSpectrumCanvas(
                                        isPlaying = state.isPlaying,
                                        seed = state.trackTitle.hashCode(),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0x22FFFFFF),
                                    shadowElevation = 18.dp,
                                    modifier = Modifier
                                        .fillMaxSize(if (vizStyle == MusicVisualizerStyle.RING) 0.74f else 0.94f)
                                        .border(3.dp, playerAccent.copy(alpha = if (state.isPlaying) 0.65f else 0.25f), CircleShape)
                                        .graphicsLayer { rotationZ = coverRotation.value }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (state.coverUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = state.coverUrl,
                                                contentDescription = state.trackTitle,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.GraphicEq,
                                                contentDescription = null,
                                                tint = playerAccent,
                                                modifier = Modifier.size(72.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xCC120E0B))
                                                .border(2.dp, Color(0x55FFFFFF), CircleShape)
                                        )
                                    }
                                }
                            }
                            if (vizStyle != MusicVisualizerStyle.OFF && vizStyle != MusicVisualizerStyle.RING) {
                                Spacer(modifier = Modifier.height(14.dp))
                                MusicSpectrumOverlay(
                                    style = vizStyle,
                                    isPlaying = state.isPlaying,
                                    seed = state.trackTitle.hashCode(),
                                    modifier = Modifier
                                        .fillMaxWidth(0.88f)
                                        .height(52.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                            } else {
                                Spacer(modifier = Modifier.height(18.dp))
                            }

                            val curLine = state.lyrics.getOrNull(activeIdx)
                            val nextLine = state.lyrics.getOrNull(activeIdx + 1)
                            if (curLine != null) {
                                Text(
                                    text = curLine.text,
                                    color = playerAccent,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                )
                                if (curLine.trans.isNotBlank()) {
                                    Text(
                                        text = curLine.trans,
                                        color = Color(0x99FFFFFF),
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp, start = 12.dp, end = 12.dp)
                                    )
                                } else if (nextLine != null) {
                                    Text(
                                        text = nextLine.text,
                                        color = Color(0x88FFFFFF),
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 4.dp, start = 12.dp, end = 12.dp)
                                    )
                                }
                            } else if (state.lyricsLoading) {
                                Text(
                                    text = "正在匹配歌词...",
                                    color = Color(0x77FFFFFF),
                                    fontSize = 13.sp
                                )
                            } else {
                                Text(
                                    text = "暂无同步歌词 · 点击切换全屏歌词",
                                    color = Color(0x66FFFFFF),
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }

            // Error banner if any
            if (!state.errorMsg.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                ) {
                    Text(
                        text = state.errorMsg.orEmpty(),
                        color = Color(0xFFFF8A80),
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    TextButton(onClick = { MusicPlaybackManager.retryCurrent() }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "重试",
                            tint = Color(0xFFF5C463),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("重试", color = Color(0xFFF5C463), fontSize = 12.sp)
                    }
                }
            }

            // Favorite & Playlist quick actions
            if (currentSavedTrack != null && !(showFullLyrics && isLandscapePlayer)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isCurrentFav) Color(0x33FF5E7E) else Color(0x18FFFFFF),
                        modifier = Modifier.musicTvFocusable {
                            val favNow = MusicLibraryStore.toggleFavorite(context, currentSavedTrack)
                            Toast.makeText(
                                context,
                                if (favNow) "已收藏歌曲" else "已取消收藏",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = if (isCurrentFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "收藏",
                                tint = if (isCurrentFav) Color(0xFFFF5E7E) else Color(0xDDFFFFFF),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (isCurrentFav) "已收藏" else "收藏",
                                color = if (isCurrentFav) Color(0xFFFF8CA3) else Color(0xDDFFFFFF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0x18FFFFFF),
                        modifier = Modifier.musicTvFocusable { playlistPickerTrack = currentSavedTrack }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlaylistAdd,
                                contentDescription = "加入歌单",
                                tint = Color(0xFFF5C463),
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "加入歌单",
                                color = Color(0xDDFFFFFF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Progress slider
            val durFloat = state.durationMs.coerceAtLeast(1L).toFloat()
            val curValue = if (draggingSlider) sliderDraftMs else state.positionMs.toFloat().coerceIn(0f, durFloat)
            Slider(
                value = curValue,
                onValueChange = {
                    draggingSlider = true
                    sliderDraftMs = it
                },
                onValueChangeFinished = {
                    draggingSlider = false
                    MusicPlaybackManager.seekTo(sliderDraftMs.toLong())
                },
                valueRange = 0f..durFloat,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFFF5C463),
                    activeTrackColor = Color(0xFFF5C463),
                    inactiveTrackColor = Color(0x33FFFFFF)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatMusicDuration(curValue.toLong()),
                    color = Color(0xAAFFFFFF),
                    fontSize = 11.sp
                )
                Text(
                    text = formatMusicDuration(state.durationMs),
                    color = Color(0xAAFFFFFF),
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.height(if (isLandscapePlayer) 2.dp else 10.dp))

            // Transport controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (isLandscapePlayer) 4.dp else 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0x1EFFFFFF),
                    modifier = Modifier.musicTvFocusable { MusicPlaybackManager.cyclePlayMode() }
                ) {
                    Text(
                        text = when (state.playMode) {
                            MusicPlayMode.SEQUENCE -> "顺序"
                            MusicPlayMode.REPEAT_ONE -> "单曲"
                            MusicPlayMode.SHUFFLE -> "随机"
                        },
                        color = Color(0xDDFFFFFF),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
                IconButton(modifier = Modifier.musicTvFocusRing(), onClick = { MusicPlaybackManager.skipPrevious() }) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一曲",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
                val tvPlayFocusRequester = remember { FocusRequester() }
                val tvOverlayCtx = LocalContext.current
                LaunchedEffect(Unit) {
                    if (com.solisreel.android.tv.TvMode.isTv(tvOverlayCtx)) {
                        runCatching { tvPlayFocusRequester.requestFocus() }
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = Color(0xFFF3B848),
                    modifier = Modifier
                        .size(64.dp)
                        .focusRequester(tvPlayFocusRequester)
                        .musicTvFocusable(cornerRadius = 999.dp, focusedScale = 1.12f) {
                            if (!state.isResolving) MusicPlaybackManager.togglePlayPause()
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.isResolving) {
                            CircularProgressIndicator(
                                color = Color(0xFF1A140E),
                                strokeWidth = 2.6.dp,
                                modifier = Modifier.size(26.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "暂停" else "播放",
                                tint = Color(0xFF1A140E),
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }
                IconButton(modifier = Modifier.musicTvFocusRing(), onClick = { MusicPlaybackManager.skipNext() }) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "下一曲",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0x1EFFFFFF),
                    modifier = Modifier.musicTvFocusable { showQueueSheet = true }
                ) {
                    Text(
                        text = "列表",
                        color = Color(0xDDFFFFFF),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }

    if (showQueueSheet) {
        val episodes = state.session?.episodes.orEmpty()
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = Color(0xFF1B1612)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "当前播放队列 (${episodes.size} 首)",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = {
                        showQueueSheet = false
                        MusicPlaybackManager.stopAndDismiss()
                        onMinimize()
                    }) {
                        Text("停止并关闭", color = Color(0xFFFF8A80), fontSize = 13.sp)
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(episodes) { idx, ep ->
                        val selected = idx == state.currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Color(0x2AF3B848) else Color.Transparent)
                                .musicTvFocusable {
                                    MusicPlaybackManager.playIndex(idx)
                                    showQueueSheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = Color(0xFFF3B848),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                text = "${idx + 1}. ${ep.name}",
                                color = if (selected) Color(0xFFF5C463) else Color(0xDDFFFFFF),
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            val qTrack = SavedMusicTrack(
                                name = ep.name,
                                url = ep.url,
                                coverUrl = state.session?.poster.orEmpty(),
                                sourceKey = state.session?.sourceKey.orEmpty(),
                                vodId = state.session?.vodId.orEmpty(),
                                routeName = state.session?.routeName.orEmpty()
                            )
                            val qFav = libState.favorites.any { it.url == ep.url }
                            IconButton(
                                onClick = {
                                    val favNow = MusicLibraryStore.toggleFavorite(context, qTrack)
                                    Toast.makeText(context, if (favNow) "已收藏歌曲" else "已取消收藏", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = if (qFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "收藏",
                                    tint = if (qFav) Color(0xFFFF5E7E) else Color(0x88FFFFFF),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            IconButton(
                                onClick = { playlistPickerTrack = qTrack },
                                modifier = Modifier.size(30.dp).musicTvFocusRing()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlaylistAdd,
                                    contentDescription = "加入歌单",
                                    tint = Color(0xCCF5C463),
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    playlistPickerTrack?.let { target ->
        AddToPlaylistDialog(
            track = target,
            onDismiss = { playlistPickerTrack = null }
        )
    }

    if (showQualitySheet) {
        val routes = state.session?.routes.orEmpty()
        ModalBottomSheet(
            onDismissRequest = { showQualitySheet = false },
            containerColor = Color(0xFF1B1612)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "切换音质 / 线路",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                routes.forEach { r ->
                    val active = r.name == state.session?.routeName
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) Color(0x33F3B848) else Color(0x14FFFFFF),
                        modifier = Modifier
                            .fillMaxWidth()
                            .musicTvFocusable {
                                MusicPlaybackManager.switchRoute(r)
                                showQualitySheet = false
                            }
                    ) {
                        Text(
                            text = r.name,
                            color = if (active) Color(0xFFF5C463) else Color.White,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
fun MusicMiniPlayerBar(
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mt = rememberMusicThemePalette()
    val state by MusicPlaybackManager.state.collectAsState()
    if (!state.active) return

    val activeIdx = remember(state.lyrics, state.positionMs) {
        activeLyricIndex(state.lyrics, state.positionMs)
    }
    val subtitle = state.lyrics.getOrNull(activeIdx)?.text?.takeIf { it.isNotBlank() }
        ?: state.artist.ifBlank { state.qualityLabel.ifBlank { "后台播放中" } }

    val progressFrac = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xEE1B1512),
        border = BorderStroke(1.dp, Color(0x45F3B848)),
        shadowElevation = 12.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .musicTvFocusable { onExpand() }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = mt.accentSoft,
                modifier = Modifier.size(42.dp)
            ) {
                if (state.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = state.coverUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = mt.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = state.trackTitle.ifBlank { "曜影音乐" },
                    color = mt.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = mt.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = { MusicPlaybackManager.togglePlayPause() },
                modifier = Modifier.size(36.dp).musicTvFocusRing()
            ) {
                if (state.isResolving) {
                    CircularProgressIndicator(
                        color = mt.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "播放/暂停",
                        tint = mt.accent
                    )
                }
            }
            IconButton(
                onClick = { MusicPlaybackManager.skipNext() },
                modifier = Modifier.size(34.dp).musicTvFocusRing()
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "下一曲",
                    tint = mt.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(
                onClick = { MusicPlaybackManager.stopAndDismiss() },
                modifier = Modifier.size(32.dp).musicTvFocusRing()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭音乐",
                    tint = mt.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(Color(0x18FFFFFF))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progressFrac)
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(mt.accent, Color(0xFFFF7A59))))
            )
        }
        }
    }
}

private data class MusicSourceItem(
    val id: String,
    val name: String,
    val groupName: String
)

private data class MusicTrackCard(
    val id: String,
    val title: String,
    val remarks: String,
    val pic: String,
    val sourceId: String
)

private fun isLikelyMusicSourceName(name: String, group: String): Boolean {
    val combined = "$name $group".lowercase()
    val keywords = listOf("音乐", "洛雪", "lx", "music", "听书", "畅听", "酷我", "网易云", "qq音乐", "汽水", "播客", "gd音乐", "音频")
    return keywords.any { combined.contains(it) }
}

private fun parseMusicListFromAny(raw: Any?, sourceId: String): List<MusicTrackCard> {
    val arr: JSONArray = when (raw) {
        is JSONArray -> raw
        is JSONObject -> raw.optJSONArray("list") ?: raw.optJSONArray("items") ?: raw.optJSONArray("data") ?: JSONArray()
        is String -> {
            val t = raw.trim()
            if (t.startsWith("[")) {
                runCatching { JSONArray(t) }.getOrDefault(JSONArray())
            } else {
                val obj = runCatching { JSONObject(t) }.getOrNull()
                obj?.optJSONArray("list") ?: obj?.optJSONArray("items") ?: obj?.optJSONArray("data") ?: JSONArray()
            }
        }
        else -> JSONArray()
    }
    val out = ArrayList<MusicTrackCard>(arr.length())
    for (i in 0 until arr.length()) {
        val it = arr.optJSONObject(i) ?: continue
        val id = it.optString("vod_id").ifBlank { it.optString("id") }
        val title = it.optString("vod_name").ifBlank { it.optString("title") }
        if (id.isBlank() || title.isBlank()) continue
        out.add(
            MusicTrackCard(
                id = id,
                title = title,
                remarks = it.optString("vod_remarks").ifBlank { it.optString("remarks") },
                pic = it.optString("vod_pic").ifBlank { it.optString("pic") },
                sourceId = sourceId
            )
        )
    }
    return out
}

@Composable
fun MusicHubScreen(
    onBack: () -> Unit,
    onOpenImport: () -> Unit,
    onStartMusicSession: (PlayerSession) -> Unit,
    onOpenMiniPlayer: () -> Unit = {},
    onSourcesChanged: () -> Unit = {},
    refreshKey: Int = 0
) {
    val mt = rememberMusicThemePalette()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hubPrefs = remember(context) { context.getSharedPreferences("solis_music_hub_prefs", Context.MODE_PRIVATE) }
    val hubConfig = androidx.compose.ui.platform.LocalConfiguration.current
    val isCompactLandscape = hubConfig.screenHeightDp < 540 || hubConfig.screenWidthDp > hubConfig.screenHeightDp
    var musicSources by remember { mutableStateOf<List<MusicSourceItem>>(emptyList()) }
    var selectedSourceId by remember { mutableStateOf(hubPrefs.getString("last_source_id", "").orEmpty()) }
    var searchQuery by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf<List<MusicTrackCard>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var openingTrackId by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var categories by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selectedCategoryId by remember { mutableStateOf("") }
    var selectedLineId by remember { mutableStateOf("") }
    var lineBoards by remember { mutableStateOf<List<MusicTrackCard>>(emptyList()) }
    var lineBoardsLoading by remember { mutableStateOf(false) }
    var selectedBoardCard by remember { mutableStateOf<MusicTrackCard?>(null) }
    var inlineBoardPoster by remember { mutableStateOf("") }
    var inlineBoardRoutes by remember { mutableStateOf<List<VodRoute>>(emptyList()) }
    var inlineBoardRouteIdx by remember { mutableStateOf(0) }
    var inlineBoardLoading by remember { mutableStateOf(false) }
    var isRightSearchList by remember { mutableStateOf(false) }
    var showSourceMenu by remember { mutableStateOf(false) }
    var showLineMenu by remember { mutableStateOf(false) }
    var activeQuickTag by remember { mutableStateOf("") }
    var activeArtist by remember { mutableStateOf("") }
    var currentPage by remember { mutableStateOf(1) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(false) }
    var detailCard by remember { mutableStateOf<MusicTrackCard?>(null) }
    var detailPoster by remember { mutableStateOf("") }
    var detailRoutes by remember { mutableStateOf<List<VodRoute>>(emptyList()) }
    var detailRouteIdx by remember { mutableStateOf(0) }
    var activeHubTab by remember { mutableStateOf(0) } // 0=发现, 1=搜索, 2=我的, 3=音源
    var mySubTab by remember { mutableStateOf(0) } // 0=我的收藏, 1=自建歌单
    var hubVizStyle by remember { mutableStateOf(loadVisualizerStyle(context)) }
    val musicPlayState by MusicPlaybackManager.state.collectAsState()
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    var playlistPickerTrack by remember { mutableStateOf<SavedMusicTrack?>(null) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistDraft by remember { mutableStateOf("") }
    val libState by MusicLibraryStore.state.collectAsState()
    LaunchedEffect(Unit) { MusicLibraryStore.ensureLoaded(context) }

    val artistPresets = remember {
        listOf("周杰伦", "林俊杰", "陈奕迅", "邓紫棋", "薛之谦", "毛不易", "张杰", "王菲", "华语", "粤语", "欧美", "日韩", "民谣", "DJ")
    }

    fun parseClassesFromAny(res: Any?): List<Pair<String, String>> {
        val obj = when (res) {
            is JSONObject -> res
            is String -> runCatching { JSONObject(res) }.getOrNull()
            else -> null
        } ?: return emptyList()
        val arr = obj.optJSONArray("classes") ?: obj.optJSONArray("class") ?: return emptyList()
        val out = ArrayList<Pair<String, String>>(arr.length())
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val cid = c.optString("type_id").ifBlank { c.optString("id") }.trim()
            val cname = c.optString("type_name").ifBlank { c.optString("name") }.trim()
            if (cid.isNotBlank() && cname.isNotBlank()) out.add(cid to cname)
        }
        return out
    }

    BackHandler {
        if (detailCard != null) {
            detailCard = null
            detailRoutes = emptyList()
            detailRouteIdx = 0
        } else {
            onBack()
        }
    }

    LaunchedEffect(refreshKey) {
        loading = true
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val res = SolisNative.call("list_sources")
                val arr = when (res) {
                    is JSONArray -> res
                    is JSONObject -> res.optJSONArray("sources") ?: res.optJSONArray("list") ?: JSONArray()
                    is String -> runCatching { JSONArray(res) }.getOrNull()
                        ?: runCatching { JSONObject(res).optJSONArray("sources") }.getOrNull()
                        ?: JSONArray()
                    else -> JSONArray()
                }
                val list = ArrayList<MusicSourceItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (!o.optBoolean("enabled", true)) continue
                    val id = o.optString("id").ifBlank { o.optString("key") }
                    val name = o.optString("name")
                    val group = o.optString("group_name").ifBlank { o.optString("groupName") }
                    val type = o.optString("source_type").ifBlank { o.optString("type") }
                    if (id.isNotBlank() && isAudioMusicSource(name, group, id, type)) {
                        list.add(MusicSourceItem(id, name.ifBlank { id }, group))
                    }
                }
                list
            }.getOrDefault(emptyList())
        }
        musicSources = loaded
        val savedSrcId = hubPrefs.getString("last_source_id", "").orEmpty()
        val chosenSrcId = when {
            selectedSourceId.isNotBlank() && loaded.any { it.id == selectedSourceId } -> selectedSourceId
            savedSrcId.isNotBlank() && loaded.any { it.id == savedSrcId } -> savedSrcId
            else -> loaded.firstOrNull()?.id.orEmpty()
        }
        selectedSourceId = chosenSrcId
        loading = false
    }

    fun loadCategory(catId: String, page: Int, append: Boolean) {
        if (selectedSourceId.isBlank() || catId.isBlank()) return
        scope.launch {
            if (append) loadingMore = true else {
                loading = true
                statusMsg = null
            }
            val list = withContext(Dispatchers.IO) {
                runCatching {
                    val res = SolisNative.call("cms_category", JSONObject().apply {
                        put("sourceKey", selectedSourceId)
                        put("source_id", selectedSourceId)
                        put("typeId", catId)
                        put("type_id", catId)
                        put("t", catId)
                        put("page", page)
                        put("pg", page)
                    })
                    parseMusicListFromAny(res, selectedSourceId)
                }.getOrDefault(emptyList())
            }
            if (append) {
                val existingIds = tracks.map { it.id }.toHashSet()
                tracks = tracks + list.filter { it.id !in existingIds }
                loadingMore = false
            } else {
                tracks = list
                loading = false
                if (list.isEmpty()) statusMsg = "该分类暂无曲目"
            }
            currentPage = page
            hasMore = list.isNotEmpty()
        }
    }

    LaunchedEffect(selectedSourceId) {
        if (selectedSourceId.isBlank()) return@LaunchedEffect
        hubPrefs.edit().putString("last_source_id", selectedSourceId).apply()
        detailCard = null
        detailRoutes = emptyList()
        selectedCategoryId = ""
        selectedLineId = ""
        lineBoards = emptyList()
        lineBoardsLoading = true
        selectedBoardCard = null
        inlineBoardRoutes = emptyList()
        inlineBoardRouteIdx = 0
        inlineBoardPoster = ""
        isRightSearchList = false
        activeQuickTag = ""
        activeArtist = ""
        currentPage = 1
        hasMore = false
        loading = true
        statusMsg = null
        var loadErr: String? = null
        val (clsList, list) = withContext(Dispatchers.IO) {
            runCatching {
                val res = SolisNative.call("cms_home_bundle", JSONObject().apply {
                    put("sourceKey", selectedSourceId)
                    put("source_id", selectedSourceId)
                    put("page", 1)
                })
                parseClassesFromAny(res) to parseMusicListFromAny(res, selectedSourceId)
            }.onFailure { e ->
                loadErr = e.message
            }.getOrDefault(emptyList<Pair<String, String>>() to emptyList())
        }
        categories = clsList
        val lineCandidates = clsList.filter { it.first != "singers:hot" }
        val savedLineId = hubPrefs.getString("last_line_id::$selectedSourceId", "").orEmpty()
        val defaultLine = if (savedLineId.isNotBlank() && clsList.any { it.first == savedLineId }) {
            savedLineId
        } else {
            lineCandidates.firstOrNull()?.first ?: clsList.firstOrNull()?.first.orEmpty()
        }
        tracks = list
        loading = false
        if (defaultLine.isNotBlank()) {
            selectedLineId = defaultLine
        } else {
            lineBoardsLoading = false
            if (list.isEmpty()) {
                statusMsg = if (!loadErr.isNullOrBlank()) "音源加载失败：$loadErr" else "该音源暂未返回线路，请切换其他音源试试"
            }
        }
    }

    LaunchedEffect(selectedSourceId, selectedLineId) {
        if (selectedSourceId.isNotBlank()) {
            hubPrefs.edit().putString("last_source_id", selectedSourceId).apply()
        }
        if (selectedSourceId.isNotBlank() && selectedLineId.isNotBlank()) {
            hubPrefs.edit().putString("last_line_id::$selectedSourceId", selectedLineId).apply()
        }
        if (selectedSourceId.isBlank() || selectedLineId.isBlank()) return@LaunchedEffect
        lineBoardsLoading = true
        val boards = withContext(Dispatchers.IO) {
            runCatching {
                val res = SolisNative.call("cms_category", JSONObject().apply {
                    put("sourceKey", selectedSourceId)
                    put("source_id", selectedSourceId)
                    put("typeId", selectedLineId)
                    put("type_id", selectedLineId)
                    put("t", selectedLineId)
                    put("page", 1)
                    put("pg", 1)
                })
                parseMusicListFromAny(res, selectedSourceId)
            }.getOrDefault(emptyList())
        }
        lineBoards = boards
        lineBoardsLoading = false
        if (activeQuickTag.isBlank()) {
            isRightSearchList = false
            val firstBoard = boards.firstOrNull()
            selectedCategoryId = firstBoard?.id.orEmpty()
            selectedBoardCard = firstBoard
            if (firstBoard == null) {
                inlineBoardRoutes = emptyList()
                inlineBoardLoading = false
                tracks = emptyList()
                statusMsg = "该线路暂无分类榜单"
            } else {
                statusMsg = null
            }
        }
    }

    suspend fun fetchTrackDetailRoutes(card: MusicTrackCard): Pair<String, List<VodRoute>>? {
        return withContext(Dispatchers.IO) {
            runCatching {
                val res = SolisNative.call("cms_detail", JSONObject().apply {
                    put("sourceKey", card.sourceId)
                    put("source_id", card.sourceId)
                    put("vodId", card.id)
                    put("vod_id", card.id)
                })
                val obj = when (res) {
                    is JSONObject -> res
                    is String -> runCatching { JSONObject(res) }.getOrNull()
                    else -> null
                } ?: return@runCatching null
                val item = obj.optJSONArray("list")?.optJSONObject(0) ?: obj
                val routes = ArrayList<VodRoute>()
                val parsedRoutes = item.optJSONArray("routes") ?: obj.optJSONArray("routes")
                if (parsedRoutes != null && parsedRoutes.length() > 0) {
                    for (i in 0 until parsedRoutes.length()) {
                        val rObj = parsedRoutes.optJSONObject(i) ?: continue
                        val rName = rObj.optString("name").ifBlank { "音乐线路${i + 1}" }
                        val epArr = rObj.optJSONArray("episodes") ?: continue
                        val eps = ArrayList<VodEpisode>(epArr.length())
                        for (j in 0 until epArr.length()) {
                            val eObj = epArr.optJSONObject(j) ?: continue
                            val eUrl = eObj.optString("url").trim()
                            if (eUrl.isBlank()) continue
                            val eName = eObj.optString("name").ifBlank { card.title }
                            eps.add(VodEpisode(eName, eUrl))
                        }
                        if (eps.isNotEmpty()) routes.add(VodRoute(rName, eps))
                    }
                }
                if (routes.isEmpty()) {
                    val fromStr = item.optString("vod_play_from")
                    val urlStr = item.optString("vod_play_url")
                    val froms = fromStr.split("$$$").map { it.trim() }.filter { it.isNotEmpty() }
                    val urlGroups = urlStr.split("$$$")
                    for (i in urlGroups.indices) {
                        val rName = froms.getOrNull(i) ?: "音乐线路${i + 1}"
                        val eps = urlGroups[i].split("#").mapNotNull { seg ->
                            val idx = seg.indexOf('$')
                            if (idx <= 0) null else {
                                val epName = seg.substring(0, idx).trim()
                                val epUrl = seg.substring(idx + 1).trim()
                                if (epUrl.isBlank()) null else VodEpisode(epName.ifBlank { card.title }, epUrl)
                            }
                        }
                        if (eps.isNotEmpty()) routes.add(VodRoute(rName, eps))
                    }
                }
                val poster = item.optString("vod_pic").ifBlank { card.pic }
                if (routes.isEmpty()) null else (poster to routes)
            }.getOrNull()
        }
    }

    LaunchedEffect(selectedSourceId, selectedLineId, selectedBoardCard?.id, isRightSearchList) {
        val board = selectedBoardCard
        if (isRightSearchList || board == null || board.id.startsWith("quick:")) return@LaunchedEffect
        inlineBoardLoading = true
        inlineBoardRoutes = emptyList()
        inlineBoardRouteIdx = 0
        inlineBoardPoster = board.pic
        statusMsg = null
        val parsed = fetchTrackDetailRoutes(board)
        inlineBoardLoading = false
        if (parsed != null) {
            inlineBoardPoster = parsed.first
            inlineBoardRoutes = parsed.second
            inlineBoardRouteIdx = 0
        } else {
            inlineBoardRoutes = emptyList()
            statusMsg = "该榜单暂无可播放曲目，可切换左侧其他榜单"
        }
    }

    fun playFromInlineBoard(epIdx: Int) {
        val card = selectedBoardCard ?: return
        val route = inlineBoardRoutes.getOrNull(inlineBoardRouteIdx) ?: inlineBoardRoutes.firstOrNull() ?: return
        val ep = route.episodes.getOrNull(epIdx) ?: return
        val session = PlayerSession(
            title = card.title,
            isLive = false,
            sourceKey = card.sourceId,
            vodId = card.id,
            routeName = route.name,
            episodes = route.episodes,
            currentIndex = epIdx,
            directUrl = ep.url,
            poster = inlineBoardPoster.ifBlank { card.pic },
            routes = inlineBoardRoutes
        )
        MusicPlaybackManager.startSession(context, session)
        onStartMusicSession(session)
    }

    fun doSearch(overrideKw: String? = null) {
        val kw = (overrideKw ?: searchQuery).trim()
        if (kw.isBlank() || selectedSourceId.isBlank()) return
        detailCard = null
        detailRoutes = emptyList()
        selectedCategoryId = ""
        isRightSearchList = true
        hasMore = false
        scope.launch {
            loading = true
            statusMsg = null
            val list = withContext(Dispatchers.IO) {
                runCatching {
                    val res = SolisNative.call("cms_search", JSONObject().apply {
                        put("sourceKey", selectedSourceId)
                        put("source_id", selectedSourceId)
                        put("keyword", kw)
                        put("wd", kw)
                        put("page", 1)
                    })
                    parseMusicListFromAny(res, selectedSourceId)
                }.getOrDefault(emptyList())
            }
            tracks = list
            if (list.isEmpty()) statusMsg = "未搜索到「$kw」相关曲目"
            loading = false
        }
    }

    fun openTrackDetail(card: MusicTrackCard) {
        if (openingTrackId != null) return
        scope.launch {
            openingTrackId = card.id
            statusMsg = null
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    val res = SolisNative.call("cms_detail", JSONObject().apply {
                        put("sourceKey", card.sourceId)
                        put("source_id", card.sourceId)
                        put("vodId", card.id)
                        put("vod_id", card.id)
                    })
                    val obj = when (res) {
                        is JSONObject -> res
                        is String -> runCatching { JSONObject(res) }.getOrNull()
                        else -> null
                    } ?: return@runCatching null
                    val item = obj.optJSONArray("list")?.optJSONObject(0) ?: obj
                    val routes = ArrayList<VodRoute>()
                    val parsedRoutes = item.optJSONArray("routes") ?: obj.optJSONArray("routes")
                    if (parsedRoutes != null && parsedRoutes.length() > 0) {
                        for (i in 0 until parsedRoutes.length()) {
                            val rObj = parsedRoutes.optJSONObject(i) ?: continue
                            val rName = rObj.optString("name").ifBlank { "音乐线路${i + 1}" }
                            val epArr = rObj.optJSONArray("episodes") ?: continue
                            val eps = ArrayList<VodEpisode>(epArr.length())
                            for (j in 0 until epArr.length()) {
                                val eObj = epArr.optJSONObject(j) ?: continue
                                val eUrl = eObj.optString("url").trim()
                                if (eUrl.isBlank()) continue
                                val eName = eObj.optString("name").ifBlank { card.title }
                                eps.add(VodEpisode(eName, eUrl))
                            }
                            if (eps.isNotEmpty()) routes.add(VodRoute(rName, eps))
                        }
                    }
                    if (routes.isEmpty()) {
                        val fromStr = item.optString("vod_play_from")
                        val urlStr = item.optString("vod_play_url")
                        val froms = fromStr.split("$$$").map { it.trim() }.filter { it.isNotEmpty() }
                        val urlGroups = urlStr.split("$$$")
                        for (i in urlGroups.indices) {
                            val rName = froms.getOrNull(i) ?: "音乐线路${i + 1}"
                            val eps = urlGroups[i].split("#").mapNotNull { seg ->
                                val idx = seg.indexOf('$')
                                if (idx <= 0) null else {
                                    val epName = seg.substring(0, idx).trim()
                                    val epUrl = seg.substring(idx + 1).trim()
                                    if (epUrl.isBlank()) null else VodEpisode(epName.ifBlank { card.title }, epUrl)
                                }
                            }
                            if (eps.isNotEmpty()) routes.add(VodRoute(rName, eps))
                        }
                    }
                    val poster = item.optString("vod_pic").ifBlank { card.pic }
                    if (routes.isEmpty()) null else (poster to routes)
                }.getOrNull()
            }
            openingTrackId = null
            if (parsed != null) {
                val (poster, routes) = parsed
                // If only 1 single song, play immediately; otherwise drill down into Level 3 full tracklist
                if (routes.size == 1 && routes[0].episodes.size == 1) {
                    val firstRoute = routes[0]
                    val session = PlayerSession(
                        title = card.title,
                        isLive = false,
                        sourceKey = card.sourceId,
                        vodId = card.id,
                        routeName = firstRoute.name,
                        episodes = firstRoute.episodes,
                        currentIndex = 0,
                        directUrl = firstRoute.episodes.first().url,
                        poster = poster,
                        routes = routes
                    )
                    MusicPlaybackManager.startSession(context, session)
                    onStartMusicSession(session)
                } else {
                    detailCard = card
                    detailPoster = poster
                    detailRoutes = routes
                    detailRouteIdx = 0
                }
            } else {
                statusMsg = "获取曲目播放队列失败，请换一条或切换音源"
            }
        }
    }

    fun playFromDetail(epIdx: Int) {
        val card = detailCard ?: return
        val route = detailRoutes.getOrNull(detailRouteIdx) ?: detailRoutes.firstOrNull() ?: return
        val ep = route.episodes.getOrNull(epIdx) ?: return
        val session = PlayerSession(
            title = card.title,
            isLive = false,
            sourceKey = card.sourceId,
            vodId = card.id,
            routeName = route.name,
            episodes = route.episodes,
            currentIndex = epIdx,
            directUrl = ep.url,
            poster = detailPoster.ifBlank { card.pic },
            routes = detailRoutes
        )
        MusicPlaybackManager.startSession(context, session)
        onStartMusicSession(session)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        mt.bgTop,
                        mt.bgMid,
                        mt.bgBottom
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (isCompactLandscape) 12.dp else 16.dp, vertical = if (isCompactLandscape) 4.dp else 10.dp)
        ) {
            BackHandler {
                if (detailCard != null) {
                    detailCard = null
                    detailRoutes = emptyList()
                    detailRouteIdx = 0
                } else if (selectedPlaylistId != null) {
                    selectedPlaylistId = null
                } else {
                    onBack()
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (detailCard != null) {
                    IconButton(modifier = Modifier.musicTvFocusRing(), onClick = {
                        detailCard = null
                        detailRoutes = emptyList()
                        detailRouteIdx = 0
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = mt.textPrimary)
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Brush.linearGradient(listOf(mt.accent, mt.accent.copy(alpha = 0.82f))))
                            .border(0.75.dp, mt.textPrimary.copy(alpha = 0.35f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = mt.onAccent,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = detailCard?.title ?: "曜影音乐",
                    color = mt.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (detailCard == null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .widthIn(min = 76.dp)
                                .clip(CircleShape)
                                .background(mt.accentSoft)
                                .border(1.dp, mt.accent.copy(alpha = 0.45f), CircleShape)
                                .musicTvFocusable { onBack() }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "▶ 影视",
                                color = mt.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .widthIn(min = 76.dp)
                                .clip(CircleShape)
                                .background(mt.accentSoft)
                                .border(1.dp, mt.accent.copy(alpha = 0.45f), CircleShape)
                                .musicTvFocusable { onOpenImport() }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "+ 音源",
                                color = mt.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = mt.accent,
                        modifier = Modifier.musicTvFocusable { playFromDetail(0) }
                    ) {
                        Text(
                            text = "播放全部",
                            color = mt.onAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (detailCard == null && activeHubTab == 1) {
                // 独立音乐搜索页
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("搜索歌名、歌手、专辑...", color = mt.textMuted, fontSize = 13.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = mt.textPrimary,
                            unfocusedTextColor = mt.textPrimary,
                            focusedBorderColor = mt.accent,
                            unfocusedBorderColor = mt.borderSubtle
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = mt.accent,
                        modifier = Modifier
                            .height(52.dp)
                            .musicTvFocusable {
                                activeArtist = ""
                                doSearch()
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = "搜索", tint = mt.onAccent)
                        }
                    }
                }
                if (musicSources.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                    ) {
                        items(musicSources) { src ->
                            val active = src.id == selectedSourceId
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (active) mt.accent else mt.surfaceSubtle,
                                modifier = Modifier.musicTvFocusable {
                                    selectedSourceId = src.id
                                    if (searchQuery.isNotBlank()) doSearch()
                                }
                            ) {
                                Text(
                                    text = src.name,
                                    color = if (active) mt.onAccent else mt.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    items(artistPresets) { artist ->
                        val active = artist == activeArtist
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) mt.accent.copy(alpha = 0.24f) else mt.surfaceSubtle,
                            modifier = Modifier.musicTvFocusable {
                                activeArtist = artist
                                searchQuery = artist
                                doSearch(artist)
                            }
                        ) {
                            Text(
                                text = artist,
                                color = if (active) mt.accent else mt.textSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                if (loading) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = mt.accent)
                    }
                } else if (tracks.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = statusMsg ?: "输入歌名/歌手，或点击上方热门歌手快速搜索",
                            color = mt.textMuted,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 148.dp)
                    ) {
                        itemsIndexed(tracks) { idx, card ->
                            val busy = openingTrackId == card.id
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = mt.surfaceSubtle,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .musicTvFocusable { openTrackDetail(card) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = String.format("%02d", idx + 1),
                                        color = mt.textMuted,
                                        fontSize = 12.sp,
                                        modifier = Modifier.width(26.dp)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = mt.accentSoft,
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        if (card.pic.isNotBlank()) {
                                            AsyncImage(
                                                model = card.pic,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = mt.accent)
                                            }
                                        }
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 10.dp)
                                    ) {
                                        Text(
                                            text = card.title,
                                            color = mt.textPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (card.remarks.isNotBlank()) {
                                            Text(
                                                text = card.remarks,
                                                color = mt.textSecondary,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                        }
                                    }
                                    if (busy) {
                                        CircularProgressIndicator(color = mt.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                                    } else {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "播放", tint = mt.accent, modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (detailCard == null && activeHubTab == 3) {
                // 独立音乐音源与音效设置页
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 148.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = mt.surfaceSubtle,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("播放页动态频谱", color = mt.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(MusicVisualizerStyle.entries) { style ->
                                    val active = hubVizStyle == style
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (active) mt.accent else mt.surfaceSubtle,
                                        modifier = Modifier.musicTvFocusable {
                                            hubVizStyle = style
                                            saveVisualizerStyle(context, style)
                                        }
                                    ) {
                                        Text(
                                            text = style.label,
                                            color = if (active) mt.onAccent else mt.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = mt.accentSoft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .musicTvFocusable { onOpenImport() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = mt.accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("导入在线 / 本地洛雪音源 (.js)", color = mt.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    SubscriptionManagerSection(
                        refreshKey = refreshKey,
                        onSourcesChanged = onSourcesChanged,
                        filterMode = SourceFilterMode.MUSIC
                    )
                }
            } else if (detailCard == null && activeHubTab == 2) {
                // 我的音乐库（Spotify/Apple Music 风格「我喜欢的音乐」渐变卡片 + 收藏/歌单）
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, Color(0x45FF5E7E)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF6B1D3B), Color(0xFF341822), mt.surfaceCard)
                            )
                        )
                        .musicTvFocusable {
                            if (libState.favorites.isNotEmpty()) {
                                val session = MusicLibraryStore.toPlayerSession("我的收藏", libState.favorites, 0)
                                MusicPlaybackManager.startSession(context, session, forceAudio = true)
                                onStartMusicSession(session)
                            } else {
                                mySubTab = 0
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0x44FF5E7E),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color(0xFFFF6E8C), modifier = Modifier.size(26.dp))
                            }
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp)
                        ) {
                            Text("我喜欢的音乐", color = mt.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (libState.favorites.isEmpty()) "点击红心收藏歌曲，随时一键连播" else "${libState.favorites.size} 首收藏歌曲 · 点击立即播放",
                                color = mt.textPrimary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        if (libState.favorites.isNotEmpty()) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFFF5E7E),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "播放收藏", tint = mt.textPrimary, modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("我的收藏 (${libState.favorites.size})", "自建歌单 (${libState.playlists.size})").forEachIndexed { idx, label ->
                        val active = mySubTab == idx
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) mt.accent else mt.surfaceSubtle,
                            modifier = Modifier
                                .weight(1f)
                                .musicTvFocusable {
                                    mySubTab = idx
                                    if (idx == 0) selectedPlaylistId = null
                                }
                        ) {
                            Text(
                                text = label,
                                color = if (active) mt.onAccent else mt.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 7.dp)
                            )
                        }
                    }
                }
                if (mySubTab == 0) {
                // 我的收藏列表
                if (libState.favorites.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                tint = mt.accent.copy(alpha = 0.58f),
                                modifier = Modifier.size(44.dp)
                            )
                            Text("还没有收藏的歌曲", color = mt.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(
                                "在曲目列表或播放页点击红心即可收藏，随时在这里一键播放",
                                color = mt.textMuted,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp)
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "共收藏 ${libState.favorites.size} 首",
                            color = mt.textSecondary,
                            fontSize = 12.sp
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = mt.accent,
                            modifier = Modifier.musicTvFocusable {
                                val session = MusicLibraryStore.toPlayerSession("我的收藏", libState.favorites, 0)
                                MusicPlaybackManager.startSession(context, session, forceAudio = true)
                                onStartMusicSession(session)
                            }
                        ) {
                            Text(
                                text = "播放全部",
                                color = mt.onAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 84.dp)
                    ) {
                        itemsIndexed(libState.favorites) { idx, track ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = mt.surfaceSubtle,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .musicTvFocusable {
                                        val session = MusicLibraryStore.toPlayerSession("我的收藏", libState.favorites, idx)
                                        MusicPlaybackManager.startSession(context, session, forceAudio = true)
                                        onStartMusicSession(session)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = String.format("%02d", idx + 1),
                                        color = mt.accent.copy(alpha = 0.65f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.width(30.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.name,
                                            color = mt.textPrimary,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (track.artist.isNotBlank()) {
                                            Text(
                                                text = track.artist,
                                                color = mt.textMuted,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { playlistPickerTrack = track },
                                        modifier = Modifier.size(32.dp).musicTvFocusRing()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlaylistAdd,
                                            contentDescription = "加入歌单",
                                            tint = mt.accent.copy(alpha = 0.85f),
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            MusicLibraryStore.toggleFavorite(context, track)
                                            Toast.makeText(context, "已取消收藏", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Favorite,
                                            contentDescription = "取消收藏",
                                            tint = Color(0xFFFF5E7E),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                } else {
                // 自建歌单 / 播放列表
                val activePl = libState.playlists.firstOrNull { it.id == selectedPlaylistId }
                if (activePl != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { selectedPlaylistId = null },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("‹ 全部歌单", color = mt.accent, fontSize = 12.sp)
                        }
                        Text(
                            text = "${activePl.name} (${activePl.tracks.size} 首)",
                            color = mt.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                        )
                        if (activePl.tracks.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = mt.accent,
                                modifier = Modifier.musicTvFocusable {
                                    val session = MusicLibraryStore.toPlayerSession(activePl.name, activePl.tracks, 0)
                                    MusicPlaybackManager.startSession(context, session, forceAudio = true)
                                    onStartMusicSession(session)
                                }
                            ) {
                                Text(
                                    text = "播放全部",
                                    color = mt.onAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                    if (activePl.tracks.isEmpty()) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("歌单暂无歌曲，去「发现」或播放页点击 + 添加吧", color = mt.textMuted, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 84.dp)
                        ) {
                            itemsIndexed(activePl.tracks) { idx, track ->
                                val isFav = libState.favorites.any { it.url == track.url }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = mt.surfaceSubtle,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .musicTvFocusable {
                                            val session = MusicLibraryStore.toPlayerSession(activePl.name, activePl.tracks, idx)
                                            MusicPlaybackManager.startSession(context, session, forceAudio = true)
                                            onStartMusicSession(session)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = String.format("%02d", idx + 1),
                                            color = mt.accent.copy(alpha = 0.65f),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.width(30.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = track.name,
                                                color = mt.textPrimary,
                                                fontSize = 14.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (track.artist.isNotBlank()) {
                                                Text(
                                                    text = track.artist,
                                                    color = mt.textMuted,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { MusicLibraryStore.toggleFavorite(context, track) },
                                            modifier = Modifier.size(32.dp).musicTvFocusRing()
                                        ) {
                                            Icon(
                                                imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                contentDescription = "收藏",
                                                tint = if (isFav) Color(0xFFFF5E7E) else mt.textMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                MusicLibraryStore.removeTrackFromPlaylist(context, activePl.id, track.url)
                                                Toast.makeText(context, "已从歌单移除", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Delete,
                                                contentDescription = "移除",
                                                tint = Color(0x88FF8A80),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "自建播放列表 (${libState.playlists.size})",
                            color = mt.textSecondary,
                            fontSize = 12.sp
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0x2AF3B848),
                            modifier = Modifier.musicTvFocusable {
                                newPlaylistDraft = ""
                                showNewPlaylistDialog = true
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = mt.accent, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("新建歌单", color = mt.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    if (libState.playlists.isEmpty()) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LibraryMusic,
                                    contentDescription = null,
                                    tint = mt.accent.copy(alpha = 0.58f),
                                    modifier = Modifier.size(44.dp)
                                )
                                Text("暂无自建歌单", color = mt.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    "点击右上角「新建歌单」，或在歌曲右侧点 + 自由添加播放列表",
                                    color = mt.textMuted,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 84.dp)
                        ) {
                            items(libState.playlists) { pl ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = mt.surfaceSubtle,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .musicTvFocusable { selectedPlaylistId = pl.id }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = mt.accentSoft,
                                            modifier = Modifier.size(42.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.LibraryMusic,
                                                    contentDescription = null,
                                                    tint = mt.accent,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 12.dp)
                                        ) {
                                            Text(
                                                text = pl.name,
                                                color = mt.textPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${pl.tracks.size} 首歌曲",
                                                color = mt.textMuted,
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                        }
                                        if (pl.tracks.isNotEmpty()) {
                                            IconButton(
                                                onClick = {
                                                    val session = MusicLibraryStore.toPlayerSession(pl.name, pl.tracks, 0)
                                                    MusicPlaybackManager.startSession(context, session, forceAudio = true)
                                                    onStartMusicSession(session)
                                                },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlayArrow,
                                                    contentDescription = "播放歌单",
                                                    tint = mt.accent,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                MusicLibraryStore.deletePlaylist(context, pl.id)
                                                Toast.makeText(context, "已删除歌单「${pl.name}」", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Delete,
                                                contentDescription = "删除歌单",
                                                tint = Color(0x88FF8A80),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            } else if (detailCard != null && detailRoutes.isNotEmpty()) {
                // Level 3: Immersive blurred-cover album/chart hero header + tracklist
                val activeRoute = detailRoutes.getOrNull(detailRouteIdx) ?: detailRoutes.first()
                val headerArt = detailPoster.ifBlank { detailCard?.pic.orEmpty() }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = mt.surfaceSubtle,
                    border = BorderStroke(1.dp, mt.accentSoft),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(124.dp)
                        .padding(bottom = 10.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (headerArt.isNotBlank()) {
                            AsyncImage(
                                model = headerArt,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .blur(20.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(Color(0xCC140F0C), Color(0x99140F0C))
                                        )
                                    )
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = mt.accentSoft,
                                shadowElevation = 8.dp,
                                modifier = Modifier.size(88.dp)
                            ) {
                                if (headerArt.isNotBlank()) {
                                    AsyncImage(
                                        model = headerArt,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = mt.accent, modifier = Modifier.size(34.dp))
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = detailCard?.title.orEmpty(),
                                    color = mt.textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "共 ${activeRoute.episodes.size} 首 · ${activeRoute.name}",
                                    color = mt.accent.copy(alpha = 0.85f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                if (detailRoutes.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    ) {
                        itemsIndexed(detailRoutes) { idx, route ->
                            val active = idx == detailRouteIdx
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (active) mt.accent else mt.surfaceSubtle,
                                modifier = Modifier.musicTvFocusable { detailRouteIdx = idx }
                            ) {
                                Text(
                                    text = "${route.name} (${route.episodes.size})",
                                    color = if (active) mt.onAccent else mt.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 84.dp)
                ) {
                    itemsIndexed(activeRoute.episodes) { idx, ep ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = mt.surfaceSubtle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .musicTvFocusable { playFromDetail(idx) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = String.format("%02d", idx + 1),
                                    color = mt.accent.copy(alpha = 0.65f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(32.dp)
                                )
                                Text(
                                    text = ep.name,
                                    color = mt.textPrimary,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                val rowTrack = SavedMusicTrack(
                                    name = ep.name,
                                    url = ep.url,
                                    coverUrl = detailPoster.ifBlank { detailCard?.pic.orEmpty() },
                                    sourceKey = detailCard?.sourceId.orEmpty(),
                                    vodId = detailCard?.id.orEmpty(),
                                    routeName = activeRoute.name
                                )
                                val rowFav = libState.favorites.any { it.url == ep.url }
                                IconButton(
                                    onClick = {
                                        val nowFav = MusicLibraryStore.toggleFavorite(context, rowTrack)
                                        Toast.makeText(context, if (nowFav) "已收藏歌曲" else "已取消收藏", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (rowFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = "收藏",
                                        tint = if (rowFav) Color(0xFFFF5E7E) else mt.textMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { playlistPickerTrack = rowTrack },
                                    modifier = Modifier.size(32.dp).musicTvFocusRing()
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlaylistAdd,
                                        contentDescription = "加入播放列表",
                                        tint = mt.accent.copy(alpha = 0.85f),
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "播放",
                                    tint = mt.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            } else if (musicSources.isEmpty() && !loading) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = mt.accent,
                            modifier = Modifier.size(56.dp)
                        )
                        Text("暂未发现音乐源", color = mt.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "支持导入洛雪音乐（LX Music）音源 .js 文件或含音乐/听书线路的订阅源，导入后会自动出现在这里。",
                            color = mt.textSecondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = mt.accent,
                            modifier = Modifier.musicTvFocusable { onOpenImport() }
                        ) {
                            Text(
                                text = "+ 导入洛雪音源",
                                color = mt.onAccent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            } else {
                // 顶部双胶囊对齐行：左侧「音源 ▼」选择独立音乐源，右侧「线路 ▼」选择平台线路（酷狗/酷我/QQ/网易/咪咕...）
                val currentSourceName = musicSources.firstOrNull { it.id == selectedSourceId }?.name ?: "选择音源"
                val lineOptions = categories.filter { it.first != "singers:hot" }
                val currentLineName = lineOptions.firstOrNull { it.first == selectedLineId }?.second
                    ?: categories.firstOrNull { it.first == selectedLineId }?.second
                    ?: "选择线路"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (isCompactLandscape) 6.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = mt.surfaceSubtle,
                            border = BorderStroke(1.dp, mt.accent.copy(alpha = 0.30f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .musicTvFocusable { showSourceMenu = true }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = currentSourceName,
                                    color = mt.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "切换音源",
                                    tint = mt.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showSourceMenu,
                            onDismissRequest = { showSourceMenu = false },
                            modifier = Modifier.background(mt.surfaceElevated)
                        ) {
                            musicSources.forEach { src ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = src.name,
                                            color = if (src.id == selectedSourceId) mt.accent else mt.textPrimary,
                                            fontWeight = if (src.id == selectedSourceId) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        showSourceMenu = false
                                        selectedSourceId = src.id
                                    }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = mt.surfaceSubtle,
                            border = BorderStroke(1.dp, mt.accent.copy(alpha = 0.30f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .musicTvFocusable(enabled = lineOptions.isNotEmpty()) { showLineMenu = true }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = currentLineName,
                                    color = mt.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "切换线路",
                                    tint = mt.accent.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showLineMenu,
                            onDismissRequest = { showLineMenu = false },
                            modifier = Modifier.background(mt.surfaceElevated)
                        ) {
                            lineOptions.forEach { (lid, lname) ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = lname,
                                            color = if (lid == selectedLineId) mt.accent else mt.textPrimary,
                                            fontWeight = if (lid == selectedLineId) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        showLineMenu = false
                                        activeQuickTag = ""
                                        selectedLineId = lid
                                    }
                                )
                            }
                        }
                    }
                }

                // 下方双栏：左列竖排自动加载当前线路分类/榜单（如 TOP500），右列快捷胶囊 + 搜索框 + 内容列表
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    // 左列：当前音源线路自动加载的竖列分类列表（榜单 / TOP500 / 飙升榜...）
                    LazyColumn(
                        modifier = Modifier
                            .width(92.dp)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 148.dp)
                    ) {
                        if (lineBoardsLoading) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = mt.accent,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        } else if (lineBoards.isEmpty()) {
                            item {
                                Text(
                                    text = "暂无分类",
                                    color = mt.textMuted,
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 16.dp)
                                )
                            }
                        } else {
                            items(lineBoards) { board ->
                                val active = selectedCategoryId == board.id
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) Color(0x2EF3B848) else Color(0x10FFFFFF),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .musicTvFocusable {
                                            activeQuickTag = ""
                                            isRightSearchList = false
                                            selectedCategoryId = board.id
                                            selectedBoardCard = board
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(end = 6.dp, top = 9.dp, bottom = 9.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .height(18.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(if (active) mt.accent else Color.Transparent)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = board.title,
                                            color = if (active) mt.accent else mt.textPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(Color(0x1AFFFFFF))
                    )
                    Spacer(Modifier.width(8.dp))

                    // 右列：统一可滚动列表（快捷胶囊 + 搜索框 + 榜单头卡 + 歌曲列表全部随页面滚动，横屏/宽窄屏永不遮挡）
                    val rightBottomPad = if (isCompactLandscape) 68.dp else 148.dp
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(if (isCompactLandscape) 6.dp else 8.dp),
                        contentPadding = PaddingValues(bottom = rightBottomPad)
                    ) {
                        item(key = "right_quick_and_search") {
                            Column(modifier = Modifier.fillMaxWidth()) {
                        val quickTags = listOf("随机听歌", "每日推荐", "猜你喜欢", "新歌推荐", "歌手")
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            items(quickTags) { tag ->
                                val active = activeQuickTag == tag
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (active) mt.accent else mt.surfaceSubtle,
                                    modifier = Modifier.musicTvFocusable {
                                        activeQuickTag = tag
                                        when (tag) {
                                            "随机听歌" -> {
                                                selectedCategoryId = ""
                                                isRightSearchList = false
                                                val virtualCard = MusicTrackCard(
                                                    id = "quick:random:${System.currentTimeMillis()}",
                                                    title = "随机听歌 · 随心漫游",
                                                    pic = lineBoards.randomOrNull()?.pic.orEmpty(),
                                                    remarks = "跨榜随机混排",
                                                    sourceId = selectedSourceId
                                                )
                                                selectedBoardCard = virtualCard
                                                scope.launch {
                                                    inlineBoardLoading = true
                                                    inlineBoardRoutes = emptyList()
                                                    inlineBoardRouteIdx = 0
                                                    statusMsg = null
                                                    val sampleBoards = lineBoards.shuffled().take(3)
                                                    val mixed = ArrayList<VodEpisode>()
                                                    val seenUrls = HashSet<String>()
                                                    for (b in sampleBoards) {
                                                        val det = fetchTrackDetailRoutes(b)
                                                        val eps = det?.second?.firstOrNull()?.episodes.orEmpty()
                                                        for (ep in eps.shuffled().take(15)) {
                                                            if (seenUrls.add(ep.url)) mixed.add(ep)
                                                        }
                                                    }
                                                    mixed.shuffle()
                                                    inlineBoardLoading = false
                                                    if (mixed.isNotEmpty()) {
                                                        inlineBoardRoutes = listOf(VodRoute("随机混排", mixed.take(36)))
                                                    } else {
                                                        val kw = artistPresets.random()
                                                        searchQuery = kw
                                                        doSearch(kw)
                                                    }
                                                }
                                            }
                                            "每日推荐" -> {
                                                selectedCategoryId = ""
                                                isRightSearchList = false
                                                val daySeed = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)
                                                val virtualCard = MusicTrackCard(
                                                    id = "quick:daily:$daySeed",
                                                    title = "每日推荐 · 今日精选",
                                                    pic = lineBoards.getOrNull(daySeed % lineBoards.size.coerceAtLeast(1))?.pic.orEmpty(),
                                                    remarks = "每日更新 · 跨榜精选",
                                                    sourceId = selectedSourceId
                                                )
                                                selectedBoardCard = virtualCard
                                                scope.launch {
                                                    inlineBoardLoading = true
                                                    inlineBoardRoutes = emptyList()
                                                    inlineBoardRouteIdx = 0
                                                    statusMsg = null
                                                    val rnd = java.util.Random(daySeed.toLong() * 31L + selectedLineId.hashCode())
                                                    val pickBoards = if (lineBoards.size <= 3) lineBoards else lineBoards.shuffled(rnd).take(3)
                                                    val mixed = ArrayList<VodEpisode>()
                                                    val seenUrls = HashSet<String>()
                                                    for (b in pickBoards) {
                                                        val det = fetchTrackDetailRoutes(b)
                                                        val eps = det?.second?.firstOrNull()?.episodes.orEmpty()
                                                        for (ep in eps.take(12)) {
                                                            if (seenUrls.add(ep.url)) mixed.add(ep)
                                                        }
                                                    }
                                                    mixed.shuffle(rnd)
                                                    inlineBoardLoading = false
                                                    if (mixed.isNotEmpty()) {
                                                        inlineBoardRoutes = listOf(VodRoute("今日推荐", mixed.take(30)))
                                                    } else {
                                                        doSearch("精选热歌")
                                                    }
                                                }
                                            }
                                            "猜你喜欢" -> {
                                                val favSeed = libState.favorites.shuffled().firstOrNull()?.let { f ->
                                                    f.artist.takeIf { it.isNotBlank() } ?: f.name.substringBefore("-").substringBefore("(").trim().takeIf { it.isNotBlank() }
                                                }
                                                val kw = favSeed ?: listOf("经典华语", "抒情流行", "治愈轻音乐", "粤语金曲", "华语民谣").random()
                                                searchQuery = kw
                                                doSearch(kw)
                                            }
                                            "新歌推荐" -> {
                                                val kw = listOf("2026新歌", "最新单曲", "新歌首发").random()
                                                searchQuery = kw
                                                doSearch(kw)
                                            }
                                            "歌手" -> {
                                                val hasHotSingers = categories.any { it.first == "singers:hot" }
                                                if (hasHotSingers) {
                                                    isRightSearchList = true
                                                    selectedCategoryId = "singers:hot"
                                                    loadCategory("singers:hot", 1, false)
                                                } else {
                                                    doSearch("周杰伦")
                                                }
                                            }
                                        }
                                    }
                                ) {
                                    Text(
                                        text = tag,
                                        color = if (active) mt.onAccent else mt.textPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }

                // Search bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("搜索歌名、歌手...", color = mt.textMuted, fontSize = 13.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = mt.textPrimary,
                            unfocusedTextColor = mt.textPrimary,
                            focusedBorderColor = mt.accent,
                            unfocusedBorderColor = mt.borderSubtle
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = mt.accent,
                        modifier = Modifier
                            .height(52.dp)
                            .musicTvFocusable {
                                activeArtist = ""
                                doSearch()
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = "搜索", tint = mt.onAccent)
                        }
                    }
                }

                            }
                        }

                        if (loading || (!isRightSearchList && inlineBoardLoading)) {
                            item(key = "right_loading") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 36.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = mt.accent)
                                }
                            }
                        } else if (!isRightSearchList && selectedBoardCard != null) {
                            val boardCard = selectedBoardCard!!
                            val activeInlineRoute = inlineBoardRoutes.getOrNull(inlineBoardRouteIdx) ?: inlineBoardRoutes.firstOrNull()
                            if (activeInlineRoute == null) {
                                item(key = "right_board_empty") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = statusMsg ?: "该榜单暂无可播放曲目",
                                            color = mt.accent.copy(alpha = 0.72f),
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            } else {
                                item(key = "right_board_header_${boardCard.id}") {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = mt.surfaceSubtle,
                                        border = BorderStroke(1.dp, Color(0x33F3B848)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val bCover = inlineBoardPoster.ifBlank { boardCard.pic }
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = Color(0x24F3B848),
                                                modifier = Modifier.size(40.dp)
                                            ) {
                                                if (bCover.isNotBlank()) {
                                                    AsyncImage(
                                                        model = bCover,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = mt.accent, modifier = Modifier.size(20.dp))
                                                    }
                                                }
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(horizontal = 10.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = boardCard.title,
                                                    color = mt.textPrimary,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "共 ${activeInlineRoute.episodes.size} 首${if (boardCard.remarks.isNotBlank()) " · ${boardCard.remarks}" else ""}",
                                                    color = mt.textSecondary,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = mt.accent,
                                                modifier = Modifier.musicTvFocusable { playFromInlineBoard(0) }
                                            ) {
                                                Text(
                                                    text = "播放全部",
                                                    color = mt.onAccent,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (inlineBoardRoutes.size > 1) {
                                    item(key = "right_board_routes_${boardCard.id}") {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            itemsIndexed(inlineBoardRoutes) { idx, r ->
                                                val rActive = idx == inlineBoardRouteIdx
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = if (rActive) mt.accent else mt.surfaceSubtle,
                                                    modifier = Modifier.musicTvFocusable { inlineBoardRouteIdx = idx }
                                                ) {
                                                    Text(
                                                        text = "${r.name} (${r.episodes.size})",
                                                        color = if (rActive) mt.onAccent else mt.textPrimary,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (rActive) FontWeight.SemiBold else FontWeight.Normal,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                itemsIndexed(activeInlineRoute.episodes) { idx, ep ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = mt.surfaceSubtle,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .musicTvFocusable { playFromInlineBoard(idx) }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = String.format("%02d", idx + 1),
                                                color = if (idx < 3) mt.accent else mt.accent.copy(alpha = 0.58f),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.width(26.dp)
                                            )
                                            Text(
                                                text = ep.name,
                                                color = mt.textPrimary,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            val rowTrack = SavedMusicTrack(
                                                name = ep.name,
                                                url = ep.url,
                                                coverUrl = inlineBoardPoster.ifBlank { boardCard.pic },
                                                sourceKey = boardCard.sourceId,
                                                vodId = boardCard.id,
                                                routeName = activeInlineRoute.name
                                            )
                                            val rowFav = libState.favorites.any { it.url == ep.url }
                                            IconButton(
                                                onClick = {
                                                    val nowFav = MusicLibraryStore.toggleFavorite(context, rowTrack)
                                                    Toast.makeText(context, if (nowFav) "已收藏歌曲" else "已取消收藏", Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (rowFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                    contentDescription = "收藏",
                                                    tint = if (rowFav) Color(0xFFFF5E7E) else mt.textMuted,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = { playlistPickerTrack = rowTrack },
                                                modifier = Modifier.size(28.dp).musicTvFocusRing()
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlaylistAdd,
                                                    contentDescription = "加入歌单",
                                                    tint = Color(0xBBF5C463),
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            statusMsg?.let { msg ->
                                item(key = "right_status_msg") {
                                    Text(
                                        text = msg,
                                        color = mt.accent.copy(alpha = 0.72f),
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(bottom = 4.dp)
                                    )
                                }
                            }
                            val cols = if (isCompactLandscape) 3 else 2
                            val gridRows = tracks.chunked(cols)
                            items(gridRows) { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowItems.forEach { card ->
                                        val busy = openingTrackId == card.id
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = mt.surfaceSubtle,
                                            border = BorderStroke(0.75.dp, Color(0x22FFFFFF)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(if (isCompactLandscape) 108.dp else 148.dp)
                                                .musicTvFocusable { openTrackDetail(card) }
                                        ) {
                                            Box(modifier = Modifier.fillMaxSize()) {
                                                if (card.pic.isNotBlank()) {
                                                    AsyncImage(
                                                        model = card.pic,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(
                                                                Brush.linearGradient(
                                                                    listOf(Color(0xFF2B2118), Color(0xFF17131B))
                                                                )
                                                            ),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Color(0x88F3B848), modifier = Modifier.size(32.dp))
                                                    }
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(
                                                            Brush.verticalGradient(
                                                                colors = listOf(Color.Transparent, Color(0x33000000), Color(0xE60B090C))
                                                            )
                                                        )
                                                )
                                                Surface(
                                                    shape = CircleShape,
                                                    color = Color(0xCCF3B848),
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(6.dp)
                                                        .size(26.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        if (busy) {
                                                            CircularProgressIndicator(color = mt.onAccent, strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
                                                        } else {
                                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = mt.onAccent, modifier = Modifier.size(16.dp))
                                                        }
                                                    }
                                                }
                                                Column(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomStart)
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                                ) {
                                                    Text(
                                                        text = card.title,
                                                        color = mt.textPrimary,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (card.remarks.isNotBlank()) {
                                                        Text(
                                                            text = card.remarks,
                                                            color = mt.textSecondary,
                                                            fontSize = 10.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    repeat(cols - rowItems.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                            if (hasMore && selectedCategoryId.isNotBlank()) {
                                item(key = "auto_load_more_${selectedCategoryId}_${currentPage}") {
                                    LaunchedEffect(selectedCategoryId, currentPage, hasMore, loadingMore) {
                                        if (hasMore && !loadingMore) {
                                            loadCategory(selectedCategoryId, currentPage + 1, true)
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.musicTvFocusable(enabled = !loadingMore) {
                                                loadCategory(selectedCategoryId, currentPage + 1, true)
                                            }
                                        ) {
                                            if (loadingMore) {
                                                CircularProgressIndicator(
                                                    color = mt.accent,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            Text(
                                                text = if (loadingMore) "正在自动加载下一页..." else "滑到底部自动加载更多",
                                                color = mt.accent.copy(alpha = 0.85f),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 音乐空间专属底部：悬浮迷你播放条 + 独立 4 栏音乐底部导航
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            if (musicPlayState.active) {
                MusicMiniPlayerBar(
                    onExpand = onOpenMiniPlayer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            if (detailCard == null) {
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = Color(0xE81C1611),
                    shadowElevation = 14.dp,
                    border = BorderStroke(1.dp, mt.accent.copy(alpha = 0.30f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    val musicNavItems = listOf(
                        Triple(0, "发现", Icons.Rounded.GraphicEq),
                        Triple(1, "搜索", Icons.Rounded.Search),
                        Triple(2, "我的", Icons.Rounded.Favorite),
                        Triple(3, "音源", Icons.Rounded.Tune)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = if (isCompactLandscape) 4.dp else 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        musicNavItems.forEach { (idx, label, icon) ->
                            val selected = activeHubTab == idx
                            if (isCompactLandscape) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(if (selected) mt.accentSoft else Color.Transparent)
                                        .musicTvFocusable {
                                            activeHubTab = idx
                                            if (idx != 2) selectedPlaylistId = null
                                        }
                                        .padding(vertical = 6.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = if (selected) mt.accent else mt.textSecondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = label,
                                        color = if (selected) mt.accent else mt.textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(if (selected) mt.accentSoft else Color.Transparent)
                                        .musicTvFocusable {
                                            activeHubTab = idx
                                            if (idx != 2) selectedPlaylistId = null
                                        }
                                        .padding(vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = if (selected) mt.accent else mt.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = label,
                                        color = if (selected) mt.accent else mt.textSecondary,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        playlistPickerTrack?.let { target ->
            AddToPlaylistDialog(
                track = target,
                onDismiss = { playlistPickerTrack = null }
            )
        }

        if (showNewPlaylistDialog) {
            AlertDialog(
                onDismissRequest = { showNewPlaylistDialog = false },
                containerColor = mt.surfaceElevated,
                title = { Text("新建歌单", color = mt.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
                text = {
                    OutlinedTextField(
                        value = newPlaylistDraft,
                        onValueChange = { newPlaylistDraft = it },
                        singleLine = true,
                        placeholder = { Text("输入歌单名称（如：车载精选）", color = mt.textMuted, fontSize = 13.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = mt.textPrimary,
                            unfocusedTextColor = mt.textPrimary,
                            focusedBorderColor = mt.accent,
                            unfocusedBorderColor = mt.borderSubtle
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val pl = MusicLibraryStore.createPlaylist(context, newPlaylistDraft)
                            if (pl != null) {
                                Toast.makeText(context, "已创建歌单「${pl.name}」", Toast.LENGTH_SHORT).show()
                                showNewPlaylistDialog = false
                            }
                        },
                        enabled = newPlaylistDraft.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = mt.accent,
                            contentColor = mt.onAccent
                        )
                    ) {
                        Text("创建", fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showNewPlaylistDialog = false }) {
                        Text("取消", color = mt.textPrimary)
                    }
                }
            )
        }
    }
}
