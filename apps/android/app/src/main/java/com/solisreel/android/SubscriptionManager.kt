package com.solisreel.android

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.request.ImageRequest
import com.solisreel.android.core.SolisNative
import com.solisreel.android.spider.AndroidSpiderBridge
import java.net.URI
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private const val DEFAULT_MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

private val solisCoilImageLoaderInstalled = java.util.concurrent.atomic.AtomicBoolean(false)

fun installSolisCoilImageLoader(context: Context) {
if (!solisCoilImageLoaderInstalled.compareAndSet(false, true)) return
val trustAllCerts = arrayOf<javax.net.ssl.TrustManager>(object : javax.net.ssl.X509TrustManager {
override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
})
val sslContext = javax.net.ssl.SSLContext.getInstance("TLS").apply {
init(null, trustAllCerts, java.security.SecureRandom())
}
val dispatcher = okhttp3.Dispatcher().apply {
maxRequests = 64
maxRequestsPerHost = 16
}
val okHttpClient = okhttp3.OkHttpClient.Builder()
.dispatcher(dispatcher)
.connectionPool(okhttp3.ConnectionPool(16, 5, java.util.concurrent.TimeUnit.MINUTES))
.sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as javax.net.ssl.X509TrustManager)
.hostnameVerifier { _, _ -> true }
.followRedirects(true)
.followSslRedirects(true)
.retryOnConnectionFailure(true)
.connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
.readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
.build()
val imageLoader = coil.ImageLoader.Builder(context.applicationContext)
.okHttpClient(okHttpClient)
.memoryCache {
coil.memory.MemoryCache.Builder(context.applicationContext)
.maxSizePercent(0.25)
.build()
}
.diskCache {
coil.disk.DiskCache.Builder()
.directory(java.io.File(context.applicationContext.cacheDir, "solis_poster_cache"))
.maxSizeBytes(100L * 1024L * 1024L)
.build()
}
.respectCacheHeaders(false)
.build()
coil.Coil.setImageLoader(imageLoader)
}

