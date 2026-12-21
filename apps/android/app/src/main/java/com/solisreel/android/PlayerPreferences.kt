package com.solisreel.android

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class FavoriteVod(
    val id: String,
    val sourceKey: String,
    val title: String,
    val poster: String,
    val savedAt: Long
)

data class LocalHistoryItem(val vodId: String, val sourceKey: String, val title: String, val poster: String, val routeName: String, val episodeName: String, val episodeUrl: String, val watchedAt: Long, val positionMs: Long = 0L, val durationMs: Long = 0L)
data class ExternalDownloaderApp(val id: String, val name: String, val packageName: String, val isDefault: Boolean = false)

object PlayerPrefs {
    private const val PREFS_NAME = "solis_mobile_prefs"
    private const val KEY_DEFAULT_SPEED = "default_speed"
    private const val KEY_RESIZE_MODE = "resize_mode"
    private const val KEY_SKIP_INTRO_SEC = "skip_intro_sec"
    private const val KEY_SKIP_OUTRO_SEC = "skip_outro_sec"
    private const val KEY_AUTO_NEXT = "auto_next"
    private const val KEY_GESTURES_ENABLED = "gestures_enabled"
    private const val KEY_PLAYER_ENGINE = "player_engine"
    private const val KEY_FAVORITES = "favorites_json"
    private const val KEY_LAST_SOURCE_KEY = "last_source_key"
    private const val KEY_WATCH_HISTORY = "watch_history_json"
    private const val MAX_WATCH_HISTORY = 100
    private const val KEY_EPISODE_PROGRESS = "episode_progress_json"
    private const val MAX_EPISODE_PROGRESS = 300
    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getDefaultSpeed(ctx: Context): Float =
        prefs(ctx).getFloat(KEY_DEFAULT_SPEED, 1.0f)

    fun setDefaultSpeed(ctx: Context, speed: Float) {
        prefs(ctx).edit().putFloat(KEY_DEFAULT_SPEED, speed.coerceIn(0.5f, 3.0f)).apply()
    }

    // 0=自适应, 1=铺满, 2=拉伸, 3=16:9, 4=4:3
    fun getResizeMode(ctx: Context): Int =
        prefs(ctx).getInt(KEY_RESIZE_MODE, 0)

    fun setResizeMode(ctx: Context, mode: Int) {
        prefs(ctx).edit().putInt(KEY_RESIZE_MODE, mode.coerceIn(0, 4)).apply()
    }

    fun getSkipIntroSec(ctx: Context): Int =
        prefs(ctx).getInt(KEY_SKIP_INTRO_SEC, 0)

    fun setSkipIntroSec(ctx: Context, seconds: Int) {
        prefs(ctx).edit().putInt(KEY_SKIP_INTRO_SEC, seconds.coerceAtLeast(0)).apply()
    }

    fun getSkipOutroSec(ctx: Context): Int =
        prefs(ctx).getInt(KEY_SKIP_OUTRO_SEC, 0)

    fun setSkipOutroSec(ctx: Context, seconds: Int) {
        prefs(ctx).edit().putInt(KEY_SKIP_OUTRO_SEC, seconds.coerceAtLeast(0)).apply()
    }

    fun getAutoNext(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_AUTO_NEXT, true)

