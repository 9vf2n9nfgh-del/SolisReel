@file:kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.solisreel.android
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.BorderStroke
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.saveable.rememberSaveable
import android.media.AudioManager
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Switch
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.media3.common.Player
import android.content.Intent
import android.net.Uri
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import kotlin.math.abs
import androidx.media3.common.VideoSize; import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import android.app.Activity
import android.content.Context
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.content.pm.ActivityInfo
import android.media.audiofx.LoudnessEnhancer
import android.os.Bundle
import android.provider.OpenableColumns
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height; import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.solisreel.android.tv.TvMode
import com.solisreel.android.tv.TvQrPushDialog
import com.solisreel.android.tv.TvSideRail
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.solisreel.android.core.SolisNative
import com.solisreel.android.spider.AndroidSpiderBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Request
import androidx.compose.foundation.lazy.rememberLazyListState
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private const val CMS_CACHE_TTL_MS = 600_000L
private val cmsResponseCache = ConcurrentHashMap<String, Pair<Long, String>>()
private val vodDetailCache = ConcurrentHashMap<String, Pair<Long, VodDetail>>(); @Volatile private var hasWarmedUpTopSpiders = false; private val sourceTypeByKey = ConcurrentHashMap<String, String>(); private val playResolveCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>(); private val inFlightPlayResolves = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<Any?>>(); private suspend fun resolvePlaySingleFlight(sourceKey: String, vodId: String, flag: String, url: String, forceRefresh: Boolean = false): Any? { val cacheKey = "$sourceKey|$flag|$url"; if (forceRefresh) playResolveCache.remove(cacheKey); val cached = playResolveCache[cacheKey]; if (cached != null && System.currentTimeMillis() - cached.first < 120_000L) { val raw = cached.second; return if (raw.trimStart().startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() ?: raw else raw }; val existing = inFlightPlayResolves[cacheKey]; if (existing != null) return runCatching { existing.await() }.getOrNull(); val deferred = kotlinx.coroutines.CompletableDeferred<Any?>(); val race = inFlightPlayResolves.putIfAbsent(cacheKey, deferred); if (race != null) return runCatching { race.await() }.getOrNull(); return try { val fetched = SolisNative.call("resolve_play", JSONObject().apply { put("sourceKey", sourceKey); put("vodId", vodId); put("flag", flag); put("url", url) }); val resolvedStr = when (fetched) { is JSONObject -> if (fetched.optString("url").isNotBlank()) fetched.toString() else ""; is String -> fetched; else -> "" }; if (resolvedStr.isNotBlank() && !resolvedStr.contains("127.0.0.1") && !resolvedStr.contains("localhost") && !resolvedStr.contains("proxy://", ignoreCase = true)) { if (playResolveCache.size >= 30) playResolveCache.keys.firstOrNull()?.let { playResolveCache.remove(it) }; playResolveCache[cacheKey] = System.currentTimeMillis() to resolvedStr }; deferred.complete(fetched); fetched } catch (t: Throwable) { deferred.complete(null); throw t } finally { inFlightPlayResolves.remove(cacheKey, deferred) } }
private fun getCachedVodDetail(key: String): VodDetail? { val e = vodDetailCache[key] ?: return null; if (System.currentTimeMillis() - e.first > CMS_CACHE_TTL_MS) { vodDetailCache.remove(key); return null }; return e.second.takeIf { it.routes.isNotEmpty() } }
private fun putCachedVodDetail(key: String, detail: VodDetail) { if (detail.routes.isEmpty()) return; if (vodDetailCache.size >= 80) { val now = System.currentTimeMillis(); vodDetailCache.entries.removeIf { now - it.value.first > CMS_CACHE_TTL_MS }; if (vodDetailCache.size >= 80) vodDetailCache.clear() }; vodDetailCache[key] = System.currentTimeMillis() to detail }
private object HomeSessionCache {
    var sourceKey: String = ""; var classes: List<VodClass> = emptyList(); var recommendedItems: List<VodItem> = emptyList(); var currentItems: List<VodItem> = emptyList(); var selectedTypeId: String? = null
}

private fun getCachedCmsJson(cacheKey: String): String? {
    val entry = cmsResponseCache[cacheKey] ?: return null
    if (System.currentTimeMillis() - entry.first > CMS_CACHE_TTL_MS) {
        cmsResponseCache.remove(cacheKey)
        return null
    }
    return entry.second
}

private fun putCachedCmsJson(cacheKey: String, json: String): String {
    if (json.isBlank()) return json
    val ok = runCatching {
        val obj = JSONObject(json)
        obj.optBoolean("ok", true) && !obj.has("error")
    }.getOrDefault(true)
    if (ok) {
        cmsResponseCache[cacheKey] = System.currentTimeMillis() to json
    }
    return json
}

private fun invalidateCmsCacheForSource(sourceId: String) {
    if (sourceId.isBlank()) return
    val prefixHome = "home|$sourceId"
    val prefixCat = "cat|$sourceId|"
    val prefixDetail = "detail|$sourceId|"
    val it = cmsResponseCache.keys.iterator()
    while (it.hasNext()) {
        val k = it.next()
        if (k == prefixHome || k.startsWith(prefixCat) || k.startsWith(prefixDetail)) {
            it.remove()
        }
    }
}

data class VodSource(
    val key: String,
    val name: String,
    val type: String = "",
    val group: String = "默认"
)

data class VodItem(
    val id: String,
    val title: String,
    val poster: String,
    val remarks: String,
    val sourceKey: String,
    val sourceName: String,
    val vodTag: String = ""
)

private data class HomeFolderSnapshot(
    val sourceKey: String,
    val typeId: String?,
    val title: String,
    val items: List<VodItem>,
    val currentPage: Int,
    val hasMore: Boolean
)

data class VodEpisode(
    val name: String,
    val url: String
)

data class VodRoute(
    val name: String,
    val episodes: List<VodEpisode>
)

data class VodDetail(
    val id: String,
    val title: String,
    val poster: String,
    val description: String,
    val sourceKey: String,
    val routes: List<VodRoute>
)

data class LiveSource(
    val key: String,
    val name: String,
    val url: String
)

data class LiveChannel(
    val name: String,
    val url: String,
    val group: String = "",
    val logo: String = "",
    val ua: String = ""
)

data class LivePlaybackCandidate(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val forcedMimeType: String? = null
)

data class LiveProbeResult(
    val ok: Boolean,
    val candidate: LivePlaybackCandidate,
    val httpCode: Int = 0,
    val networkError: Boolean = false
)

data class LibraryEntry(
    val id: String,
    val title: String,
    val poster: String,
    val sourceKey: String,
    val episodeName: String = "",
    val playUrl: String = "",
    val positionMs: Long = 0L
)

data class PlayerSession(
    val title: String,
    val isLive: Boolean,
    val sourceKey: String = "",
    val vodId: String = "",
    val routeName: String = "",
    val episodes: List<VodEpisode> = emptyList(),
    val currentIndex: Int = 0,
    val directUrl: String = "",
    val headers: Map<String, String> = emptyMap(),
    val poster: String = "",
    val liveCandidates: List<LiveChannel> = emptyList(),
    val liveDefaultUa: String = "",
    val routes: List<VodRoute> = emptyList()
)
private var solisSafeBootMode: Boolean = false

class MainActivity : AppCompatActivity() {
    companion object {
        @Volatile var configActionGuardUntilMs: Long = 0L
    }
    private var spiderBridge: AndroidSpiderBridge? = null

    override fun finish() {
        if (System.currentTimeMillis() < configActionGuardUntilMs) return
        super.finish()
    }
    override fun moveTaskToBack(nonRoot: Boolean): Boolean {
        if (System.currentTimeMillis() < configActionGuardUntilMs) return false
        return super.moveTaskToBack(nonRoot)
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (System.currentTimeMillis() < configActionGuardUntilMs) return
        super.onBackPressed()
    }
    private fun hasAllFilesAccess(): Boolean {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            android.os.Environment.isExternalStorageManager()
        } else {
            androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestAllFilesAccessIfNeeded(force: Boolean = false) {
        if (hasAllFilesAccess()) return
        // TV 版首次启动不自动跳转系统“所有文件访问权限”设置页（部分电视/精简盒子无此页或遥控器难以操作），仅手动触发(force=true)时申请
        if (!force && TvMode.isTv(this)) return
        val prefs = getSharedPreferences("solis_mobile_prefs", Context.MODE_PRIVATE)
        if (!force && prefs.getBoolean("asked_all_files_v1", false)) return
        prefs.edit().putBoolean("asked_all_files_v1", true).apply()
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            runCatching {
                Toast.makeText(
                    this,
                    "请开启「所有文件访问权限」，以自动同步网盘 Cookie 至潇洒/Easy/肥猫等全部源",
                    Toast.LENGTH_LONG
                ).show()
                val intent = android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    android.net.Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }.onFailure {
                runCatching {
                    startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }
        } else {
            runCatching {
                requestPermissions(
                    arrayOf(
                        android.Manifest.permission.READ_EXTERNAL_STORAGE,
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                    ),
                    10086
                )
            }
        }
    }

    private fun syncSavedDriveCookiesToExternalStorage() {
        if (!hasAllFilesAccess()) return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                val res = SolisNative.call("get_settings") as? JSONObject ?: return@runCatching
                val map = linkedMapOf<String, String>()
                val dc = res.optJSONObject("drive_cookies")
                if (dc != null) {
                    val keys = dc.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = dc.optString(k, "").trim()
                        if (v.isNotEmpty()) map[k] = v
                    }
                }
                val q = res.optString("quark_cookie", "").trim()
                if (q.isNotEmpty() && !map.containsKey("quark")) map["quark"] = q
                if (map.isNotEmpty()) {
                    AndroidSpiderBridge.writeDriveCookiesToDisk(applicationContext, map)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AndroidSpiderBridge.updateCurrentActivity(this)
        syncSavedDriveCookiesToExternalStorage()
    }

    private fun applyTvImmersiveFullscreen() {
        if (!TvMode.isTv(this)) return
        runCatching {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            @Suppress("DEPRECATION")
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyTvImmersiveFullscreen()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); val prefs = getSharedPreferences("solis_boot_guard", MODE_PRIVATE); if (prefs.getBoolean("booting", false)) { solisSafeBootMode = true }; prefs.edit().putBoolean("booting", true).commit(); window.decorView.postDelayed({ prefs.edit().putBoolean("booting", false).apply() }, 4000L)
        applyTvImmersiveFullscreen()
        installSolisCoilImageLoader(this)
        AndroidSpiderBridge.updateCurrentActivity(this)
        requestAllFilesAccessIfNeeded(force = false)
        val defaultCrashHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val timeStr = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
                val trace = android.util.Log.getStackTraceString(throwable)
                File(filesDir, "last_crash.log").writeText("Time: $timeStr\nThread: ${thread.name}\n$trace")
            } catch (_: Throwable) {
            } // guard
            val traceStr = android.util.Log.getStackTraceString(throwable)
            if (thread != android.os.Looper.getMainLooper().thread && (traceStr.contains("com.github.catvod") || throwable is UnsatisfiedLinkError || throwable is LinkageError || thread.name.startsWith("pool-"))) {
                return@setDefaultUncaughtExceptionHandler
            }
            defaultCrashHandler?.uncaughtException(thread, throwable)
        }

        setContent {
            var initialized by remember { mutableStateOf(false) }
            var initError by remember { mutableStateOf<String?>(null) }
val mobilePrefs = remember { getSharedPreferences("solis_mobile_prefs", Context.MODE_PRIVATE) }
var themeName by remember { mutableStateOf(mobilePrefs.getString("theme_name", "dark") ?: "dark") }
var fontScale by remember { mutableFloatStateOf(mobilePrefs.getFloat("font_scale", 1.0f).coerceIn(0.85f, 1.4f)) }
val defaultCols = if (TvMode.isCarFlavor) 5 else 3
            var posterColumns by remember { mutableIntStateOf(mobilePrefs.getInt("poster_columns", defaultCols).coerceIn(2, 6)) }
            var showSafeRecovery by remember { mutableStateOf(solisSafeBootMode) }; LaunchedEffect(showSafeRecovery) { if (showSafeRecovery || initialized) return@LaunchedEffect
                try {
                    val storePath = File(filesDir, "solis_store.json").absolutePath
                    SolisNative.initCore(storePath)

                    val bridge = AndroidSpiderBridge(applicationContext)
                    spiderBridge = bridge
                    val bridgeUrl = bridge.start()
                    SolisNative.call(
                        "register_bridge",
                        JSONObject().apply {
                            put("runtime", "jvm")
                            put("url", bridgeUrl)
                        }
                    )
                        runCatching { if (!com.chaquo.python.Python.isStarted()) com.chaquo.python.Python.start(com.chaquo.python.android.AndroidPlatform(applicationContext)) }
                        SolisNative.call("register_bridge", JSONObject().apply { put("runtime", "python"); put("url", bridgeUrl) })
                        SolisNative.call("register_bridge", JSONObject().apply { put("runtime", "js"); put("url", bridgeUrl) })
                        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                            runCatching {
                                val catpawUrl = com.solisreel.android.spider.AndroidCatPawBridge(applicationContext).start()
                                if (!catpawUrl.isNullOrBlank()) {
                                    SolisNative.call("register_bridge", JSONObject().apply {
                                        put("runtime", "catpaw")
                                        put("url", catpawUrl)
                                    })
                                }
                            }
                        }
                    val settingsObj = runCatching {
                        SolisNative.call("get_settings") as? JSONObject
                    }.getOrNull()
                    if (settingsObj != null) {
                        if (!mobilePrefs.contains("theme_name")) themeName = settingsObj.optString("theme", "dark").ifBlank { "dark" }
                        if (!mobilePrefs.contains("font_scale")) fontScale = settingsObj.optDouble("fontScale", 1.0).toFloat().coerceIn(0.85f, 1.4f)
                        if (!mobilePrefs.contains("poster_columns") && !TvMode.isCarFlavor && !TvMode.isTvFlavor) posterColumns = settingsObj.optInt("posterColumns", defaultCols).coerceIn(2, 6)
                    }
                    initialized = true
                } catch (e: Throwable) {
                    initError = e.message ?: "Core initialization failed"
                }
            }

            SolisTheme(themeName = themeName, fontScale = fontScale) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    when {
                        showSafeRecovery -> { val crashFile = remember { File(filesDir, "last_crash.log") }; val crashPreview = remember { runCatching { if (crashFile.exists()) crashFile.readLines().take(20).joinToString(10.toChar().toString()).ifBlank { "（崩溃日志文件为空）" } else "（未找到 last_crash.log 崩溃日志）" }.getOrElse { "（读取崩溃日志失败：${it.message}）" } }; val scrollState = rememberScrollState(); Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(text = "检测到上次启动闪退，已进入安全模式", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.error); Text(text = "已暂停核心初始化与爬虫加载。您可以先清理异常订阅或直接跳过首页加载排查。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Surface(modifier = Modifier.fillMaxWidth().weight(1f), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) { Text(text = crashPreview, modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(12.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant) }; Button(onClick = { runCatching { val realStore = File(filesDir, "solis_store.json"); if (realStore.exists()) { realStore.copyTo(File(filesDir, "solis_store.json.bak"), overwrite = true); runCatching { val obj = JSONObject(realStore.readText()); obj.put("sources", JSONArray()); realStore.writeText(obj.toString()) }.onFailure { realStore.delete() } }; File(codeCacheDir, "spider_jars").deleteRecursively(); PlayerPrefs.setLastSourceKey(applicationContext, ""); HomeSessionCache.sourceKey = ""; val bootPrefs = getSharedPreferences("solis_boot_guard", MODE_PRIVATE); bootPrefs.edit().putBoolean("booting", false).commit() }; solisSafeBootMode = false; showSafeRecovery = false }, modifier = Modifier.fillMaxWidth()) { Text("清理刚导入的异常订阅并进入") }; OutlinedButton(onClick = { solisSafeBootMode = true; runCatching { PlayerPrefs.setLastSourceKey(applicationContext, ""); val bootPrefs = getSharedPreferences("solis_boot_guard", MODE_PRIVATE); bootPrefs.edit().putBoolean("booting", false).commit() }; showSafeRecovery = false }, modifier = Modifier.fillMaxWidth()) { Text("跳过首页加载直接进入") }; OutlinedButton(onClick = { val fullLog = runCatching { if (crashFile.exists()) crashFile.readText() else "" }.getOrDefault("").ifBlank { crashPreview }; val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager; cm?.setPrimaryClip(android.content.ClipData.newPlainText("last_crash_log", fullLog)); Toast.makeText(this@MainActivity, "已复制崩溃日志", Toast.LENGTH_SHORT).show() }, modifier = Modifier.fillMaxWidth()) { Text("复制崩溃日志") } } } initError != null -> {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "初始化失败: $initError",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        !initialized -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text("正在初始化 SolisReel 内核...")
                                }
                            }
                        }

                        else -> {
                            SolisMainApp(
                                themeName = themeName,
                                fontScale = fontScale,
                                posterColumns = posterColumns,
onThemeChange = { themeName = it; getSharedPreferences("solis_mobile_prefs", Context.MODE_PRIVATE).edit().putString("theme_name", it).apply() },
onFontScaleChange = { val v = it.coerceIn(0.85f, 1.4f); fontScale = v; getSharedPreferences("solis_mobile_prefs", Context.MODE_PRIVATE).edit().putFloat("font_scale", v).apply() },
onPosterColumnsChange = { val v = it.coerceIn(2, 6); posterColumns = v; getSharedPreferences("solis_mobile_prefs", Context.MODE_PRIVATE).edit().putInt("poster_columns", v).apply() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        runCatching { spiderBridge?.stop() }
        super.onDestroy()
    }
}

@Composable
fun SolisTheme(
    themeName: String,
    fontScale: Float,
    content: @Composable () -> Unit
) {
    val activeTheme = remember(themeName) { resolveSolisTheme(themeName) }

    val currentDensity = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(
            density = currentDensity.density,
            fontScale = fontScale.coerceIn(0.85f, 1.4f)
        )
    ) {
        MaterialTheme(
            colorScheme = activeTheme.scheme,
            content = content
        )
    }
}

@Composable
@kotlin.OptIn(ExperimentalMaterial3Api::class)
fun SolisMainApp(
    themeName: String,
    fontScale: Float,
    posterColumns: Int,
    onThemeChange: (String) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onPosterColumnsChange: (Int) -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
       var showHomeSearchOverlay by remember { mutableStateOf(false) }
    var pendingSearchQuery by remember { mutableStateOf<String?>(null) }
    var activeDetail by remember { mutableStateOf<VodDetail?>(null) }; var activeDetailLoadingRoutes by remember { mutableStateOf(false) }
    var activePlayer by remember { mutableStateOf<PlayerSession?>(null) }
    var showMusicPlayer by remember { mutableStateOf(false) }
    var showMusicHub by remember { mutableStateOf(false) }
    var forceVideoForNextSession by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val musicAutoVideoState by MusicPlaybackManager.state.collectAsState()
    LaunchedEffect(musicAutoVideoState.autoSwitchToVideoSession) {
        val videoSess = musicAutoVideoState.autoSwitchToVideoSession
        if (videoSess != null) {
            MusicPlaybackManager.clearAutoSwitchToVideo()
            showMusicPlayer = false
            forceVideoForNextSession = true
            activePlayer = videoSess
        }
    }
    LaunchedEffect(activePlayer) {
        val sess = activePlayer
        if (sess != null) {
            if (!forceVideoForNextSession && isMusicSession(sess)) {
                MusicPlaybackManager.startSession(context, sess, forceAudio = false)
                activePlayer = null
                showMusicPlayer = true
            } else {
                if (MusicPlaybackManager.state.value.isPlaying) {
                    MusicPlaybackManager.togglePlayPause()
                }
            }
        } else {
            forceVideoForNextSession = false
        }
    }
    val activeTheme = remember(themeName) { resolveSolisTheme(themeName) }
    var customBgPath by remember { mutableStateOf(SolisBgPrefs.getCustomBgPath(context)) }
    var bgScrimAlpha by remember { mutableStateOf(SolisBgPrefs.getBgScrimAlpha(context)) }
    val scope = rememberCoroutineScope()
    var showQuickSubDialog by remember { mutableStateOf(false) }
    var quickSubName by remember { mutableStateOf("") }
    var quickSubUrl by remember { mutableStateOf("") }
    var importingQuickSub by remember { mutableStateOf(false) }
    var showMusicImportDialog by remember { mutableStateOf(false) }
    var musicImportName by remember { mutableStateOf("") }
    var musicImportUrl by remember { mutableStateOf("") }
    var importingMusicSub by remember { mutableStateOf(false) }
    var homeRefreshTick by remember { mutableIntStateOf(0) }
    var musicRefreshTick by remember { mutableIntStateOf(0) }
    val musicLocalPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                importingMusicSub = true
                runCatching {
                    var displayName = "music_${System.currentTimeMillis()}.js"
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                val n = cursor.getString(idx)
                                if (!n.isNullOrBlank()) displayName = n
                            }
                        }
                    }
                    val resolvedPath = resolveLocalImportPath(context, uri, displayName)
                    val groupLabel = musicImportName.trim().let {
                        if (it.isBlank()) "音乐音源" else if (isAudioMusicSource(it)) it else "音乐·$it"
                    }
                    val res = withContext(Dispatchers.IO) {
                        SolisNative.call("import_subscription", JSONObject().apply {
                            put("url", resolvedPath)
                            put("name", groupLabel)
                        }) as? JSONObject
                    }
                    val cnt = res?.optInt("source_count", res.optInt("sources_added", 0)) ?: 0
                    Toast.makeText(context, "音源导入成功：共 $cnt 条（归入 $groupLabel）", Toast.LENGTH_LONG).show()
                    musicImportName = ""
                    musicImportUrl = ""
                    showMusicImportDialog = false
                    musicRefreshTick++
                    homeRefreshTick++
                }.onFailure {
                    Toast.makeText(context, "本地音源导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
                }
                importingMusicSub = false
            }
        }
    }
    var quickPendingLocal by remember { mutableStateOf<Pair<String, String>?>(null) }
    var quickExistingGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(homeRefreshTick) { quickExistingGroups = loadVodSources().map { it.group }.distinct() }
    val quickLocalPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    var displayName = "source_${System.currentTimeMillis()}.json"
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                val name = cursor.getString(idx)
                                if (!name.isNullOrBlank()) displayName = name
                            }
                        }
                    }
                val resolvedPath = resolveLocalImportPath(context, uri, displayName)
