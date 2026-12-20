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
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (vizStyle != MusicVisualizerStyle.OFF) Color(0x28F3B848) else Color(0x1EFFFFFF),
                    modifier = Modifier.clickable {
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
                                    shape = if (vizStyle == MusicVisualizerStyle.RING) CircleShape else RoundedCornerShape(24.dp),
                                    color = Color(0x22FFFFFF),
                                    shadowElevation = 18.dp,
                                    modifier = Modifier
                                        .fillMaxSize(if (vizStyle == MusicVisualizerStyle.RING) 0.74f else 1f)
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
    var categories by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selectedCategoryId by remember { mutableStateOf("") }
    var activeArtist by remember { mutableStateOf("") }
    var currentPage by remember { mutableStateOf(1) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(false) }
    var detailCard by remember { mutableStateOf<MusicTrackCard?>(null) }
    var detailPoster by remember { mutableStateOf("") }
    var detailRoutes by remember { mutableStateOf<List<VodRoute>>(emptyList()) }
    var detailRouteIdx by remember { mutableStateOf(0) }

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
        detailCard = null
        detailRoutes = emptyList()
        selectedCategoryId = ""
        activeArtist = ""
        currentPage = 1
        hasMore = false
        loading = true
        statusMsg = null
        val (clsList, list) = withContext(Dispatchers.IO) {
            runCatching {
                val res = SolisNative.call("cms_home", JSONObject().apply {
                    put("sourceKey", selectedSourceId)
                    put("source_id", selectedSourceId)
                    put("page", 1)
                })
                parseClassesFromAny(res) to parseMusicListFromAny(res, selectedSourceId)
            }.getOrDefault(emptyList<Pair<String, String>>() to emptyList())
        }
        categories = clsList
        tracks = list
        loading = false
        if (list.isEmpty() && clsList.isNotEmpty()) {
            val firstCat = clsList.first().first
            selectedCategoryId = firstCat
            loadCategory(firstCat, 1, false)
        } else if (list.isEmpty()) {
            statusMsg = "可在上方搜索歌曲、歌手或点选歌手分类"
        }
    }

    fun doSearch(overrideKw: String? = null) {
        val kw = (overrideKw ?: searchQuery).trim()
        if (kw.isBlank() || selectedSourceId.isBlank()) return
        detailCard = null
        detailRoutes = emptyList()
        selectedCategoryId = ""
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
                IconButton(onClick = {
                    if (detailCard != null) {
                        detailCard = null
                        detailRoutes = emptyList()
                        detailRouteIdx = 0
                    } else {
                        onBack()
                    }
                }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Text(
                    text = detailCard?.title ?: "曜影音乐",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (detailCard == null) {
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
                } else {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFFF3B848),
                        modifier = Modifier.clickable { playFromDetail(0) }
                    ) {
                        Text(
                            text = "播放全部",
                            color = Color(0xFF1A140E),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (detailCard != null && detailRoutes.isNotEmpty()) {
                // Level 3: Full tracklist & quality/route switcher
                val activeRoute = detailRoutes.getOrNull(detailRouteIdx) ?: detailRoutes.first()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "共 ${activeRoute.episodes.size} 首 · ${activeRoute.name}",
                        color = Color(0xBBFFFFFF),
                        fontSize = 12.sp
                    )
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
                                color = if (active) Color(0xFFF3B848) else Color(0x1EFFFFFF),
                                modifier = Modifier.clickable { detailRouteIdx = idx }
                            ) {
                                Text(
                                    text = "${route.name} (${route.episodes.size})",
                                    color = if (active) Color(0xFF1A140E) else Color(0xDDFFFFFF),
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
                            color = Color(0x14FFFFFF),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { playFromDetail(idx) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = String.format("%02d", idx + 1),
                                    color = Color(0x99F5C463),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(32.dp)
                                )
                                Text(
                                    text = ep.name,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "播放",
                                    tint = Color(0xFFF3B848),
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
                // Level 1: Music source chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 6.dp)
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

                // Level 1b: Source categories (榜单 / 歌手 / 歌单...)
                if (categories.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                    ) {
                        items(categories) { (cid, cname) ->
                            val active = cid == selectedCategoryId
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (active) Color(0x38F3B848) else Color(0x14FFFFFF),
                                modifier = Modifier.clickable {
                                    selectedCategoryId = cid
                                    activeArtist = ""
                                    loadCategory(cid, 1, false)
                                }
                            ) {
                                Text(
                                    text = cname,
                                    color = if (active) Color(0xFFF5C463) else Color(0xCCFFFFFF),
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // Level 1c: Artist / Genre quick bar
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
                            color = if (active) Color(0x38F3B848) else Color(0x10FFFFFF),
                            modifier = Modifier.clickable {
                                activeArtist = artist
                                searchQuery = artist
                                doSearch(artist)
                            }
                        ) {
                            Text(
                                text = artist,
                                color = if (active) Color(0xFFF5C463) else Color(0xAAFFFFFF),
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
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
                            .clickable {
                                activeArtist = ""
                                doSearch()
                            }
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
                    // Level 2: Multi-row drill-down list
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 84.dp)
                    ) {
                        itemsIndexed(tracks) { idx, card ->
                            val busy = openingTrackId == card.id
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0x16FFFFFF),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { openTrackDetail(card) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = String.format("%02d", idx + 1),
                                        color = Color(0x88FFFFFF),
                                        fontSize = 12.sp,
                                        modifier = Modifier.width(28.dp)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = Color(0x22F3B848),
                                        modifier = Modifier.size(46.dp)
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
                                        Text(
                                            text = "›",
                                            color = Color(0x99F5C463),
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                        if (hasMore && selectedCategoryId.isNotBlank()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = Color(0x24F3B848),
                                        modifier = Modifier.clickable(enabled = !loadingMore) {
                                            loadCategory(selectedCategoryId, currentPage + 1, true)
                                        }
                                    ) {
                                        Text(
                                            text = if (loadingMore) "正在加载更多..." else "加载更多",
                                            color = Color(0xFFF5C463),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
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