    fun setAutoNext(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_NEXT, enabled).apply()
    }

    fun getGesturesEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_GESTURES_ENABLED, true)

    fun setGesturesEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_GESTURES_ENABLED, enabled).apply()
    }

    // "auto" (智能切换), "exo", or "mpv"
    fun getPlayerEngine(ctx: Context): String =
        prefs(ctx).getString(KEY_PLAYER_ENGINE, "auto")?.takeIf { it == "auto" || it == "exo" || it == "mpv" } ?: "auto"

    fun setPlayerEngine(ctx: Context, engine: String) {
        val safe = when (engine) {
            "exo", "mpv", "auto" -> engine
            else -> "auto"
        }
        prefs(ctx).edit().putString(KEY_PLAYER_ENGINE, safe).apply()
    }

        fun getLastSourceKey(ctx: Context): String =
            prefs(ctx).getString(KEY_LAST_SOURCE_KEY, "")?.trim().orEmpty()
        fun setLastSourceKey(ctx: Context, key: String) {
            prefs(ctx).edit().putString(KEY_LAST_SOURCE_KEY, key.trim()).apply()
        }
        fun listFavorites(ctx: Context): List<FavoriteVod> {
        val raw = prefs(ctx).getString(KEY_FAVORITES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val result = ArrayList<FavoriteVod>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val sourceKey = obj.optString("sourceKey")
                val title = obj.optString("title")
                if (id.isNotBlank() && title.isNotBlank()) {
                    result.add(
                        FavoriteVod(
                            id = id,
                            sourceKey = sourceKey,
                            title = title,
                            poster = obj.optString("poster"),
                            savedAt = obj.optLong("savedAt", 0L)
                        )
                    )
                }
            }
            result.sortedByDescending { it.savedAt }
        }.getOrDefault(emptyList())
    }

    fun isFavorite(ctx: Context, sourceKey: String, id: String): Boolean {
        return listFavorites(ctx).any { it.sourceKey == sourceKey && it.id == id }
    }

    fun toggleFavorite(ctx: Context, item: FavoriteVod): Boolean {
        val current = listFavorites(ctx).toMutableList()
        val existingIdx = current.indexOfFirst { it.sourceKey == item.sourceKey && it.id == item.id }
        val nowFavorited = if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            false
        } else {
            current.add(0, item)
            true
        }
        val array = JSONArray()
        current.forEach { fav ->
            array.put(
                JSONObject().apply {
                    put("id", fav.id)
                    put("sourceKey", fav.sourceKey)
                    put("title", fav.title)
                    put("poster", fav.poster)
                    put("savedAt", fav.savedAt)
                }
            )
        }
        prefs(ctx).edit().putString(KEY_FAVORITES, array.toString()).apply()
        return nowFavorited
    }

    fun listWatchHistory(ctx: Context): List<LocalHistoryItem> {
        val raw = prefs(ctx).getString(KEY_WATCH_HISTORY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val result = ArrayList<LocalHistoryItem>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val vodId = obj.optString("vodId")
                val sourceKey = obj.optString("sourceKey")
                if (vodId.isNotBlank()) {
                    result.add(
                        LocalHistoryItem(
                            vodId = vodId,
                            sourceKey = sourceKey,
                            title = obj.optString("title"),
                            poster = obj.optString("poster"),
                            routeName = obj.optString("routeName"),
                            episodeName = obj.optString("episodeName"),
                            episodeUrl = obj.optString("episodeUrl"),
                            watchedAt = obj.optLong("watchedAt", 0L),
                            positionMs = obj.optLong("positionMs", 0L),
                            durationMs = obj.optLong("durationMs", 0L)
                        )
                    )
                }
            }
            result
        }.getOrElse { emptyList() }
    }

    fun recordWatchHistory(ctx: Context, item: LocalHistoryItem) {
        val current = listWatchHistory(ctx)
        val existingMatch = current.firstOrNull { it.sourceKey == item.sourceKey && it.vodId == item.vodId }
        val normalizedItem = if (item.poster.isBlank() && existingMatch != null && existingMatch.poster.isNotBlank()) item.copy(poster = existingMatch.poster) else item
        val updated = ArrayList<LocalHistoryItem>(MAX_WATCH_HISTORY)
        updated.add(normalizedItem)
        listWatchHistory(ctx).forEach { existing ->
            if (updated.size >= MAX_WATCH_HISTORY) return@forEach
            if (!(existing.sourceKey == item.sourceKey && existing.vodId == item.vodId)) {
                updated.add(existing)
            }
        }
        val array = JSONArray()
        updated.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("vodId", entry.vodId)
                    put("sourceKey", entry.sourceKey)
                    put("title", entry.title)
                    put("poster", entry.poster)
                    put("routeName", entry.routeName)
                    put("episodeName", entry.episodeName)
                    put("episodeUrl", entry.episodeUrl)
                    put("positionMs", entry.positionMs)
                    put("durationMs", entry.durationMs)
                    put("watchedAt", entry.watchedAt)
                }
            )
        }
        prefs(ctx).edit().putString(KEY_WATCH_HISTORY, array.toString()).apply()
    }

    fun updateWatchProgress(ctx: Context, sourceKey: String, vodId: String, positionMs: Long, durationMs: Long) {
        val current = listWatchHistory(ctx)
        val index = current.indexOfFirst { it.sourceKey == sourceKey && it.vodId == vodId }
        if (index < 0) return
        val updated = current.toMutableList()
        updated[index] = updated[index].copy(positionMs = positionMs.coerceAtLeast(0L), durationMs = durationMs.coerceAtLeast(0L), watchedAt = System.currentTimeMillis())
        val array = JSONArray()
        updated.forEach { entry ->
            array.put(JSONObject().apply {
                put("vodId", entry.vodId); put("sourceKey", entry.sourceKey); put("title", entry.title); put("poster", entry.poster); put("routeName", entry.routeName)
                put("episodeName", entry.episodeName); put("episodeUrl", entry.episodeUrl); put("positionMs", entry.positionMs); put("durationMs", entry.durationMs); put("watchedAt", entry.watchedAt)
                })
        }
        prefs(ctx).edit().putString(KEY_WATCH_HISTORY, array.toString()).apply()
    }
    fun clearWatchHistory(ctx: Context) {
        prefs(ctx).edit().remove(KEY_WATCH_HISTORY).apply()
    }

    fun computeCacheSizeMb(ctx: Context): String {
        val cacheRoot = ctx.applicationContext.cacheDir
        val totalBytes = calculateDirSize(cacheRoot)
        val mb = totalBytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    fun clearAppCache(ctx: Context): Boolean {
        return runCatching {
            val cacheRoot = ctx.applicationContext.cacheDir ?: return@runCatching false
            val children = cacheRoot.listFiles() ?: return@runCatching true
            var allCleared = true
            for (child in children) {
                if (!deleteRecursivelySafe(child)) {
                    allCleared = false
                }
            }
            allCleared
        }.getOrDefault(false)
    }

    private fun calculateDirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        val files = dir.listFiles() ?: return 0L
        var total = 0L
        for (file in files) {
            total += if (file.isDirectory) calculateDirSize(file) else file.length()
        }
        return total
    }

    private fun deleteRecursivelySafe(target: File): Boolean {
        return runCatching {
            if (target.isDirectory) {
                target.listFiles()?.forEach { child ->
                    deleteRecursivelySafe(child)
                }
            }
            target.delete()
        }.getOrDefault(false)
    }

    private const val KEY_SERIES_INTRO_SKIP_PREFIX = "series_intro_skip_sec_"
    private const val KEY_SERIES_OUTRO_SKIP_PREFIX = "series_outro_skip_sec_"
    private const val MAX_SERIES_SKIP_SEC = 600
    private const val KEY_DANMAKU_ENABLED = "danmaku_enabled"
    private const val KEY_DANMAKU_API_URL = "danmaku_api_url"
    private const val KEY_HOME_SNAPSHOT_SOURCE = "home_snapshot_source"
    private const val KEY_HOME_SNAPSHOT_JSON = "home_snapshot_json"
    private const val MAX_HOME_SNAPSHOT_CHARS = 300_000
    
    fun getIntroSkipSec(context: Context, seriesKey: String): Int {
        if (seriesKey.isBlank()) return 0
        return prefs(context).getInt(KEY_SERIES_INTRO_SKIP_PREFIX + seriesKey, 0).coerceIn(0, MAX_SERIES_SKIP_SEC)
    }

    fun setIntroSkipSec(context: Context, seriesKey: String, sec: Int) {
        if (seriesKey.isBlank()) return
        val editor = prefs(context).edit()
        if (sec <= 0) {
            editor.remove(KEY_SERIES_INTRO_SKIP_PREFIX + seriesKey)
        } else {
            editor.putInt(KEY_SERIES_INTRO_SKIP_PREFIX + seriesKey, sec.coerceAtMost(MAX_SERIES_SKIP_SEC))
        }
        editor.apply()
    }

    fun getOutroSkipSec(context: Context, seriesKey: String): Int {
        if (seriesKey.isBlank()) return 0
        return prefs(context).getInt(KEY_SERIES_OUTRO_SKIP_PREFIX + seriesKey, 0).coerceIn(0, MAX_SERIES_SKIP_SEC)
    }

    fun setOutroSkipSec(context: Context, seriesKey: String, sec: Int) {
        if (seriesKey.isBlank()) return
        val editor = prefs(context).edit()
        if (sec <= 0) {
            editor.remove(KEY_SERIES_OUTRO_SKIP_PREFIX + seriesKey)
        } else {
            editor.putInt(KEY_SERIES_OUTRO_SKIP_PREFIX + seriesKey, sec.coerceAtMost(MAX_SERIES_SKIP_SEC))
        }
        editor.apply()
    }

    fun isDanmakuEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DANMAKU_ENABLED, true)

    fun setDanmakuEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DANMAKU_ENABLED, enabled).apply()
    }

    fun getDanmakuApiUrl(context: Context): String =
        prefs(context).getString(KEY_DANMAKU_API_URL, "")?.trim().orEmpty()

    fun setDanmakuApiUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_DANMAKU_API_URL, url.trim().trimEnd('/')).apply()
    }

    fun saveHomeSnapshot(context: Context, sourceKey: String, json: String) {
        if (sourceKey.isBlank() || json.isBlank() || json.length > MAX_HOME_SNAPSHOT_CHARS) return
        prefs(context).edit()
            .putString(KEY_HOME_SNAPSHOT_SOURCE, sourceKey)
            .putString(KEY_HOME_SNAPSHOT_JSON, json)
            .apply()
    }

    fun loadHomeSnapshot(context: Context, sourceKey: String): String? {
        if (sourceKey.isBlank()) return null
        val p = prefs(context)
        val savedSource = p.getString(KEY_HOME_SNAPSHOT_SOURCE, null) ?: return null
        if (savedSource != sourceKey) return null
        return p.getString(KEY_HOME_SNAPSHOT_JSON, null)?.takeIf { it.isNotBlank() }
    }
    
    fun getWatchHistoryItem(
        ctx: Context,
        sourceKey: String,
        vodId: String,
        title: String = ""
    ): LocalHistoryItem? {
        val current = listWatchHistory(ctx)
        val exact = current.firstOrNull { it.sourceKey == sourceKey && it.vodId == vodId }
        if (exact != null) return exact
        val normalizedTitle = title.trim()
        if (normalizedTitle.isEmpty()) return null
        return current
            .filter { it.title.trim() == normalizedTitle }
            .maxByOrNull { it.watchedAt }
    }

    fun buildEpisodeProgressKey(
        sourceKey: String,
        vodId: String,
        title: String,
        episodeName: String,
        episodeIndex: Int
    ): String {
        val seriesPart = title.trim().lowercase(Locale.ROOT).ifEmpty {
            "${sourceKey.trim()}:${vodId.trim()}"
        }
        val epPart = episodeName.trim().lowercase(Locale.ROOT).ifEmpty {
            "ep_$episodeIndex"
        }
        return "$seriesPart|$epPart|$episodeIndex"
    }

    fun saveEpisodeProgress(ctx: Context, key: String, positionMs: Long, durationMs: Long) {
        if (key.isBlank()) return
        val raw = prefs(ctx).getString(KEY_EPISODE_PROGRESS, null)
        val json = runCatching {
            if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        }.getOrElse { JSONObject() }
        val finished = durationMs > 0L && positionMs > durationMs - 8000L
        if (finished || positionMs <= 0L) {
            json.remove(key)
        } else {
            if (json.has(key)) {
                json.remove(key)
            }
            json.put(key, positionMs)
            while (json.length() > MAX_EPISODE_PROGRESS) {
                val keys = json.keys()
                if (keys.hasNext()) {
                    json.remove(keys.next())
                } else {
                    break
                }
            }
        }
        prefs(ctx).edit().putString(KEY_EPISODE_PROGRESS, json.toString()).apply()
    }

    fun getEpisodeProgress(ctx: Context, key: String): Long {
        if (key.isBlank()) return 0L
        val raw = prefs(ctx).getString(KEY_EPISODE_PROGRESS, null) ?: return 0L
        return runCatching {
            val json = JSONObject(raw)
            if (!json.has(key)) 0L else json.optLong(key, 0L).coerceAtLeast(0L)
        }.getOrDefault(0L)
    }    
    private const val KEY_EXTERNAL_DOWNLOADERS = "external_downloaders_json"
    fun listExternalDownloaders(ctx: Context): List<ExternalDownloaderApp> {
        val raw = prefs(ctx).getString(KEY_EXTERNAL_DOWNLOADERS, null) ?: return emptyList()
return runCatching {
val arr = JSONArray(raw)
val out = ArrayList<ExternalDownloaderApp>(arr.length())
for (i in 0 until arr.length()) {
val obj = arr.optJSONObject(i) ?: continue
val id = obj.optString("id").trim()
val name = obj.optString("name").trim()
val pkg = obj.optString("packageName").trim()
if (pkg.isNotEmpty()) {
out.add(ExternalDownloaderApp(id.ifEmpty { "dl_$i" }, name.ifEmpty { pkg }, pkg, obj.optBoolean("isDefault", false)))
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun saveExternalDownloaders(ctx: Context, list: List<ExternalDownloaderApp>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("packageName", item.packageName)
                put("isDefault", item.isDefault)
            })
        }
        prefs(ctx).edit().putString(KEY_EXTERNAL_DOWNLOADERS, arr.toString()).apply()
    }

    private const val KEY_IMMERSIVE_HOME = "immersive_home_enabled"
    private const val KEY_LONG_PRESS_SPEED = "long_press_speed"
    private const val KEY_SEEK_STEP_SEC = "seek_step_sec"
    private const val KEY_AUTO_PIP = "auto_pip_enabled"

    fun isImmersiveHomeEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_IMMERSIVE_HOME, true)

    fun setImmersiveHomeEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_IMMERSIVE_HOME, enabled).apply()
    }

    fun getLongPressSpeed(ctx: Context): Float =
        prefs(ctx).getFloat(KEY_LONG_PRESS_SPEED, 2.0f).coerceIn(1.25f, 3.0f)

    fun setLongPressSpeed(ctx: Context, speed: Float) {
        prefs(ctx).edit().putFloat(KEY_LONG_PRESS_SPEED, speed.coerceIn(1.25f, 3.0f)).apply()
    }

    fun getSeekStepSec(ctx: Context): Int =
        prefs(ctx).getInt(KEY_SEEK_STEP_SEC, 30).coerceIn(5, 120)

    fun setSeekStepSec(ctx: Context, sec: Int) {
        prefs(ctx).edit().putInt(KEY_SEEK_STEP_SEC, sec.coerceIn(5, 120)).apply()
    }

    fun isAutoPipEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_AUTO_PIP, false)

    fun setAutoPipEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_PIP, enabled).apply()
    }
}
