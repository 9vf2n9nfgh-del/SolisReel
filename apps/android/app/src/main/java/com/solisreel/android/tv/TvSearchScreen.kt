package com.solisreel.android.tv

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import java.util.Locale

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
    var isVoiceListening by remember { mutableStateOf(false) }
    var voiceHint by remember { mutableStateOf("") }
    var inlineRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    val firstKeyFocusRequester = remember { FocusRequester() }

    fun cleanVoiceKeyword(raw: String): String {
        return raw.trim().trimEnd('。', '！', '？', '，', '.', '!', '?', ',', ' ')
    }

    fun stopInlineVoice() {
        runCatching { inlineRecognizer?.stopListening() }
        runCatching { inlineRecognizer?.cancel() }
        runCatching { inlineRecognizer?.destroy() }
        inlineRecognizer = null
        isVoiceListening = false
        voiceHint = ""
    }

    fun buildSpeechIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.CHINA.toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_PROMPT, "请说出想看的片名、演员或关键词")
    }

    fun startInlineSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Toast.makeText(context, "当前设备未检测到系统语音识别服务，请使用遥控器语音键或安装讯飞/Google语音服务", Toast.LENGTH_LONG).show()
            return
        }
        stopInlineVoice()
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        if (sr == null) {
            Toast.makeText(context, "语音识别初始化失败", Toast.LENGTH_SHORT).show()
            return
        }
        inlineRecognizer = sr
        isVoiceListening = true
        voiceHint = "正在聆听，请对着遥控器说话..."
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                voiceHint = "正在聆听，请说话..."
            }
            override fun onBeginningOfSpeech() {
                voiceHint = "识别中..."
            }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                voiceHint = "正在解析语音..."
            }
            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "麦克风录音失败"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少麦克风权限"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "语音识别网络超时"
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "未识别到语音，请重试"
                    else -> "语音识别失败($error)"
                }
                stopInlineVoice()
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
            override fun onResults(resultsBundle: Bundle?) {
                val spoken = resultsBundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.let { cleanVoiceKeyword(it) }.orEmpty()
                stopInlineVoice()
                if (spoken.isNotBlank()) {
                    onQueryChange(spoken)
                    onRunSearch(spoken)
                } else {
                    Toast.makeText(context, "未识别到有效片名，请重试", Toast.LENGTH_SHORT).show()
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.let { cleanVoiceKeyword(it) }.orEmpty()
                if (partial.isNotBlank()) {
                    voiceHint = partial
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        runCatching {
            sr.startListening(buildSpeechIntent())
        }.onFailure {
            stopInlineVoice()
            Toast.makeText(context, "启动语音识别失败：${it.message ?: it.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
        }
    }

    val recordAudioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startInlineSpeechRecognizer()
        } else {
            Toast.makeText(context, "需要麦克风权限才能使用语音搜片", Toast.LENGTH_SHORT).show()
        }
    }

    val voiceActivityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.let { cleanVoiceKeyword(it) }.orEmpty()
            if (spoken.isNotBlank()) {
                onQueryChange(spoken)
                onRunSearch(spoken)
            }
        }
    }

    fun triggerVoiceSearch() {
        if (isVoiceListening) {
            stopInlineVoice()
            return
        }
        val intent = buildSpeechIntent()
        val hasVoiceActivity = runCatching { intent.resolveActivity(context.packageManager) != null }.getOrDefault(false)
        if (hasVoiceActivity) {
            runCatching {
                voiceActivityLauncher.launch(intent)
            }.onFailure {
                // 系统语音弹窗启动失败时自动回退到内置 SpeechRecognizer
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startInlineSpeechRecognizer()
                } else {
                    recordAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            return
        }
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startInlineSpeechRecognizer()
            } else {
                recordAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        } else {
            Toast.makeText(context, "当前电视/盒子未安装系统语音输入服务，请使用遥控器语音键或安装讯飞/Google语音输入法", Toast.LENGTH_LONG).show()
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopInlineVoice() }
    }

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
            .onKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && (ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_SEARCH || ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_VOICE_ASSIST)) {
                    triggerVoiceSearch()
                    true
                } else {
                    false
                }
            }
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
                // 输入回显框 + TV 语音搜片按钮
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF132433),
                        border = BorderStroke(
                            1.5.dp,
                            if (isVoiceListening) Color(0xFFF87171) else Color(0xFF34D399).copy(alpha = 0.6f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isVoiceListening) Icons.Default.Mic else Icons.Default.Search,
                                contentDescription = null,
                                tint = if (isVoiceListening) Color(0xFFF87171) else Color(0xFF34D399),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            val displayInput = when {
                                isVoiceListening -> voiceHint.ifBlank { "正在聆听，请说话..." }
                                query.isNotBlank() -> query
                                else -> "输首字母(如MSJ)或语音搜片"
                            }
                            Text(
                                text = displayInput,
                                color = when {
                                    isVoiceListening -> Color(0xFFFCA5A5)
                                    query.isBlank() -> Color(0xFF8CA6B8)
                                    else -> Color.White
                                },
                                fontSize = if (!isVoiceListening && query.isNotBlank()) 18.sp else 13.sp,
                                fontWeight = if (!isVoiceListening && query.isNotBlank()) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    var voiceBtnFocused by remember { mutableStateOf(false) }
                    Surface(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .onFocusChanged { voiceBtnFocused = it.isFocused || it.hasFocus }
                            .focusable()
                            .clickable { triggerVoiceSearch() },
                        shape = RoundedCornerShape(10.dp),
                        color = when {
                            voiceBtnFocused -> Color(0xFF34D399)
                            isVoiceListening -> Color(0xFFDC2626)
                            else -> Color(0xFF1A3145)
                        },
                        border = BorderStroke(
                            if (voiceBtnFocused) 2.5.dp else 1.dp,
                            if (voiceBtnFocused) Color.White else if (isVoiceListening) Color(0xFFFCA5A5) else Color(0xFF34D399).copy(alpha = 0.55f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (isVoiceListening) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = if (isVoiceListening) "停止语音" else "语音输入",
                                tint = if (voiceBtnFocused) Color(0xFF042219) else Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (isVoiceListening) "停止" else "语音",
                                color = if (voiceBtnFocused) Color(0xFF042219) else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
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
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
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
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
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
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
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