quickPendingLocal = Pair(displayName, resolvedPath)
                }.onFailure {
                    Toast.makeText(context, "本地导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    var tvLastBackPressMs by remember { mutableStateOf(0L) }
    val tvHasFullOverlay = activeDetail != null || activePlayer != null || showMusicHub || showMusicPlayer || showQuickSubDialog
    BackHandler(enabled = TvMode.isTv(context) && !tvHasFullOverlay) {
        when {
            showHomeSearchOverlay -> showHomeSearchOverlay = false
            selectedTab != 0 -> selectedTab = 0
            else -> {
                val now = System.currentTimeMillis()
                if (now - tvLastBackPressMs <= 2000L) {
                    (context as? android.app.Activity)?.finish()
                } else {
                    tvLastBackPressMs = now
                    Toast.makeText(context, "再按一次返回键退出 SolisReel", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        SolisAmbientBackdrop(theme = activeTheme, customBgPath = customBgPath, bgAlpha = bgScrimAlpha, modifier = Modifier.fillMaxSize())
        StartupUpdateChecker()
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                val isTvTop = remember { TvMode.isTv(context) }
                if (!isTvTop) {
                val infiniteTransition = rememberInfiniteTransition(label = "auroraTopBar")
                val shimmerPhase by infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 9000, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "auroraPhase"
                )
                val colorScheme = MaterialTheme.colorScheme
                val isDark = colorScheme.surface.luminance() < 0.5f
                val primaryAlpha = if (isDark) 0.28f else 0.18f
                val tertiaryAlpha = if (isDark) 0.24f else 0.14f
                val secondaryAlpha = if (isDark) 0.22f else 0.15f
                Box(
                    modifier = Modifier.drawBehind {
                        val shiftX = size.width * 0.45f * shimmerPhase
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    colorScheme.primary.copy(alpha = primaryAlpha),
                                    colorScheme.tertiary.copy(alpha = tertiaryAlpha),
                                    colorScheme.secondary.copy(alpha = secondaryAlpha),
                                    colorScheme.primary.copy(alpha = primaryAlpha * 0.85f)
                                ),
                                start = Offset(-shiftX, 0f),
                                end = Offset(size.width + (size.width * 0.45f - shiftX), size.height)
                            )
                        )
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    colorScheme.surface.copy(alpha = if (isDark) 0.12f else 0.22f),
                                    Color.Transparent
                                )
                            )
                        )
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    colorScheme.primary.copy(alpha = if (isDark) 0.55f else 0.35f),
                                    colorScheme.tertiary.copy(alpha = if (isDark) 0.55f else 0.35f),
                                    Color.Transparent
                                ),
                                startX = shiftX * 0.5f,
                                endX = size.width + shiftX * 0.5f
                            ),
                            start = Offset(0f, size.height - 0.5.dp.toPx()),
                            end = Offset(size.width, size.height - 0.5.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                ) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent
                        ),
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            Brush.linearGradient(
                                                colors = listOf(
                                                    colorScheme.primary,
                                                    colorScheme.tertiary
                                                )
                                            )
                                        )
                                        .border(
                                            width = 0.75.dp,
                                            color = Color.White.copy(alpha = 0.35f),
                                            shape = RoundedCornerShape(8.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "SolisReel 曜影",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        actions = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(end = 12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .widthIn(min = 76.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.primary.copy(alpha = if (isDark) 0.20f else 0.12f))
                                        .border(
                                            width = 1.dp,
                                            color = colorScheme.primary.copy(alpha = if (isDark) 0.45f else 0.32f),
                                            shape = CircleShape
                                        )
                                        .clickable { showMusicHub = true }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "♪ 音乐",
                                        color = colorScheme.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                                if (selectedTab == 0) {
                                    Box(
                                        modifier = Modifier
                                            .height(34.dp)
                                            .widthIn(min = 76.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.primary.copy(alpha = if (isDark) 0.20f else 0.12f))
                                            .border(
                                                width = 1.dp,
                                                color = colorScheme.primary.copy(alpha = if (isDark) 0.45f else 0.32f),
                                                shape = CircleShape
                                            )
                                            .clickable { showQuickSubDialog = true }
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "+ 订阅",
                                            color = colorScheme.primary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
                }
            },
            bottomBar = {
                val isTvNav = remember { TvMode.isWideRailLayout(context) }
                if (!isTvNav) Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(32.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        shadowElevation = 14.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val leftNav = listOf(
                            Triple(0, "首页", Icons.Default.Home),
                            Triple(1, "搜索", Icons.Default.Search)
                        )
                        val rightNav = listOf(
                            Triple(2, "直播", Icons.Default.LiveTv),
                            Triple(3, "历史", Icons.Default.History),
                            Triple(4, "设置", Icons.Default.Settings)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            @Composable
                            fun androidx.compose.foundation.layout.RowScope.NavSlot(tabIdx: Int, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
                                val selected = selectedTab == tabIdx
                                val motionOn = SolisMotionPrefs.enabled
                                val pillAlpha by animateFloatAsState(
                                    targetValue = if (selected) 1f else 0f,
                                    animationSpec = if (motionOn) tween(240) else tween(0),
                                    label = "nav_pill_alpha_$tabIdx"
                                )
                                val iconScale by animateFloatAsState(
                                    targetValue = if (selected && motionOn) 1.15f else 1.0f,
                                    animationSpec = if (motionOn) {
                                        spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    } else {
                                        tween(0)
                                    },
                                    label = "nav_icon_scale_$tabIdx"
                                )
                                val pillModifier = if (pillAlpha > 0.01f) {
                                    Modifier.background(
                                        brush = Brush.horizontalGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.24f * pillAlpha),
                                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f * pillAlpha)
                                            )
                                        ),
                                        shape = RoundedCornerShape(22.dp)
                                    )
                                } else {
                                    Modifier
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(22.dp))
                                        .then(pillModifier)
                                        .clickable { selectedTab = tabIdx }
                                        .padding(vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = label,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }

                            // 影视空间独立 5 栏底部导航（首页 / 搜索 / 直播 / 历史 / 设置）
                            leftNav.forEach { (idx, label, icon) -> NavSlot(idx, label, icon) }
                            rightNav.forEach { (idx, label, icon) -> NavSlot(idx, label, icon) }
                        }
                    }
                }
            }
        ) { innerPadding ->
            val isTvLayout = remember { TvMode.isWideRailLayout(context) }
            var showTvQrPushDialog by remember { mutableStateOf(false) }
            val tvAppVer = remember {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }.getOrDefault("0.1")
            }
            if (showTvQrPushDialog) {
                TvQrPushDialog(
                    onPushSubscription = { pushedName, pushedUrl ->
                        try {
                            val res = kotlinx.coroutines.runBlocking {
                                SolisNative.call("import_subscription", JSONObject().apply {
                                    put("url", pushedUrl)
                                    if (pushedName.isNotBlank()) put("name", pushedName)
                                })
                            }
                            val obj = res as? JSONObject ?: JSONObject()
                            val count = obj.optInt("imported_count", obj.optInt("sources_count", 0))
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                homeRefreshTick++
                                Toast.makeText(context, "扫码推源成功，已导入 $count 个线路", Toast.LENGTH_LONG).show()
                            }
                            true to "导入成功（共 $count 个线路）"
                        } catch (t: Throwable) {
                            false to (t.message ?: "订阅解析失败")
                        }
                    },
                    onPushBackup = { rawJson ->
                        try {
                            val res = kotlinx.coroutines.runBlocking {
                                SolisNative.call("import_backup", JSONObject().apply {
                                    put("raw_json", rawJson)
                                    put("data", rawJson)
                                })
                            }
                            runCatching {
                                val cookieRes = kotlinx.coroutines.runBlocking { SolisNative.call("get_drive_cookies") } as? JSONObject
                                if (cookieRes != null) {
                                    val synced = mutableMapOf<String, String>()
                                    val keys = cookieRes.keys()
                                    while (keys.hasNext()) {
                                        val k = keys.next()
                                        val v = cookieRes.optString(k, "")
                                        if (v.isNotBlank()) synced[k] = v
                                    }
                                    if (synced.isNotEmpty()) AndroidSpiderBridge.writeDriveCookiesToDisk(context, synced)
                                }
                            }
                            val summary = (res as? JSONObject)?.optString("message")?.takeIf { it.isNotBlank() }
                                ?: (res as? String)?.takeIf { it.isNotBlank() }
                                ?: "配置与网盘 Cookie 已恢复"
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                homeRefreshTick++
                                Toast.makeText(context, "扫码恢复备份成功：$summary", Toast.LENGTH_LONG).show()
                            }
                            true to summary
                        } catch (t: Throwable) {
                            false to (t.message ?: "备份 JSON 格式无效或恢复失败")
                        }
                    },
                    onDismiss = { showTvQrPushDialog = false }
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isTvLayout) {
                    val tvRoute = when (selectedTab) {
                        0 -> "home"
                        1 -> "search"
                        2 -> "live"
                        3 -> "history"
                        else -> "settings"
                    }
                    TvSideRail(
                        isCarMode = TvMode.isCar(context),
                        currentRoute = if (showMusicHub) "music" else tvRoute,
                        onSelectRoute = { r ->
                            if (r == "music") {
                                showMusicHub = true
                            } else {
                                showMusicHub = false
                                selectedTab = when (r) {
                                    "home" -> 0
                                    "search" -> 1
                                    "live" -> 2
                                    "history" -> 3
                                    "library" -> 3
                                    else -> 4
                                }
                            }
                        },
                        onOpenQrPush = { showTvQrPushDialog = true },
                        appVersion = tvAppVer
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                androidx.compose.animation.AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        if (isTvLayout) {
                            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(70))
                                .togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(50)))
                        } else {
                        val dur = 260
                        when ((targetState + initialState + (System.currentTimeMillis() / 100L).toInt()).let { kotlin.math.abs(it) % 4 }) {
                            0 -> (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(dur)) +
                                androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(dur)) { it / 12 })
                                .togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)))
                            1 -> (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(dur)) +
                                androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(dur)) { it / 10 })
                                .togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)))
                            2 -> (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(dur)) +
                                androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(dur), initialScale = 0.96f))
                                .togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)))
                            else -> (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(dur)) +
                                androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(dur)) { -it / 10 })
                                .togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)))
                        }
                        }
                    },
                    label = "tab_random_fx"
                ) { tabIdx ->
                when (tabIdx) {
                    0 -> key(homeRefreshTick) {
                        HomeScreen(
                            posterColumns = posterColumns,
                            onPlayVod = { session -> activePlayer = session },
                            onNavigateToSearch = { kw -> pendingSearchQuery = kw; selectedTab = 1 },
                        onOpenQuickSearch = { showHomeSearchOverlay = true },
                            isPlayerActive = (activePlayer != null),
                            onOpenDetail = { detail -> activeDetail = detail }, onDetailLoadingChange = { activeDetailLoadingRoutes = it }
                        )
                    }
                    1 -> SearchScreen(
                            posterColumns = posterColumns,
                            initialQuery = pendingSearchQuery,
                            onConsumeInitialQuery = { pendingSearchQuery = null },
                            onPlayVod = { session -> activePlayer = session },
                    isPlayerActive = (activePlayer != null),
                            onOpenDetail = { detail -> activeDetail = detail }
                        )
                    2 -> LiveScreen(
                        onPlayChannel = { channel, backupChannels, globalLiveUa ->
                            val initialHeaders = when {
                                channel.ua.isNotBlank() -> mapOf("User-Agent" to channel.ua)
                                globalLiveUa.isNotBlank() -> mapOf("User-Agent" to globalLiveUa)
                                else -> emptyMap()
                            }
                            activePlayer = PlayerSession(
                                title = channel.name,
                                isLive = true,
                                directUrl = channel.url,
                                headers = initialHeaders,
                                liveCandidates = listOf(channel) + backupChannels,
                                liveDefaultUa = globalLiveUa
                            )
                        }
                    )
                        3 -> HistoryScreen(
                            onResumeVod = { entry ->
                                activePlayer = PlayerSession(
                                    title = if (entry.episodeName.isNotBlank()) "${entry.title} - ${entry.episodeName}" else entry.title,
                                    isLive = false,
                                    sourceKey = entry.sourceKey,
                                    vodId = entry.id,
                                    episodes = listOf(VodEpisode(entry.episodeName.ifBlank { "正片" }, entry.playUrl)),
                                    currentIndex = 0,
                                    directUrl = entry.playUrl
                                )
                            },
                            onNavigateToSearch = { kw -> pendingSearchQuery = kw; selectedTab = 1 }
                        )
                    4 -> SettingsScreen(
                        themeName = themeName,
                        fontScale = fontScale,
                        posterColumns = posterColumns,
                        onThemeChange = onThemeChange,
                        onFontScaleChange = onFontScaleChange,
                        onPosterColumnsChange = onPosterColumnsChange,
                        customBgPath = customBgPath,
                        bgScrimAlpha = bgScrimAlpha,
                        onCustomBgPathChange = { customBgPath = it },
                        onBgScrimAlphaChange = { bgScrimAlpha = it },
                        onSourcesUpdated = { homeRefreshTick++ }
                    )
                }
                }
                if (!showMusicPlayer && activePlayer == null) {
                    MusicMiniPlayerBar(
                        onExpand = { showMusicPlayer = true },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
                }
            }
        }

        if (showQuickSubDialog) {
        AlertDialog(
            onDismissRequest = { if (!importingQuickSub) showQuickSubDialog = false },
            title = { Text("添加视频订阅") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = quickSubName,
                        onValueChange = { quickSubName = it },
                        label = { Text("订阅名称（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = quickSubUrl,
                        onValueChange = { quickSubUrl = it },
                        label = { Text("订阅地址（TVBox 在线接口 / 多仓 / M3U / 本地路径）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !importingQuickSub && quickSubUrl.isNotBlank(),
                    onClick = {
                        val urlText = quickSubUrl.trim()
                        val nameText = quickSubName.trim()
                        scope.launch {
                            importingQuickSub = true
                            try {
                                val res = withContext(Dispatchers.IO) {
                                    SolisNative.call(
                                        "import_subscription",
                                        JSONObject().apply {
                                            put("url", urlText)
                                            if (nameText.isNotEmpty()) {
                                                put("name", nameText)
                                            }
                                        }
                                    ) as? JSONObject
                                }
                                val vodCount = res?.optInt(
                                    "vodCount",
                                    res.optInt("vod_count", res.optInt("source_count", 0))
                                ) ?: 0
                                val liveCount = res?.optInt(
                                    "liveCount",
                                    res.optInt("live_count", 0)
                                ) ?: 0
                                Toast.makeText(
                                    context,
                                    "导入成功：点播 " + vodCount + " / 直播 " + liveCount,
                                    Toast.LENGTH_SHORT
                                ).show()
                                quickSubName = ""
                                quickSubUrl = ""
                                showQuickSubDialog = false
                                homeRefreshTick++
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context,
                                    "导入失败：" + (e.message ?: "未知错误"),
                                    Toast.LENGTH_SHORT
                                ).show()
                            } finally {
                                importingQuickSub = false
                            }
                        }
                    }
                ) {
                    Text(if (importingQuickSub) "导入中..." else "导入")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        enabled = !importingQuickSub,
                        onClick = {
                            showQuickSubDialog = false
                            quickLocalPicker.launch(arrayOf("*/*"))
                        }
                    ) {
                        Text("导入本地订阅")
                    }
                    TextButton(
                        enabled = !importingQuickSub,
                        onClick = { showQuickSubDialog = false }
                    ) {
                        Text("取消")
                    }
                }
            }
        )
    }
    quickPendingLocal?.let { (fileName, localPath) ->
        LocalImportModeDialog(
            fileName = fileName,
            existingGroups = quickExistingGroups,
            onDismiss = { quickPendingLocal = null },
            onConfirm = { targetGroup ->
                quickPendingLocal = null
                scope.launch {
                    runCatching {
                        val res = SolisNative.call("import_subscription", JSONObject().apply {
                            put("input", localPath)
                            if (!targetGroup.isNullOrBlank()) { put("custom_name", targetGroup) }
                        }) as? JSONObject
                        val obj = res ?: JSONObject()
                        val totalSources = obj.optInt("source_count", obj.optInt("sources_added", 0))
                        val spiders = obj.optInt("spider_jar_count", 0) + obj.optInt("spider_js_count", 0) + obj.optInt("spider_py_count", 0)
                        val lives = obj.optInt("live_count", obj.optInt("lives_added", 0))
                        Toast.makeText(context, "导入成功：点播 $totalSources (含蜘蛛 $spiders) / 直播 $lives", Toast.LENGTH_LONG).show()
                        homeRefreshTick++
                    }.onFailure {
                        Toast.makeText(context, "导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

        androidx.compose.animation.AnimatedVisibility(            visible = showHomeSearchOverlay,            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)) +                androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(240)) { it / 10 },            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) +                androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(180)) { it / 12 }        ) {            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                BackHandler(enabled = showHomeSearchOverlay && activeDetail == null && activePlayer == null) {                    showHomeSearchOverlay = false
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    SearchScreen(
                        posterColumns = posterColumns,
                        onPlayVod = { session -> activePlayer = session },
                        isPlayerActive = (activePlayer != null),
                        onBack = { showHomeSearchOverlay = false },
                        initialQuery = pendingSearchQuery,
                        onConsumeInitialQuery = { pendingSearchQuery = null },
                        onOpenDetail = { detail -> activeDetail = detail }
                    )
                }
            }
        }

        androidx.compose.animation.AnimatedContent(            targetState = if (activePlayer == null) activeDetail else null,            contentKey = { it?.let { d -> "${d.sourceKey}:${d.id}" } },            transitionSpec = {                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(250)) +                    androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(250)) { it / 6 } +                    androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(250), initialScale = 0.97f)) togetherWith                    (androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)) +                        androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(200)) { it / 8 })            },            label = "detail_overlay_transition"        ) { currentDetail ->            currentDetail?.let { detail -> LaunchedEffect(detail.id, detail.sourceKey, detail.routes.size) { if (detail.routes.isNotEmpty()) { val r = detail.routes.firstOrNull(); val ep = r?.episodes?.firstOrNull(); if (r != null && ep != null && ep.url.isNotBlank()) { val sourceType = sourceTypeByKey[detail.sourceKey].orEmpty(); val cloudKeywords = listOf("夸克", "UC", "优视", "优汐", "百度", "嘟嘟", "阿里", "115", "天翼", "迅雷", "移动", "123", "原画", "无限", "网盘"); if (sourceType.startsWith("spider", ignoreCase = true) || sourceType.contains("jar", ignoreCase = true) || cloudKeywords.any { r.name.contains(it, ignoreCase = true) }) return@LaunchedEffect; withContext(Dispatchers.IO) { runCatching { resolvePlaySingleFlight(detail.sourceKey, detail.id, r.name, ep.url) } } } } };
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    BackHandler { activeDetail = null }
                    VodDetailFullScreen(
                        detail = detail,
                        isLoadingRoutes = activeDetailLoadingRoutes, onBack = { activeDetail = null; activeDetailLoadingRoutes = false },
                        onPlayEpisode = { routeName, eps, idx ->
                            val epName = eps.getOrNull(idx)?.name.orEmpty()
                            val playTitle = if (epName.isNotBlank()) "${detail.title} - $epName" else detail.title
                            activePlayer = PlayerSession(
                                title = playTitle,
                                isLive = false,
                                sourceKey = detail.sourceKey,
                                vodId = detail.id,
                                routeName = routeName,
                                episodes = eps,
                                currentIndex = idx,
                                directUrl = eps.getOrNull(idx)?.url.orEmpty(),
                                poster = detail.poster,
                                routes = detail.routes
                            )
                        },
                        onQuickSearch = { kw ->
                            activeDetail = null
                            pendingSearchQuery = kw
                            if (!showHomeSearchOverlay) {
                                selectedTab = 1
                            }
                        }
                    )
                }
            }
        }

    androidx.compose.animation.AnimatedContent(            targetState = activePlayer,            contentKey = { it != null },            transitionSpec = {                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)) +                    androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(240), initialScale = 0.95f)) togetherWith                    (androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)) +                        androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(200), targetScale = 0.96f))            },            label = "player_overlay_transition"        ) { currentPlayer ->            currentPlayer?.let { session ->                Media3PlayerOverlay(
                session = session,
                onClose = { activePlayer = null },
                onSwitchEpisode = { newIndex ->
                    if (newIndex in session.episodes.indices) {
                        val ep = session.episodes[newIndex]
                        activePlayer = session.copy(
                            title = "${session.title.substringBefore(" - ")} - ${ep.name}",
                            currentIndex = newIndex,
                            directUrl = ep.url
                        )
                    }
                },
                onSwitchRoute = { newRoute, epIdx ->
                    val safeIdx = epIdx.coerceIn(0, (newRoute.episodes.size - 1).coerceAtLeast(0))
                    val ep = newRoute.episodes.getOrNull(safeIdx)
                    if (ep != null) {
                        activePlayer = session.copy(
                            title = "${session.title.substringBefore(" - ")} - ${ep.name}",
                            routeName = newRoute.name,
                            episodes = newRoute.episodes,
                            currentIndex = safeIdx,
                            directUrl = ep.url
                        )
                    }
                },
                allowAutoMusicSwitch = !forceVideoForNextSession,
                onSwitchToMusicMode = { musicSess, manual ->
                    activePlayer = null
                    forceVideoForNextSession = false
                    MusicPlaybackManager.startSession(context, musicSess, forceAudio = manual)
                    showMusicPlayer = true
                }
            )        }        }
    if (showMusicHub) {
        MusicHubScreen(
            onBack = { showMusicHub = false },
            onOpenImport = {
                showMusicImportDialog = true
            },
            onStartMusicSession = {
                showMusicPlayer = true
            },
            onOpenMiniPlayer = {
                showMusicPlayer = true
            },
            onSourcesChanged = {
                musicRefreshTick++
                homeRefreshTick++
            },
            refreshKey = musicRefreshTick
        )
    }
    if (showMusicImportDialog) {
        AlertDialog(
            onDismissRequest = { if (!importingMusicSub) showMusicImportDialog = false },
            title = { Text("导入音乐音源") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "仅用于音乐中心（支持洛雪音源 .js 链接或本地 .js 文件，与视频源彻底隔离）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = musicImportName,
                        onValueChange = { musicImportName = it },
                        label = { Text("音源分组名称（可选，默认：音乐音源）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = musicImportUrl,
                        onValueChange = { musicImportUrl = it },
                        label = { Text("在线音源链接（.js / 音乐订阅地址）") },
                        singleLine = false,
                        minLines = 2,
                        maxLines = 4,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        enabled = !importingMusicSub,
                        onClick = { musicLocalPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("从本地文件导入洛雪音源 (.js / .json)")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !importingMusicSub && musicImportUrl.isNotBlank(),
                    onClick = {
                        val urlText = musicImportUrl.trim()
                        val groupLabel = musicImportName.trim().let {
                            if (it.isBlank()) "音乐音源" else if (isAudioMusicSource(it)) it else "音乐·$it"
                        }
                        scope.launch {
                            importingMusicSub = true
                            runCatching {
                                val res = withContext(Dispatchers.IO) {
                                    SolisNative.call("import_subscription", JSONObject().apply {
                                        put("url", urlText)
                                        put("name", groupLabel)
                                    }) as? JSONObject
                                }
                                val cnt = res?.optInt("source_count", res.optInt("sources_added", 0)) ?: 0
                                Toast.makeText(context, "音源导入成功：共 $cnt 条", Toast.LENGTH_SHORT).show()
                                musicImportName = ""
                                musicImportUrl = ""
                                showMusicImportDialog = false
                                musicRefreshTick++
                                homeRefreshTick++
                            }.onFailure {
                                Toast.makeText(context, "音源导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                            importingMusicSub = false
                        }
                    }
                ) {
                    Text(if (importingMusicSub) "导入中..." else "导入在线音源")
                }
            },
            dismissButton = {
                TextButton(enabled = !importingMusicSub, onClick = { showMusicImportDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
    androidx.compose.animation.AnimatedContent(
        targetState = showMusicPlayer,
        transitionSpec = {
            (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)) +
                androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(260)) { it / 4 }) togetherWith
                (androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)) +
                    androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(220)) { it / 4 })
        },
        label = "music_player_overlay_transition"
    ) { musicOpen ->
        if (musicOpen) {
            MusicPlayerScreen(
                onMinimize = { showMusicPlayer = false },
                onSwitchToVideoMode = { sess ->
                    MusicPlaybackManager.stopAndDismiss()
                    showMusicPlayer = false
                    forceVideoForNextSession = true
                    activePlayer = sess
                }
            )
        }
    }
    }}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    posterColumns: Int,
    onPlayVod: (PlayerSession) -> Unit,
    onNavigateToSearch: (String) -> Unit = {},
   onOpenQuickSearch: () -> Unit = {},
    isPlayerActive: Boolean = false,
    onOpenDetail: ((VodDetail) -> Unit)? = null, onDetailLoadingChange: ((Boolean) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
  val hasHomeSessionCache = remember { HomeSessionCache.sourceKey.isNotBlank() && HomeSessionCache.currentItems.isNotEmpty() }
    var sources by remember { mutableStateOf<List<VodSource>>(emptyList()) }
    var selectedSourceKey by remember { mutableStateOf(if (hasHomeSessionCache) HomeSessionCache.sourceKey else "") }
    var inlineQuery by remember { mutableStateOf("") }
    var inlineSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchHistory by remember { mutableStateOf(loadSearchHistory(context)) }
    var vodItems by remember { mutableStateOf(if (hasHomeSessionCache) HomeSessionCache.currentItems else emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var homeError by remember { mutableStateOf<String?>(null) }
    var vodClasses by remember { mutableStateOf(if (hasHomeSessionCache) HomeSessionCache.classes else emptyList()) }
    var homeRecommendedItems by remember(selectedSourceKey) { mutableStateOf(if (hasHomeSessionCache && selectedSourceKey == HomeSessionCache.sourceKey) HomeSessionCache.recommendedItems else emptyList()) }
    var homeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var categoryJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var selectedTypeId by remember { mutableStateOf(if (hasHomeSessionCache) HomeSessionCache.selectedTypeId else null) }
    var folderStack by remember(selectedSourceKey) { mutableStateOf<List<HomeFolderSnapshot>>(emptyList()) }
    var detailData by remember { mutableStateOf<VodDetail?>(null) }
    var detailLoadingRoutes by remember { mutableStateOf(false) }
    var detailLoadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var selectedRouteIndex by remember { mutableIntStateOf(0) }
    var currentPage by remember { mutableStateOf(1) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }
    val gridState = rememberLazyGridState(); LaunchedEffect(sources.size) { if (!hasWarmedUpTopSpiders && sources.isNotEmpty()) { hasWarmedUpTopSpiders = true; withContext(Dispatchers.IO) { kotlinx.coroutines.delay(2000L); val skipKeywords = listOf("配置", "设置", "中心", "直播", "推送", "片单", "预告"); val preferredKeywords = listOf("玩偶", "花卷", "观影", "Wogg"); val candidates = sources.filter { s -> (s.type == "spider_jar" || s.type.contains("jar", ignoreCase = true)) && s.key != selectedSourceKey && skipKeywords.none { s.name.contains(it, ignoreCase = true) } }.sortedByDescending { s -> preferredKeywords.any { s.name.contains(it, ignoreCase = true) } }.take(3); for (s in candidates) { runCatching { SolisNative.call("cms_home", JSONObject().apply { put("source_id", s.key); put("sourceKey", s.key) }) } } } } }
    
    LaunchedEffect(Unit) {
        val loaded = loadVodSources()
        sources = loaded
        if (loaded.isNotEmpty() && selectedSourceKey.isBlank()) {
            val lastKey = PlayerPrefs.getLastSourceKey(context)
            selectedSourceKey = if (!lastKey.isNullOrBlank() && loaded.any { it.key == lastKey }) lastKey else loaded.first().key
        }
    }
fun loadHome(sid: String, forceRefresh: Boolean = false) {
        if (sid.isBlank()) return
        homeJob?.cancel()
        if (forceRefresh) invalidateCmsCacheForSource(sid)
        folderStack = emptyList(); selectedTypeId = null; homeError = null; currentPage = 1; hasMore = true
        val sname = sources.firstOrNull { it.key == sid }?.name ?: sid; var hasSnapshot = false; if (!forceRefresh && vodItems.isEmpty()) { val snap = PlayerPrefs.loadHomeSnapshot(context, sid); if (!snap.isNullOrBlank()) { val sc = parseVodClasses(snap); val si = parseVodItems(snap, sid, sname); if (sc.isNotEmpty() || si.isNotEmpty()) { vodClasses = sc; vodItems = si; if (si.isNotEmpty()) homeRecommendedItems = si; loading = false; hasSnapshot = true } } }
        val homeCacheKey = "home|$sid"
        val cachedHome = if (!forceRefresh) getCachedCmsJson(homeCacheKey) else null
        if (cachedHome != null) {
            val cachedClasses = parseVodClasses(cachedHome)
            val cachedItems = parseVodItems(cachedHome, sid, sname)
            vodClasses = cachedClasses
            vodItems = cachedItems
                if (cachedItems.isNotEmpty()) homeRecommendedItems = cachedItems
            loading = false
            if (cachedItems.size >= 24 || cachedClasses.isEmpty()) return
            homeJob = scope.launch {
                val extraItems = runCatching {
                    withContext(Dispatchers.IO) {
                        coroutineScope {
                            cachedClasses.take(2).map { cls ->
                                async {
                                    val catKey = "cat|$sid|${cls.typeId}|1"
                                    val catRes = getCachedCmsJson(catKey) ?: SolisNative.call("cms_category", JSONObject().apply {
                                        put("sourceKey", sid); put("source_id", sid)
                                        put("typeId", cls.typeId); put("type_id", cls.typeId); put("page", 1)
                                    }).also { raw -> putCachedCmsJson(catKey, (raw as? String) ?: raw?.toString() ?: "") }
                                    parseVodItems(catRes, sid, sname)
                                }
                            }.awaitAll().flatten()
                        }
                    }
                }.getOrDefault(emptyList())
                if (extraItems.isNotEmpty() && selectedSourceKey == sid && selectedTypeId == null) {
                    val seenIds = cachedItems.mapTo(HashSet()) { it.id }
                    val merged = ArrayList(cachedItems)
                    for (extra in extraItems) {
                        if (extra.id.isNotBlank() && seenIds.add(extra.id)) {
                            merged.add(extra)
                        }
                    }
                    vodItems = merged
                    if (merged.isNotEmpty()) homeRecommendedItems = merged
                }
            }
            return
        }
        if (!hasSnapshot) { vodClasses = emptyList(); vodItems = emptyList() }
        homeJob = scope.launch {
            if (!hasSnapshot) loading = true
            homeError = null
            var loadedClasses: List<VodClass> = emptyList()
            var loadedItems: List<VodItem> = emptyList()
            val bundleOk = runCatching {
                val res = withContext(Dispatchers.IO) {
                    SolisNative.call("cms_home_bundle", JSONObject().apply { put("source_id", sid); put("page", 1) })
                }
                val rawJson = (res as? String) ?: res?.toString() ?: ""; putCachedCmsJson(homeCacheKey, rawJson); if (rawJson.isNotBlank()) PlayerPrefs.saveHomeSnapshot(context, sid, rawJson)
                loadedClasses = parseVodClasses(res)
                loadedItems = parseVodItems(res, sid, sname)
                vodClasses = loadedClasses
                vodItems = loadedItems
                        if (loadedItems.isNotEmpty()) homeRecommendedItems = loadedItems
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.isSuccess
            if (!bundleOk) {
                runCatching {
                    val res = withContext(Dispatchers.IO) {
                        SolisNative.call("cms_home", JSONObject().apply { put("sourceKey", sid); put("page", 1) })
                    }
                    val rawJson = (res as? String) ?: res?.toString() ?: ""; putCachedCmsJson(homeCacheKey, rawJson); if (rawJson.isNotBlank()) PlayerPrefs.saveHomeSnapshot(context, sid, rawJson)
                    loadedClasses = emptyList()
                    loadedItems = parseVodItems(res, sid, sname)
                    vodClasses = loadedClasses
                    vodItems = loadedItems
                        if (loadedItems.isNotEmpty()) homeRecommendedItems = loadedItems
                }.onFailure { e -> if (e is kotlinx.coroutines.CancellationException) throw e; if (selectedSourceKey == sid) { homeError = e.message; SolisNative.call("push_log", JSONObject().apply { put("level", "error"); put("source", "android"); put("message", "cms_home: ${e.message}") }) } }
            }
            if (loadedItems.size < 24 && loadedClasses.isNotEmpty() && homeError == null) {
                val extraItems = runCatching {
                    withContext(Dispatchers.IO) {
                        coroutineScope {
                            loadedClasses.take(2).map { cls ->
                                async {
                                    val catKey = "cat|$sid|${cls.typeId}|1"
                                    val cachedCat = if (!forceRefresh) getCachedCmsJson(catKey) else null
                                    val catRes = cachedCat ?: SolisNative.call("cms_category", JSONObject().apply {
                                        put("sourceKey", sid); put("source_id", sid)
                                        put("typeId", cls.typeId); put("type_id", cls.typeId); put("page", 1)
                                    }).also { raw -> putCachedCmsJson(catKey, (raw as? String) ?: raw?.toString() ?: "") }
                                    parseVodItems(catRes, sid, sname)
                                }
                            }.awaitAll().flatten()
                        }
                    }
                }.getOrDefault(emptyList())
                if (extraItems.isNotEmpty() && selectedSourceKey == sid && selectedTypeId == null) {
                    val seenIds = loadedItems.mapTo(HashSet()) { it.id }
                    val merged = ArrayList(loadedItems)
                    for (extra in extraItems) {
                        if (extra.id.isNotBlank() && seenIds.add(extra.id)) {
                            merged.add(extra)
                        }
                    }
                    vodItems = merged
                    if (merged.isNotEmpty()) homeRecommendedItems = merged
                }
            }
            if (selectedSourceKey == sid) loading = false
        }
    }

LaunchedEffect(selectedSourceKey) { if (solisSafeBootMode) { solisSafeBootMode = false; loading = false; homeError = "检测到上次启动闪退（可能是刚导入的线路不兼容），已进入安全模式。请点左上角『线路 ▼』切换其他线路，或前往『设置』删除异常订阅。"; return@LaunchedEffect }
if (selectedSourceKey.isNotBlank()) {
if (HomeSessionCache.sourceKey == selectedSourceKey && HomeSessionCache.currentItems.isNotEmpty()) return@LaunchedEffect; selectedTypeId = null; currentPage = 1; hasMore = true
loadHome(selectedSourceKey)
}
}
    LaunchedEffect(selectedSourceKey, vodClasses, vodItems, homeRecommendedItems, selectedTypeId) { if (selectedSourceKey.isNotBlank() && (vodItems.isNotEmpty() || homeRecommendedItems.isNotEmpty())) { HomeSessionCache.sourceKey = selectedSourceKey; if (vodClasses.isNotEmpty()) HomeSessionCache.classes = vodClasses; if (homeRecommendedItems.isNotEmpty()) HomeSessionCache.recommendedItems = homeRecommendedItems; if (vodItems.isNotEmpty()) HomeSessionCache.currentItems = vodItems; HomeSessionCache.selectedTypeId = selectedTypeId } }; LaunchedEffect(selectedSourceKey, selectedTypeId) {
        snapshotFlow {
            val info = gridState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }
            .distinctUntilChanged().collect { (last, total) ->
                val tid = selectedTypeId ?: return@collect
                val sid = selectedSourceKey
                if (sid.isNotBlank() && total > 0 && last >= total - 9 && !loadingMore && hasMore) {
                    loadingMore = true
                    scope.launch {
                            try {
                                val nextPage = currentPage + 1
                                val catCacheKey = "cat|$sid|$tid|$nextPage"
                                val res = getCachedCmsJson(catCacheKey) ?: withContext(Dispatchers.IO) {
                                    SolisNative.call("cms_category", JSONObject().apply {
                                        put("sourceKey", sid)
                                        put("source_id", sid)
                                        put("typeId", tid)
                                        put("type_id", tid)
                                        put("page", nextPage)
                                    })
                                }.also { raw -> putCachedCmsJson(catCacheKey, (raw as? String) ?: raw?.toString() ?: "") }
                                val more = parseVodItems(res, sid, sources.find { it.key == sid }?.name ?: sid)
                                if (more.isNotEmpty()) {
                                    val seenIds = vodItems.mapTo(HashSet()) { it.id }
                                    val dedupMore = more.filter { it.id.isBlank() || seenIds.add(it.id) }
                                    if (dedupMore.isNotEmpty()) {
                                        vodItems = vodItems + dedupMore
                                        currentPage = nextPage
                                    } else {
                                        hasMore = false
                                    }
                                } else {
                                    hasMore = false
                                }
                            } catch (_: Throwable) {
                            } finally {
                                loadingMore = false
                    }
                }
                }
            }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
     

        if (sources.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                var showSourcePicker by remember { mutableStateOf(false) }
                val currentSource = sources.find { it.key == selectedSourceKey } ?: sources.first()
               val inlineScope = rememberCoroutineScope()
val performInlineSearch: (String) -> Unit = { rawQuery ->
val q = rawQuery.trim()
if (q.isEmpty()) {
inlineSearchActive = false
selectedTypeId = null
loadHome(selectedSourceKey)
} else {
inlineSearchActive = true
loading = true
homeError = null
inlineScope.launch {
runCatching {
val sid = currentSource.key
val sname = currentSource.name
val res = withContext(Dispatchers.IO) {
SolisNative.call("cms_search", JSONObject().apply {
put("keyword", q)
put("query", q)
put("sourceKey", sid)
put("source_id", sid)
})
}
val parsed = parseVodItems(res, sid, sname)
val filtered = parsed.filter { it.sourceKey == sid }
vodItems = if (filtered.isNotEmpty()) filtered else parsed
hasMore = false
    if (vodItems.isEmpty()) {
        val firstSource = (res as? JSONObject)?.optJSONArray("sources")?.optJSONObject(0)
        if (firstSource != null && !firstSource.optBoolean("ok", true)) {
            val srcErr = if (firstSource.isNull("error")) "" else firstSource.optString("error").trim()
            if (srcErr.isNotEmpty()) { homeError = "搜索失败：$srcErr" }
        }
    }
}.onFailure { e ->
if (e !is kotlinx.coroutines.CancellationException) homeError = e.message
}
loading = false
}
}
}
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.spacedBy(8.dp),
verticalAlignment = Alignment.CenterVertically
) {
val isTvHomeSearch = remember { TvMode.isTv(context) }
if (isTvHomeSearch) {
    var srcBtnFocused by remember { mutableStateOf(false) }
    val srcBtnScale by animateFloatAsState(
        targetValue = if (srcBtnFocused) 1.04f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "tv_home_src_bounce"
    )
    Surface(
        modifier = Modifier
            .weight(1f)
            .height(46.dp)
            .scale(srcBtnScale)
            .clip(RoundedCornerShape(50))
            .onFocusChanged { srcBtnFocused = it.isFocused || it.hasFocus }
            .clickable { showSourcePicker = true },
        shape = RoundedCornerShape(50),
        border = if (srcBtnFocused) BorderStroke(3.dp, Color.White) else BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline),
        color = if (srcBtnFocused) Color(0xFF00E5B0) else Color(0xFF132433).copy(alpha = 0.78f)
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "${currentSource.name.takeIf { it.isNotBlank() } ?: "线路"} ▼",
                color = if (srcBtnFocused) Color(0xFF042219) else Color.White,
                fontWeight = if (srcBtnFocused) FontWeight.Bold else FontWeight.SemiBold,
                softWrap = false,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    var searchBtnFocused by remember { mutableStateOf(false) }
    val searchBtnScale by animateFloatAsState(
        targetValue = if (searchBtnFocused) 1.04f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "tv_home_search_bounce"
    )
    Surface(
        modifier = Modifier
            .weight(1f)
            .height(46.dp)
            .scale(searchBtnScale)
            .clip(RoundedCornerShape(50))
            .onFocusChanged { searchBtnFocused = it.isFocused || it.hasFocus }
            .clickable { onNavigateToSearch("") },
        shape = RoundedCornerShape(50),
        border = if (searchBtnFocused) BorderStroke(3.dp, Color.White) else BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline),
        color = if (searchBtnFocused) Color(0xFF00E5B0) else Color(0xFF132433).copy(alpha = 0.72f)
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = "遥控搜索",
                tint = if (searchBtnFocused) Color(0xFF042219) else Color(0xFF6EE7B7),
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "按确定进入 26 字母遥控搜索...",
                color = if (searchBtnFocused) Color(0xFF042219) else Color(0xFFB4C9D8),
                fontWeight = if (searchBtnFocused) FontWeight.Bold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
} else {
OutlinedButton(
onClick = { showSourcePicker = true },
modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(50), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
) {
Text(
text = "${currentSource.name.takeIf { it.isNotBlank() } ?: "线路"} ▼", softWrap = false, textAlign = TextAlign.Center,
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
}

Surface(
modifier = Modifier.weight(1f).height(46.dp),
shape = RoundedCornerShape(50),
border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
color = Color.Transparent
) {
Row(
modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = 4.dp),
verticalAlignment = Alignment.CenterVertically
) {
Box(
modifier = Modifier.weight(1f),
contentAlignment = Alignment.CenterStart
) {
if (inlineQuery.isEmpty()) {
Text(
text = "搜索当前线路...",
color = MaterialTheme.colorScheme.onSurfaceVariant,
style = MaterialTheme.typography.bodyMedium,
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
}
BasicTextField(
value = inlineQuery,
onValueChange = { inlineQuery = it },
modifier = Modifier.fillMaxWidth(),
singleLine = true,
textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
keyboardActions = KeyboardActions(onSearch = { performInlineSearch(inlineQuery) })
)
}
if (inlineQuery.isNotEmpty()) {
IconButton(
onClick = {
inlineQuery = ""
if (inlineSearchActive) {
inlineSearchActive = false
selectedTypeId = null
loadHome(selectedSourceKey)
}
},
modifier = Modifier.size(36.dp)
) {
Icon(Icons.Filled.Close, contentDescription = "清空", modifier = Modifier.size(18.dp))
}
}
IconButton(
onClick = { performInlineSearch(inlineQuery) },
modifier = Modifier.size(36.dp)
) {
Icon(Icons.Filled.Search, contentDescription = "搜索", modifier = Modifier.size(20.dp))
}
}
}
}
}
                if (showSourcePicker) {
                    fun classifySourceType(type: String): String = when (type.trim()) {
                        "spider_jar" -> "jar"
                        "spider_js", "spider_catvod", "spider_catpaw" -> "js"
                        "spider_py" -> "py"
                        else -> "cms"
                    }
                    val typeTabs = remember(sources) {
                        val all = listOf(
                            "all" to "全部 (${sources.size})",
                            "jar" to "JAR (${sources.count { classifySourceType(it.type) == "jar" }})",
                            "js" to "JS/猫爪 (${sources.count { classifySourceType(it.type) == "js" }})",
                            "py" to "PY (${sources.count { classifySourceType(it.type) == "py" }})",
                            "cms" to "采集/T4 (${sources.count { classifySourceType(it.type) == "cms" }})"
                        )
                        all.filter { (key, _) -> key == "all" || sources.any { classifySourceType(it.type) == key } }
                    }
                    var selectedType by remember(showSourcePicker) { mutableStateOf("all") }
                    var pickerQuery by remember(showSourcePicker) { mutableStateOf("") }
                    var groupPanelExpanded by remember(showSourcePicker) { mutableStateOf(false) }

                    val typeFilteredSources = remember(sources, selectedType) {
                        if (selectedType == "all") sources else sources.filter { classifySourceType(it.type) == selectedType }
                    }
                    val groupCounts = remember(typeFilteredSources) {
                        val counts = LinkedHashMap<String, Int>()
                        counts["全部"] = typeFilteredSources.size
                        typeFilteredSources.forEach { s ->
                            counts[s.group] = (counts[s.group] ?: 0) + 1
                        }
                        counts
                    }
                    val groups = remember(groupCounts) { groupCounts.keys.toList() }
                    var selectedGroup by remember(showSourcePicker, selectedType) {
                        mutableStateOf(
                            currentSource.group.takeIf { it in groups } ?: "全部"
                        )
                    }
                    val qTrim = pickerQuery.trim()
                    val visibleGroups = remember(groups, qTrim) {
                        if (qTrim.isEmpty()) groups
                        else groups.filter { it == "全部" || it.contains(qTrim, ignoreCase = true) }
                    }
                    val filteredSources = remember(typeFilteredSources, selectedGroup, qTrim) {
                        val byGroup = if (selectedGroup == "全部") typeFilteredSources else typeFilteredSources.filter { it.group == selectedGroup }
                        if (qTrim.isEmpty()) byGroup
                        else byGroup.filter {
                            it.name.contains(qTrim, ignoreCase = true) ||
                                it.group.contains(qTrim, ignoreCase = true)
                        }
                    }

                    Dialog(
                        onDismissRequest = { showSourcePicker = false },
                        properties = DialogProperties(usePlatformDefaultWidth = false)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 6.dp,
                            modifier = Modifier
                                .fillMaxWidth(0.94f)
                                .fillMaxHeight(0.94f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                // 1. 顶部标题栏 + 数量徽标 + 关闭按钮
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "选择线路",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = "${filteredSources.size}/${sources.size}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { showSourcePicker = false },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "关闭", modifier = Modifier.size(20.dp))
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // 2. 即时搜索框（TV 遥控模式隐藏，避免遥控焦点陷入输入框弹出系统键盘卡死）
                                if (!TvMode.isTv(context)) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Filled.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                            if (pickerQuery.isEmpty()) {
                                                Text(
                                                    text = "搜索订阅分组或线路名...",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            BasicTextField(
                                                value = pickerQuery,
                                                onValueChange = { pickerQuery = it },
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                    color = MaterialTheme.colorScheme.onSurface
                                                ),
                                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        if (pickerQuery.isNotEmpty()) {
                                            IconButton(
                                                onClick = { pickerQuery = "" },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(Icons.Filled.Close, contentDescription = "清空", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // 3. 类型筛选胶囊条（紧凑单行）
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(typeTabs) { (tKey, tLabel) ->
                                        val active = tKey == selectedType
                                        Surface(
                                            onClick = {
                                                selectedType = tKey
                                                selectedGroup = "全部"
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                        ) {
                                            Text(
                                                text = tLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // 4. 订阅分组选择器（点击原地展开 2 列网格，不再费力横滑）
                                val realGroupCount = (groups.size - 1).coerceAtLeast(0)
                                Surface(
                                    onClick = { groupPanelExpanded = !groupPanelExpanded },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (groupPanelExpanded) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "订阅",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "$selectedGroup (${groupCounts[selectedGroup] ?: filteredSources.size})",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = if (groupPanelExpanded) "收起 ▲" else "切换($realGroupCount) ▼",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                // 展开后的 2 列订阅网格面板（选中后自动收起，不遮挡下方线路）
                                if (groupPanelExpanded) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 220.dp)
                                    ) {
                                        LazyVerticalGrid(
                                            columns = GridCells.Fixed(2),
                                            contentPadding = PaddingValues(8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            items(visibleGroups.size) { gIdx ->
                                                val g = visibleGroups[gIdx]
                                                val isCurGroup = g == selectedGroup
                                                val cnt = groupCounts[g] ?: 0
                                                Surface(
                                                    onClick = {
                                                        selectedGroup = g
                                                        groupPanelExpanded = false
                                                    },
                                                    shape = RoundedCornerShape(9.dp),
                                                    color = if (isCurGroup) {
                                                        MaterialTheme.colorScheme.primaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                                                    },
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 9.dp, vertical = 7.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Text(
                                                            text = g,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = if (isCurGroup) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (isCurGroup) {
                                                                MaterialTheme.colorScheme.onPrimaryContainer
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurface
                                                            },
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text(
                                                            text = "$cnt",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (isCurGroup) {
                                                                MaterialTheme.colorScheme.primary
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurfaceVariant
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // 分组排序条：仅在选中具体分组时紧凑显示
                                val allRealGroups = remember(sources) { sources.map { it.group }.distinct() }
                                val curIdx = allRealGroups.indexOf(selectedGroup)
                                if (selectedGroup != "全部" && allRealGroups.size > 1 && curIdx >= 0) {
                                    fun applyGroupOrder(newOrder: List<String>) {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                SolisNative.call(
                                                    "reorder_source_groups",
                                                    JSONObject().put("groups", JSONArray(newOrder))
                                                )
                                            }
                                            sources = loadVodSources()
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "当前分组排序",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                val next = allRealGroups.toMutableList()
                                                val tmp = next[curIdx - 1]
                                                next[curIdx - 1] = next[curIdx]
                                                next[curIdx] = tmp
                                                applyGroupOrder(next)
                                            },
                                            enabled = curIdx > 0,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(26.dp)
                                        ) {
                                            Text("← 前移", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val next = allRealGroups.toMutableList()
                                                val tmp = next[curIdx + 1]
                                                next[curIdx + 1] = next[curIdx]
                                                next[curIdx] = tmp
                                                applyGroupOrder(next)
                                            },
                                            enabled = curIdx < allRealGroups.lastIndex,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(26.dp)
                                        ) {
                                            Text("后移 →", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val next = allRealGroups.toMutableList()
                                                val item = next.removeAt(curIdx)
                                                next.add(0, item)
                                                applyGroupOrder(next)
                                            },
                                            enabled = curIdx > 0,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(26.dp)
                                        ) {
                                            Text("置顶", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // 5. 下方线路列表：自适应撑满剩余全部高度
                                if (filteredSources.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "未找到匹配的线路",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else {
                                    LazyColumn(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        items(filteredSources, key = { it.key }) { src ->
                                            val isSelected = src.key == selectedSourceKey
                                            Surface(
                                                onClick = {
                                                    homeJob?.cancel(); categoryJob?.cancel(); homeRecommendedItems = emptyList(); selectedTypeId = null; currentPage = 1; hasMore = true; scope.launch { gridState.scrollToItem(0) }
                                                    HomeSessionCache.sourceKey = ""; HomeSessionCache.classes = emptyList(); HomeSessionCache.recommendedItems = emptyList(); HomeSessionCache.currentItems = emptyList(); HomeSessionCache.selectedTypeId = null; vodClasses = emptyList(); vodItems = emptyList(); invalidateCmsCacheForSource(src.key)
                                                    PlayerPrefs.setLastSourceKey(context, src.key); if (selectedSourceKey == src.key) loadHome(src.key, forceRefresh = true) else selectedSourceKey = src.key
                                                    showSourcePicker = false
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = src.name,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (isSelected) {
                                                                MaterialTheme.colorScheme.onPrimaryContainer
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurface
                                                            }
                                                        )
                                                        if (selectedGroup == "全部" && src.group.isNotBlank()) {
                                                            Text(
                                                                text = src.group,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                    if (src.type.isNotBlank()) {
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Surface(
                                                            shape = MaterialTheme.shapes.extraSmall,
                                                            color = MaterialTheme.colorScheme.secondaryContainer
                                                        ) {
                                                            Text(
                                                                text = when (src.type) { "spider_jar" -> "JAR 蜘蛛"; "spider_js" -> "JS 蜘蛛"; "spider_py" -> "PY 蜘蛛"; "tvbox_t4" -> "T4 远程"; "maccms_v10" -> "官采直连"; "maccms_xml" -> "XML 直连"; else -> src.type },
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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
                }
            }
          
          
if (vodClasses.isNotEmpty()) {
Spacer(modifier = Modifier.height(6.dp))
LazyRow(
    modifier = Modifier.fillMaxWidth(),
    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp)
) {
item {
SolisPillChip(
text = "推荐",
selected = selectedTypeId == null,
onClick = {
categoryJob?.cancel(); folderStack = emptyList(); selectedTypeId = null; currentPage = 1; hasMore = true; scope.launch { gridState.scrollToItem(0) }
if (homeRecommendedItems.isNotEmpty()) { vodItems = homeRecommendedItems; loading = false; homeError = null } else { loadHome(selectedSourceKey) }
},
)
}
items(vodClasses) { c ->
SolisPillChip(
text = c.typeName,
selected = selectedTypeId == c.typeId,
onClick = {
categoryJob?.cancel(); folderStack = emptyList(); selectedTypeId = c.typeId; currentPage = 1; hasMore = true; scope.launch { gridState.scrollToItem(0) }
val sid = selectedSourceKey
val sname = sources.firstOrNull { it.key == sid }?.name ?: sid
val catCacheKey = "cat|$sid|${c.typeId}|1"
val cachedCat = getCachedCmsJson(catCacheKey)
val cachedParsed = cachedCat?.let { parseVodItems(it, sid, sname) } ?: emptyList(); if (cachedParsed.isNotEmpty()) {
    homeError = null
    vodItems = cachedParsed
    loading = false
} else categoryJob = scope.launch {
    loading = true; homeError = null
    runCatching {
        val res = withContext(Dispatchers.IO) {
            SolisNative.call("cms_category", JSONObject().apply { put("source_id", sid); put("type_id", c.typeId); put("page", 1) })
        }
        val parsed = parseVodItems(res, sid, sname); if (parsed.isNotEmpty()) putCachedCmsJson(catCacheKey, (res as? String) ?: res?.toString() ?: "")
        if (selectedTypeId == c.typeId && selectedSourceKey == sid) vodItems = parsed
}.onFailure { e -> if (e !is kotlinx.coroutines.CancellationException) { if (selectedTypeId == c.typeId && selectedSourceKey == sid) homeError = e.message; SolisNative.call("push_log", JSONObject().apply { put("level", "error"); put("message", "cms_category fail: ${e.message}") }) } }
if (selectedTypeId == c.typeId && selectedSourceKey == sid) loading = false
}
},
)
}
}
} 

        Spacer(modifier = Modifier.height(10.dp))

        BackHandler(enabled = !isPlayerActive && detailData == null && folderStack.isNotEmpty()) {
            val prev = folderStack.lastOrNull() ?: return@BackHandler
            categoryJob?.cancel()
            folderStack = folderStack.dropLast(1)
            selectedTypeId = prev.typeId
            vodItems = prev.items
            currentPage = prev.currentPage
            hasMore = prev.hasMore
            loading = false
            homeError = null
        }

        if (folderStack.isNotEmpty()) {
            val trail = folderStack.joinToString(" / ") { it.title }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .clickable {
                        val prev = folderStack.lastOrNull() ?: return@clickable
                        categoryJob?.cancel()
                        folderStack = folderStack.dropLast(1)
                        selectedTypeId = prev.typeId
                        vodItems = prev.items
                        currentPage = prev.currentPage
                        hasMore = prev.hasMore
                        loading = false
                        homeError = null
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("← 返回上级", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(trail, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            }
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SolisPosterShimmerGrid(columns = posterColumns)
            }
        } else if (vodItems.isEmpty() && homeError != null) { Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { val displayErr = homeError?.let { if (it.contains("JSONArray.length()") || it.contains("NullPointerException")) "该线路上游接口返回数据异常（空列表），请点击重试或切换其他线路" else it } ?: "加载失败"; Text(displayErr, color = MaterialTheme.colorScheme.error); Button(onClick = { loadHome(selectedSourceKey) }) { Text("重试") } } } } else if (vodItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (inlineSearchActive && inlineQuery.trim().isNotEmpty()) "未在当前线路找到对应关键词" else "输入关键词搜索或切换点播源浏览")
            }
        } else {
            val showImmersiveHero = remember(selectedTypeId, inlineSearchActive, folderStack.size, vodItems.size) {
                !TvMode.isWideRailLayout(context) &&
                    PlayerPrefs.isImmersiveHomeEnabled(context) &&
                    selectedTypeId == null &&
                    !inlineSearchActive &&
                    folderStack.isEmpty() &&
                    vodItems.size >= 4
            }
            val openVodFast: (VodItem) -> Unit = { targetItem ->
                if (targetItem.id.startsWith("msearch:", ignoreCase = true) || targetItem.id.isBlank()) {
                    onNavigateToSearch(targetItem.title)
                } else {
                    detailLoadJob?.cancel()
                    val detailCacheKey = "detail|${targetItem.sourceKey}|${targetItem.id}"
                    val cachedDetail = getCachedVodDetail(detailCacheKey)
                    if (cachedDetail != null) {
                        detailLoadingRoutes = false
                        if (onOpenDetail != null) onOpenDetail(cachedDetail) else { detailData = cachedDetail; selectedRouteIndex = 0 }
                    } else {
                        if (onOpenDetail != null) {
                            onDetailLoadingChange?.invoke(true)
                            onOpenDetail(VodDetail(id = targetItem.id, title = targetItem.title, poster = targetItem.poster, description = "", sourceKey = targetItem.sourceKey, routes = emptyList()))
                        } else {
                            detailData = VodDetail(id = targetItem.id, title = targetItem.title, poster = targetItem.poster, description = "", sourceKey = targetItem.sourceKey, routes = emptyList())
                            selectedRouteIndex = 0
                            detailLoadingRoutes = true
                        }
                        detailLoadJob = scope.launch {
                            runCatching {
                                val res = withContext(Dispatchers.IO) {
                                    SolisNative.call("cms_detail", JSONObject().apply {
                                        put("sourceKey", targetItem.sourceKey)
                                        put("id", targetItem.id)
                                        put("source_id", targetItem.sourceKey)
                                        put("vod_id", targetItem.id)
                                    })
                                }
                                val parsed = parseVodDetail(res, targetItem)
                                if (parsed.routes.isNotEmpty()) {
                                    putCachedVodDetail(detailCacheKey, parsed)
                                    if (onOpenDetail != null) onOpenDetail(parsed) else { detailData = parsed; selectedRouteIndex = 0 }
                                } else {
                                    if (onOpenDetail != null) onOpenDetail(parsed) else { detailData = parsed; selectedRouteIndex = 0 }
                                }
                            }
                            detailLoadingRoutes = false
                            onDetailLoadingChange?.invoke(false)
                        }
                    }
                }
            }
            val isTvPosterWall = remember { TvMode.isTv(context) }
            var tvGridHasFocus by remember { mutableStateOf(false) }
            var tvSelectedIdx by remember(selectedSourceKey, selectedTypeId) { mutableIntStateOf(0) }
            LaunchedEffect(tvSelectedIdx, tvGridHasFocus, vodItems.size) {
                if (isTvPosterWall && tvGridHasFocus && vodItems.isNotEmpty()) {
                    val safeIdx = tvSelectedIdx.coerceIn(0, vodItems.lastIndex)
                    if (safeIdx != tvSelectedIdx) tvSelectedIdx = safeIdx
                    runCatching { gridState.animateScrollToItem(safeIdx) }
                }
            }
            val tvGridModifier = if (isTvPosterWall) {
                Modifier
                    .fillMaxSize()
                    .onFocusChanged { st ->
                        val f = st.isFocused || st.hasFocus
                        tvGridHasFocus = f
                        if (f && vodItems.isNotEmpty() && tvSelectedIdx !in vodItems.indices) {
                            tvSelectedIdx = 0
                        }
                    }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown || !tvGridHasFocus || vodItems.isEmpty()) return@onPreviewKeyEvent false
                        val cur = tvSelectedIdx.coerceIn(0, vodItems.lastIndex)
                        val row = cur / posterColumns
                        val col = cur % posterColumns
                        when (ev.key) {
                            Key.DirectionRight -> {
                                if (cur + 1 < vodItems.size && col + 1 < posterColumns) {
                                    tvSelectedIdx = cur + 1
                                }
                                true
                            }
                            Key.DirectionLeft -> {
                                if (col > 0) {
                                    tvSelectedIdx = cur - 1
                                    true
                                } else {
                                    false
                                }
                            }
                            Key.DirectionDown -> {
                                val next = (cur + posterColumns).coerceAtMost(vodItems.lastIndex)
                                if (next != cur) tvSelectedIdx = next
                                true
                            }
                            Key.DirectionUp -> {
                                if (row > 0) {
                                    tvSelectedIdx = cur - posterColumns
                                    true
                                } else {
                                    false
                                }
                            }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                openVodFast(vodItems[cur])
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable()
            } else {
                Modifier.fillMaxSize()
            }
            Box(modifier = tvGridModifier) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(posterColumns),
                contentPadding = PaddingValues(if (isTvPosterWall) 6.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
                state = gridState
            ) {
                if (showImmersiveHero) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "immersive_hero_banner") {
                        val heroItems = remember(vodItems) { vodItems.take(5) }
                        val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { heroItems.size })
                        LaunchedEffect(heroItems.size) {
                            while (heroItems.size > 1) {
                                kotlinx.coroutines.delay(4500L)
                                if (!pagerState.isScrollInProgress) {
                                    pagerState.animateScrollToPage((pagerState.currentPage + 1) % heroItems.size)
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            androidx.compose.foundation.pager.HorizontalPager(
                                state = pagerState,
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                pageSpacing = 10.dp,
                                modifier = Modifier.fillMaxWidth().height(216.dp)
                            ) { page ->
                                val hItem = heroItems[page]
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(22.dp))
                                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                                        .clickable { openVodFast(hItem) }
                                ) {
                                    AsyncImage(
                                        model = buildPosterRequest(context, hItem.poster),
                                        contentDescription = hItem.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        Color.Black.copy(alpha = 0.08f),
                                                        Color.Black.copy(alpha = 0.35f),
                                                        Color.Black.copy(alpha = 0.88f)
                                                    )
                                                )
                                            )
                                    )
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = hItem.title,
                                            color = Color.White,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (hItem.remarks.isNotBlank()) {
                                                Surface(
                                                    shape = RoundedCornerShape(50),
                                                    color = Color.White.copy(alpha = 0.16f)
                                                ) {
                                                    Text(
                                                        text = hItem.remarks,
                                                        color = Color.White.copy(alpha = 0.92f),
                                                        fontSize = 11.sp,
                                                        maxLines = 1,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.weight(1f))
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(
                                                        Brush.horizontalGradient(
                                                            listOf(
                                                                MaterialTheme.colorScheme.primary,
                                                                MaterialTheme.colorScheme.tertiary
                                                            )
                                                        )
                                                    )
                                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.PlayArrow,
                                                    contentDescription = "马上看",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "马上看",
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                repeat(heroItems.size) { idx ->
                                    val active = pagerState.currentPage == idx
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 3.dp)
                                            .height(5.dp)
                                            .width(if (active) 18.dp else 5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (active) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                            )
                                    )
                                }
                            }
                        }
                    }
                    if (vodItems.size >= 8) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "immersive_hot_strip") {
                            val hotList = remember(vodItems) { vodItems.drop(1).take(10) }
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .height(16.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                    Text(
                                        text = "热播推荐",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp)
                                ) {
                                    items(hotList) { hot ->
                                        Column(
                                            modifier = Modifier
                                                .width(104.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { openVodFast(hot) }
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(0.72f)
                                                    .clip(RoundedCornerShape(12.dp))
                                            ) {
                                                AsyncImage(
                                                    model = buildPosterRequest(context, hot.poster),
                                                    contentDescription = hot.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                if (hot.remarks.isNotBlank()) {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = Color.Black.copy(alpha = 0.68f),
                                                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                                    ) {
                                                        Text(
                                                            text = hot.remarks,
                                                            color = Color.White,
                                                            fontSize = 9.sp,
                                                            maxLines = 1,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = hot.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "immersive_guess_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(16.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.tertiary)
                            )
                            Text(
                                text = "猜你想看",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                itemsIndexed(vodItems, key = { idx, item -> "${item.sourceKey}_${item.id}_$idx" }, contentType = { _, _ -> "vod_card" }) { idx, item ->
                    val cardFocused = isTvPosterWall && tvGridHasFocus && idx == tvSelectedIdx
                    val cardBounceScale by animateFloatAsState(
                        targetValue = if (cardFocused) 1.06f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        label = "tv_card_bounce"
                    )
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .scale(cardBounceScale)
                            .then(
                                if (isTvPosterWall) {
                                    Modifier.pointerInput(item.id) {
                                        detectTapGestures(onTap = { openVodFast(item) })
                                    }
                                } else {
                                    Modifier.clickable {
                                        if (item.vodTag.equals("folder", ignoreCase = true)) {
                                            val sid = item.sourceKey.ifBlank { selectedSourceKey }
                                            val sname = sources.firstOrNull { it.key == sid }?.name ?: sid
                                            val snapshot = HomeFolderSnapshot(
                                                sourceKey = sid,
                                                typeId = selectedTypeId,
                                                title = item.title,
                                                items = vodItems,
                                                currentPage = currentPage,
                                                hasMore = hasMore
                                            )
                                            folderStack = folderStack + snapshot
                                            selectedTypeId = item.id
                                            currentPage = 1
                                            hasMore = true
                                            categoryJob?.cancel()
                                            scope.launch { gridState.scrollToItem(0) }
                                            categoryJob = scope.launch {
                                                loading = true
                                                homeError = null
                                                runCatching {
                                                    val res = withContext(Dispatchers.IO) {
                                                        SolisNative.call("cms_category", JSONObject().apply {
                                                            put("source_id", sid)
                                                            put("sourceKey", sid)
                                                            put("type_id", item.id)
                                                            put("typeId", item.id)
                                                            put("page", 1)
                                                        })
                                                    }
                                                    val parsed = parseVodItems(res, sid, sname)
                                                    if (selectedTypeId == item.id && selectedSourceKey == sid) {
                                                        vodItems = parsed
                                                        hasMore = parsed.isNotEmpty()
                                                    }
                                                }.onFailure { e ->
                                                    if (e !is kotlinx.coroutines.CancellationException && selectedTypeId == item.id) {
                                                        homeError = e.message
                                                    }
                                                }
                                                if (selectedTypeId == item.id) loading = false
                                            }
                                            return@clickable
                                        }
                                        if (item.id.startsWith("msearch:", ignoreCase = true)) {
                                            onNavigateToSearch(item.title)
                                            return@clickable
                                        }
                                                       val curSrcName = sources.firstOrNull { it.key == item.sourceKey }?.name ?: ""
                                               val isConfigAction = item.id.trim().startsWith("{") ||
                    item.id.startsWith("action", ignoreCase = true) ||
                    curSrcName.contains("配置") ||
                    curSrcName.contains("设置") ||
                    curSrcName.contains("中心")
                if (isConfigAction) {
                    MainActivity.configActionGuardUntilMs = System.currentTimeMillis() + 3500L
                    scope.launch {
                        runCatching {
                            val res = withContext(Dispatchers.IO) {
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
                            val parsed = parseVodDetail(res, item)
                            if (parsed.routes.isNotEmpty()) {
                                onOpenDetail?.invoke(parsed) ?: run { detailData = parsed }
                            } else {
                                val json = when (res) { is JSONObject -> res; is String -> if (res.isNotBlank()) runCatching { JSONObject(res) }.getOrNull() else null; else -> null }
                                val text = listOfNotNull(
                                    json?.optString("msg")?.takeIf { it.isNotBlank() },
                                    json?.optString("error")?.takeIf { it.isNotBlank() },
                                    parsed.description.takeIf { it.isNotBlank() }
                                ).firstOrNull()?.trim()
                                if (!text.isNullOrEmpty()) {
                                    withContext(Dispatchers.Main) {
                                        android.widget.Toast.makeText(
                                            context,
                                            text.take(160),
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        }
                    }
                    return@clickable
                }
                detailLoadJob?.cancel()
                val detailCacheKey = "detail|${item.sourceKey}|${item.id}"
                val cachedDetail = getCachedVodDetail(detailCacheKey)
                if (cachedDetail != null) {
                    detailLoadingRoutes = false
                    if (onOpenDetail != null) {
                        onOpenDetail(cachedDetail)
                    } else {
                        detailData = cachedDetail
                        selectedRouteIndex = 0
                    }
                    return@clickable
                }
                if (onOpenDetail != null) {
                    onDetailLoadingChange?.invoke(true)
                    onOpenDetail(
                        VodDetail(
                            id = item.id,
                            title = item.title,
                            poster = item.poster,
                            description = "",
                            sourceKey = item.sourceKey,
                            routes = emptyList()
                        )
                    )
                } else {
                    detailData = VodDetail(
                        id = item.id,
                        title = item.title,
                        poster = item.poster,
                        description = "",
                        sourceKey = item.sourceKey,
                        routes = emptyList()
                    )
                    selectedRouteIndex = 0
                    detailLoadingRoutes = true
                }
                detailLoadJob = scope.launch { 
                                    if (onOpenDetail == null) loading = true
                                    try {
                                        val detailCacheKey = "detail|${item.sourceKey}|${item.id}"
                                val res = withContext(Dispatchers.IO) {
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
                                        val parsed = parseVodDetail(res, item)
                                                val isSearchOnly = parsed.routes.isNotEmpty() && parsed.routes.all { r ->
                                                    r.name.contains("搜索") || r.name.equals("msearch", ignoreCase = true) ||
                                                        r.episodes.all { ep -> ep.url.isBlank() || ep.url.startsWith("msearch:", ignoreCase = true) || ep.url.contains("douban.com/subject/", ignoreCase = true) || ep.url == parsed.title }
                                                }
                                                if (isSearchOnly) {
                                                    detailLoadingRoutes = false; detailData = null; onNavigateToSearch(parsed.title.ifBlank { item.title })
                                                } else if (onOpenDetail != null) {
                                                    if (parsed.routes.isNotEmpty()) putCachedVodDetail(detailCacheKey, parsed); detailLoadingRoutes = false; onOpenDetail(parsed)
                                                } else {
                                                    if (parsed.routes.isNotEmpty()) putCachedVodDetail(detailCacheKey, parsed); detailLoadingRoutes = false; detailData = parsed
                                        selectedRouteIndex = 0
                                                }
                                    } catch (e: Throwable) {
                                        if (e is kotlinx.coroutines.CancellationException) throw e; detailLoadingRoutes = false; Toast.makeText(context, "获取详情失败: ${e.message}", Toast.LENGTH_SHORT).show()
                                    } finally {
                                        loading = false; onDetailLoadingChange?.invoke(false)
                                    }
                                }
                            }
                            }
                            ),
shape = RoundedCornerShape(16.dp),
border = if (cardFocused) BorderStroke(4.dp, Color.White) else BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
colors = CardDefaults.cardColors(containerColor = if (cardFocused) Color(0xFF00E5B0) else MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = if (isTvPosterWall) 0.dp else 2.dp)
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
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}
Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
    Text(
        text = item.title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        fontWeight = FontWeight.Bold,
        color = if (cardFocused) Color(0xFF042219) else MaterialTheme.colorScheme.onSurface
    )
}
                        }
                    }
                }
                    if (loadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
   }
            }
        }
    }

    if (!isPlayerActive && onOpenDetail == null) detailData?.let { detail ->
        androidx.compose.runtime.key(androidx.compose.ui.platform.LocalConfiguration.current.orientation) { Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            BackHandler { detailLoadJob?.cancel(); detailLoadingRoutes = false; detailData = null }
            VodDetailFullScreen(
                detail = detail, isLoadingRoutes = detailLoadingRoutes,
                onBack = { detailLoadJob?.cancel(); detailLoadingRoutes = false; detailData = null },
                onPlayEpisode = { routeName, eps, idx ->
                    onPlayVod(
                        PlayerSession(
                            title = "${detail.title} - ${eps[idx].name}",
                            isLive = false,
                            sourceKey = detail.sourceKey,
                            vodId = detail.id,
                            routeName = routeName,
                            episodes = eps,
                            currentIndex = idx,
                            directUrl = eps[idx].url,
                            poster = detail.poster,
                            routes = detail.routes
                        )
                    )
                },
                onQuickSearch = { kw ->
                    detailData = null
                    onNavigateToSearch(kw)
                }
            )
        } }
        /*     AlertDialog(
            onDismissRequest = { detailData = null },
            title = { Text(detail.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (detail.description.isNotBlank()) {
                        Text(
                            text = detail.description,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    if (detail.routes.isNotEmpty()) {
                        Row(
                                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    detail.routes.forEachIndexed { idx, route ->
                                                        FilterChip(
                                                            selected = selectedRouteIndex == idx,
                                                            onClick = { selectedRouteIndex = idx },
                                                            label = { Text(route.name) }
                                                        )
                                                    }
                                                }
                        Spacer(modifier = Modifier.height(8.dp))
                        val currentRoute = detail.routes.getOrNull(selectedRouteIndex)
                        currentRoute?.episodes?.forEachIndexed { epIdx, ep ->
                            OutlinedButton(
                                onClick = {
                                    detailData = null
                                    onPlayVod(
                                        PlayerSession(
                                            title = "${detail.title} - ${ep.name}",
                                            isLive = false,
                                            sourceKey = detail.sourceKey,
                                            vodId = detail.id,
                                            routeName = currentRoute.name,
                                            episodes = currentRoute.episodes,
                                            currentIndex = epIdx,
                                            directUrl = ep.url
                                        )
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                            ) {
                                Text(ep.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else {
                        Text("暂无可播放线路")
Spacer(modifier = Modifier.height(8.dp))
Button(onClick ={  detailData = null; onNavigateToSearch(detail.title) }) {
Text("全网聚合搜索")
}
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailData = null }) {
                    Text("关闭")
                }
            }
        ) */
    }
}
@OptIn(ExperimentalLayoutApi::class)

@Composable
fun LiveScreen(
    onPlayChannel: (LiveChannel, List<LiveChannel>, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var liveSources by remember { mutableStateOf<List<LiveSource>>(emptyList()) }
    var selectedLiveKey by remember { mutableStateOf("") }
    var channels by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var globalLiveUa by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var selectedChannelGroup by remember { mutableStateOf<String?>(null) }
    var liveSourcesExpanded by remember { mutableStateOf(false) }
    var liveGroupsExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        loading = true
        try {
            val settingsObj = SolisNative.call("get_settings") as? JSONObject
            globalLiveUa = settingsObj?.optString("live_user_agent").orEmpty().trim()
            val res = SolisNative.call("list_lives")
            val list = parseLiveSources(res)
            liveSources = list
            if (list.isNotEmpty()) {
                selectedLiveKey = list.first().key
                val chRes = SolisNative.call(
                    "live_fetch_channels",
                    JSONObject().apply {
                        put("key", list.first().key)
                        put("url", list.first().url)
                        put("live_id", list.first().key)
                    }
                )
                channels = parseLiveChannels(chRes)
            }
        } catch (e: Throwable) {
            Toast.makeText(context, "加载频道失败: ${e.message}", Toast.LENGTH_SHORT).show()
        } finally {
            loading = false
        }
    }

    val nameCounts = liveSources.groupingBy { it.name }.eachCount()
    val nameSeen = mutableMapOf<String, Int>()
    val sourceItems = liveSources.map { src ->
        val seq = (nameSeen[src.name] ?: 0) + 1
        nameSeen[src.name] = seq
        src to (if ((nameCounts[src.name] ?: 0) > 1) "${src.name} ($seq)" else src.name)
    }
    val visibleSources = if (liveSourcesExpanded || sourceItems.size <= 3) sourceItems else sourceItems.take(3)
    val sourceRows = visibleSources.chunked(3)

    val groups = channels.map { it.group.ifBlank { "默认分组" } }.distinct()
    val filteredChannels = if (selectedChannelGroup == null) channels else channels.filter { it.group.ifBlank { "默认分组" } == selectedChannelGroup }
    val groupItems: List<Pair<String?, String>> = listOf(null to "全部 (${channels.size})") + groups.map { it to it }
    val visibleGroups = if (liveGroupsExpanded || groupItems.size <= 3) groupItems else groupItems.take(3)
    val groupRows = visibleGroups.chunked(3)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "live_header") {
            Text("IPTV 直播", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        if (liveSources.isNotEmpty()) {
            items(sourceRows.size, key = { idx -> "src_row_$idx" }) { rowIdx ->
                val rowItems = sourceRows[rowIdx]
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { (src, displayName) ->
                        FilterChip(
                            modifier = Modifier.weight(1f),
                            selected = src.key == selectedLiveKey,
                            onClick = {
                                selectedLiveKey = src.key
                                selectedChannelGroup = null
                                liveGroupsExpanded = false
                                scope.launch {
                                    loading = true
                                    try {
                                        val chRes = SolisNative.call(
                                            "live_fetch_channels",
                                            JSONObject().apply {
                                                put("key", src.key)
                                                put("url", src.url)
                                                put("live_id", src.key)
                                            }
                                        )
                                        channels = parseLiveChannels(chRes)
                                    } catch (e: Throwable) {
                                        Toast.makeText(context, "加载频道失败: ${e.message}", Toast.LENGTH_SHORT).show()
                                    } finally {
                                        loading = false
                                    }
                                }
                            },
                            label = { Text(displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (sourceItems.size > 3) {
                item(key = "src_expand_toggle") {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        TextButton(
                            onClick = { liveSourcesExpanded = !liveSourcesExpanded },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.align(Alignment.CenterEnd)
                        ) {
                            Text(if (liveSourcesExpanded) "收起 ▲" else "展开 (+${sourceItems.size - 3}) ▼")
                        }
                    }
                }
            }
        }

        if (loading) {
            item(key = "live_loading") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (channels.isEmpty()) {
            item(key = "live_empty") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("暂无直播频道，请在设置中导入订阅")
                }
            }
        } else {
            items(groupRows.size, key = { idx -> "grp_row_$idx" }) { rowIdx ->
                val rowItems = groupRows[rowIdx]
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { (grpKey, grpLabel) ->
                        FilterChip(
                            modifier = Modifier.weight(1f),
                            selected = selectedChannelGroup == grpKey,
                            onClick = { selectedChannelGroup = grpKey },
                            label = { Text(grpLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (groupItems.size > 3) {
                item(key = "grp_expand_toggle") {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        TextButton(
                            onClick = { liveGroupsExpanded = !liveGroupsExpanded },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.align(Alignment.CenterEnd)
                        ) {
                            Text(if (liveGroupsExpanded) "收起 ▲" else "展开 (+${groupItems.size - 3}) ▼")
                        }
                    }
                }
            }

            items(filteredChannels) { channel ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val targetName = channel.name.trim()
                            val sameGroupBackups = channels.filter {
                                it !== channel && it.name.trim() == targetName &&
                                    it.group == channel.group && (it.url != channel.url || it.ua != channel.ua)
                            }
                            val otherGroupBackups = channels.filter {
                                it !== channel && it.name.trim() == targetName &&
                                    it.group != channel.group && (it.url != channel.url || it.ua != channel.ua)
                            }
                            onPlayChannel(channel, sameGroupBackups + otherGroupBackups, globalLiveUa)
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(channel.name, fontWeight = FontWeight.Medium)
                            if (channel.group.isNotBlank()) {
                                Text(
                                    text = channel.group,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Icon(Icons.Default.PlayArrow, contentDescription = "播放")
                    }
                }
            }
        }
    }
}

@Composable
fun HistoryScreen(
    onResumeVod: (LibraryEntry) -> Unit,
    onNavigateToSearch: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var history by remember { mutableStateOf<List<LocalHistoryItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var subTab by remember { mutableStateOf(0) }

    fun refresh() {
        scope.launch {
            loading = true
            try {
                history = withContext(Dispatchers.IO) { PlayerPrefs.listWatchHistory(context) }
                // local watch history
            } catch (e: Throwable) {
                Toast.makeText(context, "加载历史失败: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("历史记录", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (history.isNotEmpty()) {
                TextButton(
                    onClick = {
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) { PlayerPrefs.clearWatchHistory(context) }
                            }
                            history = emptyList()
                        }
                    }
                ) {
                    Text("清空历史")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(selected = subTab == 0, onClick = { subTab = 0 }, label = { Text("观看历史") }); FilterChip(selected = subTab == 1, onClick = { subTab = 1 }, label = { Text("我的收藏") }) }
        Spacer(modifier = Modifier.height(8.dp))
        if (subTab == 1) {
            FavoritesListSection(onQuickSearch = onNavigateToSearch)
            } else if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (history.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("暂无播放历史", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val latest = history.firstOrNull()
            if (latest != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            onResumeVod(LibraryEntry(id = latest.vodId, title = latest.title, poster = latest.poster, sourceKey = latest.sourceKey, episodeName = latest.episodeName, playUrl = latest.episodeUrl, positionMs = latest.positionMs))
                        }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "继续观看", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "继续观看 · ${latest.title}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val resumeSub = buildString {
                                if (latest.episodeName.isNotBlank()) append(latest.episodeName)
                                if (latest.positionMs > 0L) {
                                    if (isNotEmpty()) append(" · ")
                                    append("看到 ${formatTimeMs(latest.positionMs)}")
                                }
                            }.ifBlank { "点击立即续播" }
                            Text(
                                text = resumeSub,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(history) { item ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onResumeVod(LibraryEntry(id = item.vodId, title = item.title, poster = item.poster, sourceKey = item.sourceKey, episodeName = item.episodeName, playUrl = item.episodeUrl, positionMs = item.positionMs)) }
                    ) {
                        Column {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                AsyncImage(
                                    model = buildPosterRequest(context, item.poster),
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(0.72f)
                                )
                                if (item.durationMs > 0) {
                                    val progress = (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                                    )
                                }
                            }
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(
                                    text = item.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                val sub = if (item.durationMs > 0 && item.positionMs > 0) {
                                    val pct = ((item.positionMs * 100L) / item.durationMs).coerceIn(0L, 100L)
                                    "看到 ${formatTimeMs(item.positionMs)} (${pct}%)"
                                } else {
                                    item.episodeName
                                }
                                Text(
                                    text = sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(
    onResumeVod: (LibraryEntry) -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) }
    var historyList by remember { mutableStateOf<List<LibraryEntry>>(emptyList()) }
    var favoritesList by remember { mutableStateOf<List<LibraryEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(subTab) {
        loading = true
        runCatching {
            val hRes = SolisNative.call("list_history")
            historyList = parseLibraryEntries(hRes)
            val fRes = SolisNative.call("list_favorites")
            favoritesList = parseLibraryEntries(fRes)
        }
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        TabRow(selectedTabIndex = subTab) {
            Tab(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                text = { Text("观看历史") }
            )
            Tab(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                text = { Text("我的收藏") }
            )
        }
        Spacer(modifier = Modifier.height(10.dp))

        androidx.compose.animation.AnimatedContent(
            targetState = subTab,
            transitionSpec = {
                val dur = 220
                if (targetState > initialState) {
                    (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(dur)) +
                        androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(dur)) { it / 10 })
                        .togetherWith(
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) +
                                androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(160)) { -it / 12 }
                        )
                } else {
                    (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(dur)) +
                        androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(dur)) { -it / 10 })
                        .togetherWith(
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) +
                                androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(160)) { it / 12 }
                        )
                }
            },
            label = "history_subtab_fx"
        ) { activeSubTab ->
            val items = if (activeSubTab == 0) historyList else favoritesList
            if (loading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (items.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (activeSubTab == 0) "暂无观看历史" else "暂无收藏影片")
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(items) { entry ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onResumeVod(entry) }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = buildPosterRequest(LocalContext.current, entry.poster),
                                contentDescription = entry.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 64.dp, height = 88.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (entry.episodeName.isNotBlank()) {
                                    Text(
                                        text = "续播: ${entry.episodeName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (activeSubTab == 0) Icons.Default.PlayArrow else Icons.Default.Favorite,
                                contentDescription = "续播"
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

private fun saveTextToDownloads(context: Context, fileName: String, content: String, mimeType: String = "text/plain"): String {
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
val values = ContentValues().apply {
put(MediaStore.Downloads.DISPLAY_NAME, fileName)
put(MediaStore.Downloads.MIME_TYPE, mimeType)
put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SolisReel")
put(MediaStore.Downloads.IS_PENDING, 1)
}
val resolver = context.contentResolver
val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("Failed to create MediaStore entry")
resolver.openOutputStream(uri)?.use { out ->
out.write(content.toByteArray())
} ?: throw IllegalStateException("Failed to open output stream")
values.clear()
values.put(MediaStore.Downloads.IS_PENDING, 0)
resolver.update(uri, values, null, null)
return "Download/SolisReel/$fileName"
} else {
@Suppress("DEPRECATION")
val file = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SolisReel/$fileName")
file.parentFile?.mkdirs()
file.writeText(content)
return "Download/SolisReel/$fileName"
}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    themeName: String,
    fontScale: Float,
    posterColumns: Int,
    onThemeChange: (String) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onPosterColumnsChange: (Int) -> Unit,
    onSourcesUpdated: () -> Unit = {},
    customBgPath: String,
    bgScrimAlpha: Float,
    onCustomBgPathChange: (String) -> Unit,
    onBgScrimAlphaChange: (Float) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val themes = listOf("dark", "midnight", "twilight", "emerald", "light", "paper", "sakura", "mint_light", "sky_light")
    val bgPicker = rememberLauncherForActivityResult(contract = ActivityResultContracts.GetContent()) { uri -> if (uri != null) { val saved = SolisBgPrefs.copyUriToCustomBg(context, uri); if (saved != null) { onCustomBgPathChange(saved); Toast.makeText(context, "已设置自定义背景图", Toast.LENGTH_SHORT).show() } else { Toast.makeText(context, "背景图读取失败", Toast.LENGTH_SHORT).show() } } }
    var subscriptionName by remember { mutableStateOf("") }
    var showDriveWebDialog by remember { mutableStateOf(false) }
    var showUcTvQrDialog by remember { mutableStateOf(false) }
    var managerRefreshKey by remember { mutableIntStateOf(0) }
    var pendingLocalFile by remember { mutableStateOf<Pair<String, String>?>(null) }
    var existingGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(managerRefreshKey) { existingGroups = loadVodSources().map { it.group }.distinct() }
    val localSourceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    var displayName = "source_${System.currentTimeMillis()}.json"
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                val name = cursor.getString(idx)
                                if (!name.isNullOrBlank()) displayName = name
                            }
                        }
                    }
                   val resolvedPath = resolveLocalImportPath(context, uri, displayName)
                    pendingLocalFile = Pair(displayName, resolvedPath)
                }.onFailure {
                    Toast.makeText(context, "本地导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
pendingLocalFile?.let { (fileName, localPath) ->
        LocalImportModeDialog(
fileName = fileName,
existingGroups = existingGroups,
onDismiss = { pendingLocalFile = null },
onConfirm = { targetGroup ->
pendingLocalFile = null
scope.launch {
runCatching {
val res = SolisNative.call("import_subscription", JSONObject().apply {
put("input", localPath)
if (!targetGroup.isNullOrBlank()) { put("custom_name", targetGroup) }
}) as? JSONObject
val obj = res ?: JSONObject()
val totalSources = obj.optInt("source_count", obj.optInt("sources_added", 0))
val spiders = obj.optInt("spider_jar_count", 0) + obj.optInt("spider_js_count", 0) + obj.optInt("spider_py_count", 0)
val lives = obj.optInt("live_count", obj.optInt("lives_added", 0))
Toast.makeText(context, "导入成功：点播 $totalSources（含蜘蛛 $spiders）/ 直播 $lives", Toast.LENGTH_LONG).show()
managerRefreshKey++
onSourcesUpdated()
}.onFailure {
Toast.makeText(context, "本地导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
}
}
}
)
}
    var subscriptionUrl by remember { mutableStateOf("") }
    var driveType by remember { mutableStateOf("quark") }
    var driveCookie by remember { mutableStateOf("") }
    var backupJson by remember { mutableStateOf("") }
    var showBackupDialog by remember { mutableStateOf(false) }; val backupFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: "" }.onSuccess { text -> if (text.isNotBlank()) { backupJson = text; Toast.makeText(context, "已读取备份文件", Toast.LENGTH_SHORT).show() } }.onFailure { Toast.makeText(context, "读取备份文件失败: ${it.message}", Toast.LENGTH_SHORT).show() } } }
    var settingsTab by remember { mutableIntStateOf(0) }
    var driveCookiesMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showManualDriveDialog by remember { mutableStateOf(false) }
    var manualDriveKey by remember { mutableStateOf("quark") }
    var manualDriveName by remember { mutableStateOf("夸克网盘") }

    LaunchedEffect(Unit) {
       runCatching {  SolisNative.call("get_drive_cookies") }.onSuccess { res ->
            val obj = (res as? JSONObject)?.optJSONObject("cookies") ?: (res as? JSONObject)
            if (obj != null) {
                val map = mutableMapOf<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k, "")
                    if (v.isNotBlank()) map[k] = v
                }
                driveCookiesMap = map
            }
        }
    val diskCookies = AndroidSpiderBridge.readDriveCookiesFromDisk(context); val merged = driveCookiesMap.toMutableMap(); var hasNew = false; diskCookies.forEach { (k, v) -> if (v.isNotBlank() && merged[k] != v) { merged[k] = v; hasNew = true } }; if (hasNew) { driveCookiesMap = merged; runCatching { SolisNative.call("save_settings", JSONObject().apply { put("drive_cookies", JSONObject().apply { merged.forEach { (k, v) -> put(k, v) } }) }) } }
    }
    LaunchedEffect(settingsTab) { if (settingsTab == 2) { val diskCookies = AndroidSpiderBridge.readDriveCookiesFromDisk(context); val merged = driveCookiesMap.toMutableMap(); var hasNew = false; diskCookies.forEach { (k, v) -> if (v.isNotBlank() && merged[k] != v) { merged[k] = v; hasNew = true } }; if (hasNew) { driveCookiesMap = merged; runCatching { SolisNative.call("save_settings", JSONObject().apply { put("drive_cookies", JSONObject().apply { merged.forEach { (k, v) -> put(k, v) } }) }) } } } }
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
       Text("所有数据都只保存在这台设备上", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val tabTitles = listOf("外观与播放", "订阅与源", "网盘账户", "数据与日志", "关于")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabTitles.indices.forEach { idx ->
                SolisPillChip(
                    text = tabTitles[idx],
                    selected = settingsTab == idx,
                    fontSize = 15.sp,
                    horizontalPadding = 18.dp,
                    verticalPadding = 10.dp,
                    onClick = { settingsTab = idx }
                )
            }
        }
        HorizontalDivider()
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        when (settingsTab) {
            0 -> {
        val settingsCfg = androidx.compose.ui.platform.LocalConfiguration.current
        val themeCols = if (settingsCfg.screenWidthDp >= 600) 4 else 3
        Text("外观排版", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        SolisUniformChipGrid(
            columns = themeCols,
            items = SOLIS_THEMES.map { spec ->
                SolisUniformChipItem(
                    label = spec.name,
                    selected = themeName == spec.id,
                    dotColor = spec.previewColor,
                    onClick = { onThemeChange(spec.id) }
                )
            }
        )
        Text("自定义背景与动态极光", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { bgPicker.launch("image/*") }, modifier = Modifier.weight(1f)) { Text("选择相册背景图", fontSize = 13.sp, maxLines = 1) }
            OutlinedButton(onClick = { SolisBgPrefs.setCustomBgPath(context, ""); onCustomBgPathChange("") }, enabled = customBgPath.isNotBlank(), modifier = Modifier.weight(1f)) { Text("恢复动态极光", fontSize = 13.sp, maxLines = 1) }
        }
        Text("背景通透度", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SolisUniformChipGrid(
            columns = 3,
            items = listOf(0.58f to "通透 58%", 0.76f to "均衡 76%", 0.88f to "沉浸 88%").map { (alpha, label) ->
                SolisUniformChipItem(
                    label = label,
                    selected = kotlin.math.abs(bgScrimAlpha - alpha) < 0.02f,
                    onClick = { SolisBgPrefs.setBgScrimAlpha(context, alpha); onBgScrimAlphaChange(alpha) }
                )
            }
        )

        Text("全局字体缩放：${"%.2f".format(fontScale)}x", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SolisUniformChipGrid(
            columns = 4,
            items = listOf(0.85f, 0.90f, 1.00f, 1.10f, 1.20f, 1.30f, 1.40f).map { scale ->
                SolisUniformChipItem(
                    label = "${"%.2f".format(scale)}x",
                    selected = kotlin.math.abs(fontScale - scale) < 0.01f,
                    onClick = { onFontScaleChange(scale) }
                )
            }
        )

        Text("封面网格列数：$posterColumns 列", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SolisUniformChipGrid(
            columns = 5,
            items = listOf(2, 3, 4, 5, 6).map { cols ->
                SolisUniformChipItem(
                    label = "${cols}列",
                    selected = posterColumns == cols,
                    onClick = { onPosterColumnsChange(cols) }
                )
            }
        )

        var immersiveHome by remember { mutableStateOf(PlayerPrefs.isImmersiveHomeEnabled(context)) }
        var longPressSpd by remember { mutableStateOf(PlayerPrefs.getLongPressSpeed(context)) }
        var seekStepSec by remember { mutableStateOf(PlayerPrefs.getSeekStepSec(context)) }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("沉浸式首页轮播", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text("首页顶部显示 Hero 轮播大卡与热播推荐条", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = immersiveHome,
                onCheckedChange = {
                    immersiveHome = it
                    PlayerPrefs.setImmersiveHomeEnabled(context, it)
                }
            )
        }

        Text("长按倍速：${longPressSpd}x", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SolisUniformChipGrid(
            columns = 4,
            items = listOf(1.5f, 2.0f, 2.5f, 3.0f).map { spd ->
                SolisUniformChipItem(
                    label = "${spd}x",
                    selected = kotlin.math.abs(longPressSpd - spd) < 0.05f,
                    onClick = {
                        longPressSpd = spd
                        PlayerPrefs.setLongPressSpeed(context, spd)
                    }
                )
            }
        )

        Text("滑动快进/快退步长：$seekStepSec 秒", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SolisUniformChipGrid(
            columns = 4,
            items = listOf(15, 30, 60, 120).map { sec ->
                SolisUniformChipItem(
                    label = "${sec}秒",
                    selected = seekStepSec == sec,
                    onClick = {
                        seekStepSec = sec
                        PlayerPrefs.setSeekStepSec(context, sec)
                    }
                )
            }
        )

        Button(
            onClick = {
                scope.launch {
                    runCatching {
                        SolisNative.call(
                            "save_settings",
                            JSONObject().apply {
                                put("theme", themeName)
                                put("fontScale", fontScale.toDouble())
                                put("posterColumns", posterColumns)
                            }
                        )
                        Toast.makeText(context, "外观设置已保存", Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        Toast.makeText(context, "保存失败: ${it.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("保存外观设置")
        }
                HorizontalDivider()
        MobilePlayerSettingsCard()
        if (!TvMode.isTv(context) && !TvMode.isCar(context)) {
                HorizontalDivider()
        Text("第三方下载软件", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("配置后，在播放界面点击「下载」将直接调用手机上的下载软件（如 ADM / 1DM / 迅雷 / Aria2 等）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        var extDownloaders by remember { mutableStateOf(PlayerPrefs.listExternalDownloaders(context)) }
        var dlNameInput by remember { mutableStateOf("") }
        var dlPkgInput by remember { mutableStateOf("") }
        var showInstalledDlDialog by remember { mutableStateOf(false) }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showInstalledDlDialog = true }, modifier = Modifier.weight(1f)) { Text("选择已安装软件") }
            OutlinedButton(
                onClick = {
                    val pkg = dlPkgInput.trim()
                    if (pkg.isEmpty()) {
                        Toast.makeText(context, "请先输入或选择应用包名", Toast.LENGTH_SHORT).show()
                    } else {
                        val name = dlNameInput.trim().ifEmpty { pkg.substringAfterLast('.') }
                        val next = extDownloaders + ExternalDownloaderApp(
                            id = "dl_" + System.currentTimeMillis(),
                            name = name,
                            packageName = pkg,
                            isDefault = extDownloaders.isEmpty(),
                        )
                        PlayerPrefs.saveExternalDownloaders(context, next)
                        extDownloaders = next
                        dlNameInput = ""
                        dlPkgInput = ""
                        Toast.makeText(context, "已添加 $name", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("添加到列表") }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = dlNameInput, onValueChange = { dlNameInput = it }, label = { Text("名称（如 ADM / 1DM）") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(value = dlPkgInput, onValueChange = { dlPkgInput = it }, label = { Text("包名（如 com.dv.adm）") }, modifier = Modifier.weight(1.3f), singleLine = true)
        }
        if (extDownloaders.isEmpty()) {
            Text("暂未添加第三方下载软件，点击「选择已安装软件」可快速导入。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            extDownloaders.forEach { item ->
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (item.isDefault) "${item.name}（默认）" else item.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(item.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!item.isDefault) {
                            TextButton(onClick = {
                                val next = extDownloaders.map { it.copy(isDefault = it.id == item.id) }
                                PlayerPrefs.saveExternalDownloaders(context, next)
                                extDownloaders = next
                            }) { Text("设为默认") }
                        }
                        TextButton(onClick = {
                            var next = extDownloaders.filter { it.id != item.id }
                            if (next.isNotEmpty() && next.none { it.isDefault }) {
                                next = next.mapIndexed { idx, app -> if (idx == 0) app.copy(isDefault = true) else app }
                            }
                            PlayerPrefs.saveExternalDownloaders(context, next)
                            extDownloaders = next
                        }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        if (showInstalledDlDialog) {
            val installedCandidates = remember(showInstalledDlDialog) {
                runCatching {
                    val pm = context.packageManager
                    val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    val allApps = pm.queryIntentActivities(mainIntent, 0)
                    val kw = listOf("adm", "1dm", "idm", "download", "xunlei", "thunder", "aria2", "seal", "quark", "ucmobile", "torrent", "fdm", "motrix", "下载", "迅雷", "夸克", "浏览器")
                    allApps.mapNotNull { ri ->
                        val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                        if (pkg == context.packageName) return@mapNotNull null
                        val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
                        Triple(label, pkg, kw.any { pkg.lowercase().contains(it) || label.lowercase().contains(it) })
                    }.distinctBy { it.second }.sortedWith(compareByDescending<Triple<String, String, Boolean>> { it.third }.thenBy { it.first })
                }.getOrDefault(emptyList())
            }
            AlertDialog(
                onDismissRequest = { showInstalledDlDialog = false },
                title = { Text("选择已安装的下载软件") },
                text = {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(installedCandidates) { (appName, pkg, recommended) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (extDownloaders.none { it.packageName == pkg }) {
                                        val next = extDownloaders + ExternalDownloaderApp("dl_" + System.currentTimeMillis(), appName, pkg, extDownloaders.isEmpty())
                                        PlayerPrefs.saveExternalDownloaders(context, next)
                                        extDownloaders = next
                                        Toast.makeText(context, "已添加 $appName", Toast.LENGTH_SHORT).show()
                                    }
                                    showInstalledDlDialog = false
                                }.padding(vertical = 8.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(if (recommended) "$appName（推荐）" else appName, fontWeight = FontWeight.Medium)
                                    Text(pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showInstalledDlDialog = false }) { Text("关闭") } }
            )
        }
        }
                    }
            1 -> {
        var sourceSubTab by remember { mutableIntStateOf(0) } // 0=视频源, 1=音乐音源
        var musicSubName by remember { mutableStateOf("") }
        var musicSubUrl by remember { mutableStateOf("") }
        val settingsMusicLocalLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    runCatching {
                        var displayName = "music_${System.currentTimeMillis()}.js"
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                if (idx >= 0) {
                                    val n = cursor.getString(idx)
                                    if (!n.isNullOrBlank()) displayName = n
                                }
                            }
                        }
                        val resolvedPath = resolveLocalImportPath(context, uri, displayName)
                        val groupLabel = musicSubName.trim().let {
                            if (it.isBlank()) "音乐音源" else if (isAudioMusicSource(it)) it else "音乐·$it"
                        }
                        val res = withContext(Dispatchers.IO) {
                            SolisNative.call("import_subscription", JSONObject().apply {
                                put("url", resolvedPath)
                                put("name", groupLabel)
                            }) as? JSONObject
                        }
                        val cnt = res?.optInt("source_count", res.optInt("sources_added", 0)) ?: 0
                        Toast.makeText(context, "音源导入成功：共 $cnt 条（归入 $groupLabel）", Toast.LENGTH_LONG).show()
                        musicSubName = ""
                        musicSubUrl = ""
                        managerRefreshKey++
                        onSourcesUpdated()
                    }.onFailure {
                        Toast.makeText(context, "本地音源导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        Text("订阅与源（视频源 / 音源独立管理）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("视频源管理", "音乐音源管理").forEachIndexed { idx, label ->
                val active = sourceSubTab == idx
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { sourceSubTab = idx }
                ) {
                    Text(
                        text = label,
                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                }
            }
        }
        val isTvSettingsSub = remember { TvMode.isTv(context) || TvMode.isCar(context) }
        if (sourceSubTab == 0) {
            if (!isTvSettingsSub) {
            OutlinedTextField(
                value = subscriptionName,
                onValueChange = { subscriptionName = it },
                label = { Text("视频订阅名称（可选）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = subscriptionUrl,
                onValueChange = { subscriptionUrl = it },
                label = { Text("视频订阅地址（TVBox 在线接口 / 多仓 / M3U）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Button(
                onClick = {
                    if (subscriptionUrl.isBlank()) return@Button
                    scope.launch {
                        runCatching {
                            val res = SolisNative.call(
                                "import_subscription",
                                JSONObject().apply {
                                    put("url", subscriptionUrl.trim())
                                    if (subscriptionName.isNotBlank()) {
                                        put("name", subscriptionName.trim())
                                    }
                                }
                            ) as? JSONObject
                            val obj = res ?: JSONObject(); val totalSources = obj.optInt("source_count", obj.optInt("sources_added", 0))
                            val spiders = obj.optInt("spider_jar_count", 0) + obj.optInt("spider_js_count", 0) + obj.optInt("spider_py_count", 0)
                            val lives = obj.optInt("live_count", obj.optInt("lives_added", 0))
                            Toast.makeText(
                                context,
                                "视频源导入成功：点播 $totalSources（含蜘蛛 $spiders）/ 直播 $lives",
                                Toast.LENGTH_LONG
                            ).show(); managerRefreshKey++; onSourcesUpdated()
                        }.onFailure {
                            Toast.makeText(context, "视频订阅导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("导入视频订阅")
            }
            OutlinedButton(
                onClick = { localSourceLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("从本地文件导入视频源")
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            } else {
                Text(
                    if (TvMode.isCar(context)) "车机端请使用左侧「扫码推源」添加视频订阅或恢复备份" else "电视端请使用左侧「扫码推源」添加视频订阅或恢复备份",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            SubscriptionManagerSection(
                refreshKey = managerRefreshKey,
                onSourcesChanged = {
                    managerRefreshKey++
                    onSourcesUpdated()
                },
                filterMode = SourceFilterMode.VIDEO
            )
        } else {
            if (!isTvSettingsSub) {
            OutlinedTextField(
                value = musicSubName,
                onValueChange = { musicSubName = it },
                label = { Text("音源分组名称（可选，默认：音乐音源）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = musicSubUrl,
                onValueChange = { musicSubUrl = it },
                label = { Text("音乐音源地址（洛雪 .js 链接 / 音乐订阅）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Button(
                onClick = {
                    if (musicSubUrl.isBlank()) return@Button
                    val groupLabel = musicSubName.trim().let {
                        if (it.isBlank()) "音乐音源" else if (isAudioMusicSource(it)) it else "音乐·$it"
                    }
                    scope.launch {
                        runCatching {
                            val res = withContext(Dispatchers.IO) {
                                SolisNative.call(
                                    "import_subscription",
                                    JSONObject().apply {
                                        put("url", musicSubUrl.trim())
                                        put("name", groupLabel)
                                    }
                                ) as? JSONObject
                            }
                            val cnt = res?.optInt("source_count", res.optInt("sources_added", 0)) ?: 0
                            Toast.makeText(context, "音乐音源导入成功：共 $cnt 条（归入 $groupLabel）", Toast.LENGTH_LONG).show()
                            musicSubName = ""
                            musicSubUrl = ""
                            managerRefreshKey++
                            onSourcesUpdated()
                        }.onFailure {
                            Toast.makeText(context, "音乐音源导入失败: ${it.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("导入在线音源")
            }
            OutlinedButton(
                onClick = { settingsMusicLocalLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("从本地文件导入洛雪音源 (.js / .json)")
            }
            } else {
                Text(
                    if (TvMode.isCar(context)) "车机端请使用左侧「扫码推源」导入音乐音源或恢复备份" else "电视端请使用左侧「扫码推源」导入音乐音源或恢复备份",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SubscriptionManagerSection(
                refreshKey = managerRefreshKey,
                onSourcesChanged = {
                    managerRefreshKey++
                    onSourcesUpdated()
                },
                filterMode = SourceFilterMode.MUSIC
            )
        }

            }
            2 -> {
                val driveAccounts = listOf(
                    "quark" to "夸克网盘",
                    "uc" to "UC 网盘",
                    "baidu" to "百度网盘",
                    "pan115" to "115 网盘",
                    "bilibili" to "哔哩哔哩",
                    "xunlei" to "迅雷云盘",
                    "guangya" to "123 云盘",
                    "aliyun" to "阿里云盘"
                )
                Text("网盘账户", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                var selectedDriveAction by remember { mutableStateOf<Pair<String, String>?>(null) }
                        driveAccounts.forEach { (key, label) ->
                    val configured = !driveCookiesMap[key].isNullOrBlank()
                    var rowHasFocus by remember { mutableStateOf(false) }
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        border = if (rowHasFocus) BorderStroke(1.5.dp, Color(0xFF34D399)) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { rowHasFocus = it.hasFocus }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(if (configured) Color(0xFF4CAF50) else Color(0xFFF44336), CircleShape)
                                )
                                Text(
                                    label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (rowHasFocus) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (key == "uc") {
                                    val ucTvRaw = driveCookiesMap["uc_tv"].orEmpty()
                                    val tvAuthorized = ucTvRaw.isNotBlank() && ucTvRaw.contains("refresh_token") && !driveCookiesMap["uc_tv_device_id"].isNullOrBlank()
                                    SolisTvActionButton(
                                        text = if (tvAuthorized) "TV 已授权" else "TV 授权",
                                        isPositive = tvAuthorized,
                                        onClick = {
                                            if (tvAuthorized) {
                                                scope.launch {
                                                    withContext(Dispatchers.IO) {
                                                        SolisNative.call("save_drive_cookie", JSONObject().apply { put("provider", "uc_tv"); put("cookie", "") })
                                                        SolisNative.call("save_drive_cookie", JSONObject().apply { put("provider", "uc_tv_device_id"); put("cookie", "") })
                                                    }
                                                    val updatedMap = driveCookiesMap - "uc_tv" - "uc_tv_device_id"
                                                    driveCookiesMap = updatedMap
                                                    AndroidSpiderBridge.writeDriveCookiesToDisk(context, updatedMap)
                                                    Toast.makeText(context, "已清除 UC TV 授权，可重新授权或使用源内扫码", Toast.LENGTH_SHORT).show()
                                                }
                                            } else {
                                                showUcTvQrDialog = true
                                            }
                                        }
                                    )
                                }
                                if (configured) {
                                    SolisTvActionButton(
                                        text = "退出",
                                        isDestructive = true,
                                        onClick = {
                                            scope.launch {
                                                val keysToClear = if (key == "uc") listOf("uc", "uc_tv", "uc_tv_device_id") else listOf(key)
                                                withContext(Dispatchers.IO) {
                                                    keysToClear.forEach { targetKey ->
                                                        SolisNative.call("save_drive_cookie", JSONObject().apply {
                                                            put("provider", targetKey)
                                                            put("cookie", "")
                                                        })
                                                    }
                                                }
                                                val updatedMap = driveCookiesMap - keysToClear
                                                driveCookiesMap = updatedMap
                                                runCatching { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush() }
                                                AndroidSpiderBridge.writeDriveCookiesToDisk(context, updatedMap)
                                            }
                                        }
                                    )
                                } else {
                                    SolisTvActionButton(
                                        text = "登录",
                                        isPrimary = true,
                                        onClick = { selectedDriveAction = key to label }
                                    )
                                }
                                SolisTvActionButton(
                                    text = "手动 Cookie",
                                    onClick = {
                                        manualDriveKey = key
                                        manualDriveName = label
                                        driveType = key
                                        driveCookie = driveCookiesMap[key].orEmpty()
                                        showManualDriveDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
                selectedDriveAction?.let { (key, label) ->
                            val configured = !driveCookiesMap[key].isNullOrBlank()
                            AlertDialog(
                                onDismissRequest = { selectedDriveAction = null },
                                title = { Text(label) },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        SolisTvActionButton(
                                            text = "APP 跳转登录",
                                            isPrimary = true,
                                            height = 42.dp,
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = {
                                                val pkg = when (key) { "quark" -> "com.quark.browser"; "uc" -> "com.UCMobile"; "baidu" -> "com.baidu.netdisk"; "pan115" -> "com.ylmf.androidclient"; "bilibili" -> "tv.danmaku.bili"; "xunlei" -> "com.xunlei.downloadprovider"; "guangya" -> "com.mfcloudcalculate.networkdisk"; "aliyun" -> "com.alicloud.databox"; else -> null }
                                                val launchIntent = pkg?.let { context.packageManager.getLaunchIntentForPackage(it) }
                                                if (launchIntent != null) {
                                                    selectedDriveAction = null
                                                    context.startActivity(launchIntent)
                                                } else {
                                                    Toast.makeText(context, "未检测到已安装的 ${label} App", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        )
                                        SolisTvActionButton(
                                            text = "扫码登录",
                                            isPrimary = true,
                                            height = 42.dp,
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = {
                                                driveType = key
                                                driveCookie = driveCookiesMap[key].orEmpty()
                                                selectedDriveAction = null
                                                showDriveWebDialog = true
                                            }
                                        )
                                        SolisTvActionButton(
                                            text = "手动输入 Cookie",
                                            height = 42.dp,
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = {
                                                manualDriveKey = key
                                                manualDriveName = label
                                                driveType = key
                                                driveCookie = driveCookiesMap[key].orEmpty()
                                                selectedDriveAction = null
                                                showManualDriveDialog = true
                                            }
                                        )
                                        if (configured) {
                                            SolisTvActionButton(
                                                text = "清除凭证",
                                                isDestructive = true,
                                                height = 42.dp,
                                                modifier = Modifier.fillMaxWidth(),
                                                onClick = {
                                                    scope.launch {
                                                        val keysToClear = if (key == "uc") listOf("uc", "uc_tv", "uc_tv_device_id") else listOf(key)
                                                        withContext(Dispatchers.IO) {
                                                            keysToClear.forEach { targetKey ->
                                                                SolisNative.call("save_drive_cookie", JSONObject().apply {
                                                                    put("provider", targetKey)
                                                                    put("cookie", "")
                                                                })
                                                            }
                                                        }
                                                        val updatedMap = driveCookiesMap - keysToClear; driveCookiesMap = updatedMap; AndroidSpiderBridge.writeDriveCookiesToDisk(context, updatedMap)
                                                        selectedDriveAction = null
                                                        Toast.makeText(context, "已清除 $label 凭证", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            )
                                        }
                                    }
                                },
                                confirmButton = {
                                    SolisTvActionButton(
                                        text = "关闭",
                                        onClick = { selectedDriveAction = null }
                                    )
                                }
                            )
                        }
                        }
            3 -> {
                Text("日志与备份", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedButton(
            onClick = {
                scope.launch {
                    runCatching {
                      val res = SolisNative.call("export_logs")
val logText = (res as? JSONObject)?.optString("content")?.ifBlank { res.toString() } ?: res?.toString() ?: ""
val crashFile = File(context.filesDir, "last_crash.log")
val crashText = if (crashFile.exists()) crashFile.readText().trim() else ""
val finalLogText = if (crashText.isNotEmpty()) "=== LAST CRASH TRACE ===\n$crashText\n\n$logText" else logText
val fileName = "SolisReel-log-${System.currentTimeMillis()}.log"
val savedPath = withContext(Dispatchers.IO) {
saveTextToDownloads(context, fileName, finalLogText, "text/plain")
}
Toast.makeText(context, "\u5df2\u5bfc\u51fa\u5230 $savedPath", Toast.LENGTH_LONG).show()
                    }.onFailure {
                        Toast.makeText(context, "导出日志失败: ${it.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("一键导出运行日志")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        runCatching {
                            val data = SolisNative.call("export_backup")
                            val exported = (data as? JSONObject)?.optString("content")?.takeIf { it.isNotBlank() } ?: data?.toString() ?: "{}"; backupJson = exported
                           val fileName = "solisreel_backup_${System.currentTimeMillis()}.json"
val savedPath = withContext(Dispatchers.IO) {
saveTextToDownloads(context, fileName, backupJson, "application/json")
}
showBackupDialog = true
Toast.makeText(context, "\u5df2\u5bfc\u51fa\u5230 $savedPath", Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(context, "导出备份失败: ${it.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("导出配置备份")
            }

            Button(
                onClick = { showBackupDialog = true },
                modifier = Modifier.weight(1f)
            ) {
                Text("恢复配置备份")
            }
        }
           
            MobileCacheManagementCard()
        }
                4 -> {
                val pkgInfo = remember(context) {
                    runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
                }
                val appVersion = remember(pkgInfo) {
                    pkgInfo?.versionName.orEmpty().ifBlank { "0.1" }
                }
                val currentVerCode = remember(pkgInfo) {
                    if (pkgInfo == null) 0L
                    else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
                    else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
                }
                var checkingUpdate by remember { mutableStateOf(false) }
                var updateStatusText by remember { mutableStateOf("当前 v$appVersion · 点击在线检查最新版本") }
                var pendingUpdateVer by remember { mutableStateOf<String?>(null) }
                var pendingUpdateNotes by remember { mutableStateOf("") }
                var pendingUpdateUrl by remember { mutableStateOf("") }
                var downloadingUpdate by remember { mutableStateOf(false) }
                var downloadProgressText by remember { mutableStateOf("") }

                fun releaseAssetUrl(fileName: String): String {
                    val host = listOf("github", "com").joinToString(".")
                    return "https" + "://" + host + "/zxb691222238/SolisReel/releases/download/latest/" + fileName
                }

                SolisGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("关于", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold); Text("v$appVersion", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Surface(modifier = Modifier.size(48.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary) { Box(contentAlignment = Alignment.Center) { Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(26.dp)) } }; Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { Text("SolisReel 曜影", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text("v$appVersion · Rust + Compose 原生架构", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                        Text("基于 TVBox / CatVod 生态的本地优先客户端。不提供、不分发任何影视内容，所有源由用户自行配置。请遵守所在地法律法规，仅用于个人学习与研究。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !checkingUpdate) {
                                checkingUpdate = true
                                updateStatusText = "正在检查最新版本..."
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        runCatching { fetchAndroidUpdateManifest() }
                                    }
                                    checkingUpdate = false
                                    res.onSuccess { obj ->
                                        val remoteVer = obj.optString("version").trim().removePrefix("v")
                                        val remoteCode = obj.optLong("version_code", 0L)
                                        val dlUrl = obj.optString("download_url").trim().ifBlank { releaseAssetUrl("SolisReel-Android-arm64-v8a.apk") }
                                        val notes = obj.optString("notes").trim().ifBlank { "包含最新功能与修复，下载后可直接覆盖安装。" }
                                        val isNewer = isSolisVersionNewer(appVersion, currentVerCode, remoteVer, remoteCode)
                                        if (isNewer) {
                                            updateStatusText = "发现新版本 v$remoteVer"
                                            pendingUpdateVer = remoteVer
                                            pendingUpdateNotes = notes
                                            pendingUpdateUrl = dlUrl
                                        } else {
                                            updateStatusText = "当前已是最新版本 (v$appVersion)"
                                            Toast.makeText(context, "当前已是最新版本 (v$appVersion)", Toast.LENGTH_SHORT).show()
                                        }
                                    }.onFailure { err ->
                                        updateStatusText = "检查失败：${err.message ?: "网络异常"}"
                                        Toast.makeText(context, "检查更新失败：${err.message ?: "网络异常"}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(imageVector = Icons.Default.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(if (checkingUpdate) "正在检查更新..." else "检查更新", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(updateStatusText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(">", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                                                Surface(
                                                    modifier = Modifier.fillMaxWidth().clickable {
                                                        val tgUrl = "https://t.me/+Q-VmBQPgyOo1YWI1"
                                                        val opened = runCatching {
                                                            context.startActivity(
                                                                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(tgUrl)).apply {
                                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                                }
                                                            )
                                                        }.isSuccess
                                                        if (!opened) {
                                                            runCatching {
                                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                                                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Telegram", tgUrl))
                                                            }
                                                            Toast.makeText(context, "已复制群链接：$tgUrl", Toast.LENGTH_LONG).show()
                                                        }
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                                ) {
                                                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(imageVector = Icons.Default.Send, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                            Text("Telegram 交流反馈群", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                                            Text("问题反馈、版本动态与使用交流 · 点击加入", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        }
                                                        Text(">", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                }
                    }
                }
                if (pendingUpdateVer != null) {
                    SolisUpdateDialog(
                        currentVersion = appVersion,
                        latestVersion = pendingUpdateVer!!,
                        notes = pendingUpdateNotes,
                        downloadUrl = pendingUpdateUrl,
                        onDismiss = { pendingUpdateVer = null }
                    )
                }
                }
            }
        }
        
    }
    if (showUcTvQrDialog) {
        var qrRefreshKey by remember { mutableIntStateOf(0) }
        var qrSession by remember { mutableStateOf<UcTvQrSession?>(null) }
        var qrStatusText by remember { mutableStateOf("正在生成二维码...") }
        var qrErrorText by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(qrRefreshKey) {
            qrSession = null
            qrErrorText = null
            qrStatusText = "正在生成二维码..."
            val createResult = withContext(Dispatchers.IO) { UcTvOAuth.create() }
            val session = createResult.getOrNull()
            if (session == null) {
                qrErrorText = createResult.exceptionOrNull()?.message ?: "生成二维码失败"
                return@LaunchedEffect
            }
            qrSession = session
            qrStatusText = "请使用 UC 手机客户端扫码并确认授权"
            while (true) {
                kotlinx.coroutines.delay(2000L)
                when (val pollResult = withContext(Dispatchers.IO) { UcTvOAuth.poll(session) }) {
                    is UcTvPollResult.Pending -> Unit
                    is UcTvPollResult.Expired -> { qrErrorText = "二维码已过期，请点击刷新二维码"; break }
                    is UcTvPollResult.Error -> { qrErrorText = pollResult.message; break }
                    is UcTvPollResult.Authorized -> {
                        qrStatusText = "正在完成授权..."
                        val exchangeResult = withContext(Dispatchers.IO) { UcTvOAuth.exchange(session, pollResult.code) }
                        val fullJson = exchangeResult.getOrNull()
                        if (fullJson.isNullOrBlank()) {
                            qrErrorText = exchangeResult.exceptionOrNull()?.message ?: "授权兑换失败"
                        } else {
                            withContext(Dispatchers.IO) {
                                SolisNative.call("save_drive_cookie", JSONObject().apply { put("provider", "uc_tv"); put("cookie", fullJson) })
                                SolisNative.call("save_drive_cookie", JSONObject().apply { put("provider", "uc_tv_device_id"); put("cookie", session.deviceId) })
                            }
                            val updatedMap = driveCookiesMap + ("uc_tv" to fullJson) + ("uc_tv_device_id" to session.deviceId)
                            driveCookiesMap = updatedMap
                            AndroidSpiderBridge.writeDriveCookiesToDisk(context, updatedMap)
                            Toast.makeText(context, "UC TV 授权成功", Toast.LENGTH_SHORT).show()
                            showUcTvQrDialog = false
                        }
                        break
                    }
                }
            }
        }
        AlertDialog(
            onDismissRequest = { showUcTvQrDialog = false },
            title = { Text("UC TV 扫码授权") },
            text = {
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val session = qrSession
                    if (qrErrorText != null) {
                        Text(text = qrErrorText.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    } else if (session == null) {
                        CircularProgressIndicator(modifier = Modifier.size(36.dp))
                        Text(text = qrStatusText, style = MaterialTheme.typography.bodySmall)
                    } else {
                        val qrData = session.qrData.trim()
                        if (qrData.startsWith("http", ignoreCase = true)) {
                            AsyncImage(model = qrData, contentDescription = "UC TV 二维码", modifier = Modifier.size(220.dp))
                        } else {
                            val qrBitmap = remember(qrData) {
                                runCatching {
                                    val base64Part = qrData.substringAfter("base64,", qrData)
                                    val bytes = Base64.decode(base64Part, Base64.DEFAULT)
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                }.getOrNull()
                            }
                            if (qrBitmap != null) {
                                Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "UC TV 二维码", modifier = Modifier.size(220.dp))
                            } else {
                                Text(text = "二维码解析失败", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        Text(text = qrStatusText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { qrRefreshKey++ }) { Text("刷新二维码") } },
            dismissButton = { TextButton(onClick = { showUcTvQrDialog = false }) { Text("关闭") } }
        )
    }
    if (showDriveWebDialog) {
        val defaultUrl = when (driveType.trim().lowercase()) {
            "uc" -> "https://drive.uc.cn"
            "baidu" -> "https://pan." + "baidu.com"
            "pan115" -> "https://115.com"
            "aliyun" -> "https://www.alipan.com/sign/in"
            "bilibili" -> "https://passport.bilibili.com/login"
            "xunlei" -> "https://i.xunlei.com/login.html"
            "guangya", "pan123" -> "https://www.123pan.com/login"
            "uc_tv" -> "https://drive.uc.cn/tv"
            else -> "https://pan.quark.cn"
        }
        var urlInput by remember(driveType) { mutableStateOf(defaultUrl) }
        var currentUrl by remember(driveType) { mutableStateOf(defaultUrl) }
        var webViewRef by remember { mutableStateOf<WebView?>(null) }
                    var isDesktopMode by remember(driveType) { mutableStateOf(driveType.trim().lowercase() != "xunlei") }
                    val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
                    var defaultMobileUa by remember { mutableStateOf<String?>(null) }
val initialSession = remember(showDriveWebDialog, driveType) {
CookieManager.getInstance().getCookie(defaultUrl).orEmpty()
}
fun isLoggedInForProvider(provider: String, cookieStr: String): Boolean {
    return when (provider.trim().lowercase()) {
        "quark", "uc", "uc_tv" -> cookieStr.contains("__pus=") && cookieStr.contains("__puus=")
        "baidu" -> cookieStr.contains("BDUSS=") && cookieStr.contains("STOKEN=")
        "pan115" -> cookieStr.contains("UID=") && cookieStr.contains("CID=") && cookieStr.contains("SEID=")
        "bilibili" -> cookieStr.contains("SESSDATA=")
        "xunlei" -> cookieStr.contains("sessionid=")
        else -> false
    }
}
        LaunchedEffect(showDriveWebDialog, driveType) {
val initialPairs = initialSession.split(";").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
while (showDriveWebDialog) {
kotlinx.coroutines.delay(1500L)
val driveWebUrl = webViewRef?.url ?: currentUrl
val cm = CookieManager.getInstance(); val rawCookie = cm.getCookie(driveWebUrl).orEmpty().trim(); val currentCookie = if (driveType.trim().lowercase() == "bilibili") listOf(rawCookie, cm.getCookie("https://www.bilibili.com").orEmpty().trim()).filter { it.isNotEmpty() }.joinToString("; ") else if (driveType.trim().lowercase() == "xunlei") listOf(rawCookie, cm.getCookie("https://i.xunlei.com").orEmpty().trim(), cm.getCookie("https://pan.xunlei.com").orEmpty().trim()).flatMap { it.split(";") }.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("; ") else rawCookie
val currentPairs = currentCookie.split(";").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
val hasNewPairs = currentPairs.any { it !in initialPairs }
if (isLoggedInForProvider(driveType, currentCookie)) { val provider = driveType.trim()
runCatching {
val provider = driveType.trim()
SolisNative.call(
"save_drive_cookie",
JSONObject().apply {
put("provider", provider)
put("cookie", currentCookie)
}
)
driveCookie = currentCookie
val updatedMap = driveCookiesMap + (provider to currentCookie)
driveCookiesMap = updatedMap
AndroidSpiderBridge.writeDriveCookiesToDisk(context, updatedMap)
Toast.makeText(context, "已自动捕获并保存凭证", Toast.LENGTH_SHORT).show()
showDriveWebDialog = false
}
} else if (driveType.trim().lowercase() in setOf("xunlei", "guangya", "pan123", "aliyun", "uc_tv")) {
    webViewRef?.evaluateJavascript("(function(){try{var o={};for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);o[k]=localStorage.getItem(k);}return JSON.stringify(o);}catch(e){return '';}})()") { rawResult ->
        if (!showDriveWebDialog) return@evaluateJavascript
        val decoded = runCatching { if (rawResult.isNullOrBlank() || rawResult == "null") "" else org.json.JSONTokener(rawResult).nextValue() as? String ?: "" }.getOrDefault("")
        val lsObj = runCatching { if (decoded.isNotEmpty()) JSONObject(decoded) else null }.getOrNull()
        val tokenKeys = listOf("refresh_token", "access_token", "authorToken", "credentials", "token")
        var capturedToken = ""
        if (lsObj != null) {
            for (tk in tokenKeys) {
                val v = lsObj.optString(tk, "").trim()
                if (v.length > 20) {
                    capturedToken = v
                    break
                }
            }
        }
        if (capturedToken.isNotEmpty()) {
            val targetProvider = driveType.trim()
            scope.launch {
                runCatching {
                    SolisNative.call(
                        "save_drive_cookie",
                        JSONObject().apply {
                            put("provider", targetProvider)
                            put("cookie", capturedToken)
                        }
                    )
                }
            }
            driveCookie = capturedToken
            val updatedMap = driveCookiesMap + (targetProvider to capturedToken)
            driveCookiesMap = updatedMap
            AndroidSpiderBridge.writeDriveCookiesToDisk(context, updatedMap)
            Toast.makeText(context, "已自动捕获并保存凭证", Toast.LENGTH_SHORT).show()
            showDriveWebDialog = false
        }
    }
}
}
}

        Dialog(
            onDismissRequest = { showDriveWebDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            label = { Text("网盘登录网址") }
                        )
                        Button(onClick = {
                            val target = urlInput.trim().let {
                                if (it.startsWith("http://") || it.startsWith("https://")) it else "https://" + it
                            }
                            currentUrl = target
                            webViewRef?.loadUrl(target)
                        }) {
                            Text("前往")
                        }
                        TextButton(onClick = { showDriveWebDialog = false }) {
                            Text("关闭")
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val targetUrl = webViewRef?.url ?: currentUrl
                                val cm = CookieManager.getInstance(); val rawCookie = cm.getCookie(targetUrl).orEmpty().trim(); val cookie = if (driveType.trim().lowercase() == "xunlei") listOf(rawCookie, cm.getCookie("https://i.xunlei.com").orEmpty().trim(), cm.getCookie("https://pan.xunlei.com").orEmpty().trim()).flatMap { it.split(";") }.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("; ") else rawCookie
                                if (cookie.isBlank()) {
                                    Toast.makeText(context, "未获取到 Cookie，请先完成登录", Toast.LENGTH_SHORT).show()
                                } else {
                                    driveCookie = cookie
                                    scope.launch {
                                        runCatching {
                                            SolisNative.call(
                                                "save_drive_cookie",
                                                JSONObject().apply {
                                                    put("provider", driveType.trim())
                                                    put("cookie", cookie.trim())
                                                }
                                            )
                                            showDriveWebDialog = false
                                            val updatedMap = driveCookiesMap + ((driveType.trim()) to cookie.trim()); driveCookiesMap = updatedMap; AndroidSpiderBridge.writeDriveCookiesToDisk(context, updatedMap)
                                            Toast.makeText(context, "已提取并保存 Cookie", Toast.LENGTH_SHORT).show()
                                        }.onFailure {
                                            Toast.makeText(context, "保存失败: " + (it.message ?: ""), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("一键提取并保存")
                        }
                        Button(
                            onClick = {
                                isDesktopMode = !isDesktopMode
                                webViewRef?.let { wv ->
                                    wv.settings.userAgentString = if (isDesktopMode) desktopUa else defaultMobileUa
                                    wv.setInitialScale(if (isDesktopMode) 35 else 0); wv.reload()
                                }
                            }
                        ) {
                            Text(if (isDesktopMode) "切手机版" else "切桌面扫码版")
                        }
                    }
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                defaultMobileUa = settings.userAgentString.orEmpty().replace("; wv", "").replace(";wv", "").ifBlank { "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36" }
                                settings.userAgentString = if (isDesktopMode) desktopUa else defaultMobileUa
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.setSupportZoom(true)
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.databaseEnabled = true
                                settings.javaScriptCanOpenWindowsAutomatically = true; settings.setSupportMultipleWindows(false); setInitialScale(if (isDesktopMode) 35 else 0)
                                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) 
                                setBackgroundColor(android.graphics.Color.WHITE)
                                webChromeClient = android.webkit.WebChromeClient()
                                webViewClient = object : WebViewClient() { 
                                    override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean = !request?.url?.scheme.isNullOrBlank() && !request?.url?.scheme.equals("http", ignoreCase = true) && !request?.url?.scheme.equals("https", ignoreCase = true)
                                    @Deprecated("Deprecated in Java") override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = !url.isNullOrBlank() && !url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)
                                    private fun injectDesktopViewport(view: WebView?) { if (isDesktopMode) { view?.evaluateJavascript("(function(){try{Object.defineProperty(navigator,'maxTouchPoints',{get:function(){return 0;},configurable:true});}catch(e){}var m=document.querySelector('meta[name=\"viewport\"]');if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}m.setAttribute('content','width=1280, initial-scale=0.35');})();", null) } }; override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) { super.onPageStarted(view, url, favicon); injectDesktopViewport(view) }; override fun onPageFinished(view: WebView?, url: String?) { injectDesktopViewport(view);
                                        if (!url.isNullOrBlank()) {
                                            currentUrl = url
                                            urlInput = url
                                        }
                                    }
                                }
                                loadUrl(currentUrl)
                                webViewRef = this
                            }
                        },
                        update = { wv -> wv.settings.setSupportMultipleWindows(false); wv.setInitialScale(if (isDesktopMode) 35 else 0) }, modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }
            }
        }
    }
    if (showManualDriveDialog) {
        AlertDialog(
            onDismissRequest = { showManualDriveDialog = false },
            title = { Text("手动填写 - " + manualDriveName) },
            text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = driveCookie,
                            onValueChange = { driveCookie = it },
                            label = { Text("凭据内容（Cookie 或 Token）") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextButton(
                            onClick = {
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (clipText.isNotBlank()) {
                                    driveCookie = clipText.trim()
                                } else {
                                    Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Text("从剪贴板粘贴")
                        }
                    }
                },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        runCatching {
                            SolisNative.call(
                                "save_drive_cookie",
                                JSONObject().apply {
                                    put("provider", manualDriveKey.trim())
                                    put("cookie", driveCookie.trim())
                                }
                            )
                            val updatedMap = driveCookiesMap + (manualDriveKey.trim() to driveCookie.trim()); driveCookiesMap = updatedMap; AndroidSpiderBridge.writeDriveCookiesToDisk(context, updatedMap)
                            showManualDriveDialog = false
                            Toast.makeText(context, "已保存 " + manualDriveName + " 凭据", Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(context, "保存失败: " + (it.message ?: ""), Toast.LENGTH_SHORT).show()
                        }
                    }
                }) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualDriveDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            title = { Text("配置备份 / 恢复") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton(onClick = { backupFilePicker.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("从本地备份文件选择 (.json)") }
            
                OutlinedTextField(
                    value = backupJson,
                    onValueChange = { backupJson = it },
                    label = { Text("备份 JSON 内容") },
                    modifier = Modifier.fillMaxWidth().height(200.dp)
                ) }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            runCatching {
                                SolisNative.call(
                                    "import_backup",
                                    JSONObject().apply { put("raw_json", backupJson); put("data", backupJson) }
                                )
                                runCatching {
                                    val cookieRes = SolisNative.call("get_drive_cookies") as? JSONObject
                                    if (cookieRes != null) {
                                        val synced = mutableMapOf<String, String>()
                                        val keys = cookieRes.keys()
                                        while (keys.hasNext()) {
                                            val k = keys.next()
                                            val v = cookieRes.optString(k, "")
                                            if (v.isNotBlank()) synced[k] = v
                                        }
                                        if (synced.isNotEmpty()) {
                                            driveCookiesMap = synced
                                            AndroidSpiderBridge.writeDriveCookiesToDisk(context, synced)
                                        }
                                    }
                                }
                                Toast.makeText(context, "配置备份与网盘 Cookie 已恢复", Toast.LENGTH_SHORT).show()
                                showBackupDialog = false; managerRefreshKey++; onSourcesUpdated()
                            }.onFailure {
                                Toast.makeText(context, "恢复失败: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                ) {
                    Text("导入恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackupDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = ms.coerceAtLeast(0L) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    val mm = m.toString().padStart(2, '0')
    val ss = s.toString().padStart(2, '0')
    return if (h > 0L) "${h.toString().padStart(2, '0')}:$mm:$ss" else "$mm:$ss"
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Media3PlayerOverlay(
    session: PlayerSession,
    onClose: () -> Unit,
    onSwitchEpisode: (Int) -> Unit,
    onSwitchRoute: (VodRoute, Int) -> Unit = { _, _ -> },
    allowAutoMusicSwitch: Boolean = true,
    onSwitchToMusicMode: ((PlayerSession, Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val activity = context as? Activity
    DisposableEffect(Unit) {
        activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    var isLandscape by remember { mutableStateOf(false) }
    var manualOrientation by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(true) }
    var showControls by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    
    
    var showEpisodePicker by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showCastDialog by remember { mutableStateOf(false) }
    var activeBottomPanel by remember { mutableStateOf("") } // "", "volume", "speed", "info"
    var sleepMinutes by remember { mutableIntStateOf(0) } // 0=关, -1=播完本集, >0=倒计时分钟
    var danmakuEnabled by remember { mutableStateOf(PlayerPrefs.isDanmakuEnabled(context)) }; val currentTitle = session.title.substringBefore(" - "); val currentEpName = session.episodes.getOrNull(session.currentIndex)?.name ?: ""; var danmakuItems by remember(currentTitle, currentEpName) { mutableStateOf<List<DanmakuItem>>(emptyList()) }; var danmakuSource by remember(currentTitle, currentEpName) { mutableStateOf("") }; LaunchedEffect(currentTitle, currentEpName) { val res = withContext(Dispatchers.IO) { DanmakuFetcher.fetchDanmaku(currentTitle, currentEpName, PlayerPrefs.getDanmakuApiUrl(context)) }; danmakuItems = res.items; danmakuSource = res.source }; val skipSeriesKey = "${session.sourceKey}_${session.vodId.ifBlank { session.title.substringBefore(" - ").trim() }}"; var skipIntroSec by remember(skipSeriesKey) { mutableStateOf(PlayerPrefs.getIntroSkipSec(context, skipSeriesKey)) }; var skipOutroSec by remember(skipSeriesKey) { mutableStateOf(PlayerPrefs.getOutroSkipSec(context, skipSeriesKey)) }
    var danmakuList by remember(session.currentIndex, session.directUrl) { mutableStateOf<List<Triple<Long, String, Int>>>(emptyList()) }
    var subtitlesEnabled by remember { mutableStateOf(true) }
    var onlineSubQuery by remember(session.title) { mutableStateOf(session.title.substringBefore(" - ")) }
    var onlineSubResults by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var onlineSubSearching by remember { mutableStateOf(false) }; var onlineSubSearched by remember { mutableStateOf(false) }
    var dlnaDevices by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var dlnaScanning by remember { mutableStateOf(false) }
    val playerScope = rememberCoroutineScope()
    var incognitoPlay by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var videoWidth by remember(session.currentIndex, session.directUrl, reloadNonce) { mutableIntStateOf(0) }
    var videoHeight by remember(session.currentIndex, session.directUrl, reloadNonce) { mutableIntStateOf(0) }
    var resolvedUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(resolvedUrl, allowAutoMusicSwitch) {
        val u = resolvedUrl?.trim().orEmpty()
        if (allowAutoMusicSwitch && !session.isLive && u.isNotBlank() && isLikelyAudioUrl(u) && onSwitchToMusicMode != null) {
            onSwitchToMusicMode(session.copy(directUrl = u), false)
        }
    }
    var resolvedHeaders by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var resolving by remember(session.currentIndex, session.directUrl, reloadNonce) { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var playErrorMsg by remember { mutableStateOf<String?>(null) }
    var playerAutoAuthProvider by remember { mutableStateOf<String?>(null) }
    var downloadDirectUrl by remember { mutableStateOf<String?>(null) }
    var showDownloaderPickerDialog by remember { mutableStateOf(false) }
    val launchDownloaderPkg: (String, String, String) -> Unit = { pkg, url, title ->
        val launched = runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(viewIntent)
            true
        }.getOrElse {
            runCatching {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, url)
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(sendIntent)
                true
            }.getOrDefault(false)
        }
        if (!launched) {
            Toast.makeText(context, "无法直接拉起该下载软件，已改用系统选择器", Toast.LENGTH_SHORT).show()
            runCatching {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "选择下载软件"))
            }
        }
    }
    val triggerExternalDownload: () -> Unit = {
        val dlUrl = downloadDirectUrl.orEmpty().ifBlank { resolvedUrl.orEmpty() }.ifBlank { session.directUrl }.trim()
        if (dlUrl.isBlank()) {
            Toast.makeText(context, "当前没有可下载的视频直链", Toast.LENGTH_SHORT).show()
        } else {
            val list = PlayerPrefs.listExternalDownloaders(context)
            if (list.size > 1) {
                showDownloaderPickerDialog = true
            } else if (list.size == 1) {
                launchDownloaderPkg(list[0].packageName, dlUrl, session.title)
            } else {
                val opened = runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(dlUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(Intent.createChooser(intent, "选择第三方下载软件"))
                    true
                }.getOrDefault(false)
                if (!opened) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("video_url", dlUrl))
                    Toast.makeText(context, "未检测到可用下载软件，已复制直链", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val liveCandidates = remember(session.directUrl, session.liveCandidates, session.headers, session.liveDefaultUa, session.isLive) {
        if (session.isLive) buildLiveCandidates(session) else emptyList()
    }
    var liveAttemptIndex by remember(session.directUrl, session.currentIndex, session.isLive, reloadNonce) { mutableIntStateOf(0) }
    var liveNextIndexAfterProbe by remember(session.directUrl, session.currentIndex, session.isLive, reloadNonce) { mutableIntStateOf(0) }
    LaunchedEffect(session.vodId, session.directUrl, session.currentIndex, reloadNonce) { videoWidth = 0; videoHeight = 0
        isBuffering = true
        playErrorMsg = null
    }
    var speed by remember { mutableFloatStateOf(PlayerPrefs.getDefaultSpeed(context)) }
    var loudnessPercent by remember { mutableFloatStateOf(100f) }
    var loudnessEnhancer by remember { mutableStateOf<LoudnessEnhancer?>(null) }
    var resizeModeIndex by remember { mutableIntStateOf(PlayerPrefs.getResizeMode(context)) }
    var autoNext by remember { mutableStateOf(PlayerPrefs.getAutoNext(context)) }
    var gesturesEnabled by remember { mutableStateOf(PlayerPrefs.getGesturesEnabled(context)) }
    var isLocked by remember { mutableStateOf(false) }
    var isLongPressSpeed by remember { mutableStateOf(false) }
    var savedSpeedBeforeLongPress by remember { mutableFloatStateOf(speed) }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    var seekTargetMs by remember { mutableStateOf<Long?>(null) }
    var videoBoxSize by remember { mutableStateOf(IntSize.Zero) }; var hasVideoTrack by remember(session.directUrl, session.currentIndex, reloadNonce) { mutableStateOf(false) }; var hasAudioTrack by remember(session.directUrl, session.currentIndex, reloadNonce) { mutableStateOf(false) }; var tracksInspected by remember(session.directUrl, session.currentIndex, reloadNonce) { mutableStateOf(false) }; var exoPlaybackState by remember(session.directUrl, session.currentIndex, reloadNonce) { mutableIntStateOf(Player.STATE_IDLE) }; var audioVisualConfirmed by remember(session.directUrl, session.currentIndex, reloadNonce) { mutableStateOf(false) }; var selectedAudioTrackKey by remember(session.directUrl, session.currentIndex, reloadNonce) { mutableStateOf("__default__") }

    var currentPosMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekPreviewMs by remember { mutableStateOf(0L) }
    val exoPlayer = remember {
        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 120_000, 1_000, 4_000).setPrioritizeTimeOverSizeThresholds(true).build()
        val codecSelector = androidx.media3.exoplayer.mediacodec.MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val primary = androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
            if (primary.isNotEmpty()) primary
            else if (mimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION) {
                androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT.getDecoderInfos(androidx.media3.common.MimeTypes.VIDEO_H265, requiresSecureDecoder, requiresTunnelingDecoder)
            } else emptyList()
        }
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(codecSelector)
        ExoPlayer.Builder(context, renderersFactory).setLoadControl(loadControl).build()
    }
    val preferredEngineMode = remember { PlayerPrefs.getPlayerEngine(context) }
    val isLikelyDolbyVision = remember(session.title, session.routeName, session.currentIndex, resolvedUrl) { val hint = "${session.title} ${session.episodes.getOrNull(session.currentIndex)?.name.orEmpty()} ${session.routeName} ${resolvedUrl.orEmpty()}".lowercase(); hint.contains("dolby") || hint.contains("dovi") || hint.contains("杜比") || Regex("(^|[^a-z0-9])dv([^a-z0-9]|$)").containsMatchIn(hint) }
    var playerEngine by remember(session.directUrl, session.currentIndex) { mutableStateOf(if (preferredEngineMode == "auto") { if (isLikelyDolbyVision) "mpv" else "exo" } else preferredEngineMode) }
    var autoFallbackUsedForEp by remember(session.directUrl, session.currentIndex) { mutableStateOf(false) }
    var detectedDolbyVisionStream by remember(session.directUrl, session.currentIndex) { mutableStateOf(false) }
    val useMpv = playerEngine == "mpv"
    var mpvViewRef by remember { mutableStateOf<SolisMpvView?>(null) }
    var mpvPendingUrl by remember { mutableStateOf("") }
    var mpvPendingUa by remember { mutableStateOf("") }
    var mpvPendingHeaders by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var mpvLoadNonce by remember { mutableIntStateOf(0) }
    var mpvPendingStartMs by remember { mutableStateOf(0L) }
    var mpvDecodeMode by remember { mutableStateOf("hw") }
    var mpvReadyForProgress by remember(session.directUrl, session.currentIndex, reloadNonce, playerEngine) { mutableStateOf(false) }
    var mpvVideoCodec by remember(session.directUrl, session.currentIndex, reloadNonce, playerEngine) { mutableStateOf("") }
    var mpvAudioCodec by remember(session.directUrl, session.currentIndex, reloadNonce, playerEngine) { mutableStateOf("") }
    var mpvAudioTracks by remember(session.directUrl, session.currentIndex, reloadNonce, playerEngine) { mutableStateOf<List<MpvTrackInfo>>(emptyList()) }
    var mpvSubTracks by remember(session.directUrl, session.currentIndex, reloadNonce, playerEngine) { mutableStateOf<List<MpvTrackInfo>>(emptyList()) }
    var selectedMpvSubId by remember(session.directUrl, session.currentIndex, reloadNonce, playerEngine) { mutableStateOf<Int?>(null) }
    var pendingRefreshResumeMs by remember { mutableStateOf<Long?>(null) }
    fun engineIsPlaying(): Boolean = if (useMpv) (mpvViewRef?.isPlayingState ?: isPlaying) else exoPlayer.isPlaying
    fun engineCurrentPosMs(): Long = if (useMpv) (mpvViewRef?.currentPositionMs ?: currentPosMs) else exoPlayer.currentPosition.coerceAtLeast(0L)
    fun engineDurationMs(): Long = if (useMpv) (mpvViewRef?.durationMs ?: durationMs) else exoPlayer.duration.coerceAtLeast(0L)
    fun enginePlay() {
        if (useMpv) {
            mpvViewRef?.play()
        } else {
            exoPlayer.play()
        }
        isPlaying = true
    }
    fun enginePause() {
        if (useMpv) {
            mpvViewRef?.pause()
        } else {
            exoPlayer.pause()
        }
        isPlaying = false
    }
    fun engineTogglePlay() {
        if (engineIsPlaying()) enginePause() else enginePlay()
    }
    fun engineSeekTo(ms: Long) {
        val safe = ms.coerceAtLeast(0L)
        if (useMpv) mpvViewRef?.seekTo(safe) else exoPlayer.seekTo(safe)
        currentPosMs = safe
    }
    fun engineSetSpeed(sp: Float) {
        if (useMpv) mpvViewRef?.setSpeed(sp) else exoPlayer.setPlaybackSpeed(sp)
    }
    fun engineSetVolumePercent(pct: Float) {
        if (useMpv) mpvViewRef?.setVolumePercent(pct) else exoPlayer.volume = (pct / 100f).coerceIn(0f, 1f)
    }
    fun switchPlayerEngine(targetEngine: String) {
        if (targetEngine == playerEngine) return
        val cur = engineCurrentPosMs().coerceAtLeast(currentPosMs)
        if (cur > 0L) pendingRefreshResumeMs = cur
        resolving = true
        if (useMpv) {
            mpvViewRef?.stop()
        } else {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
        playerEngine = targetEngine
        if (preferredEngineMode != "auto") PlayerPrefs.setPlayerEngine(context, targetEngine)
        reloadNonce += 1
        Toast.makeText(
            context,
            if (targetEngine == "mpv") "已切换至 MPV 内核（支持杜比视界/HDR）" else "已切换至 ExoPlayer 内核",
            Toast.LENGTH_SHORT
        ).show()
    }

    val isTvDevice = remember { TvMode.isWideRailLayout(context) }

    fun applySystemBars(hide: Boolean) {
        val win = activity?.window ?: return
        val effectiveHide = hide || isTvDevice
        runCatching {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(win, !effectiveHide)
            val controller = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
            controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (effectiveHide) {
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    LaunchedEffect(speed, playerEngine) { engineSetSpeed(speed) }
    LaunchedEffect(session.vodId, session.currentIndex) { if (!incognitoPlay && !session.isLive && session.vodId.isNotBlank()) { PlayerPrefs.recordWatchHistory(context, LocalHistoryItem(vodId = session.vodId, sourceKey = session.sourceKey, title = session.title, routeName = session.routeName, episodeName = session.episodes.getOrNull(session.currentIndex)?.name.orEmpty(), episodeUrl = session.directUrl, watchedAt = System.currentTimeMillis(), poster = session.poster)) } }
    
    LaunchedEffect(isFullscreen) {
        applySystemBars(isFullscreen)
    }

    LaunchedEffect(sleepMinutes) {
        if (sleepMinutes > 0) {
            kotlinx.coroutines.delay(sleepMinutes * 60_000L)
            enginePause()
            sleepMinutes = 0
            Toast.makeText(context, "睡眠定时已到，已自动暂停播放", Toast.LENGTH_LONG).show()
        }
    }

    var introAppliedForEp by remember(session.currentIndex, session.directUrl, reloadNonce) { mutableStateOf(false) }; var autoRecoverCount by remember(session.currentIndex, session.directUrl, reloadNonce) { mutableIntStateOf(0) }; var lastRecoverPosMs by remember(session.currentIndex, session.directUrl, reloadNonce) { mutableStateOf(-1L) }; var lastRecoverResetPosMs by remember(session.currentIndex, session.directUrl, reloadNonce) { mutableStateOf(0L) }; var resumeAppliedForEp by remember(session.currentIndex, session.directUrl, reloadNonce) { mutableStateOf(false) }; var lastSaveWallMs by remember(session.currentIndex, session.directUrl, reloadNonce) { mutableStateOf(0L) }
    var outroTriggeredForEp by remember(session.currentIndex, session.directUrl) { mutableStateOf(false) }

    LaunchedEffect(exoPlayer, session.currentIndex, session.directUrl, playerEngine, reloadNonce) {
        while (true) {
            durationMs = engineDurationMs()
            isPlaying = engineIsPlaying()
            if (!isSeeking) {
                currentPosMs = engineCurrentPosMs()
                val engineReady = if (useMpv) (mpvReadyForProgress && durationMs > 0L) else (exoPlayer.currentMediaItem != null && exoPlayer.playbackState == Player.STATE_READY && durationMs > 0L)
                if (!session.isLive && !resolving && engineReady) { if (!resumeAppliedForEp) { resumeAppliedForEp = true; val epName = session.episodes.getOrNull(session.currentIndex)?.name.orEmpty(); val epKey = PlayerPrefs.buildEpisodeProgressKey(session.sourceKey, session.vodId, session.title, epName, session.currentIndex); val savedEp = PlayerPrefs.getEpisodeProgress(context, epKey); val savedHist = PlayerPrefs.getWatchHistoryItem(context, session.sourceKey, session.vodId, session.title)?.takeIf { it.episodeName == epName || it.episodeUrl == session.directUrl }?.positionMs ?: 0L; val explicitRefreshMs = pendingRefreshResumeMs; pendingRefreshResumeMs = null; val introMs = skipIntroSec * 1000L; val canSkipIntro = skipIntroSec > 0 && durationMs > introMs + 5_000L; val resumeMs = explicitRefreshMs ?: if (savedEp > 0L) savedEp else savedHist; if (explicitRefreshMs != null && explicitRefreshMs > 3_000L && durationMs > 8_000L && explicitRefreshMs < durationMs - 8_000L) { engineSeekTo(explicitRefreshMs); introAppliedForEp = true; Toast.makeText(context, "已自动续播至 ${formatTimeMs(explicitRefreshMs)}", Toast.LENGTH_SHORT).show() } else if (resumeMs > 3_000L && durationMs > 8_000L && resumeMs < durationMs - 8_000L && (!canSkipIntro || resumeMs >= introMs)) { engineSeekTo(resumeMs); introAppliedForEp = true; Toast.makeText(context, "已自动续播至 ${formatTimeMs(resumeMs)}", Toast.LENGTH_SHORT).show() } }; if (engineIsPlaying()) { if (currentPosMs < lastRecoverResetPosMs) { lastRecoverResetPosMs = currentPosMs } else if (currentPosMs - lastRecoverResetPosMs > 6_000L) { autoRecoverCount = 0; lastRecoverResetPosMs = currentPosMs }; val nowWall = System.currentTimeMillis(); if (!incognitoPlay && nowWall - lastSaveWallMs >= 3_000L && session.vodId.isNotBlank()) { lastSaveWallMs = nowWall; val epName = session.episodes.getOrNull(session.currentIndex)?.name.orEmpty(); val epKey = PlayerPrefs.buildEpisodeProgressKey(session.sourceKey, session.vodId, session.title, epName, session.currentIndex); PlayerPrefs.updateWatchProgress(context, session.sourceKey, session.vodId, currentPosMs, durationMs); PlayerPrefs.saveEpisodeProgress(context, epKey, currentPosMs, durationMs) } };
                    if (!introAppliedForEp && skipIntroSec > 0 && durationMs > skipIntroSec * 1000L + 5000L) {
                        if (currentPosMs < skipIntroSec * 1000L) {
                        engineSeekTo(skipIntroSec * 1000L)
                        Toast.makeText(context, "已自动跳过片头 ${skipIntroSec}s", Toast.LENGTH_SHORT).show() }; introAppliedForEp = true
                    }
                    if (!outroTriggeredForEp && skipOutroSec > 0 && durationMs > skipOutroSec * 1000L + 15_000L && currentPosMs >= durationMs - skipOutroSec * 1000L) {
                        outroTriggeredForEp = true
                        if (sleepMinutes == -1) {
                            sleepMinutes = 0
                            enginePause()
                            Toast.makeText(context, "已到片尾，睡眠定时已暂停播放", Toast.LENGTH_LONG).show()
                        } else if (session.currentIndex + 1 < session.episodes.size) {
                            Toast.makeText(context, "已跳过片尾，自动播放下一集", Toast.LENGTH_SHORT).show()
                            onSwitchEpisode(session.currentIndex + 1)
                        }
                    }
                }
            }
            kotlinx.coroutines.delay(500L)
        }
    }

    BackHandler {
        if (activeBottomPanel.isNotEmpty()) {
            activeBottomPanel = ""
            return@BackHandler
        }
        if (showEpisodePicker || showSettingsSheet || showSleepDialog || showSubtitleDialog || showCastDialog) {
            showEpisodePicker = false
            showSettingsSheet = false
            showSleepDialog = false
            showSubtitleDialog = false
            showCastDialog = false
            return@BackHandler
        }
        if (isTvDevice && showControls) {
            showControls = false
            return@BackHandler
        }
        applySystemBars(false)
        activity?.requestedOrientation = if (isTvDevice) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onClose()
    }

    DisposableEffect(Unit) {
        onDispose {
            if (!incognitoPlay && !session.isLive && session.vodId.isNotBlank()) { val exitPos = engineCurrentPosMs().coerceAtLeast(currentPosMs); val exitDur = engineDurationMs().coerceAtLeast(durationMs); if (resumeAppliedForEp && exitPos > 3_000L && exitDur > 0L) { PlayerPrefs.updateWatchProgress(context, session.sourceKey, session.vodId, exitPos, exitDur); val exitEpName = session.episodes.getOrNull(session.currentIndex)?.name.orEmpty(); val exitEpKey = PlayerPrefs.buildEpisodeProgressKey(session.sourceKey, session.vodId, session.title, exitEpName, session.currentIndex); PlayerPrefs.saveEpisodeProgress(context, exitEpKey, exitPos, exitDur) } }
            runCatching { loudnessEnhancer?.release() }
            runCatching { mpvViewRef?.destroySafe() }
            mpvViewRef = null
            exoPlayer.release()
            applySystemBars(false)
            activity?.requestedOrientation = if (isTvDevice) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    DisposableEffect(exoPlayer, session.currentIndex, autoNext, sleepMinutes) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                    if (!manualOrientation) {
                        val shouldLand = isTvDevice || videoSize.width >= videoSize.height
                        isLandscape = shouldLand
                        activity?.requestedOrientation = if (shouldLand) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        }
                        isFullscreen = true
                        applySystemBars(true)
                    }
                }
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { var foundVideo = false; var foundAudio = false; for (group in tracks.groups) { if (group.type == C.TRACK_TYPE_VIDEO && group.length > 0) foundVideo = true; if (group.type == C.TRACK_TYPE_AUDIO && group.length > 0) foundAudio = true }; hasVideoTrack = foundVideo; hasAudioTrack = foundAudio; tracksInspected = true }; override fun onPlaybackStateChanged(playbackState: Int) { exoPlaybackState = playbackState
                when (playbackState) {
                    Player.STATE_BUFFERING -> isBuffering = true
                    Player.STATE_READY -> {
                        isBuffering = false
                        playErrorMsg = null
                    }
                    Player.STATE_ENDED, Player.STATE_IDLE -> isBuffering = false
                }
                if (playbackState == Player.STATE_READY) { exoPlayer.setPlaybackSpeed(speed); var foundVideo = false; var foundAudio = false; for (group in exoPlayer.currentTracks.groups) { if (group.type == C.TRACK_TYPE_VIDEO && group.length > 0) foundVideo = true; if (group.type == C.TRACK_TYPE_AUDIO && group.length > 0) foundAudio = true }; hasVideoTrack = foundVideo; hasAudioTrack = foundAudio; tracksInspected = true }
                if (playbackState == Player.STATE_ENDED) {
                    if (sleepMinutes == -1) {
                        sleepMinutes = 0
                        exoPlayer.pause()
                        isPlaying = false
                        Toast.makeText(context, "本集已播完，睡眠定时已暂停播放", Toast.LENGTH_LONG).show()
                    } else if (!session.isLive && autoNext && session.currentIndex + 1 < session.episodes.size) {
                        onSwitchEpisode(session.currentIndex + 1)
                    }
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                isBuffering = false; val pos = exoPlayer.currentPosition.coerceAtLeast(currentPosMs); val isNetIo = error.errorCode in PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE; if (isNetIo && pos > 2000L && autoRecoverCount < 3) { autoRecoverCount += 1; val targetPos = when (autoRecoverCount) { 1 -> if (lastRecoverPosMs >= 0L && kotlin.math.abs(pos - lastRecoverPosMs) < 3000L) pos + 2500L else pos; 2 -> pos + 2500L; else -> pos + 5000L }; val dur = exoPlayer.duration; val safeTarget = if (dur > 0L) targetPos.coerceAtMost((dur - 1000L).coerceAtLeast(0L)) else targetPos; lastRecoverPosMs = pos; lastRecoverResetPosMs = safeTarget; exoPlayer.seekTo(safeTarget); exoPlayer.prepare(); exoPlayer.play(); Toast.makeText(context, "网络波动，自动续接播放 (${autoRecoverCount}/3)", Toast.LENGTH_SHORT).show(); return }; var cause: Throwable? = error.cause; var httpCode: Int? = null; while (cause != null) { if (cause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) { httpCode = cause.responseCode; break }; cause = cause.cause }
                if (session.isLive && liveNextIndexAfterProbe < liveCandidates.size) {
                    val nextIdx = liveNextIndexAfterProbe
                    liveAttemptIndex = nextIdx
                    playErrorMsg = null
                    isBuffering = true
                    Toast.makeText(context, "当前直播线路不可用，正在切换备用线路 (${nextIdx + 1}/${liveCandidates.size})", Toast.LENGTH_SHORT).show()
                    return
                }
                val httpSuffix = if (httpCode != null) " [HTTP $httpCode]" else ""
                playErrorMsg = "播放失败（${error.errorCodeName}$httpSuffix）：${error.localizedMessage ?: "无法加载视频流"}"
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }
    LaunchedEffect(session.routeName, session.directUrl, session.currentIndex, session.isLive, reloadNonce, liveAttemptIndex, playerEngine) { exoPlayer.stop(); exoPlayer.clearMediaItems(); mpvViewRef?.stop();
        resolving = true
        playErrorMsg = null
        if (!session.isLive) { val hint = "${session.routeName} ${session.directUrl}".lowercase(); val detectedProvider = when { hint.contains("夸克") || hint.contains("夸父") || hint.contains("quark") -> "quark"; hint.contains("uc") || hint.contains("优汐") || hint.contains("优视") -> "uc"; else -> null }; val directLower = session.directUrl.lowercase(); val isDirectStream = directLower.contains(".m3u8") || directLower.contains(".mp4") || directLower.contains(".mkv"); if (detectedProvider != null && !isDirectStream) { val savedCookies = withContext(Dispatchers.IO) { AndroidSpiderBridge.readDriveCookiesFromDisk(context) }; val hasCred = if (detectedProvider == "uc") !savedCookies["uc"].isNullOrBlank() || !savedCookies["uc_tv"].isNullOrBlank() else !savedCookies[detectedProvider].isNullOrBlank(); if (!hasCred) { playerAutoAuthProvider = detectedProvider; playErrorMsg = "检测到网盘未配置 Cookie，请扫码登录授权（成功后自动播放）"; resolving = false; return@LaunchedEffect } } }
        val headerMap = session.headers.toMutableMap()
        var resolvedObj: JSONObject? = null
        var forcedMimeType: String? = null
        var finalUrl = if (session.isLive) {
            val probed = withContext(Dispatchers.IO) {
                probeFirstWorkingLiveCandidate(liveCandidates, liveAttemptIndex)
            }
            if (probed != null) {
                val (matchedIdx, candidate, foundWorking) = probed
                liveNextIndexAfterProbe = if (foundWorking) matchedIdx + 1 else liveCandidates.size
                headerMap.clear()
                headerMap.putAll(candidate.headers)
                forcedMimeType = candidate.forcedMimeType
                candidate.url
            } else {
                liveNextIndexAfterProbe = liveCandidates.size
                session.directUrl
            }
        } else {
            runCatching {
               val res: Any? = resolvePlaySingleFlight(session.sourceKey, session.vodId, session.routeName, session.directUrl, forceRefresh = reloadNonce > 0)
                when (res) {
                    is JSONObject -> {
                        resolvedObj = res
                        val hObj = res.optJSONObject("headers") ?: res.optJSONObject("header")
                        if (hObj != null) {
                            val keys = hObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val v = hObj.optString(k)
                                if (v.isNotBlank()) headerMap[k] = v
                            }
                        }
                        res.optString("url").ifBlank { session.directUrl }
                    }
                    is String -> res.ifBlank { session.directUrl }
                    else -> session.directUrl
                }
            }.getOrDefault(session.directUrl)
        } 
        val obj = resolvedObj ?: JSONObject()
        val needsSniff = obj.optBoolean("needs_sniff", false) || obj.optInt("parse", 0) == 1 || obj.optInt("jx", 0) == 1
        val lowerUrl = finalUrl.lowercase()
        val isDirectStream = lowerUrl.contains(".m3u8") || lowerUrl.contains(".mp4") || lowerUrl.contains(".mkv") || lowerUrl.contains(".flv") || lowerUrl.contains(".mpd") || lowerUrl.contains(".ts") || lowerUrl.contains("127.0.0.1")
        if ((needsSniff || (!isDirectStream && (lowerUrl.contains(".html") || lowerUrl.contains(".htm")))) && finalUrl.startsWith("http")) {
            val sniffed = AndroidWebSniffer.sniff(context, finalUrl, headerMap, 10_000L)
            if (sniffed != null && sniffed.url.isNotBlank()) {
                finalUrl = sniffed.url
                headerMap.putAll(sniffed.headers)
            } else if (needsSniff) {
                playErrorMsg = "网页嗅探超时，未捕获到有效视频流，请点击重试或切换其他线路"
                resolving = false
                return@LaunchedEffect
            }
        }
        val bridgePort = AndroidSpiderBridge.currentPort
        if (bridgePort > 0) {
            if (finalUrl.startsWith("proxy://", ignoreCase = true)) {
                finalUrl = "http://" + "127.0.0.1:$bridgePort/proxy?" + finalUrl.substring("proxy://".length)
            } else if (finalUrl.contains("127.0.0.1:9978/proxy")) {
                finalUrl = finalUrl.replace("127.0.0.1:9978", "127.0.0.1:$bridgePort")
            }
        }
        var proxyDirectUrl: String? = null
        var proxyDirectHeaders: Map<String, String> = emptyMap()
        var unwrappedSpiderProxy = false
        val schemeHttp = "http" + "://"
        val schemeHttps = "https" + "://"
        if (finalUrl.contains("127.0.0.1:") && finalUrl.contains("url=")) {
            runCatching {
                val parsedUri = android.net.Uri.parse(finalUrl)
                val extracted = parsedUri.getQueryParameter("url")?.trim()?.takeIf { it.startsWith(schemeHttp, ignoreCase = true) || it.startsWith(schemeHttps, ignoreCase = true) }
                val headerJsonStr = parsedUri.getQueryParameter("header")?.trim()
                if (!headerJsonStr.isNullOrBlank()) {
                    val hObj = JSONObject(headerJsonStr)
                    val parsedHeaders = mutableMapOf<String, String>()
                    val keys = hObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = hObj.optString(k)
                        if (v.isNotBlank()) parsedHeaders[k] = v
                    }
                    proxyDirectHeaders = parsedHeaders
                }
                if (!extracted.isNullOrBlank()) {
                    proxyDirectUrl = extracted
                    proxyDirectHeaders.forEach { (k, v) -> headerMap[k] = v }
                    finalUrl = extracted
                    unwrappedSpiderProxy = true
                }
            }
        }
        val routeLowerForUc = session.routeName.lowercase()
        val isUcRouteHint = routeLowerForUc.contains("uc") || routeLowerForUc.contains("优视") || routeLowerForUc.contains("优汐")
        val isQuarkOrCloudProxy = routeLowerForUc.contains("夸克") || routeLowerForUc.contains("quark") || finalUrl.lowercase().contains("do=quark"); if (!session.isLive && finalUrl.contains("127.0.0.1:") && finalUrl.contains("/proxy?") && (isUcRouteHint || isQuarkOrCloudProxy || finalUrl.lowercase().contains("do=uc"))) {
            val unwrappedRedirect = withContext(Dispatchers.IO) { AndroidSpiderBridge.tryUnwrapLocalProxyRedirect(finalUrl) }
            if (unwrappedRedirect != null) {
                proxyDirectUrl = unwrappedRedirect.first
                unwrappedRedirect.second.forEach { (k, v) -> headerMap[k] = v }
                finalUrl = unwrappedRedirect.first
                unwrappedSpiderProxy = true
            }
        }
        val lowerNetUrl = finalUrl.lowercase()
        val isHlsOrMpd = lowerNetUrl.contains(".m3u8") || lowerNetUrl.contains(".mpd") || lowerNetUrl.contains("type=mpd")
        val isLoopbackUrl = lowerNetUrl.startsWith(schemeHttp + "127.0.0.1") || lowerNetUrl.startsWith(schemeHttp + "localhost")
        val isUcDirectUrl = listOf("pds.uc.cn", "drive.uc.cn", "ucweb", "dl-pc-uc", "dl-uc", ".uc.cn").any { lowerNetUrl.contains(it) } || (isUcRouteHint && !isHlsOrMpd && !isLoopbackUrl && finalUrl.startsWith("http", ignoreCase = true))
        val isNetdiskUrl = unwrappedSpiderProxy || isUcDirectUrl || listOf("drive.quark.cn", "quark", "baidupcs", "alipan", "aliyundrive", "115cdn", "123pan", "xunlei", ".iso").any { lowerNetUrl.contains(it) }
        if (!session.isLive && !isHlsOrMpd && !isLoopbackUrl && isUcDirectUrl && finalUrl.startsWith("http", ignoreCase = true)) {
            val ucFastUrl = withContext(Dispatchers.IO) { AndroidSpiderBridge.registerUcRangeProxy(finalUrl, headerMap) }
            if (!ucFastUrl.isNullOrBlank()) {
                proxyDirectUrl = finalUrl
                proxyDirectHeaders = headerMap.toMap()
                finalUrl = ucFastUrl
                headerMap.clear()
            }
        }
        val afterUcLoopback = finalUrl.lowercase().let { it.startsWith(schemeHttp + "127.0.0.1") || it.startsWith(schemeHttp + "localhost") }
        if (!session.isLive && !isHlsOrMpd && !afterUcLoopback && isNetdiskUrl && finalUrl.startsWith("http", ignoreCase = true)) {
            runCatching {
                val relayRes = SolisNative.call("register_relay", JSONObject().apply {
                    put("url", finalUrl)
                    put("headers", JSONObject().apply { headerMap.forEach { (k, v) -> put(k, v) } })
                })
                val relayUrl = (relayRes as? JSONObject)?.optString("relay_url")?.trim().orEmpty()
                if (relayUrl.isNotBlank()) {
                    proxyDirectUrl = finalUrl
                    proxyDirectHeaders = headerMap.toMap()
                    finalUrl = relayUrl
                    headerMap.clear()
                }
            }
        }
        val defaultUa = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            val effectiveUa = headerMap.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value ?: defaultUa
        headerMap.keys.filter { it.equals("User-Agent", ignoreCase = true) }.forEach { headerMap.remove(it) }
        if (finalUrl.contains("mpvideo", ignoreCase = true) && finalUrl.contains("qpic", ignoreCase = true) && headerMap.keys.none { it.equals("Referer", ignoreCase = true) }) { headerMap["Referer"] = "https://mp.weixin.qq.com/" }; downloadDirectUrl = proxyDirectUrl ?: finalUrl; resolvedUrl = finalUrl
        resolvedHeaders = headerMap.toMap()
        val trimmedUrl = finalUrl.trim()
        val hasValidScheme = trimmedUrl.startsWith("http://", ignoreCase = true) ||
            trimmedUrl.startsWith("https://", ignoreCase = true) ||
            trimmedUrl.startsWith("file://", ignoreCase = true) ||
            trimmedUrl.startsWith("rtsp://", ignoreCase = true) ||
            trimmedUrl.startsWith("rtmp://", ignoreCase = true)
        if (trimmedUrl.isBlank() || !hasValidScheme || trimmedUrl.contains("127.0.0.1:5266?url=&")) {
            isBuffering = false
            playErrorMsg = "该线路未返回有效播放地址，请尝试切换其他线路或网盘"
            val spiderErr = obj.optString("errMsg").ifBlank { obj.optString("msg") }; val errHint = "${session.routeName} ${session.directUrl} $spiderErr".lowercase(); val detectedErrProvider = when { errHint.contains("夸克") || errHint.contains("夸父") || errHint.contains("quark") -> "quark"; errHint.contains("uc") || errHint.contains("优汐") || errHint.contains("优视") -> "uc"; errHint.contains("百度") || errHint.contains("baidu") -> "baidu"; errHint.contains("阿里") || errHint.contains("aliyun") || errHint.contains("alipan") -> "aliyun"; errHint.contains("115") || errHint.contains("pan115") -> "pan115"; else -> null }; if (detectedErrProvider != null) { val errLower = spiderErr.lowercase(); val hasAuthHint = errLower.contains("扫码") || errLower.contains("登录") || errLower.contains("cookie") || errLower.contains("token") || errLower.contains("stoken"); val savedCookies = withContext(Dispatchers.IO) { AndroidSpiderBridge.readDriveCookiesFromDisk(context) }; val hasCred = if (detectedErrProvider == "uc") !savedCookies["uc"].isNullOrBlank() || !savedCookies["uc_tv"].isNullOrBlank() else !savedCookies[detectedErrProvider].isNullOrBlank(); if (hasAuthHint || !hasCred) { playerAutoAuthProvider = detectedErrProvider; playErrorMsg = spiderErr.ifBlank { "检测到网盘未登录或授权已失效，请扫码登录" } } }
        }
        if (playErrorMsg == null && useMpv) {
            isBuffering = true
            val explicitRefreshMpv = pendingRefreshResumeMs
            val introMsMpv = skipIntroSec * 1000L
            val initialResumeMs = if (!session.isLive) {
                val epName = session.episodes.getOrNull(session.currentIndex)?.name.orEmpty()
                val epKey = PlayerPrefs.buildEpisodeProgressKey(session.sourceKey, session.vodId, session.title, epName, session.currentIndex)
                val savedEp = PlayerPrefs.getEpisodeProgress(context, epKey)
                val savedHist = PlayerPrefs.getWatchHistoryItem(context, session.sourceKey, session.vodId, session.title)?.takeIf { it.episodeName == epName || it.episodeUrl == session.directUrl }?.positionMs ?: 0L
                val savedCand = if (savedEp > 0L) savedEp else savedHist
                if (explicitRefreshMpv != null && explicitRefreshMpv > 3_000L) explicitRefreshMpv
                else if (skipIntroSec > 0 && savedCand < introMsMpv) introMsMpv
                else if (savedCand > 3_000L) savedCand else 0L
            } else 0L
            if (initialResumeMs > 3_000L) {
                resumeAppliedForEp = true
                introAppliedForEp = true
                pendingRefreshResumeMs = null
                val tip = if (explicitRefreshMpv == null && skipIntroSec > 0 && initialResumeMs == introMsMpv) "已自动跳过片头 ${skipIntroSec}s" else "已自动续播至 ${formatTimeMs(initialResumeMs)}"
                Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
            }
            mpvPendingUrl = finalUrl
            mpvPendingUa = effectiveUa
            mpvPendingHeaders = headerMap.toMap()
            mpvPendingStartMs = initialResumeMs
            val preferDv = isLikelyDolbyVision || detectedDolbyVisionStream
            mpvDecodeMode = if (preferDv) "sw" else "hw"
            mpvLoadNonce += 1
            mpvViewRef?.loadMediaIfChanged(mpvLoadNonce, finalUrl, effectiveUa, mpvPendingHeaders, preferDvMapping = preferDv, startPositionMs = initialResumeMs)
        } else if (playErrorMsg == null) {
            val isLocalProxyStream = finalUrl.contains("127.0.0.1") || finalUrl.contains("localhost")
            val dsFactory = DefaultHttpDataSource.Factory().setConnectTimeoutMs(8_000).setReadTimeoutMs(if (isLocalProxyStream) 30_000 else 15_000)
                .setAllowCrossProtocolRedirects(true).setUserAgent(effectiveUa)
                .setDefaultRequestProperties(headerMap)
            val extractorsFactory = androidx.media3.extractor.DefaultExtractorsFactory()
                .setConstantBitrateSeekingEnabled(true)
            val lowerFinalUrl = finalUrl.lowercase()
            val mediaItemBuilder = MediaItem.Builder().setUri(finalUrl)
            if (!forcedMimeType.isNullOrBlank()) {
                mediaItemBuilder.setMimeType(forcedMimeType)
            } else if (lowerFinalUrl.contains("type=mpd") || lowerFinalUrl.contains(".mpd")) {
                mediaItemBuilder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD)
            } else if (lowerFinalUrl.contains(".m3u8")) {
                mediaItemBuilder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
            }
            val mediaItem = mediaItemBuilder.build()
            val mediaSource = (if (lowerFinalUrl.contains(".iso") || lowerFinalUrl.contains("byteimg.com") || lowerFinalUrl.contains(".image?") || lowerFinalUrl.contains(".jpg~tplv") || lowerFinalUrl.contains("mime_type=video_mp4") || lowerFinalUrl.contains("mime_type=video/mp4") || lowerFinalUrl.contains("video/tos/")) ProgressiveMediaSource.Factory(dsFactory, extractorsFactory) else DefaultMediaSourceFactory(dsFactory, extractorsFactory))
                .createMediaSource(mediaItem)
            exoPlayer.setMediaSource(mediaSource)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            exoPlayer.play()
            exoPlayer.setPlaybackSpeed(speed); if (!session.isLive && session.currentIndex + 1 in session.episodes.indices) { val nextEp = session.episodes[session.currentIndex + 1]; val nextSourceType = sourceTypeByKey[session.sourceKey].orEmpty(); val cloudKeywords = listOf("夸克", "UC", "优视", "优汐", "百度", "嘟嘟", "阿里", "115", "天翼", "迅雷", "移动", "123", "原画", "无限", "网盘"); val isSpiderOrCloud = nextSourceType.startsWith("spider", ignoreCase = true) || nextSourceType.contains("jar", ignoreCase = true) || cloudKeywords.any { session.routeName.contains(it, ignoreCase = true) }; if (!isSpiderOrCloud && nextEp.url.isNotBlank()) { launch(Dispatchers.IO) { runCatching { resolvePlaySingleFlight(session.sourceKey, session.vodId, session.routeName, nextEp.url) } } } }; val fallbackUrl = proxyDirectUrl; if (!fallbackUrl.isNullOrBlank()) { launch { kotlinx.coroutines.delay(10_000L); if ((exoPlayer.currentPosition <= 0L && !exoPlayer.isPlaying) || playErrorMsg != null) { playErrorMsg = null; isBuffering = true; proxyDirectHeaders.forEach { (k, v) -> headerMap[k] = v }; resolvedUrl = fallbackUrl; resolvedHeaders = headerMap.toMap(); val directUa = headerMap.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value ?: effectiveUa; headerMap.keys.filter { it.equals("User-Agent", ignoreCase = true) }.forEach { headerMap.remove(it) }; val directDsFactory = DefaultHttpDataSource.Factory().setConnectTimeoutMs(8_000).setReadTimeoutMs(15_000).setAllowCrossProtocolRedirects(true).setUserAgent(directUa).setDefaultRequestProperties(headerMap); val directExtractors = androidx.media3.extractor.DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true); val directLower = fallbackUrl.lowercase(); val directMediaSource = (if (directLower.contains(".iso")) ProgressiveMediaSource.Factory(directDsFactory, directExtractors) else DefaultMediaSourceFactory(directDsFactory, directExtractors)).createMediaSource(MediaItem.fromUri(fallbackUrl)); exoPlayer.setMediaSource(directMediaSource); exoPlayer.prepare(); exoPlayer.playWhenReady = true; exoPlayer.play(); exoPlayer.setPlaybackSpeed(speed); Toast.makeText(context, "中继加速异常，已自动切换直连", Toast.LENGTH_SHORT).show() } } }
        } 
        resolving = false
    }

    LaunchedEffect(loudnessPercent, exoPlayer.audioSessionId) {
        val audioSessionId = exoPlayer.audioSessionId
        if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId != 0) {
            runCatching {
                if (loudnessEnhancer == null) {
                    loudnessEnhancer = LoudnessEnhancer(audioSessionId)
                }
                val gainMb = ((loudnessPercent - 100f).coerceIn(0f, 100f) * 15f).roundToInt()
                loudnessEnhancer?.setTargetGain(gainMb)
                loudnessEnhancer?.enabled = gainMb > 0
            }
        }
    }

    val tvPlayerMode = remember { TvMode.isTv(context) }
    val playerRootFocusRequester = remember { FocusRequester() }
    val centerPlayFocusRequester = remember { FocusRequester() }
    val bottomFirstFocusRequester = remember { FocusRequester() }
    var tvControlsFocusTarget by remember { mutableStateOf("center") }
    var tvControlInteractionNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(tvPlayerMode, session.directUrl) {
        if (tvPlayerMode) {
            kotlinx.coroutines.delay(140L)
            if (showControls && !isLocked && !resolving && playErrorMsg == null) {
                runCatching { centerPlayFocusRequester.requestFocus() }
            } else {
                runCatching { playerRootFocusRequester.requestFocus() }
            }
        }
    }
    LaunchedEffect(tvPlayerMode, showControls, isLocked, resolving, playErrorMsg, tvControlsFocusTarget) {
        if (!tvPlayerMode) return@LaunchedEffect
        if (showControls && !isLocked) {
            kotlinx.coroutines.delay(120L)
            val ok = when (tvControlsFocusTarget) {
                "bottom" -> runCatching { bottomFirstFocusRequester.requestFocus(); true }.getOrDefault(false)
                else -> runCatching { centerPlayFocusRequester.requestFocus(); true }.getOrDefault(false)
            }
            if (!ok) {
                runCatching { bottomFirstFocusRequester.requestFocus() }
            }
        } else if (!showControls && !showEpisodePicker && !showSettingsSheet && !showSleepDialog && !showSubtitleDialog && !showCastDialog) {
            kotlinx.coroutines.delay(80L)
            runCatching { playerRootFocusRequester.requestFocus() }
        }
    }
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerRootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    if (showControls) {
                        tvControlInteractionNonce += 1
                    }
                    when (ev.key) {
                        Key.MediaPlayPause -> {
                            engineTogglePlay()
                            showControls = true
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaPlay -> {
                            enginePlay()
                            showControls = true
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaPause -> {
                            enginePause()
                            showControls = true
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaNext -> {
                            if (!session.isLive && session.currentIndex + 1 < session.episodes.size) {
                                onSwitchEpisode(session.currentIndex + 1)
                            }
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaPrevious -> {
                            if (!session.isLive && session.currentIndex > 0) {
                                onSwitchEpisode(session.currentIndex - 1)
                            }
                            return@onPreviewKeyEvent true
                        }
                    }
                }
                if (!tvPlayerMode || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val hasOverlay = showEpisodePicker || showSettingsSheet || showSleepDialog || showSubtitleDialog || showCastDialog || activeBottomPanel.isNotEmpty()
                if (ev.key == Key.Menu) {
                    if (showEpisodePicker || showSettingsSheet) {
                        showEpisodePicker = false
                        showSettingsSheet = false
                    } else {
                        showControls = true
                        showEpisodePicker = true
                    }
                    return@onPreviewKeyEvent true
                }
                // 控制栏展开或有弹窗时完全放行方向键与确定键，让顶部/中间/底部全部悬浮按钮自由遥控选择与操作
                if (showControls || hasOverlay) {
                    return@onPreviewKeyEvent false
                }
                when (ev.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        tvControlsFocusTarget = "center"
                        showControls = true
                        true
                    }
                    Key.DirectionLeft -> {
                        if (!session.isLive) {
                            val target = (engineCurrentPosMs() - 10_000L).coerceAtLeast(0L)
                            engineSeekTo(target)
                            tvControlsFocusTarget = "center"
                            showControls = true
                            true
                        } else false
                    }
                    Key.DirectionRight -> {
                        if (!session.isLive) {
                            val dur = engineDurationMs()
                            val target = (engineCurrentPosMs() + 10_000L).let { if (dur > 0L) it.coerceAtMost(dur) else it }
                            engineSeekTo(target)
                            tvControlsFocusTarget = "center"
                            showControls = true
                            true
                        } else false
                    }
                    Key.DirectionUp -> {
                        if (session.isLive && session.currentIndex > 0) {
                            onSwitchEpisode(session.currentIndex - 1)
                        } else {
                            showEpisodePicker = true
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        if (session.isLive && session.currentIndex + 1 < session.episodes.size) {
                            onSwitchEpisode(session.currentIndex + 1)
                        } else {
                            tvControlsFocusTarget = "bottom"
                            showControls = true
                        }
                        true
                    }
                    else -> false
                }
            },
        color = Color.Black
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { videoBoxSize = it },
            contentAlignment = Alignment.Center
        ) {
            // 1. 底层全屏播放画布（始终 fillMaxSize，唤醒/隐藏按钮完全不影响画面尺寸）
            if (!resolving) {
                if (useMpv) {
                    AndroidView(
                        factory = { ctx ->
                            SolisMpvView(ctx).apply {
                                keepScreenOn = true
                                initializeSafe()
                                listener = object : SolisMpvView.Listener {
                                    override fun onPositionChanged(posMs: Long) {
                                        if (!isSeeking) currentPosMs = posMs
                                    }
                                    override fun onDurationChanged(durMs: Long) {
                                        durationMs = durMs
                                        if (durMs > 0L) {
                                            mpvReadyForProgress = true
                                            playErrorMsg = null
                                        }
                                    }
                                    override fun onPlayingChanged(playing: Boolean) {
                                        isPlaying = playing
                                        if (playing) playErrorMsg = null
                                    }
                                    override fun onBufferingChanged(buffering: Boolean) {
                                        isBuffering = buffering
                                        if (!buffering) mpvReadyForProgress = true
                                    }
                                    override fun onVideoSizeChanged(w: Int, h: Int) {
                                        if (w > 0 && h > 0) {
                                            videoWidth = w
                                            videoHeight = h
                                            if (!manualOrientation) {
                                                val shouldLand = isTvDevice || w >= h
                                                isLandscape = shouldLand
                                                activity?.requestedOrientation = if (shouldLand) {
                                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                                } else {
                                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                                }
                                                isFullscreen = true
                                                applySystemBars(true)
                                            }
                                        }
                                    }
                                    override fun onCodecChanged(vCodec: String, aCodec: String) {
                                        mpvVideoCodec = vCodec
                                        mpvAudioCodec = aCodec
                                    }
                                    override fun onDecodeModeChanged(mode: String) {
                                        mpvDecodeMode = mode
                                        if (mode == "sw") {
                                            detectedDolbyVisionStream = true
                                            Toast.makeText(context, "检测到杜比视界视频流，已自动启用软解原色映射", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    override fun onTracksUpdated(audios: List<MpvTrackInfo>, subs: List<MpvTrackInfo>) {
                                        mpvAudioTracks = audios
                                        mpvSubTracks = subs
                                        selectedMpvSubId = subs.firstOrNull { it.selected }?.id
                                        subtitlesEnabled = selectedMpvSubId != null
                                        hasAudioTrack = audios.isNotEmpty()
                                        tracksInspected = true
                                    }
                                    override fun onEnded() {
                                        if (sleepMinutes == -1) {
                                            sleepMinutes = 0
                                            enginePause()
                                            Toast.makeText(context, "本集已播完，睡眠定时已暂停播放", Toast.LENGTH_LONG).show()
                                        } else if (!session.isLive && autoNext && session.currentIndex + 1 < session.episodes.size) {
                                            onSwitchEpisode(session.currentIndex + 1)
                                        }
                                    }
                                    override fun onError(message: String) {
                                        isBuffering = false
                                        isPlaying = false
                                        playErrorMsg = message
                                    }
                                }
                                mpvViewRef = this
                            }
                        },
                        update = { view ->
                            mpvViewRef = view
                            view.setResizeMode(resizeModeIndex)
                            view.setSpeed(speed)
                            view.setVolumePercent(loudnessPercent)
                            if (mpvPendingUrl.isNotBlank()) {
                                view.loadMediaIfChanged(mpvLoadNonce, mpvPendingUrl, mpvPendingUa, mpvPendingHeaders, preferDvMapping = isLikelyDolbyVision || detectedDolbyVisionStream, startPositionMs = mpvPendingStartMs)
                            }
                        },
                        onRelease = { view ->
                            runCatching { view.destroySafe() }
                            if (mpvViewRef === view) mpvViewRef = null
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = false
                                keepScreenOn = true
                            }
                        },
                        update = { view ->
                            view.player = exoPlayer
                            view.resizeMode = when (resizeModeIndex) {
                                1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // 1.5 纯音频/音乐线路自动检测状态（实际渲染在手势层之上，以便上一曲/暂停/下一曲与点击歌词可正常交互）
            val currentEpName = session.episodes.getOrNull(session.currentIndex)?.name.orEmpty()
            val effectivePlayUrl = resolvedUrl ?: session.directUrl
            val likelyAudioRoute = remember(session.sourceKey, session.routeName, session.title, currentEpName, effectivePlayUrl, session.isLive) {
                !session.isLive && isLikelyAndroidAudioRoute(
                    sourceKey = session.sourceKey,
                    routeName = session.routeName,
                    title = session.title,
                    episodeName = currentEpName,
                    url = effectivePlayUrl
                )
            }
            val hasVideoFrame = videoWidth > 0 && videoHeight > 0
            val isConfirmedPureAudioCandidate = !session.isLive && !resolving && exoPlaybackState == Player.STATE_READY && !hasVideoFrame && !hasVideoTrack && (hasAudioTrack || (likelyAudioRoute && tracksInspected)); LaunchedEffect(isConfirmedPureAudioCandidate, likelyAudioRoute, session.directUrl, session.currentIndex, reloadNonce) { if (isConfirmedPureAudioCandidate) { kotlinx.coroutines.delay(if (likelyAudioRoute) 350L else 700L); audioVisualConfirmed = true } else { audioVisualConfirmed = false } }
            val showAudioVisual = isConfirmedPureAudioCandidate && audioVisualConfirmed
            val exoDetectedDolbyVision = remember(tracksInspected, exoPlaybackState, videoWidth, videoHeight) {
                exoPlayer.currentTracks.groups.any { group ->
                    group.type == C.TRACK_TYPE_VIDEO && (0 until group.length).any { idx ->
                        val fmt = group.getTrackFormat(idx)
                        val mime = fmt.sampleMimeType?.lowercase().orEmpty()
                        val codecs = fmt.codecs?.lowercase().orEmpty()
                        mime == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION ||
                            mime.contains("dolby") ||
                            codecs.contains("dvhe") ||
                            codecs.contains("dvh1") ||
                            codecs.contains("dvav") ||
                            codecs.contains("dva1") ||
                            codecs.contains("dav1")
                    }
                }
            }
            LaunchedEffect(exoDetectedDolbyVision, useMpv, preferredEngineMode, resolving, autoFallbackUsedForEp) {
                if (preferredEngineMode == "auto" && !useMpv && !resolving && !autoFallbackUsedForEp && exoDetectedDolbyVision) {
                    detectedDolbyVisionStream = true
                    autoFallbackUsedForEp = true
                    Toast.makeText(context, "检测到杜比视界(DV)视频流，已自动切换 MPV 原色播放", Toast.LENGTH_SHORT).show()
                    switchPlayerEngine("mpv")
                }
            }
            val unsupportedVideoGroup = remember(tracksInspected, exoPlaybackState, videoWidth, videoHeight) {
                exoPlayer.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 && !it.isSupported }
            }
            LaunchedEffect(unsupportedVideoGroup, useMpv, preferredEngineMode, resolving, exoPlaybackState, hasVideoFrame) {
                if (preferredEngineMode == "auto" && !useMpv && !resolving && exoPlaybackState == Player.STATE_READY && !hasVideoFrame && !autoFallbackUsedForEp && unsupportedVideoGroup != null) {
                    autoFallbackUsedForEp = true
                    Toast.makeText(context, "检测到不支持编码，已自动切换 MPV 播放", Toast.LENGTH_SHORT).show()
                    switchPlayerEngine("mpv")
                }
            }
            if (!useMpv && !resolving && exoPlaybackState == Player.STATE_READY && !hasVideoFrame && unsupportedVideoGroup != null) {
                val uFmt = unsupportedVideoGroup.getTrackFormat(0)
                val uCodec = buildString {
                    append((uFmt.sampleMimeType ?: "未知编码").removePrefix("video/"))
                    uFmt.codecs?.takeIf { it.isNotBlank() }?.let { append(" / ").append(it) }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xCC161A26),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("ExoPlayer 暂不支持该视频编码", color = Color(0xFFFFD166), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("检测到编码：$uCodec（当前仅音频播放）", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { switchPlayerEngine("mpv") }) { Text("切 MPV 内核播放") }
                            OutlinedButton(onClick = {
                                val playLink = resolvedUrl.orEmpty().ifBlank { session.directUrl }
                                if (playLink.isNotBlank()) {
                                    enginePause()
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(Uri.parse(playLink), "video/*") }
                                        context.startActivity(Intent.createChooser(intent, "选择外部播放器"))
                                    }
                                }
                            }) { Text("用外置播放器打开") }
                        }
                    }
                }
            }

            PlayerDanmakuLayer(items = danmakuItems, positionMs = currentPosMs, enabled = danmakuEnabled, isPlaying = isPlaying, modifier = Modifier.fillMaxSize()) //（按 currentPosMs 同步，不影响播放画面尺寸）
            if (danmakuEnabled && danmakuList.isNotEmpty() && !resolving) {
                val windowMs = 8500L
                val visibleComments = remember(currentPosMs / 250L, danmakuList) {
                    danmakuList.filter { (tMs, _, _) -> currentPosMs in tMs..(tMs + windowMs) }.take(18)
                }
                Box(modifier = Modifier.fillMaxSize().padding(top = 44.dp)) {
                    visibleComments.forEachIndexed { idx, (tMs, text, colorInt) ->
                        val progress = ((currentPosMs - tMs).toFloat() / windowMs.toFloat()).coerceIn(0f, 1f)
                        val lane = (idx % 6)
                        val yDp = (lane * 28).dp
                        val widthPx = videoBoxSize.width.coerceAtLeast(800).toFloat()
                        val xPx = widthPx * (1.0f - progress * 1.45f)
                        Text(
                            text = text,
                            color = Color(0xFF000000 or colorInt.toLong()),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier
                                .padding(top = yDp)
                                .graphicsLayer { translationX = xPx }
                        )
                    }
                }
            }

            // 2. 全屏手势层（单击唤醒/隐藏悬浮控件、双击暂停/播放、长按2x倍速、左右滑动快进、上下滑动亮度/音量）
            LaunchedEffect(isLocked, showControls, activeBottomPanel, tvControlInteractionNonce) {
                if (showControls && activeBottomPanel.isEmpty() && !showEpisodePicker && !showSettingsSheet && !showSleepDialog && !showSubtitleDialog && !showCastDialog) {
                    kotlinx.coroutines.delay(if (isLocked) 3000L else if (tvPlayerMode) 8000L else 5000L)
                    showControls = false
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked, gesturesEnabled, playerEngine) {
                        detectTapGestures(
                            onTap = {
                                if (activeBottomPanel.isNotEmpty()) {
                                    activeBottomPanel = ""
                                } else {
                                    showControls = !showControls
                                }
                            },
                            onDoubleTap = {
                                if (!isLocked && gesturesEnabled) {
                                    engineTogglePlay()
                                }
                            },
                            onLongPress = {
                                if (!isLocked && gesturesEnabled) {
                                    savedSpeedBeforeLongPress = speed
                                    isLongPressSpeed = true
                                    engineSetSpeed(2.0f)
                                }
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (isLongPressSpeed) {
                                    isLongPressSpeed = false
                                    engineSetSpeed(savedSpeedBeforeLongPress)
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, gesturesEnabled, session.isLive, videoBoxSize, playerEngine) {
                        if (!isLocked && gesturesEnabled && !session.isLive) {
                            var startPosMs = 0L
                            var dragAccumX = 0f
                    var dragAllowed = false
                            detectHorizontalDragGestures(
                                onDragStart =  { offset ->
                            val edgeX = (videoBoxSize.width * 0.12f).coerceAtLeast(120f)
                            val bottomY = videoBoxSize.height - (videoBoxSize.height * 0.15f).coerceAtLeast(140f)
                            dragAllowed = videoBoxSize.width > 0 && videoBoxSize.height > 0 &&
                                offset.x in edgeX..(videoBoxSize.width - edgeX) &&
                                offset.y in 90f..bottomY
                            if (dragAllowed) {
                                    startPosMs = engineCurrentPosMs()
                                    dragAccumX = 0f }
                                },
                                onHorizontalDrag = { _, dragAmount ->
                            if (dragAllowed) {
                                    dragAccumX += dragAmount
                                    val w = videoBoxSize.width.coerceAtLeast(1).toFloat()
                                    val dur = engineDurationMs()
                                    val deltaMs = ((dragAccumX / w) * 90_000f).toLong()
                                    val target = (startPosMs + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
                                    seekTargetMs = target
                                    gestureHint = "${formatTimeMs(target)} / ${formatTimeMs(dur)}" }
                                },
                                onDragEnd = {
                                    seekTargetMs?.let { engineSeekTo(it) }
                                    seekTargetMs = null
                                    gestureHint = null
                                },
                                onDragCancel = {
                                    seekTargetMs = null
                                    gestureHint = null
                                }
                            )
                        }
                    }
                    .pointerInput(isLocked, gesturesEnabled, videoBoxSize) {
                        if (!isLocked && gesturesEnabled) {
                            var isLeftSide = true
                            var startBrightness = 0.5f
                            var startVolume = 0
                            val audioManager = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager
                            val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                            var dragAccumY = 0f
                            var verticalAllowed = false
                            detectVerticalDragGestures(
                                onDragStart = { offset ->
                                    val bottomGuard = (videoBoxSize.height * 0.15f).coerceAtLeast(140f)
                                    verticalAllowed = offset.y in 90f..(videoBoxSize.height - bottomGuard)
                                    if (verticalAllowed) {
                                    isLeftSide = offset.x < (videoBoxSize.width / 2f)
                                    dragAccumY = 0f
                                    val curB = activity?.window?.attributes?.screenBrightness ?: -1f
                                    startBrightness = if (curB < 0f) 0.5f else curB
                                    startVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0 }
                                },
                                onVerticalDrag = { _, dragAmount ->
                                    if (verticalAllowed) {
                                    dragAccumY -= dragAmount
                                    val h = videoBoxSize.height.coerceAtLeast(1).toFloat()
                                    val ratio = dragAccumY / h
                                    if (isLeftSide) {
                                        val nextB = (startBrightness + ratio).coerceIn(0.01f, 1.0f)
                                        activity?.window?.let { win ->
                                            val lp = win.attributes
                                            lp.screenBrightness = nextB
                                            win.attributes = lp
                                        }
                                        gestureHint = "亮度 ${(nextB * 100).toInt()}%"
                                    } else {
                                        val nextV = (startVolume + (ratio * maxVol).toInt()).coerceIn(0, maxVol)
                                        audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, nextV, 0)
                                        gestureHint = "音量 ${(nextV * 100 / maxVol)}%"
                                    } }
                                },
                                onDragEnd = { if (verticalAllowed) { gestureHint = null } },
                                onDragCancel = { gestureHint = null }
                            )
                        }
                    }
            ) {}

            if (showAudioVisual) {
                MusicVisualOverlay(
                    vodName = session.title,
                    episodeName = currentEpName,
                    fallbackPoster = session.poster,
                    currentPosMs = currentPosMs,
                    isPlaying = isPlaying,
                    hasPrev = session.currentIndex > 0,
                    hasNext = session.currentIndex + 1 < session.episodes.size,
                    onPrev = {
                        if (session.currentIndex > 0) onSwitchEpisode(session.currentIndex - 1)
                    },
                    onTogglePlay = { engineTogglePlay() },
                    onNext = {
                        if (session.currentIndex + 1 < session.episodes.size) onSwitchEpisode(session.currentIndex + 1)
                    },
                    onBackgroundTap = {
                        if (activeBottomPanel.isNotEmpty()) {
                            activeBottomPanel = ""
                        } else {
                            showControls = !showControls
                        }
                    },
                    onSeekTo = { targetMs -> engineSeekTo(targetMs) },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 手势/倍速提示胶囊
            if (isLongPressSpeed) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp)
                ) {
                    Text("▶▶ 2.0x 倍速中", color = Color.White, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
            gestureHint?.let { hint ->
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Text(hint, color = Color.White, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }

            // 左侧锁屏图标（仅触屏手机/平板显示，TV 遥控模式隐藏避免误触）
            if (showControls && !tvPlayerMode) {
                IconButton(
                    onClick = { isLocked = !isLocked },
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp)
                ) {
                    Icon(
                        if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = if (isLocked) "解锁" else "锁屏",
                        tint = Color.White
                    )
                }
            }

            // 2.5 画面中央缓冲与错误提示浮层
            if ((resolving || isBuffering) && playErrorMsg == null) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                    ) {
                        CircularProgressIndicator(color = Color.White)
                        Text("正在加载视频...", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (playErrorMsg != null) {
                Surface(
                    color = Color.Black.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)
                    ) {
                      val rawError = playErrorMsg ?: ""
                      val targetUrl = (resolvedUrl ?: session.directUrl).trim()
                      val isIsoError = targetUrl.substringBefore('?').substringBefore('#').lowercase().endsWith(".iso") || rawError.lowercase().contains(".iso")
                        Text(
                            text = if (isIsoError) "$rawError\n提示：.iso 文件可能为蓝光镜像或特殊封装，可尝试切换「外置播放器」或「返回换源」" else rawError,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { val cur = engineCurrentPosMs().coerceAtLeast(currentPosMs); if (cur > 0L) pendingRefreshResumeMs = cur; resolving = true; if (useMpv) mpvViewRef?.stop() else { exoPlayer.stop(); exoPlayer.clearMediaItems() }; reloadNonce += 1 },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("重试", maxLines = 1, softWrap = false)
                            }
                            Button(
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                onClick = {
                                if (targetUrl.isBlank()) {
                                    Toast.makeText(context, "暂无可用播放链接", Toast.LENGTH_SHORT).show()
                                } else {
                                    try {
                                        val extIntent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(Uri.parse(targetUrl), "video/*")
                                            if (resolvedHeaders.isNotEmpty()) {
                                                val headerArray = resolvedHeaders.flatMap { (k, v) -> listOf(k, v) }.toTypedArray()
                                                putExtra("headers", headerArray)
                                            }
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(Intent.createChooser(extIntent, "选择外置播放器"))
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "未找到可用的外置播放器", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }) {
                                Text("外置播放器", maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = { onClose() },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("返回换源", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
playerAutoAuthProvider?.let { authProv ->
    if (authProv == "uc") { var qrSession by remember(authProv) { mutableStateOf<UcTvQrSession?>(null) }; var statusText by remember(authProv) { mutableStateOf("正在生成 UC TV 登录二维码...") }; LaunchedEffect(authProv) { val createRes = withContext(Dispatchers.IO) { UcTvOAuth.create() }; val s = createRes.getOrNull(); if (s == null) { statusText = "二维码生成失败：${createRes.exceptionOrNull()?.message ?: "网络异常"}"; return@LaunchedEffect }; qrSession = s; statusText = "请使用手机 UC 浏览器扫码登录"; while (playerAutoAuthProvider == "uc") { delay(2000L); val pollRes = withContext(Dispatchers.IO) { UcTvOAuth.poll(s) }; when (pollRes) { is UcTvPollResult.Pending -> {}; is UcTvPollResult.Expired -> { statusText = "二维码已过期，请关闭重试"; break }; is UcTvPollResult.Error -> { statusText = "轮询失败：${pollRes.message}"; break }; is UcTvPollResult.Authorized -> { statusText = "授权成功，正在保存凭证..."; val exRes = withContext(Dispatchers.IO) { UcTvOAuth.exchange(s, pollRes.code) }; val fullJson = exRes.getOrNull(); if (!fullJson.isNullOrBlank()) { withContext(Dispatchers.IO) { SolisNative.call("save_drive_cookie", JSONObject().apply { put("provider", "uc_tv"); put("cookie", fullJson) }); SolisNative.call("save_drive_cookie", JSONObject().apply { put("provider", "uc_tv_device_id"); put("cookie", s.deviceId) }); val updated = AndroidSpiderBridge.readDriveCookiesFromDisk(context).toMutableMap(); updated["uc_tv"] = fullJson; updated["uc_tv_device_id"] = s.deviceId; AndroidSpiderBridge.writeDriveCookiesToDisk(context, updated) }; Toast.makeText(context, "UC 授权成功，自动续播中", Toast.LENGTH_SHORT).show(); playerAutoAuthProvider = null; playErrorMsg = null; reloadNonce += 1 } else { statusText = "换取令牌失败：${exRes.exceptionOrNull()?.message ?: "未知错误"}" }; break } } } }; Dialog(onDismissRequest = { playerAutoAuthProvider = null }) { Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) { Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("UC 网盘扫码登录", style = MaterialTheme.typography.titleMedium); val qrRaw = qrSession?.qrData?.trim().orEmpty(); if (qrRaw.startsWith("http", ignoreCase = true)) { AsyncImage(model = qrRaw, contentDescription = null, modifier = Modifier.size(200.dp)) } else if (qrRaw.isNotEmpty()) { val bmp = remember(qrRaw) { runCatching { val b64 = qrRaw.substringAfter("base64,", qrRaw); val bytes = Base64.decode(b64, Base64.DEFAULT); BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull() }; if (bmp != null) Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(200.dp)) else CircularProgressIndicator() } else { CircularProgressIndicator() }; Text(statusText, style = MaterialTheme.typography.bodySmall); TextButton(onClick = { playerAutoAuthProvider = null }) { Text("取消") } } } } }
    else { val loginUrl = when (authProv) { "baidu" -> "https" + "://" + "pan." + "baidu" + ".com"; "pan115" -> "https" + "://" + "115" + ".com"; "aliyun" -> "https" + "://" + "www." + "alipan" + ".com/sign/in"; else -> "https" + "://" + "pan." + "quark" + ".cn" }; val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"; LaunchedEffect(authProv) { val cm = CookieManager.getInstance(); cm.setAcceptCookie(true); while (playerAutoAuthProvider == authProv) { delay(1500L); val cookieStr = cm.getCookie(loginUrl).orEmpty(); val ok = when (authProv) { "quark" -> cookieStr.contains("__pus=") && cookieStr.contains("__puus="); "baidu" -> cookieStr.contains("BDUSS=") && cookieStr.contains("STOKEN="); "pan115" -> cookieStr.contains("UID=") && cookieStr.contains("CID=") && cookieStr.contains("SEID="); "aliyun" -> cookieStr.contains("refresh_token") || cookieStr.contains("token=") || cookieStr.contains("SESSIONID="); else -> cookieStr.isNotBlank() }; if (ok) { withContext(Dispatchers.IO) { SolisNative.call("save_drive_cookie", JSONObject().apply { put("provider", authProv); put("cookie", cookieStr) }); val updated = AndroidSpiderBridge.readDriveCookiesFromDisk(context).toMutableMap(); updated[authProv] = cookieStr; AndroidSpiderBridge.writeDriveCookiesToDisk(context, updated) }; Toast.makeText(context, "登录成功，自动续播中", Toast.LENGTH_SHORT).show(); playerAutoAuthProvider = null; playErrorMsg = null; reloadNonce += 1; break } } }; Dialog(onDismissRequest = { playerAutoAuthProvider = null }) { Surface(modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.85f), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) { Column(modifier = Modifier.fillMaxSize()) { Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("${authProv.uppercase()} 扫码登录", style = MaterialTheme.typography.titleMedium); TextButton(onClick = { playerAutoAuthProvider = null }) { Text("关闭") } }; AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { ctx -> WebView(ctx).apply { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.useWideViewPort = true; settings.loadWithOverviewMode = true; settings.userAgentString = desktopUa; CookieManager.getInstance().setAcceptThirdPartyCookies(this, true); webViewClient = WebViewClient(); loadUrl(loginUrl) } }) } } } }
}
if (showDownloaderPickerDialog) {
    val dlUrl = downloadDirectUrl.orEmpty().ifBlank { resolvedUrl.orEmpty() }.ifBlank { session.directUrl }.trim()
    val list = PlayerPrefs.listExternalDownloaders(context)
    AlertDialog(
        onDismissRequest = { showDownloaderPickerDialog = false },
        title = { Text("选择第三方下载软件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                list.forEach { item ->
                    OutlinedButton(onClick = { showDownloaderPickerDialog = false; launchDownloaderPkg(item.packageName, dlUrl, session.title) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (item.isDefault) "${item.name}（默认）" else item.name)
                    }
                }
                TextButton(
                    onClick = {
                        showDownloaderPickerDialog = false
                        runCatching {
                            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
                            val req = android.app.DownloadManager.Request(Uri.parse(dlUrl))
                                .setTitle(session.title)
                                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "${session.title.replace(Regex("[\\\\/:*?\"<>|]"), "_")}.mp4")
                            dm.enqueue(req)
                            Toast.makeText(context, "已加入系统下载队列", Toast.LENGTH_SHORT).show()
                        }.onFailure { Toast.makeText(context, "系统下载失败: ${it.message}", Toast.LENGTH_SHORT).show() }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("使用系统 Downloads 下载") }
                TextButton(
                    onClick = {
                        showDownloaderPickerDialog = false
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("video_url", dlUrl))
                        Toast.makeText(context, "已复制视频直链", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("仅复制视频直链") }
            }
        },
        confirmButton = { TextButton(onClick = { showDownloaderPickerDialog = false }) { Text("关闭") } }
    )
}
            // 3. 顶部悬浮条（左：返回 + 标题/副标题；右上角：睡眠定时 + 选集，纯图标无文字）
            androidx.compose.animation.AnimatedVisibility(visible = showControls && !isLocked, modifier = Modifier.align(Alignment.TopCenter), enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { -it / 2 }, exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 2 }) {
                val mainTitle = session.title.substringBefore(" - ")
                val subTitle = listOfNotNull(
                    session.title.substringAfter(" - ", "").takeIf { it.isNotBlank() },
                    session.routeName.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                Row(
                    modifier = Modifier
                        
                        .fillMaxWidth()
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color(0xBB000000), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvPlayerIconButton(
                        icon = androidx.compose.material.icons.Icons.Filled.ArrowBack,
                        contentDescription = "返回",
                        onClick = {
                            applySystemBars(false)
                            activity?.requestedOrientation = if (isTvDevice) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            onClose()
                        }
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            text = mainTitle,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subTitle.isNotBlank()) {
                            Text(
                                text = subTitle,
                                color = Color.White.copy(alpha = 0.78f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    var liveSpeedLabel by remember { mutableStateOf("") }
                    LaunchedEffect(Unit) {
                        val uid = android.os.Process.myUid()
                        var prevRx = android.net.TrafficStats.getUidRxBytes(uid)
                        while (true) {
                            kotlinx.coroutines.delay(1000L)
                            val curRx = android.net.TrafficStats.getUidRxBytes(uid)
                            if (prevRx >= 0L && curRx >= prevRx) {
                                val bps = curRx - prevRx
                                liveSpeedLabel = when {
                                    bps >= 1024L * 1024L -> String.format("%.1f MB/s", bps / (1024.0 * 1024.0))
                                    bps >= 1024L -> "${bps / 1024L} KB/s"
                                    else -> ""
                                }
                            }
                            prevRx = curRx
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.45f),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier.padding(end = 4.dp)
                    ) {
                        Text(
                            text = if (liveSpeedLabel.isNotBlank()) "${if (useMpv) "MPV" else "Exo"} · $liveSpeedLabel" else if (useMpv) "MPV" else "Exo",
                            color = Color(0xFF6EE7B7),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    // 顶部右上角 1：睡眠定时（月亮图标）
                    TvPlayerIconButton(
                        icon = androidx.compose.material.icons.Icons.Filled.DarkMode,
                        contentDescription = "睡眠定时",
                        tint = if (sleepMinutes != 0) Color(0xFFF6C453) else Color.White,
                        onClick = { showSleepDialog = true }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    // 顶部右上角 2：选集（列表图标）
                    TvPlayerIconButton(
                        icon = androidx.compose.material.icons.Icons.Filled.FormatListBulleted,
                        contentDescription = "选集",
                        onClick = { showEpisodePicker = true }
                    )
                }
            }

            // 4. 画面正中悬浮播放控制（上一集 / 播放暂停 / 下一集）
            androidx.compose.animation.AnimatedVisibility(visible = showControls && !isLocked && !resolving && playErrorMsg == null, modifier = Modifier.align(Alignment.Center), enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.88f, animationSpec = tween(220)), exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.92f, animationSpec = tween(180))) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val prevEnabled = !session.isLive && session.episodes.size > 1 && session.currentIndex > 0
                    TvPlayerIconButton(
                        icon = Icons.Default.SkipPrevious,
                        contentDescription = "上一集",
                        enabled = prevEnabled,
                        buttonSize = 52.dp,
                        iconSize = 26.dp,
                        bgAlpha = 0.52f,
                        onClick = { onSwitchEpisode(session.currentIndex - 1) }
                    )
                    TvPlayerIconButton(
                        icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        buttonSize = 66.dp,
                        iconSize = 36.dp,
                        bgAlpha = 0.62f,
                        modifier = Modifier.focusRequester(centerPlayFocusRequester),
                        onClick = { engineTogglePlay() }
                    )
                    val nextEnabled = !session.isLive && session.episodes.size > 1 && session.currentIndex < session.episodes.lastIndex
                    TvPlayerIconButton(
                        icon = Icons.Default.SkipNext,
                        contentDescription = "下一集",
                        enabled = nextEnabled,
                        buttonSize = 52.dp,
                        iconSize = 26.dp,
                        bgAlpha = 0.52f,
                        onClick = { onSwitchEpisode(session.currentIndex + 1) }
                    )
                }
            }

            // 5. 底部悬浮渐隐控制栏（进度条 + 12 个纯图标按钮，从左往右无文字）
            androidx.compose.animation.AnimatedVisibility(visible = showControls && !isLocked, modifier = Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 }, exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 2 }) {
                Column(
                    modifier = Modifier
                        
                        .fillMaxWidth()
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xCC000000))
                            )
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    // 展开快捷浮层（音量 / 倍速 0.5x-2.0x / 视频详细信息 / 片头片尾跳过）
                    if (activeBottomPanel.isNotEmpty()) {
                        Surface(
                            color = Color(0xDD141720),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        ) {
                            when (activeBottomPanel) {
                                "volume" -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        IconButton(onClick = {
                                            val muted = loudnessPercent <= 1f
                                            val targetPct = if (muted) 100f else 0f
                                            loudnessPercent = targetPct
                                            engineSetVolumePercent(targetPct)
                                        }) {
                                            Icon(
                                                if (loudnessPercent <= 1f) androidx.compose.material.icons.Icons.Filled.VolumeOff else androidx.compose.material.icons.Icons.Filled.VolumeUp,
                                                contentDescription = "静音",
                                                tint = Color.White
                                            )
                                        }
                                        Slider(
                                            value = loudnessPercent,
                                            onValueChange = {
                                                loudnessPercent = it
                                                engineSetVolumePercent(it)
                                            },
                                            valueRange = 0f..200f,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text("${loudnessPercent.toInt()}%", color = Color.White, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                "speed" -> {
                                    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                    LazyRow(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(speeds) { sp ->
                                            FilterChip(
                                                selected = kotlin.math.abs(speed - sp) < 0.05f,
                                                onClick = {
                                                    speed = sp
                                                    engineSetSpeed(sp)
                                                    PlayerPrefs.setDefaultSpeed(context, sp)
                                                    activeBottomPanel = ""
                                                },
                                                label = { Text("${sp}x") }
                                            )
                                        }
                                    }
                                }
                                "info" -> {
                                    val ratioText = when (resizeModeIndex) { 1 -> "裁剪铺满"; 2 -> "拉伸填充"; else -> "适应比例" }
                                    val resText = if (videoWidth > 0 && videoHeight > 0) "${videoWidth}×${videoHeight}" else "检测中"
                                    val orientText = if (videoHeight > videoWidth) "竖屏视频" else "横屏视频"
                                    val videoGroup = exoPlayer.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 }
                                    val videoFmt = videoGroup?.getTrackFormat(0)
                                    val videoCodecText = if (videoFmt != null) {
                                        val mime = (videoFmt.sampleMimeType ?: "未知").removePrefix("video/")
                                        val codecTag = videoFmt.codecs?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                                        val supTag = if (videoGroup.isSupported) "" else " [设备不支持硬解]"
                                        "$mime$codecTag$supTag"
                                    } else "无视频轨"
                                    val audioFmt = exoPlayer.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }?.getTrackFormat(0)
                                    val audioCodecText = if (useMpv) mpvAudioCodec.ifBlank { "无" } else (audioFmt?.sampleMimeType ?: "无").removePrefix("audio/")
                                    val shownVideoCodec = if (useMpv) mpvVideoCodec.ifBlank { "检测中" } else videoCodecText
                                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        Text(
                                            "内核：${if (useMpv) "MPV (libmpv · 杜比视界/HDR)" else "ExoPlayer"}",
                                            color = Color(0xFF9BE7FF),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            "分辨率：$resText ($orientText) · 倍速：${speed}x · 比例：$ratioText",
                                            color = Color.White,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            "进度：${formatTimeMs(currentPosMs)} / ${formatTimeMs(durationMs)} · 线路：${session.routeName.ifBlank { "默认" }}",
                                            color = Color.White.copy(alpha = 0.75f),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            "编码：视频 $shownVideoCodec · 音频 $audioCodecText",
                                            color = if (!useMpv && videoGroup != null && !videoGroup.isSupported) Color(0xFFFFB74D) else Color.White.copy(alpha = 0.75f),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        if (useMpv) {
                                            
                                            Spacer(modifier = Modifier.height(6.dp))
                                            FilterChip(
                                                selected = mpvDecodeMode == "sw",
                                                onClick = {
                                                    val next = mpvViewRef?.cycleDecodeMode() ?: if (mpvDecodeMode == "sw") "hw" else "sw"
                                                    mpvDecodeMode = next
                                                    Toast.makeText(context, if (next == "sw") "MPV 已切软解（杜比视界原色映射）" else "MPV 已切硬解（省电流畅）", Toast.LENGTH_SHORT).show()
                                                },
                                                label = { Text(if (mpvDecodeMode == "sw") "解码方式：软解(DV) · 点击切硬解" else "解码方式：硬解 · 点击切软解(DV)", style = MaterialTheme.typography.labelSmall) }
                                            )
                                        }
                                    }
                                }
                                "skip_intro" -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("片头跳过：${skipIntroSec}s", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                        listOf(0, 30, 60, 90, 120).forEach { sec ->
                                            FilterChip(
                                                selected = skipIntroSec == sec,
                                                onClick = {
                                                    skipIntroSec = sec
                                                    PlayerPrefs.setIntroSkipSec(context, skipSeriesKey, sec)
                                                    Toast.makeText(context, "片头跳过已设为 ${sec} 秒", Toast.LENGTH_SHORT).show()
                                                },
                                                label = { Text("${sec}s") }
                                            )
                                        }
                                    }
                                }
                                "aspect" -> { Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text("画面比例：", color = Color.White, style = MaterialTheme.typography.bodySmall); listOf(0 to "适应", 1 to "铺满", 2 to "拉伸").forEach { (idx, label) -> FilterChip(selected = resizeModeIndex == idx, onClick = { resizeModeIndex = idx; PlayerPrefs.setResizeMode(context, idx) }, label = { Text(label) }) } } }; "audio" -> { if (useMpv) { LazyRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { item { Text("音轨：", color = Color.White, style = MaterialTheme.typography.bodySmall) }; item { FilterChip(selected = selectedAudioTrackKey == "__default__", onClick = { selectedAudioTrackKey = "__default__"; mpvViewRef?.selectAudioTrack(null); Toast.makeText(context, "已切回默认音轨", Toast.LENGTH_SHORT).show() }, label = { Text("默认音轨") }) }; items(mpvAudioTracks) { tr -> val key = "mpv_audio_${tr.id}"; FilterChip(selected = selectedAudioTrackKey == key, onClick = { selectedAudioTrackKey = key; mpvViewRef?.selectAudioTrack(tr.id); Toast.makeText(context, "已切换音轨：${tr.displayLabel}", Toast.LENGTH_SHORT).show() }, label = { Text(tr.displayLabel) }) } } } else { val audioTracks = remember(activeBottomPanel, exoPlayer.currentTracks) { val list = mutableListOf<Triple<String, String, androidx.media3.common.TrackGroup?>>(); list.add(Triple("__default__", "默认音轨", null)); var idx = 1; for (group in exoPlayer.currentTracks.groups) { if (group.type == C.TRACK_TYPE_AUDIO && group.length > 0) { val fmt = group.getTrackFormat(0); val label = listOfNotNull(fmt.label, fmt.language).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "音轨 #$idx" }; list.add(Triple("audio_${idx}_${fmt.id.orEmpty()}", label, group.mediaTrackGroup)); idx++ } }; list }; LazyRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { item { Text("音轨：", color = Color.White, style = MaterialTheme.typography.bodySmall) }; items(audioTracks) { (key, label, tg) -> FilterChip(selected = selectedAudioTrackKey == key, onClick = { selectedAudioTrackKey = key; if (tg == null) { exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).build(); Toast.makeText(context, "已切回默认音轨", Toast.LENGTH_SHORT).show() } else { exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().setOverrideForType(androidx.media3.common.TrackSelectionOverride(tg, 0)).build(); Toast.makeText(context, "已切换音轨：$label", Toast.LENGTH_SHORT).show() } }, label = { Text(label) }) } } } }; "skip_outro" -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("片尾跳过：${skipOutroSec}s", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                        listOf(0, 30, 60, 90, 120).forEach { sec ->
                                            FilterChip(
                                                selected = skipOutroSec == sec,
                                                onClick = {
                                                    skipOutroSec = sec
                                                    PlayerPrefs.setOutroSkipSec(context, skipSeriesKey, sec)
                                                    Toast.makeText(context, "片尾跳过已设为 ${sec} 秒", Toast.LENGTH_SHORT).show()
                                                },
                                                label = { Text("${sec}s") }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 进度条行
                    if (!session.isLive) {
                        val displayPos = if (isSeeking) seekPreviewMs else currentPosMs
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(formatTimeMs(displayPos), color = Color.White, style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = displayPos.coerceIn(0L, durationMs.coerceAtLeast(1L)).toFloat(),
                                onValueChange = {
                                    isSeeking = true
                                    seekPreviewMs = it.toLong()
                                },
                                onValueChangeFinished = {
                                    engineSeekTo(seekPreviewMs)
                                    isSeeking = false
                                },
                                valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                                modifier = Modifier
                                    .weight(1f)
                                    .then(if (tvPlayerMode) Modifier.focusProperties { canFocus = false } else Modifier)
                            )
                            Text(formatTimeMs(durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                    }

                   Row(
                       modifier = Modifier
                           .fillMaxWidth()
                           .horizontalScroll(rememberScrollState())
                           .padding(vertical = 4.dp),
                       horizontalArrangement = Arrangement.spacedBy(6.dp),
                       verticalAlignment = Alignment.CenterVertically
                   ) {
                       BottomBarIcon(Icons.Filled.Refresh, "刷新", modifier = if (tvPlayerMode) Modifier.focusRequester(bottomFirstFocusRequester) else Modifier) { val cur = engineCurrentPosMs().coerceAtLeast(currentPosMs); if (cur > 0L) { pendingRefreshResumeMs = cur; if (!incognitoPlay && !session.isLive && session.vodId.isNotBlank() && durationMs > 0L) { val epName = session.episodes.getOrNull(session.currentIndex)?.name.orEmpty(); val epKey = PlayerPrefs.buildEpisodeProgressKey(session.sourceKey, session.vodId, session.title, epName, session.currentIndex); PlayerPrefs.updateWatchProgress(context, session.sourceKey, session.vodId, cur, durationMs); PlayerPrefs.saveEpisodeProgress(context, epKey, cur, durationMs) } }; resolving = true; if (useMpv) mpvViewRef?.stop() else { exoPlayer.stop(); exoPlayer.clearMediaItems() }; reloadNonce += 1; Toast.makeText(context, "正在刷新播放流...", Toast.LENGTH_SHORT).show() }
                       BottomBarIcon(Icons.Filled.Memory, if (useMpv) "MPV" else "Exo", active = useMpv) { switchPlayerEngine(if (useMpv) "exo" else "mpv") }
                       if (useMpv) {
                           BottomBarIcon(Icons.Filled.Tune, if (mpvDecodeMode == "sw") "软解" else "硬解", active = mpvDecodeMode == "sw") { val next = mpvViewRef?.cycleDecodeMode() ?: if (mpvDecodeMode == "sw") "hw" else "sw"; mpvDecodeMode = next; Toast.makeText(context, if (next == "sw") "MPV 已切软解（杜比视界原色映射）" else "MPV 已切硬解（省电流畅）", Toast.LENGTH_SHORT).show() }
                       }
                       BottomBarIcon(if (loudnessPercent <= 1f) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, "音量", active = activeBottomPanel == "volume") { activeBottomPanel = if (activeBottomPanel == "volume") "" else "volume" }
                       BottomBarIcon(Icons.Filled.ChatBubbleOutline, "弹幕", active = danmakuEnabled) { danmakuEnabled = !danmakuEnabled; PlayerPrefs.setDanmakuEnabled(context, danmakuEnabled); val tip = if (!danmakuEnabled) "已关闭弹幕" else if (danmakuItems.isNotEmpty()) "已开启弹幕（${danmakuSource.ifBlank { "在线" }} · ${danmakuItems.size}条）" else "已开启弹幕（当前片源暂未匹配到弹幕，可在设置配置弹幕API）"; Toast.makeText(context, tip, Toast.LENGTH_SHORT).show() }
                       BottomBarIcon(Icons.Filled.Subtitles, "字幕", active = showSubtitleDialog) { showSubtitleDialog = true }
                       BottomBarIcon(Icons.Filled.SkipPrevious, if (skipIntroSec > 0) "片头${skipIntroSec}s" else "片头", active = skipIntroSec > 0, onLongClick = { if (skipIntroSec > 0) { skipIntroSec = 0; PlayerPrefs.setIntroSkipSec(context, skipSeriesKey, 0); Toast.makeText(context, "已取消本剧跳过片头记录", Toast.LENGTH_SHORT).show() } else { Toast.makeText(context, "当前未设置片头跳过", Toast.LENGTH_SHORT).show() } }) { val livePosSec = (engineCurrentPosMs() / 1000L).toInt(); if (livePosSec > 0) { skipIntroSec = livePosSec; PlayerPrefs.setIntroSkipSec(context, skipSeriesKey, livePosSec); Toast.makeText(context, "已记录本剧跳过片头 ${formatTimeMs(livePosSec * 1000L)}（长按取消）", Toast.LENGTH_SHORT).show() } else { Toast.makeText(context, "请先播放到片头结束位置再点击", Toast.LENGTH_SHORT).show() } }
                       BottomBarIcon(Icons.Filled.SkipNext, if (skipOutroSec > 0) "片尾${skipOutroSec}s" else "片尾", active = skipOutroSec > 0, onLongClick = { if (skipOutroSec > 0) { skipOutroSec = 0; PlayerPrefs.setOutroSkipSec(context, skipSeriesKey, 0); Toast.makeText(context, "已取消本剧跳过片尾记录", Toast.LENGTH_SHORT).show() } else { Toast.makeText(context, "当前未设置片尾跳过", Toast.LENGTH_SHORT).show() } }) { val livePosSec = (engineCurrentPosMs() / 1000L).toInt(); val liveDurSec = (engineDurationMs() / 1000L).toInt(); val remSec = (liveDurSec - livePosSec).coerceAtLeast(0); if (liveDurSec > 0 && remSec > 0) { skipOutroSec = remSec; PlayerPrefs.setOutroSkipSec(context, skipSeriesKey, remSec); Toast.makeText(context, "已记录本剧跳过片尾：最后 ${formatTimeMs(remSec * 1000L)}（长按取消）", Toast.LENGTH_SHORT).show() } else { Toast.makeText(context, "请先播放到片尾开始位置再点击", Toast.LENGTH_SHORT).show() } }
                       BottomBarIcon(Icons.Filled.BarChart, "详情", active = activeBottomPanel == "info") { activeBottomPanel = if (activeBottomPanel == "info") "" else "info" }
                       BottomBarIcon(Icons.Filled.AspectRatio, "比例", active = activeBottomPanel == "aspect") { activeBottomPanel = if (activeBottomPanel == "aspect") "" else "aspect" }
                       BottomBarIcon(Icons.Filled.Audiotrack, "音轨", active = activeBottomPanel == "audio") { activeBottomPanel = if (activeBottomPanel == "audio") "" else "audio" }
                       if (!tvPlayerMode) {
                           BottomBarIcon(Icons.Filled.Download, "下载") { triggerExternalDownload() }
                       }
                       BottomBarIcon(Icons.Filled.VisibilityOff, "无痕", active = incognitoPlay) { incognitoPlay = !incognitoPlay; Toast.makeText(context, if (incognitoPlay) "已开启无痕播放" else "已关闭无痕播放", Toast.LENGTH_SHORT).show() }
                       BottomBarIcon(Icons.Filled.Speed, if (speed == 1.0f) "倍速" else "${speed}x", active = activeBottomPanel == "speed" || speed != 1.0f) { activeBottomPanel = if (activeBottomPanel == "speed") "" else "speed" }
                       BottomBarIcon(Icons.Filled.Cast, "投屏", active = showCastDialog) { showCastDialog = true; if (!dlnaScanning && dlnaDevices.isEmpty()) { dlnaScanning = true; playerScope.launch { val arr = runCatching { SolisNative.call("dlna_discover") as? JSONArray }.getOrNull(); val list = mutableListOf<JSONObject>(); if (arr != null) for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(it) }; dlnaDevices = list; dlnaScanning = false } } }
                       if (!tvPlayerMode) {
                           BottomBarIcon(Icons.Filled.ScreenRotation, if (isLandscape) "竖屏" else "横屏", active = isLandscape) { manualOrientation = true; isLandscape = !isLandscape; activity?.requestedOrientation = if (isLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT }
                       }
                       BottomBarIcon(Icons.Filled.OpenInNew, "外置") { val playLink = resolvedUrl.orEmpty().ifBlank { session.directUrl }; if (playLink.isNotBlank()) { enginePause(); runCatching { val intent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(Uri.parse(playLink), "video/*") }; context.startActivity(Intent.createChooser(intent, "选择外部播放器")) } } else { Toast.makeText(context, "当前没有可播放的视频直链", Toast.LENGTH_SHORT).show() } }
                   }
                }
            }

            val localSubLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { val path = LocalSubtitleHelper.copyUriToCache(context, uri); if (path.isNullOrBlank()) { Toast.makeText(context, "读取本地字幕失败", Toast.LENGTH_SHORT).show() } else { val playUrl = resolvedUrl.orEmpty().ifBlank { session.directUrl }; if (useMpv) { subtitlesEnabled = true; mpvViewRef?.addExternalSubtitle(path); Toast.makeText(context, "本地字幕挂载成功！", Toast.LENGTH_SHORT).show() } else if (playUrl.isNotBlank()) { val pos = exoPlayer.currentPosition.coerceAtLeast(0L); val mime = if (path.endsWith(".ass", true) || path.endsWith(".ssa", true)) androidx.media3.common.MimeTypes.TEXT_SSA else if (path.endsWith(".vtt", true)) androidx.media3.common.MimeTypes.TEXT_VTT else androidx.media3.common.MimeTypes.APPLICATION_SUBRIP; val subCfg = MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(File(path))).setMimeType(mime).setLanguage("zh").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build(); val itemWithSub = MediaItem.Builder().setUri(playUrl).setSubtitleConfigurations(listOf(subCfg)).build(); subtitlesEnabled = true; exoPlayer.setMediaItem(itemWithSub, pos); exoPlayer.prepare(); exoPlayer.playWhenReady = true; Toast.makeText(context, "本地字幕挂载成功！", Toast.LENGTH_SHORT).show() } else { Toast.makeText(context, "当前无播放链接，无法挂载字幕", Toast.LENGTH_SHORT).show() }; showSubtitleDialog = false } } }; // 字幕弹窗（视频自带内嵌字幕 + 在线网络搜索字幕）
            if (showSubtitleDialog) {
                val embeddedTextTracks = remember(showSubtitleDialog, exoPlayer.currentTracks) {
                    val tracks = mutableListOf<Pair<String, androidx.media3.common.TrackGroup?>>()
                    tracks.add("关闭字幕" to null)
                    var idx = 1
                    for (group in exoPlayer.currentTracks.groups) {
                        if (group.type == C.TRACK_TYPE_TEXT) {
                            val fmt = group.getTrackFormat(0)
                            val label = listOfNotNull(fmt.label, fmt.language).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "内嵌字幕 #$idx" }
                            tracks.add(label to group.mediaTrackGroup)
                            idx++
                        }
                    }
                    tracks
                }
                AlertDialog(
                    onDismissRequest = { showSubtitleDialog = false },
                    title = { Text("字幕（自带 & 在线搜索）", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("视频自带字幕", style = MaterialTheme.typography.labelLarge)
                            if (useMpv) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item {
                                        FilterChip(
                                            selected = !subtitlesEnabled || selectedMpvSubId == null,
                                            onClick = {
                                                subtitlesEnabled = false
                                                selectedMpvSubId = null
                                                mpvViewRef?.selectSubtitleTrack(null)
                                                Toast.makeText(context, "已关闭字幕", Toast.LENGTH_SHORT).show()
                                            },
                                            label = { Text("关闭字幕") }
                                        )
                                    }
                                    items(mpvSubTracks) { sub ->
                                        FilterChip(
                                            selected = subtitlesEnabled && selectedMpvSubId == sub.id,
                                            onClick = {
                                                subtitlesEnabled = true
                                                selectedMpvSubId = sub.id
                                                mpvViewRef?.selectSubtitleTrack(sub.id)
                                                Toast.makeText(context, "已切换字幕：${sub.displayLabel}", Toast.LENGTH_SHORT).show()
                                            },
                                            label = { Text(sub.displayLabel) }
                                        )
                                    }
                                }
                            } else {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(embeddedTextTracks) { (label, tg) ->
                                    FilterChip(
                                        selected = (tg == null && !subtitlesEnabled),
                                        onClick = {
                                            if (tg == null) {
                                                subtitlesEnabled = false
                                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                                                Toast.makeText(context, "已关闭字幕", Toast.LENGTH_SHORT).show()
                                            } else {
                                                subtitlesEnabled = true
                                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                                    .setOverrideForType(androidx.media3.common.TrackSelectionOverride(tg, 0))
                                                    .build()
                                                Toast.makeText(context, "已切换字幕：$label", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            }
                            HorizontalDivider()
                            OutlinedButton(onClick = { localSubLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("导入本地字幕 (.srt/.ass/.vtt)") }; Text("在线网络搜索字幕", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = onlineSubQuery,
                                    onValueChange = { onlineSubQuery = it },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    placeholder = { Text("输入片名") }
                                )
                                Button(onClick = {
                                    if (onlineSubQuery.isBlank()) return@Button
                                    onlineSubSearching = true
                                    playerScope.launch {
                                        val arr = runCatching {
                                            SolisNative.call("subtitle_search_online", JSONObject().apply { put("keyword", onlineSubQuery.trim()) }) as? JSONArray
                                        }.getOrNull()
                                        val list = mutableListOf<JSONObject>()
                                        if (arr != null) {
                                            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(it) }
                                        }
                                        onlineSubResults = list; onlineSubSearched = true
                                        onlineSubSearching = false
                                    }
                                }) { Text("搜索") }
                            }
                            if (onlineSubSearching) {
                                Text("正在搜索在线字幕...", style = MaterialTheme.typography.bodySmall)
                            } else if (onlineSubSearched && onlineSubResults.isEmpty()) { Text("未搜到相关在线字幕，可缩短片名或导入本地字幕", style = MaterialTheme.typography.bodySmall) } else if (onlineSubResults.isNotEmpty()) {
                                LazyColumn(modifier = Modifier.height(160.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    items(onlineSubResults.take(12)) { item ->
                                        val sTitle = item.optString("title", "字幕")
                                        val sLang = item.optString("lang", "")
                                        val dlUrl = item.optString("download_url", "")
                                        OutlinedButton(
                                            onClick = {
                                                showSubtitleDialog = false
                                                Toast.makeText(context, "正在下载挂载字幕...", Toast.LENGTH_SHORT).show()
                                                playerScope.launch {
                                                    val res = runCatching {
                                                        SolisNative.call("subtitle_download_online", JSONObject().apply { put("url", dlUrl) }) as? JSONObject
                                                    }.getOrNull()
                                                    val path = res?.optString("path", "").orEmpty()
                                                    val playUrl = resolvedUrl.orEmpty().ifBlank { session.directUrl }
                                                    if (path.isNotBlank() && playUrl.isNotBlank()) {
                                                        if (useMpv) {
                                                            subtitlesEnabled = true
                                                            mpvViewRef?.addExternalSubtitle(path)
                                                        } else {
                                                            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                                                        val mime = if (path.endsWith(".ass", true)) androidx.media3.common.MimeTypes.TEXT_SSA else if (path.endsWith(".vtt", true)) androidx.media3.common.MimeTypes.TEXT_VTT else androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
                                                        val subCfg = MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(File(path)))
                                                            .setMimeType(mime)
                                                            .setLanguage("zh")
                                                            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                                                            .build()
                                                        val itemWithSub = MediaItem.Builder().setUri(playUrl).setSubtitleConfigurations(listOf(subCfg)).build()
                                                        subtitlesEnabled = true
                                                        exoPlayer.setMediaItem(itemWithSub, pos)
                                                        exoPlayer.prepare()
                                                        exoPlayer.playWhenReady = true
                                                        }
                                                        Toast.makeText(context, "在线字幕挂载成功！", Toast.LENGTH_SHORT).show()
                                                    } else {
                                                        Toast.makeText(context, "下载字幕失败", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("[$sLang] $sTitle", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showSubtitleDialog = false }) { Text("关闭") } }
                )
            }

            // 局域网 DLNA 自动搜索设备投屏弹窗
            if (showCastDialog) {
                AlertDialog(
                    onDismissRequest = { showCastDialog = false },
                    title = { Text("局域网 DLNA 投屏", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (dlnaScanning) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text("正在扫描同一 Wi-Fi 下的电视/投影仪/盒子...")
                                }
                            } else if (dlnaDevices.isEmpty()) {
                                Text("暂未发现 DLNA 投屏设备，请确认电视已开启投屏并与手机在同一 Wi-Fi。", style = MaterialTheme.typography.bodySmall)
                            } else {
                                LazyColumn(modifier = Modifier.height(200.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(dlnaDevices) { dev ->
                                        val dName = dev.optString("name", "DLNA 设备")
                                        val dHost = dev.optString("host", "")
                                        val ctrl = dev.optString("control_url", "")
                                        OutlinedButton(
                                            onClick = {
                                                val mediaUrl = resolvedUrl.orEmpty().ifBlank { session.directUrl }
                                                showCastDialog = false
                                                Toast.makeText(context, "正在投屏至 $dName...", Toast.LENGTH_SHORT).show()
                                                playerScope.launch {
                                                    val ok = runCatching {
                                                        SolisNative.call("dlna_cast", JSONObject().apply {
                                                            put("control_url", ctrl)
                                                            put("media_url", mediaUrl)
                                                            put("title", session.title)
                                                        })
                                                    }.isSuccess
                                                    Toast.makeText(context, if (ok) "已成功投屏至 $dName！" else "投屏指令发送失败", Toast.LENGTH_LONG).show()
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text("📺 $dName ($dHost)") }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    dlnaScanning = true
                                    playerScope.launch {
                                        val arr = runCatching { SolisNative.call("dlna_discover") as? JSONArray }.getOrNull()
                                        val list = mutableListOf<JSONObject>()
                                        if (arr != null) for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(it) }
                                        dlnaDevices = list
                                        dlnaScanning = false
                                    }
                                }, modifier = Modifier.weight(1f)) { Text("重新扫描") }
                                OutlinedButton(onClick = {
                                    showCastDialog = false
                                    val playLink = resolvedUrl.orEmpty().ifBlank { session.directUrl }
                                    if (playLink.isNotBlank()) {
                                        runCatching {
                                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                                setDataAndType(android.net.Uri.parse(playLink), "video/*")
                                            }
                                            context.startActivity(android.content.Intent.createChooser(intent, "选择外部播放器"))
                                        }
                                    }
                                }, modifier = Modifier.weight(1f)) { Text("外置播放") }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showCastDialog = false }) { Text("关闭") } }
                )
            }

            // 睡眠定时弹窗
            if (showSleepDialog) {
                AlertDialog(
                    onDismissRequest = { showSleepDialog = false },
                    title = { Text("睡眠定时") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                0 to "关闭",
                                15 to "15 分钟后暂停",
                                30 to "30 分钟后暂停",
                                60 to "60 分钟后暂停",
                                -1 to "播完本集后暂停"
                            ).forEach { (mins, label) ->
                                OutlinedButton(
                                    onClick = {
                                        sleepMinutes = mins
                                        showSleepDialog = false
                                        Toast.makeText(context, "睡眠定时：$label", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (sleepMinutes == mins) "$label ✓" else label)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showSleepDialog = false }) { Text("关闭") }
                    }
                )
            }

            // 播放设置弹窗（还原图三 6 项：画面比例、音轨、弹幕设置、外部播放器、下载视频、无痕播放）
            if (showSettingsSheet) {
                val ratioLabel = when (resizeModeIndex) { 1 -> "铺满（裁剪）"; 2 -> "拉伸填充"; else -> "适应（保持比例）" }
                AlertDialog(
                    onDismissRequest = { showSettingsSheet = false },
                    title = { Text("播放设置", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // 1. 画面比例
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    resizeModeIndex = (resizeModeIndex + 1) % 3
                                    PlayerPrefs.setResizeMode(context, resizeModeIndex)
                                }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(androidx.compose.material.icons.Icons.Filled.AspectRatio, contentDescription = null)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("画面比例", fontWeight = FontWeight.Medium)
                                    Text(ratioLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            // 2. 音轨
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    showSettingsSheet = false; activeBottomPanel = "audio"
                                }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(androidx.compose.material.icons.Icons.Filled.Audiotrack, contentDescription = null)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("音轨", fontWeight = FontWeight.Medium)
                                    Text("当前视频默认音轨", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            // 3. 弹幕设置
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    danmakuEnabled = !danmakuEnabled
                                }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(androidx.compose.material.icons.Icons.Filled.ChatBubbleOutline, contentDescription = null)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("弹幕设置", fontWeight = FontWeight.Medium)
                                    Text(if (danmakuEnabled) "弹幕已开启" else "弹幕已关闭", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            // 4. 外部播放器
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    showSettingsSheet = false
                                    val playLink = resolvedUrl.orEmpty().ifBlank { session.directUrl }
                                    if (playLink.isNotBlank()) {
                                        runCatching {
                                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                                setDataAndType(android.net.Uri.parse(playLink), "video/*")
                                            }
                                            context.startActivity(android.content.Intent.createChooser(intent, "选择外部播放器"))
                                        }
                                    }
                                }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(androidx.compose.material.icons.Icons.Filled.OpenInNew, contentDescription = null)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("外部播放器", fontWeight = FontWeight.Medium)
                                    Text("调用系统已安装的播放器打开", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            // 5. 下载视频
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { showSettingsSheet = false; triggerExternalDownload() }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(androidx.compose.material.icons.Icons.Filled.Download, contentDescription = null)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("下载视频", fontWeight = FontWeight.Medium)
                                    Text("调用已配置的第三方下载软件或系统下载", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            // 6. 无痕播放
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(androidx.compose.material.icons.Icons.Filled.VisibilityOff, contentDescription = null)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("无痕播放", fontWeight = FontWeight.Medium)
                                    Text("本次播放不写入观看历史和断点", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = incognitoPlay, onCheckedChange = { incognitoPlay = it })
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showSettingsSheet = false }) { Text("关闭") }
                    }
                )
            }

            // 选集弹窗（TV 模式采用确定性 2D 行列遥控焦点控制器 + 弹跳高亮，自动定位当前集）
            if (showEpisodePicker && (session.episodes.isNotEmpty() || session.routes.isNotEmpty())) {
                val availableRoutes = remember(session.routes, session.routeName, session.episodes) {
                    val base = session.routes.filter { it.episodes.isNotEmpty() }
                    if (base.isNotEmpty()) base
                    else listOf(VodRoute(session.routeName.ifBlank { "默认线路" }, session.episodes))
                }
                var pickerRouteName by remember(showEpisodePicker, session.routeName) {
                    mutableStateOf(session.routeName.ifBlank { availableRoutes.firstOrNull()?.name.orEmpty() })
                }
                val selectedRoute = availableRoutes.firstOrNull { it.name == pickerRouteName } ?: availableRoutes.first()
                val isCurrentRoute = selectedRoute.name == session.routeName || availableRoutes.size <= 1
                val epCols = if (isLandscape || tvPlayerMode) 5 else 3
                val epGridState = rememberLazyGridState()
                val tvEpGridFocusRequester = remember { FocusRequester() }
                var tvEpGridHasFocus by remember { mutableStateOf(false) }
                var tvEpSelectedIdx by remember(showEpisodePicker, selectedRoute.name) {
                    mutableIntStateOf(
                        if (isCurrentRoute && session.currentIndex in selectedRoute.episodes.indices) session.currentIndex else 0
                    )
                }
                LaunchedEffect(showEpisodePicker) {
                    if (tvPlayerMode && showEpisodePicker) {
                        kotlinx.coroutines.delay(90L)
                        runCatching { tvEpGridFocusRequester.requestFocus() }
                    }
                }
                LaunchedEffect(tvEpSelectedIdx, tvEpGridHasFocus, selectedRoute.episodes.size) {
                    if (tvPlayerMode && selectedRoute.episodes.isNotEmpty()) {
                        val safe = tvEpSelectedIdx.coerceIn(0, selectedRoute.episodes.lastIndex)
                        if (safe != tvEpSelectedIdx) tvEpSelectedIdx = safe
                        runCatching { epGridState.animateScrollToItem(safe) }
                    }
                }
                Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { showEpisodePicker = false })
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = (if (isLandscape || tvPlayerMode) Modifier.fillMaxWidth(0.88f) else Modifier.fillMaxWidth())
                    .pointerInput(Unit) { detectTapGestures(onTap = {}) },
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Box(modifier = Modifier.width(36.dp).height(4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)))
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("选集与线路", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = selectedRoute.name.ifBlank { "默认线路" } + " · 共 " + selectedRoute.episodes.size + " 集",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("线路", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            availableRoutes.forEach { route ->
                                val isSelected = route.name == selectedRoute.name
                                var rFocused by remember { mutableStateOf(false) }
                                val rScale by animateFloatAsState(
                                    targetValue = if (rFocused) 1.07f else 1f,
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                                    label = "ep_route_bounce"
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = when {
                                        rFocused -> Color(0xFF00E5B0)
                                        isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    },
                                    border = when {
                                        rFocused -> BorderStroke(3.dp, Color.White)
                                        isSelected -> BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                                        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    },
                                    modifier = Modifier
                                        .scale(rScale)
                                        .clip(RoundedCornerShape(50))
                                        .onFocusChanged { rFocused = it.isFocused || it.hasFocus }
                                        .clickable { pickerRouteName = route.name }
                                ) {
                                    Text(
                                        text = route.name.ifBlank { "默认线路" },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (rFocused || isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = when {
                                            rFocused -> Color(0xFF042219)
                                            isSelected -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    val epGridMod = if (tvPlayerMode) {
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .focusRequester(tvEpGridFocusRequester)
                            .onFocusChanged { st ->
                                val f = st.isFocused || st.hasFocus
                                tvEpGridHasFocus = f
                                if (f && selectedRoute.episodes.isNotEmpty() && tvEpSelectedIdx !in selectedRoute.episodes.indices) {
                                    tvEpSelectedIdx = 0
                                }
                            }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown || !tvEpGridHasFocus || selectedRoute.episodes.isEmpty()) return@onPreviewKeyEvent false
                                val cur = tvEpSelectedIdx.coerceIn(0, selectedRoute.episodes.lastIndex)
                                val row = cur / epCols
                                val col = cur % epCols
                                when (ev.key) {
                                    Key.DirectionRight -> {
                                        if (cur + 1 < selectedRoute.episodes.size && col + 1 < epCols) tvEpSelectedIdx = cur + 1
                                        true
                                    }
                                    Key.DirectionLeft -> {
                                        if (col > 0) tvEpSelectedIdx = cur - 1
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        val next = (cur + epCols).coerceAtMost(selectedRoute.episodes.lastIndex)
                                        if (next != cur) tvEpSelectedIdx = next
                                        true
                                    }
                                    Key.DirectionUp -> {
                                        if (row > 0) {
                                            tvEpSelectedIdx = cur - epCols
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                        showEpisodePicker = false
                                        if (isCurrentRoute) onSwitchEpisode(cur) else onSwitchRoute(selectedRoute, cur)
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .focusable()
                    } else {
                        Modifier.fillMaxWidth().heightIn(max = if (isLandscape) 220.dp else 320.dp)
                    }
                    Box(modifier = epGridMod) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(epCols),
                        state = epGridState,
                        modifier = Modifier.fillMaxWidth().heightIn(max = if (tvPlayerMode) 260.dp else if (isLandscape) 220.dp else 320.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                    ) {
                        itemsIndexed(selectedRoute.episodes) { idx, ep ->
                            val isCurrent = isCurrentRoute && idx == session.currentIndex
                            val isEpFocused = tvPlayerMode && tvEpGridHasFocus && idx == tvEpSelectedIdx
                            val epScale by animateFloatAsState(
                                targetValue = if (isEpFocused) 1.06f else 1f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                                label = "tv_ep_bounce"
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = when {
                                    isEpFocused -> Color(0xFF00E5B0)
                                    isCurrent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = when {
                                    isEpFocused -> BorderStroke(3.dp, Color.White)
                                    isCurrent -> BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                                    else -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .scale(epScale)
                                    .then(
                                        if (tvPlayerMode) {
                                            Modifier.pointerInput(idx) {
                                                detectTapGestures(onTap = {
                                                    showEpisodePicker = false
                                                    if (isCurrentRoute) onSwitchEpisode(idx) else onSwitchRoute(selectedRoute, idx)
                                                })
                                            }
                                        } else {
                                            Modifier.clickable {
                                                showEpisodePicker = false
                                                if (isCurrentRoute) onSwitchEpisode(idx) else onSwitchRoute(selectedRoute, idx)
                                            }
                                        }
                                    )
                            ) {
                                Box(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = ep.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isEpFocused || isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        color = when {
                                            isEpFocused -> Color(0xFF042219)
                                            isCurrent -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurface
                                        },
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
    }
}

private suspend fun loadVodSources(): List<VodSource> {
    val raw = runCatching { SolisNative.call("list_sources") }.getOrNull() ?: return emptyList()
    val array = when (raw) {
        is JSONArray -> raw
        is JSONObject -> raw.optJSONArray("list") ?: raw.optJSONArray("sources") ?: JSONArray()
        else -> JSONArray()
    }
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue; if (!obj.optBoolean("enabled", true)) continue
            val key = obj.optString("key").ifBlank { obj.optString("id") }
            val name = obj.optString("name", key)
            if (key.isNotBlank()) {
               val type = obj.optString("source_type").ifBlank { obj.optString("type") }
                val baseUrl = obj.optString("base_url")
                val group = obj.optString("group_name").trim().ifBlank { extractSourceGroup(baseUrl) }
                if (isAudioMusicSource(name, group, key, type)) continue
                sourceTypeByKey[key] = type; add(VodSource(key = key, name = name, type = type, group = group))
            }
        }
    }
}

private fun extractSourceGroup(baseUrl: String): String {
    val lower = baseUrl.trim().lowercase()
    if (lower.isBlank()) return "默认分组"
    if (lower.startsWith("file://") || lower.startsWith("/")) return "本地源"
    if (lower.contains("newwex") || lower.contains("wex")) return "王二小"
    if (lower.contains("饭太硬") || lower.contains("fty")) return "饭太硬"
    if (lower.contains("肥猫")) return "肥猫"
    if (lower.contains("fish")) return "摸鱼儿"
    if (lower.contains("xiaosa") || lower.contains("one.json")) return "潇洒"
    if (lower.contains("subhub")) return "subHub"
    val host = runCatching { android.net.Uri.parse(baseUrl).host }.getOrNull()
    return host?.takeIf { it.isNotBlank() } ?: "默认分组"
}

private fun cleanPosterUrl(raw: String): String = raw.substringBefore("@").trim()

private data class VodClass(val typeId: String, val typeName: String)

private fun parseVodClasses(raw: Any?): List<VodClass> {
    val array = when (raw) {
        is JSONObject -> raw.optJSONArray("classes") ?: raw.optJSONArray("class") ?: JSONArray()
        is JSONArray -> raw
        else -> JSONArray()
    }
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("type_id").ifBlank { obj.optString("id") }
            val name = obj.optString("type_name").ifBlank { obj.optString("name") }
            if (id.isNotBlank() && name.isNotBlank()) add(VodClass(id, name))
        }
    }
}

private fun parseVodItems(raw: Any?, sourceKey: String, sourceName: String): List<VodItem> {
    val array = when (raw) {
        is JSONArray -> raw
        is JSONObject -> raw.optJSONArray("list") ?: raw.optJSONArray("items") ?: JSONArray()
        else -> JSONArray()
    }
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("vod_id").ifBlank { obj.optString("id") }
            val title = obj.optString("vod_name").ifBlank { obj.optString("title") }
            val poster = obj.optString("vod_pic").ifBlank { obj.optString("poster") }
            val remarks = obj.optString("vod_remarks").ifBlank { obj.optString("remarks") }
            val vodTag = obj.optString("vod_tag")
            if (id.isNotBlank() && title.isNotBlank()) {
                add(VodItem(id, title, poster, remarks, sourceKey, sourceName, vodTag))
            }
        }
    }
}

private fun parseVodDetail(raw: Any?, fallback: VodItem): VodDetail {
    val obj = when (raw) {
        is JSONObject -> raw.optJSONArray("list")?.optJSONObject(0) ?: raw
        is JSONArray -> raw.optJSONObject(0) ?: JSONObject()
        else -> JSONObject()
    }
    val title = obj.optString("vod_name").ifBlank { fallback.title }
    val poster = obj.optString("vod_pic").ifBlank { fallback.poster }
    val desc = obj.optString("vod_content").ifBlank { obj.optString("vod_blurb") }

    val routes = mutableListOf<VodRoute>()
    val routesArray = obj.optJSONArray("routes")
    if (routesArray != null) {
        for (i in 0 until routesArray.length()) {
            val r = routesArray.optJSONObject(i) ?: continue
            val rName = r.optString("name", "线路${i + 1}")
            val epsArr = r.optJSONArray("episodes") ?: JSONArray()
            val eps = buildList {
                for (j in 0 until epsArr.length()) {
                    val e = epsArr.optJSONObject(j) ?: continue
                    add(VodEpisode(e.optString("name", "第${j + 1}集"), e.optString("url")))
                }
            }
            if (eps.isNotEmpty()) routes.add(VodRoute(rName, eps))
        }
    } else {
        val playFrom = obj.optString("vod_play_from").split("$$$")
        val playUrl = obj.optString("vod_play_url").split("$$$")
        playFrom.forEachIndexed { idx, rName ->
            val segment = playUrl.getOrNull(idx).orEmpty()
            val eps = segment.split("#").mapNotNull { entry ->
                val parts = entry.split("$", limit = 2)
                if (parts.size == 2 && parts[1].isNotBlank()) {
                    VodEpisode(parts[0].ifBlank { "正片" }, parts[1])
                } else null
            }
            if (eps.isNotEmpty()) {
                routes.add(VodRoute(rName.ifBlank { "线路${idx + 1}" }, eps))
            }
        }
    }

    return VodDetail(
        id = fallback.id,
        title = title,
        poster = poster,
        description = desc,
        sourceKey = fallback.sourceKey,
        routes = routes
    )
}

private fun parseLiveSources(raw: Any?): List<LiveSource> {
    val array = when (raw) {
        is JSONArray -> raw
        is JSONObject -> raw.optJSONArray("list") ?: raw.optJSONArray("lives") ?: JSONArray()
        else -> JSONArray()
    }
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val key = obj.optString("key").ifBlank { obj.optString("name") }
            val name = obj.optString("name", key)
            val url = obj.optString("url")
            if (key.isNotBlank()) add(LiveSource(key, name, url))
        }
    }
}

private fun parseLiveChannels(raw: Any?): List<LiveChannel> {
    val array = when (raw) {
        is JSONArray -> raw
        is JSONObject -> raw.optJSONArray("list") ?: raw.optJSONArray("channels") ?: JSONArray()
        else -> JSONArray()
    }
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name")
            val url = obj.optString("url")
            val ua = obj.optString("ua").ifBlank { obj.optString("user_agent") }
            if (name.isNotBlank() && url.isNotBlank()) {
                add(LiveChannel(name, url, obj.optString("group"), obj.optString("logo"), ua))
            }
        }
    }
}

private val liveProbeHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(3500L, TimeUnit.MILLISECONDS)
        .readTimeout(4000L, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

private val liveFallbackUserAgents = listOf(
    "okhttp/4.12.0",
    "Lavf/58.76.100",
    "AptvPlayer/1.3.0",
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
)

private fun splitLiveRawUrls(raw: String): List<String> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptyList()
    val parts = trimmed.split(Regex("""#(?=[^#]*(?:https?|rtsp|rtmp)://)""", RegexOption.IGNORE_CASE))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    return parts.ifEmpty { listOf(trimmed) }
}

private fun parseLivePipeSegment(segment: String): Pair<String, Map<String, String>> {
    var work = segment.trim()
    val embeddedProtocolMatch = Regex("""\b(https?|rtsp|rtmp)://""", RegexOption.IGNORE_CASE).find(work)
    if (embeddedProtocolMatch != null && embeddedProtocolMatch.range.first > 0) {
        val prefix = work.substring(0, embeddedProtocolMatch.range.first)
        if (prefix.contains('$')) {
            work = work.substring(embeddedProtocolMatch.range.first)
        }
    }
    val pipeIdx = work.indexOf('|')
    val rawUrlPart = if (pipeIdx >= 0) work.substring(0, pipeIdx).trim() else work
    val headerPart = if (pipeIdx >= 0) work.substring(pipeIdx + 1).trim() else ""

    val cleanUrl = run {
        val dollarIdx = rawUrlPart.lastIndexOf('$')
        if (dollarIdx > 0) {
            val suffix = rawUrlPart.substring(dollarIdx + 1)
            if (!suffix.contains('/') && !suffix.contains('=')) {
                rawUrlPart.substring(0, dollarIdx).trim()
            } else {
                rawUrlPart
            }
        } else {
            rawUrlPart
        }
    }

    val headers = linkedMapOf<String, String>()
    if (headerPart.isNotBlank()) {
        val pairs = headerPart.split('&', ';')
        for (pair in pairs) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val rawKey = pair.substring(0, eqIdx).trim()
            val rawVal = pair.substring(eqIdx + 1).trim()
            if (rawVal.isBlank()) continue
            val decodedVal = runCatching { Uri.decode(rawVal) }.getOrDefault(rawVal)
            val normKey = when (rawKey.lowercase()) {
                "user-agent", "ua" -> "User-Agent"
                "referer", "referrer" -> "Referer"
                "origin" -> "Origin"
                "cookie" -> "Cookie"
                "authorization", "auth" -> "Authorization"
                else -> rawKey
            }
            headers[normKey] = decodedVal
        }
    }
    return cleanUrl to headers
}

private fun buildLiveCandidates(session: PlayerSession): List<LivePlaybackCandidate> {
    val sourceChannels = session.liveCandidates.ifEmpty {
        listOf(LiveChannel(name = session.title, url = session.directUrl))
    }
    val results = mutableListOf<LivePlaybackCandidate>()
    val seenKeys = mutableSetOf<String>()

    fun addUniqueCandidate(url: String, headers: Map<String, String>) {
        if (url.isBlank()) return
        val key = url + "|" + headers.entries.sortedBy { it.key.lowercase() }
            .joinToString("&") { "${it.key.lowercase()}=${it.value}" }
        if (seenKeys.add(key)) {
            results.add(LivePlaybackCandidate(url = url, headers = headers))
        }
    }

    for (ch in sourceChannels) {
        val segments = splitLiveRawUrls(ch.url)
        for (seg in segments) {
            val (cleanUrl, pipeHeaders) = parseLivePipeSegment(seg)
            if (cleanUrl.isBlank()) continue
            val baseHeaders = linkedMapOf<String, String>()
            session.headers.forEach { (k, v) ->
                if (v.isNotBlank()) baseHeaders[k] = v
            }
            pipeHeaders.forEach { (k, v) ->
                if (v.isNotBlank()) {
                    baseHeaders.keys.filter { it.equals(k, ignoreCase = true) }.toList().forEach { baseHeaders.remove(it) }
                    baseHeaders[k] = v
                }
            }
            val explicitPipeUa = pipeHeaders.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            val uaList = linkedSetOf<String>()
            if (!explicitPipeUa.isNullOrBlank()) {
                uaList.add(explicitPipeUa)
                uaList.add("okhttp/4.12.0")
            } else {
                if (ch.ua.isNotBlank()) uaList.add(ch.ua.trim())
                if (session.liveDefaultUa.isNotBlank()) uaList.add(session.liveDefaultUa.trim())
                liveFallbackUserAgents.forEach { uaList.add(it) }
            }
            for (ua in uaList) {
                val merged = baseHeaders.toMutableMap()
                merged.keys.filter { it.equals("User-Agent", ignoreCase = true) }.toList().forEach { merged.remove(it) }
                merged["User-Agent"] = ua
                addUniqueCandidate(cleanUrl, merged)
                if (results.size >= 16) return results
            }
        }
    }
    return results
}

private fun probeLiveCandidate(candidate: LivePlaybackCandidate): LiveProbeResult {
    val trimmed = candidate.url.trim()
    val isHttp = trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)
    if (!isHttp) {
        return LiveProbeResult(ok = true, candidate = candidate)
    }
    return try {
        val reqBuilder = Request.Builder().url(trimmed).get()
        candidate.headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                reqBuilder.header(k, v)
            }
        }
        liveProbeHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val code = resp.code
            if (!resp.isSuccessful) {
                return LiveProbeResult(ok = false, candidate = candidate, httpCode = code)
            }
            val finalUrl = resp.request.url.toString()
            val ct = resp.header("Content-Type")?.lowercase().orEmpty()
            val buf = ByteArray(1024)
            val stream = resp.body?.byteStream()
            val bytesRead = if (stream != null) runCatching { stream.read(buf) }.getOrDefault(0) else 0
            val headText = if (bytesRead > 0) String(buf, 0, bytesRead, Charsets.UTF_8) else ""
            val trimmedHead = headText.trimStart()
            val lowerUrl = finalUrl.substringBefore('?').lowercase()

            if (ct.contains("text/html") &&
                !trimmedHead.startsWith("#EXTM3U", ignoreCase = true) &&
                !trimmedHead.startsWith("<MPD", ignoreCase = true)
            ) {
                return LiveProbeResult(ok = false, candidate = candidate, httpCode = code)
            }

            val detectedMime = when {
                trimmedHead.startsWith("#EXTM3U", ignoreCase = true) ||
                    ct.contains("mpegurl") ||
                    lowerUrl.endsWith(".m3u8") -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
                trimmedHead.startsWith("<MPD", ignoreCase = true) ||
                    ct.contains("dash+xml") ||
                    lowerUrl.endsWith(".mpd") -> androidx.media3.common.MimeTypes.APPLICATION_MPD
                else -> null
            }
            LiveProbeResult(
                ok = true,
                candidate = candidate.copy(url = finalUrl, forcedMimeType = detectedMime),
                httpCode = code
            )
        }
    } catch (_: Throwable) {
        LiveProbeResult(ok = false, candidate = candidate, networkError = true)
    }
}

private fun probeFirstWorkingLiveCandidate(
    candidates: List<LivePlaybackCandidate>,
    startIndex: Int
): Triple<Int, LivePlaybackCandidate, Boolean>? {
    if (candidates.isEmpty() || startIndex !in candidates.indices) return null
    val deadHosts = mutableSetOf<String>()
    for (i in startIndex until candidates.size) {
        val candidate = candidates[i]
        val host = runCatching { Uri.parse(candidate.url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isNotBlank() && deadHosts.contains(host)) {
            continue
        }
        val probe = probeLiveCandidate(candidate)
        if (probe.ok) {
            return Triple(i, probe.candidate, true)
        }
        if (probe.networkError && host.isNotBlank()) {
            deadHosts.add(host)
        }
    }
    return Triple(startIndex, candidates[startIndex], false)
}

private fun parseLibraryEntries(raw: Any?): List<LibraryEntry> {
    val array = when (raw) {
        is JSONArray -> raw
        is JSONObject -> raw.optJSONArray("list") ?: raw.optJSONArray("items") ?: JSONArray()
        else -> JSONArray()
    }
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("vodId").ifBlank { obj.optString("id") }
            val title = obj.optString("title").ifBlank { obj.optString("vod_name") }
            val poster = obj.optString("poster").ifBlank { obj.optString("vod_pic") }
            val sourceKey = obj.optString("sourceKey")
            val epName = obj.optString("episodeName")
            val playUrl = obj.optString("playUrl").ifBlank { obj.optString("url") }
            val pos = obj.optLong("positionMs", 0L)
            if (id.isNotBlank() && title.isNotBlank()) {
                add(LibraryEntry(id, title, poster, sourceKey, epName, playUrl, pos))
            }
        }
    }
}

private const val PREFS_NAME = "solis_prefs"
private const val KEY_SEARCH_HISTORY = "search_history"

private fun loadSearchHistory(context: Context): List<String> {
    val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KEY_SEARCH_HISTORY, null) ?: return emptyList()
    return try {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty() && !contains(item)) add(item)
            }
        }.take(30)
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveSearchHistory(context: Context, list: List<String>) {
    val cleaned = list.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(30)
    val arr = JSONArray()
    cleaned.forEach { item: String -> arr.put(item) }
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_SEARCH_HISTORY, arr.toString())
        .apply()
}
private fun resolveLocalImportPath(context: Context, uri: Uri, displayName: String): String {
    if (displayName.endsWith(".zip", ignoreCase = true)) {
val safeFolderName = displayName.substringBeforeLast(".").replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "zip_${System.currentTimeMillis()}" }
val baseDir = File(context.filesDir, "local_sources").apply { mkdirs() }
val extractDir = File(baseDir, safeFolderName).apply { if (exists()) deleteRecursively(); mkdirs() }
val extractCanonical = extractDir.canonicalPath
val extractedFiles = mutableListOf<File>()
context.contentResolver.openInputStream(uri)?.use { rawInput ->
    java.util.zip.ZipInputStream(rawInput).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
            val outFile = File(extractDir, entry.name)
            val outCanonical = outFile.canonicalPath
            if (!outCanonical.startsWith(extractCanonical + File.separator) && outCanonical != extractCanonical) {
                throw SecurityException("非法压缩包路径: ${entry.name}")
            }
            if (entry.isDirectory) {
                outFile.mkdirs()
            } else {
                outFile.parentFile?.mkdirs()
                outFile.outputStream().use { out -> zis.copyTo(out) }
                extractedFiles.add(outFile)
            }
            zis.closeEntry()
            entry = zis.nextEntry
        }
    }
} ?: error("无法读取所选文件")
val jsonFiles = extractedFiles.filter { it.isFile && it.name.endsWith(".json", ignoreCase = true) }
if (jsonFiles.isNotEmpty()) {
    val preferredNames = setOf("api", "config", "tv", "tvbox", "easy")
    val mainJson = jsonFiles.sortedWith(
        compareBy<File>(
            { file ->
                val rel = file.relativeTo(extractDir).path
                rel.count { it == File.separatorChar || it == '/' }
            },
            { file ->
                val baseName = file.nameWithoutExtension.lowercase()
                if (baseName in preferredNames) 0 else 1
            },
            { file -> file.name.lowercase() }
        )
    ).first()
    return mainJson.absolutePath
}
error("压缩包中未找到 JSON 配置文件")
}
    val lowerName = displayName.lowercase()
    val isStandaloneScript = lowerName.endsWith(".py") ||
        lowerName.endsWith(".js") ||
lowerName.endsWith(".cjs") ||
lowerName.endsWith(".mjs") ||
lowerName.endsWith(".jar") ||
lowerName.endsWith(".m3u") ||
lowerName.endsWith(".m3u8") ||
lowerName.endsWith(".txt") || lowerName.endsWith(".hiker")
    if (!isStandaloneScript && uri.authority == "com.android.externalstorage.documents") {
    val docId = runCatching { android.provider.DocumentsContract.getDocumentId(uri) }.getOrNull()
    if (!docId.isNullOrBlank() && docId.startsWith("primary:", ignoreCase = true)) {
        val relPath = docId.substringAfter(":")
        val realFile = File("/storage/emulated/0/$relPath")
        if (realFile.exists() && realFile.isFile && realFile.canRead()) {
            return realFile.absolutePath
        }
    }
}
val dotIdx = displayName.lastIndexOf('.')
    val rawStem = if (dotIdx > 0) displayName.substring(0, dotIdx) else displayName
    val ext = if (dotIdx > 0) displayName.substring(dotIdx).lowercase() else ""
    val cleanStem = rawStem.replace(Regex("[/\\\\:*?\"<>|\\s]+"), "_").trim('_').ifBlank { "local" }
    val safeName = "${cleanStem}_${System.currentTimeMillis() % 100000}$ext"
val dir = File(context.filesDir, "local_sources").apply { mkdirs() }
val targetFile = File(dir, safeName)
context.contentResolver.openInputStream(uri)?.use { input ->
    targetFile.outputStream().use { output ->
        input.copyTo(output)
    }
} ?: error("无法读取所选文件")
return targetFile.absolutePath
}

@Composable
private fun TvPlayerIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    tint: Color = Color.White,
    buttonSize: androidx.compose.ui.unit.Dp = 42.dp,
    iconSize: androidx.compose.ui.unit.Dp = 24.dp,
    bgAlpha: Float = 0.25f,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focusedMod by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val focusedInt by interactionSource.collectIsFocusedAsState()
    val focused = enabled && (focusedMod || focusedInt)
    val bounceScale by animateFloatAsState(
        targetValue = if (focused) 1.14f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "tv_player_btn_bounce"
    )
    Surface(
        shape = CircleShape,
        color = when {
            focused -> Color(0xFF00E5B0)
            else -> Color.Black.copy(alpha = bgAlpha)
        },
        border = if (focused) BorderStroke(3.dp, Color.White) else null,
        modifier = modifier
            .size(buttonSize)
            .scale(bounceScale)
            .clip(CircleShape)
            .onFocusChanged { focusedMod = it.isFocused || it.hasFocus }
            .clickable(enabled = enabled, interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = when {
                    focused -> Color(0xFF042219)
                    !enabled -> tint.copy(alpha = 0.35f)
                    else -> tint
                },
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun BottomBarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    var focusedMod by remember { mutableStateOf(false) }
    var dpadDownAtMs by remember { mutableStateOf(0L) }
    var dpadLongTriggered by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val focusedInt by interactionSource.collectIsFocusedAsState()
    val focused = focusedMod || focusedInt
    val tint = when {
        focused -> Color(0xFF042219)
        active -> Color(0xFFF6C453)
        else -> Color.White
    }
    val barBounceScale by animateFloatAsState(
        targetValue = if (focused) 1.10f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "tv_bottom_bar_bounce"
    )
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (focused) Color(0xFF00E5B0) else Color.Transparent,
        border = if (focused) BorderStroke(3.dp, Color.White) else null,
        modifier = modifier
            .scale(barBounceScale)
            .clip(RoundedCornerShape(10.dp))
            .onFocusChanged {
                focusedMod = it.isFocused || it.hasFocus
                if (!focusedMod) {
                    dpadDownAtMs = 0L
                    dpadLongTriggered = false
                }
            }
            .onPreviewKeyEvent { ev ->
                if (onLongClick == null) return@onPreviewKeyEvent false
                val isConfirmKey = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
                if (!isConfirmKey) return@onPreviewKeyEvent false
                val nativeEv = ev.nativeKeyEvent
                when (ev.type) {
                    KeyEventType.KeyDown -> {
                        if (nativeEv.repeatCount == 0) {
                            dpadDownAtMs = System.currentTimeMillis()
                            dpadLongTriggered = false
                        } else if (!dpadLongTriggered && (nativeEv.isLongPress || nativeEv.repeatCount >= 4 || (dpadDownAtMs > 0L && System.currentTimeMillis() - dpadDownAtMs >= 500L))) {
                            dpadLongTriggered = true
                            onLongClick()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        val downAt = dpadDownAtMs
                        dpadDownAtMs = 0L
                        if (dpadLongTriggered) {
                            dpadLongTriggered = false
                        } else if (downAt > 0L) {
                            if (System.currentTimeMillis() - downAt >= 550L) {
                                onLongClick()
                            } else {
                                onClick()
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            Text(
                label,
                color = tint,
                fontSize = 11.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

private fun solisReleaseAssetUrl(fileName: String): String {
    val host = listOf("github", "com").joinToString(".")
    return "https" + "://" + host + "/zxb691222238/SolisReel/releases/download/latest/" + fileName
}

private fun solisUpdateMirrorPrefixes(): List<String> {
    val s = "https" + "://"
    return listOf(
        s + listOf("gh-proxy", "com").joinToString(".") + "/",
        s + listOf("gh-proxy", "org").joinToString(".") + "/",
        s + listOf("hk", "gh-proxy", "com").joinToString(".") + "/",
        s + listOf("ghfast", "top").joinToString(".") + "/",
        s + listOf("ghproxy", "net").joinToString(".") + "/",
        ""
    )
}

private fun stripAndroidUpdateMirrorPrefix(url: String): String {
    val trimmed = url.trim()
    for (p in solisUpdateMirrorPrefixes()) {
        if (p.isNotEmpty() && trimmed.startsWith(p)) {
            return trimmed.substring(p.length)
        }
    }
    return trimmed
}

private data class ProbedUpdateMirror(
    val url: String,
    val label: String,
    val supportsRange: Boolean,
    val totalSize: Long,
    val elapsedMs: Long
)

private fun downloadAndroidUpdateFast(
    rawOrMirroredUrl: String,
    outFile: File,
    onProgress: (Int, String) -> Unit
): File {
    val rawOrigin = stripAndroidUpdateMirrorPrefix(rawOrMirroredUrl)
    val candidates = mutableListOf<Pair<String, String>>()
    for (p in solisUpdateMirrorPrefixes()) {
        val full = if (p.isEmpty()) rawOrigin else (p + rawOrigin)
        val label = if (p.isEmpty()) "GitHub 直连" else p.removePrefix("https://").trimEnd('/')
        if (candidates.none { it.first == full }) candidates.add(full to label)
    }
    if (candidates.none { it.first == rawOrMirroredUrl }) {
        candidates.add(0, rawOrMirroredUrl to "默认节点")
    }

    onProgress(2, "正在并发测速选择最快更新节点...")
    val probePool = java.util.concurrent.Executors.newFixedThreadPool(candidates.size.coerceAtMost(6))
    val probedList = java.util.Collections.synchronizedList(mutableListOf<ProbedUpdateMirror>())
    try {
        val futures = candidates.map { (candUrl, label) ->
            probePool.submit {
                runCatching {
                    val t0 = System.currentTimeMillis()
                    val conn = (java.net.URL(candUrl).openConnection() as java.net.HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 6_000
                        readTimeout = 7_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "SolisReel-Android-Updater")
                        setRequestProperty("Range", "bytes=0-65535")
                    }
                    try {
                        val code = conn.responseCode
                        if (code == 206 || code == 200) {
                            val cr = conn.getHeaderField("Content-Range")
                            val total = cr?.substringAfterLast('/')?.trim()?.takeIf { it != "*" }?.toLongOrNull()
                                ?: if (code == 200) conn.contentLengthLong else -1L
                            val buf = ByteArray(16384)
                            var got = 0
                            conn.inputStream.use { inp ->
                                while (true) {
                                    val n = inp.read(buf)
                                    if (n <= 0) break
                                    got += n
                                }
                            }
                            if (got >= 1024) {
                                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                                probedList.add(ProbedUpdateMirror(candUrl, label, code == 206 && total > 0L, total, elapsed))
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
            }
        }
        val deadline = System.currentTimeMillis() + 6_500L
        while (System.currentTimeMillis() < deadline) {
            val fastCnt = synchronized(probedList) { probedList.count { it.supportsRange && it.elapsedMs < 1500L } }
            if (fastCnt >= 3 || futures.all { it.isDone }) break
            Thread.sleep(100L)
        }
        futures.forEach { it.cancel(true) }
    } finally {
        probePool.shutdownNow()
    }

    val sorted = synchronized(probedList) { probedList.sortedBy { it.elapsedMs } }
    val rangeMirrors = sorted.filter { it.supportsRange && it.totalSize > 2L * 1024L * 1024L }
    val totalSize = rangeMirrors.firstOrNull()?.totalSize ?: 0L

    if (rangeMirrors.isNotEmpty() && totalSize > 2L * 1024L * 1024L) {
        val primaryLabel = rangeMirrors.first().label
        val concurrency = 4
        onProgress(4, "已优选 $primaryLabel，正在 ${concurrency} 路并发下载...")
        val chunkSize = 1L * 1024L * 1024L
        val numChunks = ((totalSize + chunkSize - 1L) / chunkSize).toInt()
        val rafLock = Any()
        val raf = java.io.RandomAccessFile(outFile, "rw")
        raf.setLength(totalSize)
        val doneBytes = java.util.concurrent.atomic.AtomicLong(0L)
        val lastEmitMs = java.util.concurrent.atomic.AtomicLong(0L)
        val mirrorFails = java.util.concurrent.atomic.AtomicIntegerArray(rangeMirrors.size)
        val startMs = System.currentTimeMillis()
        val dlPool = java.util.concurrent.Executors.newFixedThreadPool(concurrency)
        var multiOk = true
        try {
            val tasks = (0 until numChunks).map { idx ->
                dlPool.submit<Boolean> {
                    val start = idx.toLong() * chunkSize
                    val end = minOf(totalSize - 1L, start + chunkSize - 1L)
                    val expected = (end - start + 1L).toInt()
                    for (attempt in 0 until 6) {
                        val mIdx = (0 until rangeMirrors.size).minByOrNull { i ->
                            mirrorFails.get(i) * 100 + ((i + idx + attempt) % rangeMirrors.size)
                        } ?: ((idx + attempt) % rangeMirrors.size)
                        val m = rangeMirrors[mIdx]
                        var added = 0L
                        val chunkStartMs = System.currentTimeMillis()
                        val ok = runCatching {
                            val conn = (java.net.URL(m.url).openConnection() as java.net.HttpURLConnection).apply {
                                requestMethod = "GET"
                                connectTimeout = 7_000
                                readTimeout = 10_000
                                instanceFollowRedirects = true
                                setRequestProperty("User-Agent", "SolisReel-Android-Updater")
                                setRequestProperty("Range", "bytes=$start-$end")
                            }
                            try {
                                if (conn.responseCode != 206) return@runCatching false
                                val bos = java.io.ByteArrayOutputStream(expected)
                                val buf = ByteArray(32 * 1024)
                                conn.inputStream.use { inp ->
                                    while (true) {
                                        val n = inp.read(buf)
                                        if (n <= 0) break
                                        bos.write(buf, 0, n)
                                        added += n
                                        val now = System.currentTimeMillis()
                                        if (now - chunkStartMs > 22_000L && added < expected) {
                                            return@runCatching false
                                        }
                                        val totDone = doneBytes.addAndGet(n.toLong())
                                        val prev = lastEmitMs.get()
                                        if (now - prev >= 300L && lastEmitMs.compareAndSet(prev, now)) {
                                            val pct = ((totDone * 100L) / totalSize).toInt().coerceIn(4, 99)
                                            val mbDone = String.format(java.util.Locale.US, "%.1f", totDone / (1024.0 * 1024.0))
                                            val mbTot = String.format(java.util.Locale.US, "%.1f", totalSize / (1024.0 * 1024.0))
                                            val secs = ((now - startMs) / 1000.0).coerceAtLeast(0.2)
                                            val speed = String.format(java.util.Locale.US, "%.1f", (totDone / (1024.0 * 1024.0)) / secs)
                                            onProgress(pct, "${concurrency}路高速下载 $mbDone / $mbTot MB · $speed MB/s (${m.label})")
                                        }
                                    }
                                }
                                val bytes = bos.toByteArray()
                                if (bytes.size != expected) return@runCatching false
                                synchronized(rafLock) {
                                    raf.seek(start)
                                    raf.write(bytes)
                                }
                                true
                            } finally {
                                conn.disconnect()
                            }
                        }.getOrDefault(false)
                        if (ok) return@submit true
                        mirrorFails.incrementAndGet(mIdx)
                        doneBytes.addAndGet(-added)
                    }
                    false
                }
            }
            for (t in tasks) {
                if (!t.get()) {
                    multiOk = false
                    break
                }
            }
        } finally {
            dlPool.shutdownNow()
            runCatching { raf.close() }
        }
        if (multiOk) {
            onProgress(100, "下载完成，正在拉起系统安装...")
            return outFile
        }
    }

    // 降级单流下载（按测速顺序轮询可用镜像）
    val fallbackUrls = (sorted.map { it.url } + candidates.map { it.first }).distinct()
    var lastErr: Throwable? = null
    for (tryUrl in fallbackUrls) {
        try {
            val conn = (java.net.URL(tryUrl).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "SolisReel-Android-Updater")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) error("下载失败 HTTP $code")
                val total = conn.contentLengthLong
                val startMs = System.currentTimeMillis()
                var lastEmit = 0L
                conn.inputStream.use { input ->
                    outFile.outputStream().use { output ->
                        val buf = ByteArray(32 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (total > 0L && now - lastEmit >= 300L) {
                                lastEmit = now
                                val pct = ((done * 100L) / total).toInt().coerceIn(0, 99)
                                val mbDone = String.format(java.util.Locale.US, "%.1f", done / (1024.0 * 1024.0))
                                val mbTotal = String.format(java.util.Locale.US, "%.1f", total / (1024.0 * 1024.0))
                                val secs = ((now - startMs) / 1000.0).coerceAtLeast(0.2)
                                val speed = String.format(java.util.Locale.US, "%.1f", (done / (1024.0 * 1024.0)) / secs)
                                onProgress(pct, "正在下载 $mbDone / $mbTotal MB · $speed MB/s")
                            }
                        }
                    }
                }
                onProgress(100, "下载完成，正在拉起系统安装...")
                return outFile
            } finally {
                conn.disconnect()
            }
        } catch (e: Throwable) {
            lastErr = e
        }
    }
    throw (lastErr ?: RuntimeException("所有更新节点下载失败"))
}

@Composable
private fun SolisUpdateDialog(
    currentVersion: String,
    latestVersion: String,
    notes: String,
    downloadUrl: String,
    updatedAt: String = "",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }
    var progressPct by remember { mutableStateOf(0) }
    var progressText by remember { mutableStateOf("") }
    val noteLines = remember(notes) {
        val cleaned = notes.trim().ifBlank { "包含最新功能优化与问题修复，下载后可直接覆盖安装并保留本地数据。" }
        cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("发现新版本", fontWeight = FontWeight.Bold)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "v${currentVersion.removePrefix("v")} → v${latestVersion.removePrefix("v")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                if (updatedAt.isNotBlank()) {
                    Text(
                        text = "发布时间：${updatedAt.replace("T", " ").replace("Z", " UTC")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "更新简介",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        noteLines.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                Text(
                    text = "采用多节点并发加速下载，覆盖安装自动保留全部订阅与本地配置。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (downloading || progressText.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (downloading) {
                            LinearProgressIndicator(
                                progress = { (progressPct / 100f).coerceIn(0.02f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp))
                            )
                        }
                        if (progressText.isNotBlank()) {
                            Text(
                                text = if (downloading && progressPct > 0) "$progressText ($progressPct%)" else progressText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !downloading,
                onClick = {
                    downloading = true
                    progressPct = 2
                    progressText = "正在测速选择最快节点..."
                    scope.launch {
                        val apkRes = withContext(Dispatchers.IO) {
                            runCatching {
                                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                                val outFile = File(dir, "SolisReel-update.apk")
                                downloadAndroidUpdateFast(downloadUrl, outFile) { pct, msg ->
                                    scope.launch(Dispatchers.Main) {
                                        progressPct = pct
                                        progressText = msg
                                    }
                                }
                            }
                        }
                        downloading = false
                        apkRes.onSuccess { apkFile ->
                            progressPct = 100
                            progressText = "下载完成，正在拉起系统安装..."
                            runCatching {
                                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
                                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "application/vnd.android.package-archive")
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(installIntent)
                                onDismiss()
                            }.onFailure { e ->
                                progressText = "拉起安装失败：${e.message}，可改用浏览器下载"
                            }
                        }.onFailure { e ->
                            progressText = "下载失败：${e.message ?: "网络异常"}，可改用浏览器下载"
                        }
                    }
                }
            ) {
                Text(if (downloading) "高速下载中..." else "立即高速更新")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = !downloading,
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                ) { Text("浏览器下载") }
                TextButton(
                    enabled = !downloading,
                    onClick = onDismiss
                ) { Text("稍后再说") }
            }
        }
    )
}

private fun isSolisVersionNewer(currentVer: String, currentCode: Long, remoteVer: String, remoteCode: Long): Boolean {
    if (remoteCode > 0L && currentCode > 0L) return remoteCode > currentCode
    val curParts = currentVer.trim().removePrefix("v").removePrefix("V").split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
    val remParts = remoteVer.trim().removePrefix("v").removePrefix("V").split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
    val maxLen = maxOf(curParts.size, remParts.size)
    for (i in 0 until maxLen) {
        val c = curParts.getOrElse(i) { 0 }
        val r = remParts.getOrElse(i) { 0 }
        if (r != c) return r > c
    }
    return false
}

private fun fetchAndroidUpdateManifest(): JSONObject {
    val isTv = BuildConfig.IS_TV_FLAVOR
    val isCar = BuildConfig.IS_CAR_FLAVOR
    val abiTag = BuildConfig.SOLIS_ABI_TAG
    val manifestFile = when {
        isCar -> "car-version.json"
        isTv -> "tv-version.json"
        else -> "android-version.json"
    }
    val isArmv7 = abiTag.contains("armeabi-v7a")
    val defaultApk = when {
        isCar -> if (isArmv7) "SolisReel-Car-armeabi-v7a.apk" else "SolisReel-Car-arm64-v8a.apk"
        isTv -> if (isArmv7) "SolisReel-TV-armeabi-v7a.apk" else "SolisReel-TV-arm64-v8a.apk"
        else -> if (isArmv7) "SolisReel-Android-armeabi-v7a.apk" else "SolisReel-Android-arm64-v8a.apk"
    }
    val rawManifest = solisReleaseAssetUrl(manifestFile) + "?_t=" + System.currentTimeMillis()
    var lastErr: Throwable? = null
    for (prefix in solisUpdateMirrorPrefixes()) {
        try {
            val conn = (java.net.URL(prefix + rawManifest).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("User-Agent", when { isCar -> "SolisReel-Car-Updater"; isTv -> "SolisReel-TV-Updater"; else -> "SolisReel-Android-Updater" })
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                throw RuntimeException("HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val obj = JSONObject(body)
            val abiSpecificUrl = if (isArmv7) {
                obj.optString("download_url_armv7").trim()
            } else {
                obj.optString("download_url_arm64").trim()
            }
            val rawDl = abiSpecificUrl.ifBlank { obj.optString("download_url").trim() }.ifBlank { solisReleaseAssetUrl(defaultApk) }
            obj.put("download_url", if (prefix.isNotEmpty()) (prefix + rawDl) else rawDl)
            return obj
        } catch (e: Throwable) {
            lastErr = e
        }
    }
    throw (lastErr ?: RuntimeException("所有更新节点均连接超时"))
}

@Composable
private fun StartupUpdateChecker() {
    val context = LocalContext.current
    var currentVer by remember { mutableStateOf("0.1") }
    var pendingVer by remember { mutableStateOf<String?>(null) }
    var pendingNotes by remember { mutableStateOf("") }
    var pendingUrl by remember { mutableStateOf("") }
    var pendingUpdatedAt by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(3_000L)
        val pkgInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val curVer = pkgInfo?.versionName.orEmpty().ifBlank { "0.1" }
        currentVer = curVer
        val curCode = if (pkgInfo == null) 0L
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
            else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
        val obj = withContext(Dispatchers.IO) { runCatching { fetchAndroidUpdateManifest() }.getOrNull() } ?: return@LaunchedEffect
        val remoteVer = obj.optString("version").trim().removePrefix("v")
        val remoteCode = obj.optLong("version_code", 0L)
        val dlUrl = obj.optString("download_url").trim().ifBlank { solisReleaseAssetUrl("SolisReel-Android-arm64-v8a.apk") }
        val notes = obj.optString("notes").trim().ifBlank { "包含最新功能与问题修复，下载后可直接覆盖安装。" }
        val updatedAt = obj.optString("updated_at").trim()
        val isNewer = isSolisVersionNewer(curVer, curCode, remoteVer, remoteCode)
        if (isNewer) {
            pendingVer = remoteVer
            pendingNotes = notes
            pendingUrl = dlUrl
            pendingUpdatedAt = updatedAt
        }
    }

    if (pendingVer != null) {
        SolisUpdateDialog(
            currentVersion = currentVer,
            latestVersion = pendingVer!!,
            notes = pendingNotes,
            downloadUrl = pendingUrl,
            updatedAt = pendingUpdatedAt,
            onDismiss = { pendingVer = null }
        )
    }
}
