package com.solisreel.android.tv

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.solisreel.android.SearchVodItem
import com.solisreel.android.buildPosterRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private val TV_KEYBOARD_KEYS = listOf(
    "A", "B", "C", "D", "E", "F",
    "G", "H", "I", "J", "K", "L",
    "M", "N", "O", "P", "Q", "R",
    "S", "T", "U", "V", "W", "X",
    "Y", "Z", "0", "1", "2", "3",
    "4", "5", "6", "7", "8", "9"
)

private val TV_HOT_RECOMMEND_KEYWORDS = listOf(
    "牧神记", "凡人修仙传", "庆余年", "斗破苍穹", "遮天",
    "仙逆", "吞噬星空", "唐朝诡事录", "哪吒", "斗罗大陆",
    "大奉打更人", "完美世界", "狐妖小红娘", "蜡笔小新"
)

private suspend fun fetchPinyinSuggestions(rawKey: String): List<String> = withContext(Dispatchers.IO) {
    val q = rawKey.trim()
    if (q.isEmpty()) return@withContext emptyList()
    runCatching {
        val enc = URLEncoder.encode(q, "UTF-8")
        val conn = (URL("https://suggest.video.iqiyi.com/?if=mobile&key=$enc").openConnection() as HttpURLConnection).apply {
            connectTimeout = 4500
            readTimeout = 4500
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36")
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val obj = JSONObject(body)
        val arr = obj.optJSONArray("data") ?: return@runCatching emptyList()
        val out = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val name = arr.optJSONObject(i)?.optString("name")?.trim().orEmpty()
            if (name.isNotBlank()) out.add(name)
            if (out.size >= 16) break
        }
        out.toList()
    }.getOrDefault(emptyList())
}