fun buildPosterRequest(context: Context, rawUrl: String): ImageRequest {
    val trimmed = rawUrl.trim()
    val parts = trimmed.split(Regex("@(?=(?:Referer|User-Agent|UserAgent|UA|Cookie|Headers|Origin)=)", RegexOption.IGNORE_CASE))
    var cleanUrl = parts.firstOrNull()?.trim().orEmpty()
    if (cleanUrl.startsWith("//")) cleanUrl = "https:$cleanUrl"
    cleanUrl = cleanUrl.replace(" ", "%20")
    val bridgePort = AndroidSpiderBridge.currentPort
    if (bridgePort > 0) {
        if (cleanUrl.startsWith("proxy://", ignoreCase = true)) {
            cleanUrl = "http://" + "127.0.0.1:$bridgePort/proxy?" + cleanUrl.substring("proxy://".length)
        } else if (cleanUrl.contains("127.0.0.1:9978/proxy", ignoreCase = true)) {
            cleanUrl = cleanUrl.replace("127.0.0.1:9978/proxy", "127.0.0.1:$bridgePort/proxy", ignoreCase = true)
        } else if (cleanUrl.contains("localhost:9978/proxy", ignoreCase = true)) {
            cleanUrl = cleanUrl.replace("localhost:9978/proxy", "127.0.0.1:$bridgePort/proxy", ignoreCase = true)
        }
    }

    var referer: String? = null
    var userAgent: String? = null
    val extraHeaders = linkedMapOf<String, String>()
    for (i in 1 until parts.size) {
        val segment = parts[i].trim()
        val eqIndex = segment.indexOf('=')
        if (eqIndex > 0) {
            val key = segment.substring(0, eqIndex).trim().lowercase()
            val value = segment.substring(eqIndex + 1).trim()
            if (value.isNotEmpty()) {
                when (key) {
                    "referer" -> referer = value
                    "user-agent", "useragent", "ua" -> userAgent = value
                    "cookie" -> extraHeaders["Cookie"] = value
                    "headers" -> {
                        runCatching {
                            val json = JSONObject(value)
                            val keys = json.keys()
                            while (keys.hasNext()) {
                                val hKey = keys.next().trim()
                                val hVal = json.optString(hKey, "").trim()
                                if (hKey.isNotEmpty() && hVal.isNotEmpty()) {
                                    when (hKey.lowercase()) {
                                        "referer" -> referer = hVal
                                        "user-agent", "useragent", "ua" -> userAgent = hVal
                                        "cookie" -> extraHeaders["Cookie"] = hVal
                                        else -> extraHeaders[hKey] = hVal
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        val rawKey = segment.substring(0, eqIndex).trim()
                        if (rawKey.isNotEmpty()) extraHeaders[rawKey] = value
                    }
                }
            }
        }
    }

    if (referer == null && cleanUrl.contains("doubanio.com", ignoreCase = true)) {
        referer = "https://movie.douban.com/"
    }
    if (referer == null) {
        referer = when {
            cleanUrl.contains("hdslb", ignoreCase = true) || cleanUrl.contains("bilibili", ignoreCase = true) -> "https://www.bilibili.com/"
            cleanUrl.contains("sinaimg", ignoreCase = true) -> "https://weibo.com/"
            cleanUrl.contains("qpic", ignoreCase = true) || cleanUrl.contains("gtimg", ignoreCase = true) -> "https://v.qq.com/"
            cleanUrl.contains("iqiyipic", ignoreCase = true) -> "https://www.iqiyi.com/"
            cleanUrl.contains("ykimg", ignoreCase = true) -> "https://www.youku.com/"
            cleanUrl.contains("mgtv", ignoreCase = true) -> "https://www.mgtv.com/"
            else -> null
        }
    }
    fun sanitizeHeaderValue(raw: String): String = raw.filter { ch -> ch in '\u0020'..'\u007E' }.trim()
    
    val builder = ImageRequest.Builder(context)
        .data(cleanUrl)
        .size(270, 380)
        .allowHardware(true)
        .allowRgb565(true)
        .crossfade(false)
        .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
        .diskCachePolicy(coil.request.CachePolicy.ENABLED)
    val safeUa = sanitizeHeaderValue(userAgent ?: DEFAULT_MOBILE_CHROME_UA).ifEmpty { DEFAULT_MOBILE_CHROME_UA }
    runCatching { builder.addHeader("User-Agent", safeUa) }
    if (extraHeaders.keys.none { it.equals("Accept", ignoreCase = true) }) {
        runCatching { builder.addHeader("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8") }
    }
    val safeReferer = referer?.let(::sanitizeHeaderValue)
    if (!safeReferer.isNullOrBlank()) { runCatching { builder.addHeader("Referer", safeReferer) } }
    extraHeaders.forEach { (k, v) ->
        val safeVal = sanitizeHeaderValue(v)
        if (k.isNotBlank() && safeVal.isNotEmpty()) {
            runCatching { builder.addHeader(k, safeVal) }
        }
    }

    return builder.build()
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LocalImportModeDialog(
    fileName: String,
    existingGroups: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val defaultGroupName = remember(fileName) {
        fileName.substringBeforeLast('.').trim().ifBlank { fileName.trim() }
    }
    var createNewMode by remember { mutableStateOf(true) }
    var newGroupName by remember(defaultGroupName) { mutableStateOf(defaultGroupName) }
    var selectedExistingGroup by remember(existingGroups) {
        mutableStateOf(existingGroups.firstOrNull().orEmpty())
    }
    val isPythonFile = remember(fileName) {
        fileName.trim().endsWith(".py", ignoreCase = true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入本地源") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "文件：$fileName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { createNewMode = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = createNewMode,
                        onClick = { createNewMode = true }
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("创建新订阅", style = MaterialTheme.typography.bodyMedium)
                }

                if (createNewMode) {
                    OutlinedTextField(
                        value = newGroupName,
                        onValueChange = { newGroupName = it },
                        label = { Text("订阅名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = existingGroups.isNotEmpty()) {
                            createNewMode = false
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = !createNewMode,
                        onClick = { if (existingGroups.isNotEmpty()) createNewMode = false },
                        enabled = existingGroups.isNotEmpty()
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (existingGroups.isNotEmpty()) "加入已有订阅" else "加入已有订阅（暂无现有分组）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (existingGroups.isNotEmpty()) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                if (!createNewMode && existingGroups.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        existingGroups.forEach { group ->
                            FilterChip(
                                selected = selectedExistingGroup == group,
                                onClick = { selectedExistingGroup = group },
                                label = { Text(group) }
                            )
                        }
                    }
                }

                if (isPythonFile) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "提示：该 .py 文件将加入订阅列表，Android 端目前原生运行 JAR 蜘蛛。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            val targetGroup = if (createNewMode) newGroupName.trim() else selectedExistingGroup.trim()
            TextButton(
                onClick = { onConfirm(targetGroup) },
                enabled = targetGroup.isNotEmpty()
            ) {
                Text("确认导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

enum class SourceFilterMode {
    ALL,
    VIDEO,
    MUSIC
}

fun isAudioMusicSource(
    name: String,
    groupName: String = "",
    key: String = "",
    type: String = ""
): Boolean {
    val t = type.trim().lowercase()
    val k = key.trim().lowercase()
    val g = groupName.trim().lowercase()
    // 严格隔离：只识别真正通过音乐入口导入的独立音源，或底层明确标记为 LX/audio/music 的源
    // 绝不把影视订阅里附带的「听书」「KTV | 音乐」「易听 | 音乐」等蜘蛛源混入音乐播放器
    if (t.contains("lx") || t == "music" || t == "audio" ||
        k.startsWith("lx_") || k.contains("_lx_") || k.contains("lx_music") || k.contains("solis_lx")
    ) return true
    val cleanG = g.replace(Regex("^\\[[^\\]]+\\]\\s*"), "").trim()
    if (cleanG == "音乐音源" || cleanG.startsWith("音乐·") || cleanG.startsWith("music·") || cleanG.contains("洛雪")) return true
    return false
}

private data class ManagedSourceItem(
    val id: String,
    val name: String,
    val groupName: String,
    val baseUrl: String,
    val enabled: Boolean,
    val sourceType: String = ""
)

private data class ManagedLiveItem(
    val id: String,
    val name: String,
    val url: String
)

private fun resolveSourceGroupName(groupName: String, baseUrl: String): String {
    val trimmedGroup = groupName.trim()
    if (trimmedGroup.isNotEmpty()) return trimmedGroup
    val host = runCatching {
        URI(baseUrl.trim()).host?.takeIf { it.isNotBlank() }
    }.getOrNull()
    return host ?: "默认分组"
}

private fun parseSourceItems(raw: Any?): List<ManagedSourceItem> {
    val arr = raw as? JSONArray ?: return emptyList()
    val result = ArrayList<ManagedSourceItem>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optString("id").ifBlank { obj.optString("source_id") }
        val name = obj.optString("name").ifBlank { id.ifBlank { "未命名线路" } }
        val baseUrl = obj.optString("base_url").ifBlank { obj.optString("url") }
        val rawGroup = obj.optString("group_name")
        val enabled = obj.optBoolean("enabled", true)
        result.add(
            ManagedSourceItem(
                id = id,
                name = name,
                groupName = resolveSourceGroupName(rawGroup, baseUrl),
                baseUrl = baseUrl,
                enabled = enabled,
                sourceType = obj.optString("source_type").ifBlank { obj.optString("type") }
            )
        )
    }
    return result
}

private fun parseLiveItems(raw: Any?): List<ManagedLiveItem> {
    val arr = raw as? JSONArray ?: return emptyList()
    val result = ArrayList<ManagedLiveItem>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optString("id").ifBlank { obj.optString("live_id") }
        val name = obj.optString("name").ifBlank { id.ifBlank { "未命名直播源" } }
        val url = obj.optString("url")
        result.add(ManagedLiveItem(id = id, name = name, url = url))
    }
    return result
}

@Composable
fun SubscriptionManagerSection(
    refreshKey: Int = 0,
    onSourcesChanged: () -> Unit,
    filterMode: SourceFilterMode = SourceFilterMode.ALL
) {
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf<List<ManagedSourceItem>>(emptyList()) }
    var lives by remember { mutableStateOf<List<ManagedLiveItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var expandedGroups by remember { mutableStateOf<Set<String>>(emptySet()) }
    var renameTargetGroup by remember { mutableStateOf<String?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var deleteGroupTarget by remember { mutableStateOf<String?>(null) }

    suspend fun reloadAll() {
        isLoading = true
        try {
            sources = parseSourceItems(SolisNative.call("list_sources"))
            lives = parseLiveItems(SolisNative.call("list_lives"))
        } finally {
            isLoading = false
        }
    }

    LaunchedEffect(refreshKey) {
        reloadAll()
    }

    val visibleSources = remember(sources, filterMode) {
        when (filterMode) {
            SourceFilterMode.ALL -> sources
            SourceFilterMode.VIDEO -> sources.filterNot { isAudioMusicSource(it.name, it.groupName, it.id, it.sourceType) }
            SourceFilterMode.MUSIC -> sources.filter { isAudioMusicSource(it.name, it.groupName, it.id, it.sourceType) }
        }
    }
    val groupedSources = remember(visibleSources) {
        visibleSources.groupBy { it.groupName }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        var healthChecking by remember { mutableStateOf(false) }
        var healthProgress by remember { mutableStateOf("") }
        var deadSourceKeys by remember { mutableStateOf<Set<String>>(emptySet()) }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = when (filterMode) {
                    SourceFilterMode.VIDEO -> "已导入视频源 (${groupedSources.size})"
                    SourceFilterMode.MUSIC -> "已导入音乐音源 (${groupedSources.size})"
                    SourceFilterMode.ALL -> "已导入订阅 (${groupedSources.size})"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (groupedSources.isNotEmpty()) {
                    val allExpanded = groupedSources.isNotEmpty() && expandedGroups.size >= groupedSources.size
                    TextButton(
                        onClick = {
                            expandedGroups = if (allExpanded) emptySet() else groupedSources.keys.toSet()
                        }
                    ) {
                        Text(if (allExpanded) "全部折叠" else "全部展开")
                    }
                    OutlinedButton(
                        enabled = !healthChecking,
                        onClick = {
                            scope.launch {
                                healthChecking = true
                                deadSourceKeys = emptySet()
                                val targets = visibleSources.filter { it.enabled }.take(24)
                                var alive = 0
                                val dead = mutableSetOf<String>()
                                targets.forEachIndexed { idx, item ->
                                    healthProgress = "测活中 ${idx + 1}/${targets.size}：${item.name}"
                                    val ok = runCatching {
                                        kotlinx.coroutines.withTimeout(4500L) {
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                val res = SolisNative.call("cms_home", JSONObject().apply {
                                                    put("source_id", item.id)
                                                    put("sourceKey", item.id)
                                                })
                                                val raw = res?.toString().orEmpty()
                                                raw.contains("list") || raw.contains("class") || raw.length > 60
                                            }
                                        }
                                    }.getOrDefault(false)
                                    if (ok) alive++ else dead.add(item.id)
                                }
                                deadSourceKeys = dead
                                healthProgress = "测活完成：可用 $alive / 异常 ${dead.size}"
                                healthChecking = false
                            }
                        }
                    ) {
                        Text(if (healthChecking) "测活中..." else "一键测活")
                    }
                }
                if (isLoading || healthChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
        }
        if (healthProgress.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = healthProgress,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (!healthChecking && deadSourceKeys.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                deadSourceKeys.forEach { k ->
                                    runCatching {
                                        SolisNative.call("set_source_enabled", JSONObject().apply {
                                            put("id", k)
                                            put("enabled", false)
                                        })
                                    }
                                }
                                deadSourceKeys = emptySet()
                                healthProgress = "已自动禁用全部异常失效源"
                                reloadAll()
                                onSourcesChanged()
                            }
                        }
                    ) {
                        Text("禁用失效源 (${deadSourceKeys.size})", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        if (groupedSources.isEmpty() && !isLoading) {
            Text(
                text = if (filterMode == SourceFilterMode.MUSIC) "暂无已导入的音乐音源，请在上方导入洛雪音源 .js 或音乐链接" else "暂无已导入的视频源订阅",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            groupedSources.forEach { (groupName, groupItems) ->
                val isExpanded = expandedGroups.contains(groupName)
                val enabledCount = groupItems.count { it.enabled }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        expandedGroups = if (isExpanded) {
                                            expandedGroups - groupName
                                        } else {
                                            expandedGroups + groupName
                                        }
                                    }
                            ) {
                                Text(
                                    text = groupName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "共 ${groupItems.size} 条线路 · 已启用 $enabledCount 条",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            IconButton(
                                onClick = {
                                    renameTargetGroup = groupName
                                    renameInput = groupName
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "重命名订阅分组"
                                )
                            }

                            IconButton(
                                onClick = { deleteGroupTarget = groupName }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "删除整组",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }

                            IconButton(
                                onClick = {
                                    expandedGroups = if (isExpanded) {
                                        expandedGroups - groupName
                                    } else {
                                        expandedGroups + groupName
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (isExpanded) {
                                        Icons.Default.ExpandLess
                                    } else {
                                        Icons.Default.ExpandMore
                                    },
                                    contentDescription = if (isExpanded) "收起" else "展开"
                                )
                            }
                        }

                        AnimatedVisibility(visible = isExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                HorizontalDivider()
                                groupItems.forEach { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (item.baseUrl.isNotBlank()) {
                                                Text(
                                                    text = item.baseUrl,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        Switch(
                                            checked = item.enabled,
                                            onCheckedChange = { checked ->
                                                scope.launch {
                                                    SolisNative.call(
                                                        "set_source_enabled",
                                                        JSONObject()
                                                            .put("id", item.id)
                                                            .put("enabled", checked)
                                                    )
                                                    reloadAll()
                                                    onSourcesChanged()
                                                }
                                            }
                                        )

                                        Spacer(modifier = Modifier.width(4.dp))

                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    SolisNative.call(
                                                        "remove_source",
                                                        JSONObject().put("id", item.id)
                                                    )
                                                    reloadAll()
                                                    onSourcesChanged()
                                                }
                                            },
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error
                                            )
                                        ) {
                                            Text("删除")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (filterMode != SourceFilterMode.MUSIC) {
        Spacer(modifier = Modifier.height(4.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "已导入直播源 (${lives.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )

        if (lives.isEmpty() && !isLoading) {
            Text(
                text = "暂无已导入的直播源",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lives.forEach { live ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = live.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (live.url.isNotBlank()) {
                                    Text(
                                        text = live.url,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            TextButton(
                                onClick = {
                                    scope.launch {
                                        SolisNative.call(
                                            "remove_live",
                                            JSONObject().put("id", live.id)
                                        )
                                        reloadAll()
                                        onSourcesChanged()
                                    }
                                },
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Text("删除")
                            }
                        }
                    }
                }
            }
        }
        }
    }

    renameTargetGroup?.let { oldGroup ->
        AlertDialog(
            onDismissRequest = { renameTargetGroup = null },
            title = { Text("重命名订阅分组") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("新分组名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                val trimmed = renameInput.trim()
                TextButton(
                    onClick = {
                        renameTargetGroup = null
                        scope.launch {
                            SolisNative.call(
                                "rename_source_group",
                                JSONObject()
                                    .put("old_name", oldGroup)
                                    .put("new_name", trimmed)
                            )
                            if (expandedGroups.contains(oldGroup)) {
                                expandedGroups = (expandedGroups - oldGroup) + trimmed
                            }
                            reloadAll()
                            onSourcesChanged()
                        }
                    },
                    enabled = trimmed.isNotEmpty() && trimmed != oldGroup
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetGroup = null }) {
                    Text("取消")
                }
            }
        )
    }

    deleteGroupTarget?.let { groupToDelete ->
        AlertDialog(
            onDismissRequest = { deleteGroupTarget = null },
            title = { Text("删除整组") },
            text = { Text("确定要删除订阅分组「$groupToDelete」及其包含的所有线路吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteGroupTarget = null
                        scope.launch {
                            SolisNative.call(
                                "remove_source_group",
                                JSONObject().put("group_name", groupToDelete)
                            )
                            expandedGroups = expandedGroups - groupToDelete
                            reloadAll()
                            onSourcesChanged()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteGroupTarget = null }) {
                    Text("取消")
                }
            }
        )
    }
}
