package com.solisreel.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.solisreel.android.core.SolisNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private const val PREFS_NAME = "solis_prefs"
private const val KEY_SEARCH_HISTORY = "search_history"
private const val MAX_SEARCH_HISTORY = 30

data class SearchVodItem(
    val id: String,
    val title: String,
    val poster: String,
    val remarks: String,
    val sourceKey: String,
    val sourceName: String
)

private data class SearchVodRoute(
    val name: String,
    val episodes: List<VodEpisode>
)

private data class SearchVodDetail(
    val id: String,
    val title: String,
    val sourceKey: String,
    val sourceName: String,
    val routes: List<SearchVodRoute>,
val poster: String = "",
val description: String = ""
)
@OptIn(ExperimentalLayoutApi::class)

@Composable
fun SearchScreen(
    posterColumns: Int,
    initialQuery: String?,
    onConsumeInitialQuery: () -> Unit,
    onPlayVod: (PlayerSession) -> Unit,
    isPlayerActive: Boolean = false,
    onBack: (() -> Unit)? = null,
    onOpenDetail: ((VodDetail) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(loadSearchHistory(context)) }
    var results by remember { mutableStateOf<List<SearchVodItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var isLoadingDetail by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var detailData by remember { mutableStateOf<VodDetail?>(null) }
    var selectedSourceFilter by remember { mutableStateOf<String?>(null) }
    var sourcesExpanded by remember(results) { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchDoneCount by remember { mutableIntStateOf(0) }
    var searchTotalCount by remember { mutableIntStateOf(0) }
    var searchAllGroups by remember { mutableStateOf(false) }
    
    fun runSearch(rawKeyword: String) {
        val kw = rawKeyword.trim()
        if (kw.isEmpty()) return
        selectedSourceFilter = null
        
        query = kw
        val updatedHistory = (listOf(kw) + history.filterNot { it == kw }).take(MAX_SEARCH_HISTORY)
        history = updatedHistory
        saveSearchHistory(context, updatedHistory)

            searchJob?.cancel()
        results = emptyList()
        errorMessage = null
        searchDoneCount = 0
        searchTotalCount = 0
        isSearching = true

        val activeSourceKey = PlayerPrefs.getLastSourceKey(context)
        lateinit var currentJob: Job
        currentJob = scope.launch {
            try {
                class SourceEntry(val id: String, val name: String, val groupName: String, val avgLatency: Double)
                val sources = withContext(Dispatchers.IO) {
                    val raw = SolisNative.call("list_sources", JSONObject())
                    val rootObj = (raw as? JSONObject)
                        ?: runCatching { JSONObject(raw?.toString() ?: "") }.getOrNull()
                    val arr = rootObj?.optJSONArray("sources")
                        ?: rootObj?.optJSONArray("data")
                        ?: rootObj?.optJSONArray("items")
                        ?: rootObj?.optJSONArray("list")
                        ?: runCatching { JSONArray(raw?.toString() ?: "") }.getOrNull()
                        ?: JSONArray()
                    val invalidTokens = listOf(
                        "douban", "mydrive", "panconfig", "fishconfig", "csp_config",
                        "push", "配置", "设置", "听书", "直播"
                    )
                    val valid = mutableListOf<SourceEntry>()
                    var activeGroup = ""
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").ifBlank { obj.optString("source_id") }.ifBlank { obj.optString("key") }.trim()
                        if (id.isBlank()) continue
                        val groupName = obj.optString("group_name").ifBlank { obj.optString("groupName") }.trim()
                        if (id == activeSourceKey && groupName.isNotBlank()) {
                            activeGroup = groupName
                        }
                        val enabled = when (val v = obj.opt("enabled")) {
                            is Boolean -> v
                            is Number -> v.toInt() != 0
                            is String -> v != "0" && !v.equals("false", true)
                            else -> true
                        }
                        val disabled = obj.optBoolean("disabled", false)
                        val searchable = when (val v = obj.opt("searchable")) {
                            is Boolean -> v
                            is Number -> v.toInt() != 0
                            is String -> v != "0" && !v.equals("false", true)
                            else -> true
                        }
                        if (!enabled || disabled || !searchable) continue
                        val name = obj.optString("name").ifBlank { obj.optString("title") }.trim()
                        val api = obj.optString("api").ifBlank { obj.optString("url") }.trim()
                        val sourceType = obj.optString("source_type").ifBlank { obj.optString("type") }.trim()
                        if (isAudioMusicSource(name, groupName, id, sourceType)) continue
                        val combined = "${api.lowercase()} ${name.lowercase()}"
                        if (invalidTokens.any { combined.contains(it) }) continue
                        val latency = listOf("avg_latency_ms", "avg_latency", "latency_ms", "latency", "ping_ms")
                            .firstNotNullOfOrNull { k ->
                                if (obj.has(k) && !obj.isNull(k)) {
                                    obj.optDouble(k, Double.MAX_VALUE).takeIf { !it.isNaN() && it > 0 }
                                } else null
                            } ?: Double.MAX_VALUE
                        valid.add(SourceEntry(id, name.ifBlank { id }, groupName, latency))
                    }
                    val groupSources = if (!searchAllGroups && activeGroup.isNotBlank()) {
                        valid.filter { it.groupName == activeGroup }
                    } else emptyList()
                    val useGroupOnly = groupSources.isNotEmpty()
                    val selected = if (useGroupOnly) groupSources else valid
                    val sorted = selected.sortedWith(
                        compareByDescending<SourceEntry> { it.id == activeSourceKey }
                            .thenBy { it.avgLatency }
                    )
                    sorted.take(120)
                }

                searchTotalCount = sources.size
                if (sources.isEmpty()) {
                    errorMessage = "暂无可用的搜索线路"
                    return@launch
                }

                val semaphore = Semaphore(10)
                val seen = HashSet<String>()
                val merged = mutableListOf<SearchVodItem>()

                coroutineScope {
                    sources.forEach { src ->
                        launch {
                            val items = semaphore.withPermit {
                                withContext(Dispatchers.IO) {
                                    kotlinx.coroutines.withTimeoutOrNull(14_000L) { runCatching {
                                        val raw = SolisNative.call(
                                            "cms_search",
                                            JSONObject().apply {
                                                put("keyword", kw)
                                                put("source_id", src.id)
                                                put("timeout_secs", 12)
                                            }
                                        )
                                        parseSearchItems(raw?.toString() ?: "", kw).map { item ->
                                            if (item.sourceKey.isBlank() || item.sourceName.isBlank()) {
                                                item.copy(
                                                    sourceKey = item.sourceKey.ifBlank { src.id },
                                                    sourceName = item.sourceName.ifBlank { src.name }
                                                )
                                            } else item
                                        }
                                    }.getOrDefault(emptyList()) } ?: emptyList()
                                }
                            }
                            searchDoneCount += 1
                            if (items.isNotEmpty()) {
                                var changed = false
                                for (item in items) {
                                    if (seen.add("${item.sourceKey}::${item.id}")) {
                                        merged.add(item)
                                        changed = true
                                    }
                                }
                                if (changed) {
                                    results = rankSearchItems(merged, kw)
                                }
                            }
                        }
                    }
                }
                if (results.isEmpty()) {
                    errorMessage = "未找到相关影视结果"
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val msg = e.message ?: e.javaClass.simpleName
                errorMessage = "搜索失败: $msg"
                withContext(Dispatchers.IO) {
                    reportSearchError("cms_search[$kw]: $msg")
                }
            } finally {
                if (searchJob === currentJob) {
                    isSearching = false
                }
            }
        }
        searchJob = currentJob
    }

    LaunchedEffect(initialQuery) {
        val incoming = initialQuery?.trim().orEmpty()
        if (incoming.isNotEmpty()) {
            query = incoming
            runSearch(incoming)
            onConsumeInitialQuery()
        }
    }

    val displayedResults = if (selectedSourceFilter == null) {
        results
    } else {
        results.filter { it.sourceName == selectedSourceFilter }
    }

    val isTvSearch = remember { com.solisreel.android.tv.TvMode.isTv(context) }
    val openTvSearchResult: (SearchVodItem) -> Unit = { item ->
        scope.launch {
            isLoadingDetail = true
            errorMessage = null
            try {
                val raw = withContext(Dispatchers.IO) {
                    SolisNative.call("cms_detail", JSONObject().apply {
                        put("source_id", item.sourceKey)
                        put("sourceKey", item.sourceKey)
                        put("vod_id", item.id)
                        put("id", item.id)
                    })?.toString().orEmpty()
                }
                val detail = parseSearchDetail(raw, item)
                if (detail.routes.isEmpty()) {
                    errorMessage = "暂无可用播放线路"
                } else {
                    val constructedDetail = VodDetail(
                        id = item.id,
                        title = detail.title.ifBlank { item.title },
                        poster = detail.poster.ifBlank { item.poster },
                        description = detail.description,
                        sourceKey = item.sourceKey,
                        routes = detail.routes.map { VodRoute(it.name, it.episodes) }
                    )
                    if (onOpenDetail != null) onOpenDetail(constructedDetail) else detailData = constructedDetail
                }
            } catch (e: Throwable) {
                errorMessage = "获取详情失败: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                isLoadingDetail = false
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isTvSearch) {
            com.solisreel.android.tv.TvSearchScreen(
                query = query,
                onQueryChange = { query = it },
                history = history,
                onClearHistory = {
                    history = emptyList()
                    saveSearchHistory(context, emptyList())
                },
                results = results,
                isSearching = isSearching,
                searchDoneCount = searchDoneCount,
                searchTotalCount = searchTotalCount,
                searchAllGroups = searchAllGroups,
                onToggleSearchAllGroups = {
                    searchAllGroups = !searchAllGroups
                    if (query.isNotBlank()) runSearch(query)
                },
                selectedSourceFilter = selectedSourceFilter,
                onSelectSourceFilter = { selectedSourceFilter = it },
                errorMessage = errorMessage,
                onRunSearch = { kw -> runSearch(kw) },
                onOpenResult = openTvSearchResult
            )
        } else {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部搜索栏 + 状态条
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (onBack != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("← 返回") }
                        Text(text = "快捷搜索", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "输入片名、演员或关键词",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { runSearch(query) })
                            )
                        }
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = { query = "" },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "清空",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        TextButton(
                            onClick = { runSearch(query) },
                            enabled = !isSearching && query.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "搜索",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                if (results.isNotEmpty() || isSearching) {
                    val groupedCount = results.groupBy { it.sourceName }.size
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isSearching) "搜索中 $searchDoneCount/$searchTotalCount · 命中 $groupedCount 源 / ${results.size} 条" else "命中 $groupedCount 个线路 · 共 ${results.size} 条",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { searchAllGroups = !searchAllGroups; if (query.isNotBlank()) runSearch(query) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(if (searchAllGroups) "全部订阅" else "当前订阅", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            if (results.isEmpty() && !isSearching && errorMessage.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "输入关键词搜索全网影视资源",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val grouped = remember(results) { results.groupBy { it.sourceName } }
                val sidebarItems = remember(results, grouped) {
                    listOf<Triple<String?, String, Int>>(
                        Triple(null, "全部", results.size)
                    ) + grouped.entries.map { (sourceName, list) ->
                        Triple(sourceName, sourceName, list.size)
                    }
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    // 左侧竖排胶囊线路栏
                    LazyColumn(
                        modifier = Modifier
                            .width(104.dp)
                            .fillMaxHeight()
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sidebarItems) { (sourceKey, label, cnt) ->
                            val isSelected = selectedSourceFilter == sourceKey
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.76f),
                                border = BorderStroke(
                                    width = if (isSelected) 1.2.dp else 0.9.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { selectedSourceFilter = sourceKey }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = label,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${cnt}条",
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // 右侧内容网格列表
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (posterColumns >= 4) 3 else 2),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                itemsIndexed(
                    items = displayedResults,
                    key = { index, it -> "${it.sourceKey}_${it.id}_${it.title}_$index" }
                ) { _, item ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch {
                                    isLoadingDetail = true
                                    errorMessage = null
                                    try {
                                        val rawDetail = withContext(Dispatchers.IO) {
                                            SolisNative.call(
                                                "cms_detail",
                                                JSONObject().apply {
                                                    put("sourceKey", item.sourceKey)
                                                    put("id", item.id)
                                                    put("source_id", item.sourceKey)
                                                    put("vod_id", item.id)
                                                }
                                            )
                                        }
                                        val detail = parseSearchDetail(rawDetail?.toString() ?: "", item)
                                        if (detail.routes.isEmpty()) {
                                            val err = "暂无可用播放线路"
                                            errorMessage = err
                                            withContext(Dispatchers.IO) {
                                                reportSearchError("cms_detail[${item.sourceKey}/${item.id}]: $err")
                                            }
                                        } else {
                                            val constructedDetail = VodDetail(
                                                id = item.id,
                                                title = detail.title.ifBlank { item.title },
                                                poster = detail.poster.ifBlank { item.poster },
                                                description = detail.description,
                                                sourceKey = item.sourceKey,
                                                routes = detail.routes.map { VodRoute(it.name, it.episodes) }
                                            )
                                            if (onOpenDetail != null) {
                                                onOpenDetail(constructedDetail)
                                            } else {
                                                detailData = constructedDetail
                                            }
                                        }
                                    } catch (e: Throwable) {
                                        val msg = e.message ?: e.javaClass.simpleName
                                        errorMessage = "获取详情失败: $msg"
                                        withContext(Dispatchers.IO) {
                                            reportSearchError("cms_detail[${item.sourceKey}/${item.id}]: $msg")
                                        }
                                    } finally {
                                        isLoadingDetail = false
                                    }
                                }
                            }
                    ) {
                        Column {
                            val posterReq = remember(item.poster) { buildPosterRequest(context, item.poster) }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(0.72f)
                                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                            ) {
                                AsyncImage(
                                    model = posterReq,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                            )
                                        )
                                )
                                val badgeText = item.remarks.ifBlank { item.sourceName }
                                if (badgeText.isNotBlank()) {
                                    Text(
                                        text = badgeText,
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (selectedSourceFilter == null && item.sourceName.isNotBlank() && item.remarks.isNotBlank()) {
                                    Text(
                                        text = item.sourceName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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
        
        if (isSearching && results.isEmpty() || isLoadingDetail) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }
    }
    if (!isPlayerActive && onOpenDetail == null) {
        detailData?.let { detail ->
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                BackHandler { detailData = null }
                VodDetailFullScreen(
                    detail = detail,
                    onBack = { detailData = null },
                    onPlayEpisode = { routeName, episodes, epIndex ->
                        val epName = episodes.getOrNull(epIndex)?.name.orEmpty()
                        val playTitle = if (epName.isNotBlank()) "${detail.title} - $epName" else detail.title
                        onPlayVod(
                            PlayerSession(
                                title = playTitle,
                                directUrl = episodes.getOrNull(epIndex)?.url.orEmpty(),
                                isLive = false,
                                sourceKey = detail.sourceKey,
                                vodId = detail.id,
                                routeName = routeName,
                                episodes = episodes,
                                currentIndex = epIndex
                            )
                        )
                    },
                    onQuickSearch = { kw ->
                        detailData = null
                        query = kw
                        runSearch(kw)
                    }
                )
            }
        }
    }

}

private fun cleanPosterUrl(rawUrl: String): String {
    return rawUrl.trim().substringBefore('@').trim()
}

private fun loadSearchHistory(context: Context): List<String> {
    val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KEY_SEARCH_HISTORY, null)
        ?: return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        val seen = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val term = arr.optString(i).trim()
            if (term.isNotEmpty()) {
                seen.add(term)
            }
        }
        seen.take(MAX_SEARCH_HISTORY)
    }.getOrDefault(emptyList())
}

private fun saveSearchHistory(context: Context, history: List<String>) {
    val arr = JSONArray()
    history.take(MAX_SEARCH_HISTORY).forEach { arr.put(it) }
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_SEARCH_HISTORY, arr.toString())
        .apply()
}

private fun clearSearchHistory(context: Context) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .remove(KEY_SEARCH_HISTORY)
        .apply()
}

private fun parseSearchItems(raw: String, keyword: String = ""): List<SearchVodItem> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptyList()

    val root = JSONTokener(trimmed).nextValue()
    val arr: JSONArray = when (root) {
        is JSONArray -> root
        is JSONObject -> {
            val err = root.optString("error").trim()
            if (err.isNotEmpty() && root.optJSONArray("items") == null && root.optJSONArray("list") == null) {
                throw IllegalStateException(err)
            }
            root.optJSONArray("items")
                ?: root.optJSONArray("list")
                ?: root.optJSONObject("data")?.let { data ->
                    data.optJSONArray("items") ?: data.optJSONArray("list")
                }
                ?: JSONArray()
        }
        else -> JSONArray()
    }

    val items = ArrayList<SearchVodItem>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optString("vod_id").ifBlank { obj.optString("id") }.trim()
        val title = obj.optString("vod_name")
            .ifBlank { obj.optString("title") }
            .ifBlank { obj.optString("name") }
            .trim()
        if (id.isEmpty() || title.isEmpty()) continue
        val poster = cleanPosterUrl(
            obj.optString("vod_pic")
                .ifBlank { obj.optString("poster") }
                .ifBlank { obj.optString("pic") }
        )
        val remarks = obj.optString("vod_remarks").ifBlank { obj.optString("remarks") }.trim()
        val sourceKey = obj.optString("source_id").ifBlank { obj.optString("source_key") }.ifBlank { obj.optString("sourceKey") }.trim()
        val sourceName = obj.optString("source_name").ifBlank { obj.optString("sourceName") }.trim()
        items.add(
            SearchVodItem(
                id = id,
                title = title,
                poster = poster,
                remarks = remarks,
                sourceKey = sourceKey,
                sourceName = sourceName
            )
        )
    }
    return rankSearchItems(items, keyword)
}

private fun normalizeSearchToken(input: String): String = input.lowercase().replace(Regex("[\\s\\p{P}]+"), "")

private fun rankSearchItems(items: List<SearchVodItem>, keyword: String): List<SearchVodItem> {
    val normKeyword = normalizeSearchToken(keyword)
if (normKeyword.isEmpty() || items.isEmpty()) return items
val ranked = items.mapNotNull { item ->
val normTitle = normalizeSearchToken(item.title)
val score = when {
normTitle == normKeyword -> 100
normTitle.contains(normKeyword) -> 70
normTitle.isNotEmpty() && normKeyword.count { ch -> normTitle.contains(ch) } * 10 >= normKeyword.length * 6 -> 35
else -> 0
}
if (score >= 35) item to score else null
}.sortedByDescending { it.second }.map { it.first }
return if (ranked.isEmpty()) items.take(20) else ranked
}

private fun parseSearchDetail(raw: String, fallback: SearchVodItem): SearchVodDetail {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
        throw IllegalStateException("详情返回为空")
    }
    val rootObj = JSONObject(trimmed)
    val err = rootObj.optString("error").trim()
    if (err.isNotEmpty()) {
        throw IllegalStateException(err)
    }

    val obj = rootObj.optJSONObject("data")
        ?: rootObj.optJSONArray("list")?.optJSONObject(0)
        ?: rootObj

    val id = obj.optString("vod_id").ifBlank { obj.optString("id") }.ifBlank { fallback.id }
    val title = obj.optString("vod_name")
        .ifBlank { obj.optString("title") }
        .ifBlank { obj.optString("name") }
        .ifBlank { fallback.title }
    val sourceKey = obj.optString("source_key")
        .ifBlank { obj.optString("sourceKey") }
        .ifBlank { fallback.sourceKey }
    val sourceName = obj.optString("source_name")
        .ifBlank { obj.optString("sourceName") }
        .ifBlank { fallback.sourceName }

    val routes = mutableListOf<SearchVodRoute>()
    val routesArr = obj.optJSONArray("routes")
    val poster = obj.optString("vod_pic")
        .ifBlank { obj.optString("poster") }
        .ifBlank { obj.optString("pic") }
        .ifBlank { fallback.poster }
    val description = obj.optString("vod_content")
        .ifBlank { obj.optString("description") }
        .ifBlank { obj.optString("vod_blurb") }
    if (routesArr != null) {
        for (i in 0 until routesArr.length()) {
            val routeObj = routesArr.optJSONObject(i) ?: continue
            val routeName = routeObj.optString("name")
                .ifBlank { routeObj.optString("flag") }
                .ifBlank { "线路 ${i + 1}" }
            val epArr = routeObj.optJSONArray("episodes") ?: JSONArray()
            val eps = ArrayList<VodEpisode>(epArr.length())
            for (j in 0 until epArr.length()) {
                val epObj = epArr.optJSONObject(j) ?: continue
                val epName = epObj.optString("name")
                    .ifBlank { epObj.optString("title") }
                    .ifBlank { "第 ${j + 1} 集" }
                val epUrl = epObj.optString("url").trim()
                if (epUrl.isNotEmpty()) {
                    eps.add(VodEpisode(name = epName, url = epUrl))
                }
            }
            if (eps.isNotEmpty()) {
                routes.add(SearchVodRoute(name = routeName, episodes = eps))
            }
        }
    } else {
        val playFrom = obj.optString("vod_play_from").split("$$$")
        val playUrl = obj.optString("vod_play_url").split("$$$")
        for (i in playUrl.indices) {
            val routeName = playFrom.getOrNull(i)?.trim().orEmpty().ifBlank { "线路 ${i + 1}" }
            val eps = playUrl[i].split("#").mapIndexedNotNull { idx, entry ->
                val parts = entry.split("$", limit = 2)
                val epName = if (parts.size == 2) parts[0].trim().ifBlank { "第 ${idx + 1} 集" } else "第 ${idx + 1} 集"
                val epUrl = if (parts.size == 2) parts[1].trim() else parts[0].trim()
                if (epUrl.isNotEmpty()) VodEpisode(name = epName, url = epUrl) else null
            }
            if (eps.isNotEmpty()) {
                routes.add(SearchVodRoute(name = routeName, episodes = eps))
            }
        }
    }

    return SearchVodDetail(
        id = id,
        title = title,
        sourceKey = sourceKey,
        sourceName = sourceName,
        routes = routes,
        poster = poster,
        description = description
    )
}

private suspend fun reportSearchError(message: String) {
    runCatching {
        SolisNative.call(
            "push_log",
            JSONObject().apply {
                put("level", "error")
                put("scope", "android.search")
                put("message", message)
            }
        )
    }
}
