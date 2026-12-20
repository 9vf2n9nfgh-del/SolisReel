package com.solisreel.android

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPlayerScreen(
    onMinimize: () -> Unit,
    onSwitchToVideoMode: (PlayerSession) -> Unit
) {
    val state by MusicPlaybackManager.state.collectAsState()
    var showFullLyrics by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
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
    ) {
        if (state.coverUrl.isNotBlank()) {
            AsyncImage(
                model = state.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(42.dp)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xCC18120D),
                            Color(0xDD120E0B),
                            Color(0xF50B0907)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onMinimize) {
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
                    color = if (showFullLyrics) Color(0x33F3B848) else Color(0x1EFFFFFF),
                    modifier = Modifier.clickable { showFullLyrics = !showFullLyrics }
                ) {
                    Text(
                        text = if (showFullLyrics) "封面" else "歌词",
                        color = if (showFullLyrics) Color(0xFFF5C463) else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                state.session?.let { sess ->
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0x1EFFFFFF),
                        modifier = Modifier.clickable { onSwitchToVideoMode(sess) }
                    ) {
                        Text(
                            text = "视频",
                            color = Color(0xCCFFFFFF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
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
                    modifier = Modifier.clickable(enabled = routes.size > 1) { showQualitySheet = true }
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
            }

            // Main center stage: Cover + mini lyrics OR Full-screen synced lyrics
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = showFullLyrics,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "music_stage_toggle"
                ) { fullLyrics ->
                    if (!fullLyrics) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable { showFullLyrics = true },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = Color(0x22FFFFFF),
                                shadowElevation = 18.dp,
                                modifier = Modifier
                                    .fillMaxWidth(0.74f)
                                    .aspectRatio(1f)
                            ) {
                                if (state.coverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = state.coverUrl,
                                        contentDescription = state.trackTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            tint = Color(0xFFF3B848),
                                            modifier = Modifier.size(72.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(22.dp))

                            // Mini 2-line synced lyric preview
                            val curLine = state.lyrics.getOrNull(activeIdx)
                            val nextLine = state.lyrics.getOrNull(activeIdx + 1)
                            if (curLine != null) {
                                Text(
                                    text = curLine.text,
                                    color = Color(0xFFF5C463),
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
                                    text = "暂无同步歌词 · 点击切换视图",
                                    color = Color(0x66FFFFFF),
                                    fontSize = 12.sp
                                )
                            }
                        }
                    } else {
                        val listState = rememberLazyListState()
                        LaunchedEffect(activeIdx) {
                            if (activeIdx >= 0 && activeIdx < state.lyrics.size) {
                                listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
                            }
                        }
                        if (state.lyrics.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable { showFullLyrics = false },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (state.lyricsLoading) "正在匹配同步歌词..." else "暂无歌词（轻触返回封面）",
                                    color = Color(0x99FFFFFF),
                                    fontSize = 14.sp
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 48.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                itemsIndexed(state.lyrics) { idx, line ->
                                    val isCurrent = idx == activeIdx
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { MusicPlaybackManager.seekTo(line.timeMs) }
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = line.text,
                                            color = if (isCurrent) Color(0xFFF5C463) else Color(0x88FFFFFF),
                                            fontSize = if (isCurrent) 17.sp else 14.sp,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            textAlign = TextAlign.Center
                                        )
                                        if (line.trans.isNotBlank()) {
                                            Text(
                                                text = line.trans,
                                                color = if (isCurrent) Color(0xCCFFFFFF) else Color(0x55FFFFFF),
                                                fontSize = 12.sp,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                        }
                                    }
                                }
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

            Spacer(modifier = Modifier.height(10.dp))

            // Transport controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0x1EFFFFFF),
                    modifier = Modifier.clickable { MusicPlaybackManager.cyclePlayMode() }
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
                IconButton(onClick = { MusicPlaybackManager.skipPrevious() }) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一曲",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color(0xFFF3B848),
                    modifier = Modifier
                        .size(64.dp)
                        .clickable {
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
                IconButton(onClick = { MusicPlaybackManager.skipNext() }) {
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
                    modifier = Modifier.clickable { showQueueSheet = true }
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
                                .clickable {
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
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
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
                            .clickable {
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
    val state by MusicPlaybackManager.state.collectAsState()
    if (!state.active) return

    val activeIdx = remember(state.lyrics, state.positionMs) {
        activeLyricIndex(state.lyrics, state.positionMs)
    }
    val subtitle = state.lyrics.getOrNull(activeIdx)?.text?.takeIf { it.isNotBlank() }
        ?: state.artist.ifBlank { state.qualityLabel.ifBlank { "后台播放中" } }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xEB221B15),
        shadowElevation = 10.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clickable { onExpand() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0x22F3B848),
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
                            tint = Color(0xFFF3B848),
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
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = Color(0xBBF5C463),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = { MusicPlaybackManager.togglePlayPause() },
                modifier = Modifier.size(36.dp)
            ) {
                if (state.isResolving) {
                    CircularProgressIndicator(
                        color = Color(0xFFF3B848),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "播放/暂停",
                        tint = Color(0xFFF3B848)
                    )
                }
            }
            IconButton(
                onClick = { MusicPlaybackManager.skipNext() },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "下一曲",
                    tint = Color(0xDDFFFFFF),
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(
                onClick = { MusicPlaybackManager.stopAndDismiss() },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭音乐",
                    tint = Color(0x88FFFFFF),
                    modifier = Modifier.size(18.dp)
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
    val obj = when (raw) {
        is JSONObject -> raw
        is String -> runCatching { JSONObject(raw) }.getOrNull()
        else -> null
    } ?: return emptyList()
    val arr = obj.optJSONArray("list") ?: obj.optJSONArray("items") ?: JSONArray()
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
    onStartMusicSession: (PlayerSession) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var musicSources by remember { mutableStateOf<List<MusicSourceItem>>(emptyList()) }
    var selectedSourceId by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf<List<MusicTrackCard>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var openingTrackId by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    BackHandler { onBack() }

    LaunchedEffect(Unit) {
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
                    val id = o.optString("id").ifBlank { o.optString("key") }
                    val name = o.optString("name")
                    val group = o.optString("group_name").ifBlank { o.optString("groupName") }
                    if (id.isNotBlank() && isLikelyMusicSourceName(name, group)) {
                        list.add(MusicSourceItem(id, name.ifBlank { id }, group))
                    }
                }
                list
            }.getOrDefault(emptyList())
        }
        musicSources = loaded
        selectedSourceId = loaded.firstOrNull()?.id.orEmpty()
        loading = false
    }

    LaunchedEffect(selectedSourceId) {
        if (selectedSourceId.isBlank()) return@LaunchedEffect
        loading = true
        statusMsg = null
        val list = withContext(Dispatchers.IO) {
            runCatching {
                val res = SolisNative.call("cms_home", JSONObject().apply { put("sourceKey", selectedSourceId); put("source_id", selectedSourceId); put("page", 1) })
                parseMusicListFromAny(res, selectedSourceId)
            }.getOrDefault(emptyList())
        }
        tracks = list
        if (list.isEmpty()) statusMsg = "可在上方搜索歌曲、歌手或专辑"
        loading = false
    }

    fun doSearch() {
        val kw = searchQuery.trim()
        if (kw.isBlank() || selectedSourceId.isBlank()) return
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

    fun openTrack(card: MusicTrackCard) {
        if (openingTrackId != null) return
        scope.launch {
            openingTrackId = card.id
            statusMsg = null
            val session = withContext(Dispatchers.IO) {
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
                    val firstRoute = routes.firstOrNull() ?: return@runCatching null
                    PlayerSession(
                        title = card.title,
                        isLive = false,
                        sourceKey = card.sourceId,
                        vodId = card.id,
                        routeName = firstRoute.name,
                        episodes = firstRoute.episodes,
                        currentIndex = 0,
                        directUrl = firstRoute.episodes.first().url,
                        poster = item.optString("vod_pic").ifBlank { card.pic },
                        routes = routes
                    )
                }.getOrNull()
            }
            openingTrackId = null
            if (session != null) {
                MusicPlaybackManager.startSession(context, session)
                onStartMusicSession(session)
            } else {
                statusMsg = "获取曲目播放队列失败，请换一首或切换音源"
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF14100C))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Text(
                    text = "曜影音乐",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0x2AF3B848),
                    modifier = Modifier.clickable { onOpenImport() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = Color(0xFFF5C463), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("导入音源", color = Color(0xFFF5C463), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            if (musicSources.isEmpty() && !loading) {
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
                            tint = Color(0xFFF3B848),
                            modifier = Modifier.size(56.dp)
                        )
                        Text("暂未发现音乐源", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "支持导入洛雪音乐（LX Music）音源 .js 文件或含音乐/听书线路的订阅源，导入后会自动出现在这里。",
                            color = Color(0xAAFFFFFF),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xFFF3B848),
                            modifier = Modifier.clickable { onOpenImport() }
                        ) {
                            Text(
                                text = "+ 导入洛雪音源",
                                color = Color(0xFF1A140E),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            } else {
                // Music source selector chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    items(musicSources) { src ->
                        val active = src.id == selectedSourceId
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) Color(0xFFF3B848) else Color(0x1EFFFFFF),
                            modifier = Modifier.clickable { selectedSourceId = src.id }
                        ) {
                            Text(
                                text = src.name,
                                color = if (active) Color(0xFF1A140E) else Color(0xDDFFFFFF),
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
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
                        placeholder = { Text("搜索歌名、歌手...", color = Color(0x77FFFFFF), fontSize = 13.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFFF3B848),
                            unfocusedBorderColor = Color(0x33FFFFFF)
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFF3B848),
                        modifier = Modifier
                            .height(52.dp)
                            .clickable { doSearch() }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = "搜索", tint = Color(0xFF1A140E))
                        }
                    }
                }

                if (loading) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = Color(0xFFF3B848))
                    }
                } else {
                    statusMsg?.let { msg ->
                        Text(
                            text = msg,
                            color = Color(0xAAF5C463),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 84.dp)
                    ) {
                        itemsIndexed(tracks) { _, card ->
                            val busy = openingTrackId == card.id
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0x16FFFFFF),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { openTrack(card) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = Color(0x22F3B848),
                                        modifier = Modifier.size(48.dp)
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
                                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Color(0xFFF3B848))
                                            }
                                        }
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 12.dp)
                                    ) {
                                        Text(
                                            text = card.title,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (card.remarks.isNotBlank()) {
                                            Text(
                                                text = card.remarks,
                                                color = Color(0x99FFFFFF),
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                        }
                                    }
                                    if (busy) {
                                        CircularProgressIndicator(
                                            color = Color(0xFFF3B848),
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "播放",
                                            tint = Color(0xFFF3B848)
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
}