@Composable
fun TvSearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    history: List<String>,
    onClearHistory: () -> Unit,
    results: List<SearchVodItem>,
    isSearching: Boolean,
    searchDoneCount: Int,
    searchTotalCount: Int,
    searchAllGroups: Boolean,
    onToggleSearchAllGroups: () -> Unit,
    selectedSourceFilter: String?,
    onSelectSourceFilter: (String?) -> Unit,
    errorMessage: String?,
    onRunSearch: (String) -> Unit,
    onOpenResult: (SearchVodItem) -> Unit
) {
    val context = LocalContext.current
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var loadingSuggest by remember { mutableStateOf(false) }
    val firstKeyFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(120L)
        runCatching { firstKeyFocusRequester.requestFocus() }
    }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            suggestions = emptyList()
            loadingSuggest = false
            return@LaunchedEffect
        }
        delay(180L)
        loadingSuggest = true
        suggestions = fetchPinyinSuggestions(q)
        loadingSuggest = false
    }

    val sourceCounts = remember(results) {
        results.groupingBy { it.sourceName.ifBlank { it.sourceKey } }.eachCount()
            .entries.sortedByDescending { it.value }
    }
    val filteredResults = remember(results, selectedSourceFilter) {
        if (selectedSourceFilter.isNullOrBlank()) results
        else results.filter { it.sourceName.ifBlank { it.sourceKey } == selectedSourceFilter }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ========== 左栏：影视仓风格 26 字母 + 数字遥控软键盘 ==========
        Surface(
            modifier = Modifier
                .weight(0.32f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0C1722).copy(alpha = 0.92f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 输入回显框
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF132433),
                    border = BorderStroke(1.5.dp, Color(0xFF34D399).copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = Color(0xFF34D399),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = query.ifBlank { "按字母输片名首字母(如 MSJ)" },
                            color = if (query.isBlank()) Color(0xFF8CA6B8) else Color.White,
                            fontSize = if (query.isBlank()) 13.sp else 18.sp,
                            fontWeight = if (query.isBlank()) FontWeight.Normal else FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // 快捷功能行：搜索 / 退格 / 清空 / 全部源
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TvKeyButton(
                        label = "搜索",
                        accent = true,
                        modifier = Modifier.weight(1.2f).height(38.dp),
                        onClick = {
                            if (query.isNotBlank()) onRunSearch(query)
                            else Toast.makeText(context, "请先选择字母或右侧片名", Toast.LENGTH_SHORT).show()
                        }
                    )
                    TvKeyButton(
                        label = "退格",
                        modifier = Modifier.weight(1f).height(38.dp),
                        onClick = {
                            if (query.isNotEmpty()) onQueryChange(query.dropLast(1))
                        }
                    )
                    TvKeyButton(
                        label = "清空",
                        modifier = Modifier.weight(1f).height(38.dp),
                        onClick = { onQueryChange("") }
                    )
                    TvKeyButton(
                        label = if (searchAllGroups) "全仓" else "当前仓",
                        modifier = Modifier.weight(1.1f).height(38.dp),
                        onClick = onToggleSearchAllGroups
                    )
                }

                // 6x6 字母 + 数字网格键盘
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(TV_KEYBOARD_KEYS.size) { idx ->
                        val ch = TV_KEYBOARD_KEYS[idx]
                        TvKeyButton(
                            label = ch,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .then(if (idx == 0) Modifier.focusRequester(firstKeyFocusRequester) else Modifier),
                            onClick = { onQueryChange(query + ch) }
                        )
                    }
                }
            }
        }

        // ========== 中栏：实时拼音首字母联想词 / 搜索历史 / 热门片名 ==========
        Surface(
            modifier = Modifier
                .weight(0.24f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0C1722).copy(alpha = 0.88f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (query.isNotBlank()) "联想推荐 (${suggestions.size})" else if (history.isNotEmpty()) "搜索历史 / 热门" else "热门影视推荐",
                        color = Color(0xFF6EE7B7),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (loadingSuggest) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF34D399))
                    } else if (query.isBlank() && history.isNotEmpty()) {
                        TvKeyButton(
                            label = "清历史",
                            modifier = Modifier.width(64.dp).height(28.dp),
                            onClick = onClearHistory
                        )
                    }
                }

                val listWords = remember(query, suggestions, history) {
                    if (query.isNotBlank()) {
                        val merged = LinkedHashSet<String>()
                        merged.addAll(suggestions)
                        merged.add(query.trim())
                        merged.toList()
                    } else {
                        val merged = LinkedHashSet<String>()
                        merged.addAll(history)
                        merged.addAll(TV_HOT_RECOMMEND_KEYWORDS)
                        merged.toList()
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(listWords, key = { it }) { word ->
                        TvSuggestionRow(
                            text = word,
                            isExactQuery = query.isNotBlank() && word.equals(query.trim(), ignoreCase = true),
                            onClick = { onRunSearch(word) }
                        )
                    }
                }
            }
        }

        // ========== 右栏：全源搜索结果海报墙 ==========
        Surface(
            modifier = Modifier
                .weight(0.44f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0C1722).copy(alpha = 0.85f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val statusLabel = when {
                        isSearching -> "正在聚合搜索 ($searchDoneCount/$searchTotalCount) · 命中 ${results.size} 条"
                        results.isNotEmpty() -> "搜索结果 · 共 ${filteredResults.size} 条"
                        !errorMessage.isNullOrBlank() -> errorMessage
                        else -> "选择左侧字母或中间联想词开始搜索"
                    }
                    Text(
                        text = statusLabel,
                        color = if (!errorMessage.isNullOrBlank()) Color(0xFFFF8A80) else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isSearching) {
                        Spacer(Modifier.width(8.dp))
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF34D399))
                    }
                }

                // 命中源筛选条
                if (sourceCounts.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            TvKeyButton(
                                label = "全部 (${results.size})",
                                accent = selectedSourceFilter == null,
                                modifier = Modifier.height(30.dp),
                                onClick = { onSelectSourceFilter(null) }
                            )
                        }
                        items(sourceCounts.take(12)) { (srcName, cnt) ->
                            TvKeyButton(
                                label = "$srcName ($cnt)",
                                accent = selectedSourceFilter == srcName,
                                modifier = Modifier.height(30.dp),
                                onClick = { onSelectSourceFilter(if (selectedSourceFilter == srcName) null else srcName) }
                            )
                        }
                    }
                }

                if (filteredResults.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isSearching) "正在并发检索可用线路..." else "用遥控器选左侧首字母（例如 MSJ → 牧神记）\n再右移选择联想片名即可秒搜",
                            color = Color(0xFF8CA6B8),
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 22.sp
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredResults, key = { "${it.sourceKey}:${it.id}:${it.title}" }) { item ->
                            TvSearchPosterCard(
                                item = item,
                                onClick = { onOpenResult(item) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvKeyButton(
    label: String,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color(0xFF00E5B0)
        accent -> Color(0xFF10B981).copy(alpha = 0.28f)
        else -> Color(0xFF152635)
    }
    val border = when {
        focused -> BorderStroke(3.dp, Color.White)
        accent -> BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.65f))
        else -> BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    }
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = bg,
        border = border,
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyUp &&
                    (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
                ) {
                    onClick()
                    true
                } else false
            }
            .focusable()
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (focused) Color(0xFF042219) else Color.White,
                fontSize = if (label.length == 1) 16.sp else 12.sp,
                fontWeight = if (focused || accent || label.length == 1) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TvSuggestionRow(
    text: String,
    isExactQuery: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = when {
            focused -> Color(0xFF00E5B0)
            isExactQuery -> Color(0xFF10B981).copy(alpha = 0.2f)
            else -> Color(0xFF132433)
        },
        border = if (focused) BorderStroke(3.dp, Color.White) else BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyUp &&
                    (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
                ) {
                    onClick()
                    true
                } else false
            }
            .focusable()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                color = if (focused) Color(0xFF042219) else Color.White,
                fontSize = 14.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TvSearchPosterCard(
    item: SearchVodItem,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xFF132433),
        border = if (focused) BorderStroke(3.dp, Color.White) else BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyUp &&
                    (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
                ) {
                    onClick()
                    true
                } else false
            }
            .focusable()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
                    .background(Color(0xFF0A141C))
            ) {
                if (item.poster.isNotBlank()) {
                    val req = remember(item.poster) { buildPosterRequest(context, item.poster) }
                    AsyncImage(
                        model = req,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (item.remarks.isNotBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(bottomEnd = 8.dp),
                        modifier = Modifier.align(Alignment.TopStart)
                    ) {
                        Text(
                            text = item.remarks,
                            color = Color(0xFF6EE7B7),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (focused) Color(0xFF00E5B0) else Color.Transparent)
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                Text(
                    text = item.title,
                    color = if (focused) Color(0xFF042219) else Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.sourceName.ifBlank { item.sourceKey },
                    color = if (focused) Color(0xFF042219).copy(alpha = 0.8f) else Color(0xFF8CA6B8),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
