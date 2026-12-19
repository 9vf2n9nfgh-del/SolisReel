package com.solisreel.android.spider

import android.content.Context
import dalvik.system.DexClassLoader
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class AndroidSpiderBridge(private val context: Context) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var executor: ExecutorService? = null
    private val adapterCache = ConcurrentHashMap<String, LocalSpiderAdapter>()
    private val jsBridge by lazy { AndroidJsBridge(context) }
    @Volatile private var pyRunnerModule: com.chaquo.python.PyObject? = null
    private fun ensurePythonRunner(): com.chaquo.python.PyObject {
        pyRunnerModule?.let { return it }
        synchronized(this) {
            pyRunnerModule?.let { return it }
            if (!com.chaquo.python.Python.isStarted()) com.chaquo.python.Python.start(com.chaquo.python.android.AndroidPlatform(context.applicationContext))
            val module = com.chaquo.python.Python.getInstance().getModule("solis_py_runner")
            pyRunnerModule = module
            return module
        }
    }
    @Synchronized
    fun start(): String {
        if (running.get() && serverSocket != null) {
            return buildBaseUrl(serverSocket!!.localPort)
        }

        val socket = try { ServerSocket(9978, 50, InetAddress.getByName(LOOPBACK_HOST)) } catch (_: Exception) { ServerSocket(0, 50, InetAddress.getByName(LOOPBACK_HOST)) }
        serverSocket = socket
        currentPort = socket.localPort
        executor = Executors.newCachedThreadPool()
        running.set(true)
        activeInstance = this
                executor?.execute { runCatching { pickupAndDistributeDriveCredentials() } }
                
            executor?.execute { runCatching { ensurePythonRunner() } }
        acceptThread = Thread({
            while (running.get() && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    executor?.execute { handleClient(client) }
                } catch (_: Throwable) {
                    if (!running.get()) break
                }
            }
        }, "AndroidSpiderBridge-Accept").apply {
            isDaemon = true
            start()
        }

        return buildBaseUrl(socket.localPort)
    }

    @Synchronized
    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        executor?.shutdownNow()
        executor = null
        adapterCache.clear()
        activeInstance = null
        }

    private fun buildBaseUrl(port: Int): String = "http://" + "$LOOPBACK_HOST:$port"

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            try {
                val input = BufferedInputStream(client.getInputStream())
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) {
                    writeJsonResponse(client, 400, JSONObject().put("error", "Bad request").toString())
                    return
                }

                val method = parts[0].uppercase()
                val path = parts[1].substringBefore("?")

                var contentLength = 0
                val reqHeaders = HashMap<String, String>()
                while (true) {
                    val headerLine = readLine(input) ?: break
                    if (headerLine.isEmpty()) break
                    val colonIdx = headerLine.indexOf(':')
                    if (colonIdx > 0) {
                        val name = headerLine.substring(0, colonIdx).trim().lowercase()
                        val value = headerLine.substring(colonIdx + 1).trim()
                        reqHeaders[name] = value
                        if (name == "content-length") {
                            contentLength = value.toIntOrNull() ?: 0
                        }
                    }
                }

                when {
                    method == "GET" && path == "/health" -> {
                        writeJsonResponse(client, 200, JSONObject().put("ok", true).toString())
                    }
                    path.startsWith("/uc_range_proxy") -> {
                        handleUcRangeProxy(method, parts[1], reqHeaders, client.getOutputStream())
                        return
                    }
                    path.startsWith("/proxy") -> {
                        handleLocalProxy(method, parts[1], reqHeaders, client.getOutputStream())
                        return
                    }      
                    method == "POST" && path == "/spider/invoke" -> {
                        val bodyBytes = readExactBytes(input, contentLength)
                        val bodyText = String(bodyBytes, StandardCharsets.UTF_8)
                        val responseJson = handleInvoke(bodyText)
                        writeJsonResponse(client, 200, responseJson)
                    }
                    else -> {
                        writeJsonResponse(client, 404, JSONObject().put("error", "Not found").toString())
                    }
                }
            } catch (t: Throwable) {
                val err = JSONObject().put("ok", false).put("error", formatExceptionError(t)).toString()
                try {
                    writeJsonResponse(client, 500, err)
                } catch (_: Throwable) {
                }
            }
        }
    }
    private fun handleLocalProxy(method: String, path: String, reqHeaders: Map<String, String>, out: java.io.OutputStream) {
        val params = HashMap<String, String>()
        val query = path.substringAfter("?", "")
        if (query.isNotEmpty()) {
            for (pair in query.split("&")) {
                if (pair.isEmpty()) continue
                val idx = pair.indexOf('=')
                val rawK = if (idx >= 0) pair.substring(0, idx) else pair
                val rawV = if (idx >= 0) pair.substring(idx + 1) else ""
                val key = runCatching { java.net.URLDecoder.decode(rawK, "UTF-8") }.getOrDefault(rawK)
                val value = runCatching { java.net.URLDecoder.decode(rawV, "UTF-8") }.getOrDefault(rawV)
                if (key.isNotEmpty()) params[key] = value
            }
        }
        reqHeaders["range"]?.takeIf { it.isNotBlank() }?.let { r ->
            params.putIfAbsent("Range", r)
            params.putIfAbsent("range", r)
        }
        val doParam = params["do"].orEmpty()
        val matched = if (doParam.isNotBlank()) adapterCache.entries.filter { it.key.contains(doParam, ignoreCase = true) }.map { it.value } else emptyList()
        val res = (matched + adapterCache.values.filterNot { it in matched }).firstNotNullOfOrNull { it.proxy(params) }
        if (res == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
            out.flush()
            return
        }
        val status = (res.getOrNull(0) as? Number)?.toInt() ?: 200
        val reason = when (status) {
            206 -> "Partial Content"
            301 -> "Moved Permanently"
            302 -> "Found"
            404 -> "Not Found"
            416 -> "Range Not Satisfiable"
            else -> "OK"
        }
        val mime = res.getOrNull(1)?.toString()?.ifBlank { "application/octet-stream" } ?: "application/octet-stream"
        val body = res.getOrNull(2)
        val extraHeaders = res.getOrNull(3) as? Map<*, *>
        val sb = StringBuilder("HTTP/1.1 $status $reason\r\nContent-Type: $mime\r\n")
        var hasAcceptRanges = false
        extraHeaders?.forEach { (k, v) ->
            if (k != null && v != null) {
                if (k.toString().equals("Accept-Ranges", ignoreCase = true)) hasAcceptRanges = true
                sb.append("$k: $v\r\n")
            }
        }
        if (!hasAcceptRanges && (status == 206 || status == 200)) {
            sb.append("Accept-Ranges: bytes\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
        if (method.equals("HEAD", ignoreCase = true)) {
            if (body is java.io.InputStream) runCatching { body.close() }
            out.flush()
            return
        }
        when (body) {
            is java.io.InputStream -> body.use { s ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = s.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
            is ByteArray -> out.write(body)
            is String -> out.write(body.toByteArray(StandardCharsets.UTF_8))
        }
        out.flush()
    }
        private fun forwardToNodeBridge(bodyText: String): String {
        val nodeBase = AndroidCatPawBridge.activeBaseUrl
            ?: AndroidCatPawBridge(context.applicationContext).start()
            ?: throw IllegalStateException("本地 Node 桥接尚未就绪，请稍后重试")
        val conn = (java.net.URL("$nodeBase/spider/invoke").openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10000
            readTimeout = 45000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        return try {
            conn.outputStream.use { it.write(bodyText.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val respText = stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            if (code !in 200..299) {
                val errMsg = runCatching { JSONObject(respText).optString("error", "") }.getOrDefault("")
                throw IllegalStateException(errMsg.ifBlank { "海阔运行时返回 HTTP $code" })
            }
            respText
        } finally {
            conn.disconnect()
        }
        }
        
                    
    private fun handleInvoke(bodyText: String): String {
        return try {
            val req = if (bodyText.isBlank()) JSONObject() else JSONObject(bodyText)
            val api = req.optString("api", "")
                 val sourceType = req.optString("source_type", "").trim().lowercase()
                 val apiLower = api.trim().lowercase()
                 if (sourceType == "spider_py" || apiLower.endsWith(".py")) {
                     val pyResult = ensurePythonRunner().callAttr("invoke_spider", bodyText).toString()
                     JSONObject(pyResult)
                     return pyResult
                 }
                 if (apiLower.endsWith(".hiker") || apiLower.contains("home_rule_v2") || apiLower.startsWith("stremio:") || apiLower.startsWith("kazumi:") || apiLower.startsWith("uzvideo:")) {
                     return forwardToNodeBridge(bodyText)
                 }
                 if (sourceType == "spider_js" || apiLower.endsWith(".js")) return jsBridge.invoke(bodyText)
                 syncDriveCookies(req.optJSONObject("drive_cookies"))
            val siteId = req.optString("site_id", req.optString("siteId", ""))
            val jarPath = req.optString("jar_path", req.optString("jarPath", ""))
            val ext = (if (!req.isNull("ext")) req.opt("ext")?.toString()?.takeIf { it != "null" }.orEmpty() else "").ifBlank { if (!req.isNull("extend")) req.opt("extend")?.toString()?.takeIf { it != "null" }.orEmpty() else "" }
            val action = req.optString("action", req.optString("method", ""))
            val params = req.optJSONObject("params") ?: JSONObject()
            val cacheKey = "$siteId::$jarPath::$api::${ext.hashCode()}::${ext.length}"
            val adapter = adapterCache.getOrPut(cacheKey) {
                LocalSpiderAdapter.load(context, siteId, jarPath, api, ext)
            }

            val result: String = when (action) {
                "home" -> adapter.home(params.optBoolean("filter", true))
                "detail" -> {
                    val ids = mutableListOf<String>()
                    val idsArray = params.optJSONArray("ids")
                    if (idsArray != null) {
                        for (i in 0 until idsArray.length()) {
                            idsArray.optString(i).takeIf { it.isNotBlank() }?.let { ids.add(it) }
                        }
                    }
                    if (ids.isEmpty() && params.has("id")) {
                        params.optString("id").takeIf { it.isNotBlank() }?.let { ids.add(it) }
                    }
                    if (ids.isEmpty()) {
                        params.optString("vod_id").takeIf { it.isNotBlank() }?.let { ids.add(it) }
                    }
                    if (ids.isEmpty()) {
                        params.optString("vodId").takeIf { it.isNotBlank() }?.let { ids.add(it) }
                    }
                    adapter.detail(ids.distinct())
                }
                "category" -> { val ext = HashMap<String, String>(); (params.optJSONObject("extend") ?: params.optJSONObject("ext"))?.let { o -> o.keys().forEach { k -> ext[k] = o.optString(k, "") } }; adapter.category(params.optString("tid", params.optString("t", "")), params.optString("pg", "1"), params.optBoolean("filter", true), ext) }
                "search" -> adapter.search(
                    params.optString("keyword").ifBlank { params.optString("wd") }.ifBlank { params.optString("key") },
                    params.optBoolean("quick", false),
                    params.optString("pg", "")
                )
                "play" -> adapter.play(
                    params.optString("flag").ifBlank { params.optString("route_name") },
                    params.optString("id").ifBlank { params.optString("url") }.ifBlank { params.optString("episode_url") },
                    params.optJSONArray("vipFlags")?.let { arr ->
                        List(arr.length()) { i -> arr.optString(i) }
                    } ?: emptyList()
                )
                "action" -> adapter.action(params.optString("action").ifBlank { params.optString("param") }.ifBlank { params.optString("data") }.ifBlank { params.optString("url") }.ifBlank { params.optString("id") }.ifBlank { req.optString("action_param") })
                else -> throw IllegalArgumentException("Unsupported spider action: " + action)
            }

            val raw = result.trim()
            if (raw.isBlank() || (!raw.startsWith("{") && !raw.startsWith("["))) "{}" else raw
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", formatExceptionError(t)).toString()
        }
    }

    private fun syncDriveCookiesToAndroid(cookies: JSONObject) {
        runCatching {
            val explicitlyClearedIds = HashSet<String>()
            var anyChanged = false
            for (spec in DRIVE_SYNC_SPECS) {
                val present = spec.aliases.any { cookies.has(it) }
                if (!present) continue
                val value = spec.aliases.mapNotNull { alias ->
                    cookies.optString(alias, "").trim().takeIf { it.isNotEmpty() }
                }.firstOrNull() ?: ""
                val (diskValue, diskMtime) = pickupNewestCredentialWithTimestamp(context, spec)
                val lastSyncedAt = syncedDriveCookieTimestamps[spec.id] ?: 0L
                val lastSyncedVal = syncedDriveCookiesCache[spec.id]
                if (value.isNotEmpty()) {
                    lastAppSentDriveCookies[spec.id] = value
                    if (diskValue.isNotEmpty() && diskValue != value && (lastSyncedVal == value || diskMtime > lastSyncedAt)) {
                        writeSpecCredentialToAllTargets(context, spec, diskValue)
                        syncedDriveCookiesCache[spec.id] = diskValue
                        syncedDriveCookieTimestamps[spec.id] = System.currentTimeMillis()
                        anyChanged = true
                    } else if (lastSyncedVal != value || diskValue.isEmpty()) {
                        writeSpecCredentialToAllTargets(context, spec, value)
                        syncedDriveCookiesCache[spec.id] = value
                        syncedDriveCookieTimestamps[spec.id] = System.currentTimeMillis()
                        anyChanged = true
                    }
                } else {
                    val prevAppVal = lastAppSentDriveCookies[spec.id]
                    if (!prevAppVal.isNullOrEmpty()) {
                        val cleared = clearSpecCredentialFromAllTargets(context, spec)
                        if (syncedDriveCookiesCache.remove(spec.id) != null || cleared) {
                            anyChanged = true
                        }
                        lastAppSentDriveCookies.remove(spec.id)
                        syncedDriveCookieTimestamps.remove(spec.id)
                        spec.files.forEach { syncedDriveCookiesCache.remove(it) }
                        explicitlyClearedIds.add(spec.id)
                    } else if (diskValue.isNotEmpty() && diskValue != syncedDriveCookiesCache[spec.id]) {
                        writeSpecCredentialToAllTargets(context, spec, diskValue)
                        syncedDriveCookiesCache[spec.id] = diskValue
                        syncedDriveCookieTimestamps[spec.id] = System.currentTimeMillis()
                        anyChanged = true
                    }
                }
            }
            if (pickupAndDistributeDriveCredentials(excludeIds = explicitlyClearedIds)) {
                anyChanged = true
            }
            if (anyChanged) {
                resetCachedAdapters()
            }
        }
    }

    private fun pickupAndDistributeDriveCredentials(excludeIds: Set<String> = emptySet()): Boolean {
        var pickedAny = false
        for (spec in DRIVE_SYNC_SPECS) {
            if (spec.id in excludeIds) continue
            val existing = syncedDriveCookiesCache[spec.id]?.trim().orEmpty()
            if (existing.isNotEmpty()) continue
            val picked = pickupCredentialForSpec(context, spec) ?: continue
            writeSpecCredentialToAllTargets(context, spec, picked)
            syncedDriveCookiesCache[spec.id] = picked
            pickedAny = true
        }
        if (pickedAny) {
            resetCachedAdapters()
        }
        return pickedAny
    }
    private fun formatExceptionError(e: Throwable): String {
        val main = "${e.javaClass.name}: ${e.message ?: "unknown error"}"
        val cause = e.cause?.let { " | cause: ${it.javaClass.name}: ${it.message ?: "unknown"}" } ?: ""
        return main + cause
    }
        
    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        var b = input.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
            b = input.read()
        }
        return sb.toString()
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read == -1) break
            offset += read
        }
        return if (offset == length) buffer else buffer.copyOf(offset)
    }

    private fun writeJsonResponse(socket: Socket, statusCode: Int, body: String) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val statusText = when (statusCode) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val headers = buildString {
            append("HTTP/1.1 ").append(statusCode).append(' ').append(statusText).append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(StandardCharsets.UTF_8))
        out.write(bodyBytes)
        out.flush()
    }

    private fun syncDriveCookies(driveCookies: JSONObject?) {
        val now = System.currentTimeMillis()
        val sig = driveCookies?.toString().orEmpty()
        if (sig == lastDriveCookiesSig && now - lastDriveSyncAt < 30_000L) {
            return
        }
        lastDriveCookiesSig = sig
        lastDriveSyncAt = now
        if (driveCookies == null || driveCookies.length() == 0) {
            pickupAndDistributeDriveCredentials()
            return
        }
        syncDriveCookiesToAndroid(driveCookies)
    }
    companion object {
        private val loaderCache = ConcurrentHashMap<String, DexClassLoader>()
        private val initializedJars = ConcurrentHashMap.newKeySet<String>()
        private val jarLoadLock = Any()
        private val syncedDriveCookiesCache = ConcurrentHashMap<String, String>()
        private val syncedDriveCookieTimestamps = ConcurrentHashMap<String, Long>()
        private val lastAppSentDriveCookies = java.util.concurrent.ConcurrentHashMap<String, String>()
        @Volatile private var lastDriveSyncAt: Long = 0L
        @Volatile private var lastDriveCookiesSig: String = ""

        private fun resolveActiveActivity(): android.app.Activity? {
            val act = currentActivityRef?.get() ?: return null
            return if (!act.isFinishing && !act.isDestroyed) act else null
        }

        private fun resolveSpiderContext(fallback: Context): Context {
            return resolveActiveActivity() ?: fallback
        }

        private fun syncInitActivity(classLoader: ClassLoader, context: Context) {
            val activity = resolveActiveActivity() ?: (context as? android.app.Activity)?.takeIf { !it.isFinishing && !it.isDestroyed }
            if (activity == null) return
            runCatching {
                val initClass = classLoader.loadClass("com.github.catvod.spider.Init")
                runCatching {
                    initClass.getMethod("setActivity", android.app.Activity::class.java).invoke(null, activity)
                }
                runCatching {
                    val field = initClass.getDeclaredField("activity")
                    field.isAccessible = true
                    val cur = field.get(null) as? android.app.Activity
                    if (cur == null || cur.isFinishing || cur.isDestroyed) {
                        field.set(null, activity)
                    }
                }
            }
        }

        private fun isUiThreadOrLooperException(t: Throwable): Boolean {
            var cur: Throwable? = t
            while (cur != null) {
                val name = cur.javaClass.name
                val msg = cur.message ?: ""
                if (name.contains("CalledFromWrongThreadException") ||
                    msg.contains("CalledFromWrongThreadException", ignoreCase = true) ||
                    msg.contains("Only the original thread", ignoreCase = true) ||
                    msg.contains("Looper.prepare()", ignoreCase = true) ||
                    msg.contains("Can't toast on a thread", ignoreCase = true) ||
                    msg.contains("Can't create handler inside thread", ignoreCase = true) ||
                    (msg.contains("WebView", ignoreCase = true) && msg.contains("thread", ignoreCase = true))
                ) {
                    return true
                }
                cur = cur.cause
            }
            return false
        }

        @Volatile
        private var currentActivityRef: java.lang.ref.WeakReference<android.app.Activity>? = null
        @Volatile private var activeInstance: AndroidSpiderBridge? = null
        fun resetCachedAdapters() { activeInstance?.adapterCache?.clear() }
        
        @JvmStatic
        fun updateCurrentActivity(activity: android.app.Activity?) {
            currentActivityRef = activity?.let { java.lang.ref.WeakReference(it) }
            for (loader in loaderCache.values) {
                runCatching {
                    val initClass = loader.loadClass("com.github.catvod.spider.Init")
                    val setActivityMethod = initClass.getMethod("setActivity", android.app.Activity::class.java)
                    setActivityMethod.invoke(null, activity)
                }
            }
        }
        fun writeDriveCookiesToDisk(context: Context, cookies: Map<String, String>) {
            runCatching {
                var changed = false
                for ((key, raw) in cookies) {
                    val spec = DRIVE_SYNC_SPECS.firstOrNull { it.id == key || key in it.aliases } ?: continue
                    val value = raw.trim()
                    if (value.isNotEmpty()) {
                        writeSpecCredentialToAllTargets(context, spec, value)
                        changed = true
                    } else if (clearSpecCredentialFromAllTargets(context, spec)) {
                        changed = true
                    }
                }
                if (changed) {
                    resetCachedAdapters()
                }
            }
        }

        fun readDriveCookiesFromDisk(context: Context): Map<String, String> =
            runCatching {
                val result = linkedMapOf<String, String>()
                for (spec in DRIVE_SYNC_SPECS) {
                    val picked = pickupCredentialForSpec(context, spec)
                    if (!picked.isNullOrEmpty()) {
                        result[spec.id] = picked
                    }
                }
                result
            }.getOrElse { emptyMap() }

        private data class DriveSyncSpec(
            val id: String,
            val aliases: List<String>,
            val files: List<String>,
            val tokenmKeys: List<String>,
            val prefKeys: List<String>,
        )

        private val DRIVE_SYNC_SPECS = listOf(
            DriveSyncSpec(
                id = "quark",
                aliases = listOf("quark"),
                files = listOf("quark_cookie.txt", ".quark", "quark.txt", ".quarkcookie"),
                tokenmKeys = listOf("quark_cookie", "quark"),
                prefKeys = listOf("quark_cookie", "quark", "quark_token", "Wex_quark_cookie"),
            ),
            DriveSyncSpec(
                id = "uc",
                aliases = listOf("uc"),
                files = listOf("uc_cookie.txt", ".uc", "uc.txt", ".ucpancookie"),
                tokenmKeys = listOf("uc_cookie", "uc", "ucCookie"),
                prefKeys = listOf("uc_cookie", "uc", "Wex_ucpan_cookie", "Wex_uc_cookie"),
            ),
                DriveSyncSpec(
                id = "uc_tv",
                aliases = listOf("uc_tv", "uctv", "uc_token"),
                files = listOf("uc_token.txt", "uctv_token.txt", "uc_tv.txt", "uc_tv_token.txt"),
                tokenmKeys = listOf("uc_token", "uc_tv", "uctv_token", "uc_tv_token", "Wex_ucpan_token", "ucToken"),
                prefKeys = listOf("uc_token", "uc_tv", "uctv_token", "uc_tv_token", "Wex_ucpan_token", "ucToken", "Wex_uc_token"),
            ),
            DriveSyncSpec(
                id = "baidu",
                aliases = listOf("baidu"),
                files = listOf("baidu_cookie.txt", "bd_cookie.txt", ".baidu", "baidu.txt", "pan_baidu_cookie.txt", ".baiducookie"),
                tokenmKeys = listOf("baidu_cookie", "baidu", "bd_cookie", "pan_baidu_cookie"),
                prefKeys = listOf("baidu_cookie", "baidu", "bd_cookie", "baidu_token", "pan_baidu_cookie", "Wex_baidu_cookie"),
            ),
            DriveSyncSpec(
                id = "aliyun",
                aliases = listOf("aliyun", "ali", "aliyundrive", "ali_token"),
                files = listOf("ali_token.txt", "aliyun_token.txt", "token.txt", "aliyundrive.txt", "aliyun.txt", ".alitoken", "ali_refresh_token.txt", "aliyun_refresh_token.txt"),
                tokenmKeys = listOf("ali_token", "aliyun_token", "token", "aliyundrive_token", "ali", "ali_refresh_token", "aliyun_refresh_token", "ali_open_token"),
                prefKeys = listOf("ali_token", "aliyun_token", "token", "aliyundrive_token", "ali_cookie", "Wex_ali_token", "Wex_aliyun_token", "Wex_ali_refresh_token", "ali_refresh_token", "aliyun_refresh_token", "ali_open_token", "Wex_aliyundrive_token"),
            ),
            DriveSyncSpec(
                id = "115",
                aliases = listOf("115", "pan115"),
                files = listOf("115_cookie.txt", "pan115_cookie.txt", "115.txt", ".115cookie"),
                tokenmKeys = listOf("115_cookie", "pan115_cookie", "pan115", "115"),
                prefKeys = listOf("115_cookie", "pan115_cookie", "pan115", "115", "Wex_pan115_cookie", "Wex_115_cookie", "cookie_115", "115_token", "Wex_115_token"),
            ),
            DriveSyncSpec(
                id = "tianyi",
                aliases = listOf("tianyi", "189", "pan189", "cloud189"),
                files = listOf("tianyi_cookie.txt", "cloud189_cookie.txt", "189_cookie.txt", "tianyi.txt"),
                tokenmKeys = listOf("tianyi_cookie", "cloud189_cookie", "189_cookie", "tianyi"),
                prefKeys = listOf("tianyi_cookie", "cloud189_cookie", "189_cookie", "tianyi", "189", "Wex_pan189_cookie", "pan189_cookie", "pan189", "Wex_tianyi_cookie", "Wex_189_cookie"),
            ),
            DriveSyncSpec(
                id = "yidong",
                aliases = listOf("yidong", "139", "yd", "pan139", "cloud139"),
                files = listOf("yd_cookie.txt", "yidong_cookie.txt", "139_cookie.txt", "yidong.txt"),
                tokenmKeys = listOf("yd_cookie", "yidong_cookie", "139_cookie", "yidong"),
                prefKeys = listOf("yd_cookie", "yidong_cookie", "139_cookie", "yidong", "yd", "139", "pan139_cookie", "pan139", "Wex_pan139_cookie", "Wex_yidong_cookie"),
            ),
            DriveSyncSpec(
                id = "123pan",
                aliases = listOf("123pan", "pan123"),
                files = listOf("123_cookie.txt", "pan123_cookie.txt", "123pan.txt", "cloud123.txt"),
                tokenmKeys = listOf("123_cookie", "pan123_cookie", "123pan", "pan123"),
                prefKeys = listOf("123_cookie", "pan123_cookie", "123pan", "pan123", "123", "Wex_pan123_cookie", "pan123_auth", "123_auth"),
            ),
            DriveSyncSpec(
                id = "xunlei",
                aliases = listOf("xunlei", "thunder", "xunlei_token"),
                files = listOf("xunlei_cookie.txt", "thunder_cookie.txt", "xunlei.txt", "xunlei_token.txt", ".xunleicookie", ".xunleitoken", ".thundertoken", "thunder_token.txt"),
                tokenmKeys = listOf("xunlei_cookie", "thunder_cookie", "xunlei", "xunlei_token", "thunder_token", "thunder"),
                prefKeys = listOf("xunlei_cookie", "thunder_cookie", "xunlei", "xunlei_token", "Wex_thunder_token", "Wex_xunlei_cookie", "Wex_xunlei_token", "thunder_token", "thunder", "thunderCfg"),
            ),
            DriveSyncSpec(
                id = "bili",
                aliases = listOf("bili", "bilibili", "bili_cookie", "bili_token", "bilibili_token"),
                files = listOf("bili_cookie.txt", "bilibili_cookie.txt", ".bilicookie", "bili_token.txt", "bilibili_token.txt"),
                tokenmKeys = listOf("bili_cookie", "bilibili_cookie", "bili", "bili_token", "bilibili_token", "bili_access_key"),
                prefKeys = listOf("bili_cookie", "bilibili_cookie", "bili", "bilibili", "Wex_bili_cookie", "bili_token", "bilibili_token", "bili_access_key", "Wex_bili_token"),
            ),
            DriveSyncSpec(
                id = "guangya",
                aliases = listOf("guangya"),
                files = listOf("guangya_cookie.txt", "guangya.txt"),
                tokenmKeys = listOf("guangya_cookie", "guangya"),
                prefKeys = listOf("guangya_cookie", "guangya"),
            ),
              DriveSyncSpec(
                      id = "pikpak",
                      aliases = listOf("pikpak", "pikpak_cookie", "pikpak_token"),
                      files = listOf("pikpak_cookie.txt", "pikpak_token.txt", "pikpak.txt", ".pikpak"),
                      tokenmKeys = listOf("pikpak_cookie", "pikpak_token", "pikpak"),
                      prefKeys = listOf("pikpak_cookie", "pikpak_token", "pikpak", "Wex_pikpak_cookie", "Wex_pikpak_token"),
                  ),
        )

        private fun standardDriveDirs(context: Context): List<File> {
            val filesDir = context.filesDir
            val extDir = context.getExternalFilesDir(null)
            return listOfNotNull(
                filesDir,
                File(filesDir, "TV"),
                File(filesDir, "cookie"),
File(filesDir, "TV/cookie"),
File(filesDir, "config"),
File(filesDir, "moyu"),
            File(filesDir, "tvfan"),
            File(filesDir, "TVBox"),
                extDir,
                extDir?.let { File(it, "TV") },
                extDir?.let { File(it, "cookie") },
                extDir?.let { File(it, "TV/cookie") },
                extDir?.let { File(it, "config") },
                extDir?.let { File(it, "moyu") },
            extDir?.let { File(it, "tvfan") },
            extDir?.let { File(it, "TVBox") },
            )
        }

        private fun tokenmJsonFiles(context: Context): List<File> {
            val filesDir = context.filesDir
            val extDir = context.getExternalFilesDir(null)
            return listOfNotNull(
                File(filesDir, "tokenm.json"),
                File(File(filesDir, "TV"), "tokenm.json"),
                extDir?.let { File(it, "tokenm.json") },
                extDir?.let { File(File(it, "TV"), "tokenm.json") },
            File(filesDir, "tvfan/Cloud-drive.txt"),
            File(filesDir, "TV/Cloud-drive.txt"),
            extDir?.let { File(it, "tvfan/Cloud-drive.txt") },
            extDir?.let { File(it, "TV/Cloud-drive.txt") },
            )
        }

        private fun drivePrefNames(context: Context): List<String> = listOf(
            "NewWexFnw_preferences",
            "${context.packageName}_preferences",
            "tvbox_cookie",
        )

        private fun extractRawCredential(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                val parsed = runCatching { JSONObject(trimmed) }.getOrNull()
                if (parsed != null) {
                    val c = parsed.optString("cookie", "").trim()
                    if (c.isNotEmpty()) return c
                    val t = parsed.optString("token", "").trim()
                    if (t.isNotEmpty()) return t
                }
            }
            return trimmed
        }

        private fun writeSpecCredentialToAllTargets(context: Context, spec: DriveSyncSpec, value: String) {
             for (dir in standardDriveDirs(context)) {
                runCatching {
                    if (!dir.exists()) dir.mkdirs()
                    for (fileName in spec.files) {
                        File(dir, fileName).writeText(value, StandardCharsets.UTF_8)
                    }
                }
            }
            for (tf in tokenmJsonFiles(context)) {
                runCatching {
                    tf.parentFile?.let { if (!it.exists()) it.mkdirs() }
                    val json = if (tf.exists() && tf.isFile) {
                        runCatching { JSONObject(tf.readText(StandardCharsets.UTF_8)) }.getOrElse { JSONObject() }
                    } else {
                        JSONObject()
                    }
                    for (key in spec.tokenmKeys) {
                        json.put(key, value)
                    }
                    val fanCamelKeys = when (spec.id) {
                    "quark" -> listOf("quarkCookie")
                    "uc" -> listOf("ucCookie")
                    "uc_tv" -> listOf("ucToken")
                    "baidu" -> listOf("baiduCookie")
                    "aliyun" -> listOf("aliToken", "aliRefreshToken")
                    "115" -> listOf("115Cookie", "pan115Cookie")
                    "123pan" -> listOf("pan123Cookie")
                    "xunlei" -> listOf("xunleiCookie", "xunleiToken")
                    "tianyi" -> listOf("tianyiCookie")
                    "yidong" -> listOf("yidongCookie")
                    else -> emptyList()
                }
                for (key in fanCamelKeys) {
                    json.put(key, value)
                }
                tf.writeText(json.toString(), StandardCharsets.UTF_8)
                }
            }
            for (prefName in drivePrefNames(context)) {
                runCatching {
                    val editor = context.getSharedPreferences(prefName, Context.MODE_PRIVATE).edit()
                    for (key in spec.prefKeys) {
                        editor.putString(key, value)
                    }
                    editor.apply()
                }
            }
        }

        private fun clearSpecCredentialFromAllTargets(context: Context, spec: DriveSyncSpec): Boolean {
            var removed = false
            for (dir in standardDriveDirs(context)) {
                runCatching {
                    for (fileName in spec.files) {
                        val f = File(dir, fileName)
                        if (f.exists() && f.delete()) removed = true
                    }
                }
            }
            for (tf in tokenmJsonFiles(context)) {
                runCatching {
                    if (!tf.exists() || !tf.isFile) return@runCatching
                    val json = runCatching { JSONObject(tf.readText(StandardCharsets.UTF_8)) }.getOrNull() ?: return@runCatching
                    var fileChanged = false
                    for (key in spec.tokenmKeys) {
                        if (json.has(key)) {
                            json.remove(key)
                            fileChanged = true
                            removed = true
                        }
                    }
                    if (fileChanged) {
                        tf.writeText(json.toString(), StandardCharsets.UTF_8)
                    }
                }
            }
            for (prefName in drivePrefNames(context)) {
                runCatching {
                    val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                    val editor = prefs.edit()
                    for (key in spec.prefKeys) {
                        if (prefs.contains(key)) removed = true
                        editor.remove(key)
                    }
                    editor.apply()
                }
            }
            return removed
        }

        private fun pickupCredentialForSpec(context: Context, spec: DriveSyncSpec): String? {
            var bestTime = -1L
            var bestVal = ""
            for (dir in standardDriveDirs(context)) {
                for (fileName in spec.files) {
                    runCatching {
                        val f = File(dir, fileName)
                        if (f.exists() && f.isFile) {
                            val extracted = extractRawCredential(f.readText(StandardCharsets.UTF_8))
                            if (extracted.isNotEmpty() && f.lastModified() >= bestTime) {
                                bestTime = f.lastModified()
                                bestVal = extracted
                            }
                        }
                    }
                }
            }
            if (bestVal.isNotEmpty()) return bestVal
            for (tf in tokenmJsonFiles(context)) {
                val picked = runCatching {
                    if (!tf.exists() || !tf.isFile) return@runCatching ""
                    val json = JSONObject(tf.readText(StandardCharsets.UTF_8))
                    spec.tokenmKeys.mapNotNull { key ->
                        extractRawCredential(json.optString(key, "")).takeIf { it.isNotEmpty() }
                    }.firstOrNull() ?: ""
                }.getOrElse { "" }
                if (picked.isNotEmpty()) return picked
            }
            for (prefName in drivePrefNames(context)) {
                val picked = runCatching {
                    val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                    spec.prefKeys.mapNotNull { key ->
                        extractRawCredential(prefs.getString(key, null).orEmpty()).takeIf { it.isNotEmpty() }
                    }.firstOrNull() ?: ""
                }.getOrElse { "" }
                if (picked.isNotEmpty()) return picked
            }
            return null
        }
        private fun pickupNewestCredentialWithTimestamp(context: Context, spec: DriveSyncSpec): Pair<String, Long> {
            var bestTime = 0L
            var bestVal = ""
            for (dir in standardDriveDirs(context)) {
                for (fileName in spec.files) {
                    runCatching {
                        val f = File(dir, fileName)
                        if (f.exists() && f.isFile) {
                            val extracted = extractRawCredential(f.readText(StandardCharsets.UTF_8))
                            if (extracted.isNotEmpty() && f.lastModified() >= bestTime) {
                                bestTime = f.lastModified()
                                bestVal = extracted
                            }
                        }
                    }
                }
            }
            for (tf in tokenmJsonFiles(context)) {
                runCatching {
                    if (!tf.exists() || !tf.isFile) return@runCatching
                    val json = JSONObject(tf.readText(StandardCharsets.UTF_8))
                    val picked = spec.tokenmKeys.mapNotNull { key ->
                        extractRawCredential(json.optString(key, "")).takeIf { it.isNotEmpty() }
                    }.firstOrNull() ?: ""
                    if (picked.isNotEmpty() && tf.lastModified() >= bestTime) {
                        bestTime = tf.lastModified()
                        bestVal = picked
                    }
                }
            }
            for (prefName in drivePrefNames(context)) {
                runCatching {
                    val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                    val picked = spec.prefKeys.mapNotNull { key ->
                        extractRawCredential(prefs.getString(key, null).orEmpty()).takeIf { it.isNotEmpty() }
                    }.firstOrNull() ?: ""
                    if (picked.isNotEmpty()) {
                        val prefFile = File(context.applicationInfo.dataDir, "shared_prefs/$prefName.xml")
                        val prefTime = if (prefFile.exists()) prefFile.lastModified() else 0L
                        if (bestVal.isEmpty() || prefTime >= bestTime) {
                            bestTime = prefTime
                            bestVal = picked
                        }
                    }
                }
            }
            return bestVal to bestTime
        }
        private const val LOOPBACK_HOST = "127.0.0.1"
        @Volatile var currentPort: Int = 0

        // =========================================================
        // UC 网盘 64KB 小块 × 48 路并发 RangeProxy 加速引擎
        // 针对 UC 非会员单连接 ~50KB/s 限速：64KB 单块 ~1s 首帧秒播，
        // 动态窗口 4 -> 16 -> 32 -> 48 聚合带宽 ~2.5-3.0MB/s + 2.5s 对冲重试
        // =========================================================
        private const val UC_RANGE_BLOCK_SIZE = 65536
        private const val UC_RANGE_WINDOW = 48
        private const val UC_DEFAULT_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) uc-cloud-drive/1.8.5 Chrome/100.0.4896.160 Electron/18.3.5.12-a038f7b798 Safari/537.36 Channel/uc_cloud_drive"

        private val UC_RANGE_POOL: ExecutorService = Executors.newFixedThreadPool(64) { r ->
            Thread(r, "uc-range-proxy").apply { isDaemon = true }
        }

        private class UcRangeSession(
            val url: String,
            val headers: Map<String, String>,
            val totalSize: Long,
            val contentType: String
        ) {
            val blockCache: MutableMap<Long, java.util.concurrent.CompletableFuture<ByteArray?>> =
                java.util.Collections.synchronizedMap(
                    object : LinkedHashMap<Long, java.util.concurrent.CompletableFuture<ByteArray?>>(256, 0.75f, true) {
                        override fun removeEldestEntry(
                            eldest: MutableMap.MutableEntry<Long, java.util.concurrent.CompletableFuture<ByteArray?>>?
                        ): Boolean = size > 192
                    }
                )
        }

        private val UC_RANGE_SESSIONS: MutableMap<String, UcRangeSession> =
            java.util.Collections.synchronizedMap(
                object : LinkedHashMap<String, UcRangeSession>(8, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, UcRangeSession>?): Boolean = size > 6
                }
            )

        fun tryUnwrapLocalProxyRedirect(localProxyUrl: String): Pair<String, Map<String, String>>? {
            if (!localProxyUrl.contains("127.0.0.1:")) return null
            return runCatching {
                val conn = (java.net.URL(localProxyUrl).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 6000
                    readTimeout = 8000
                    setRequestProperty("Range", "bytes=0-0")
                }
                try {
                    val code = conn.responseCode
                    if (code in listOf(301, 302, 303, 307, 308)) {
                        val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                        if (loc.startsWith("http://", true) || loc.startsWith("https://", true)) {
                            val hdrs = HashMap<String, String>()
                            conn.getHeaderField("Cookie")?.takeIf { it.isNotBlank() }?.let { hdrs["Cookie"] = it }
                            loc to hdrs
                        } else null
                    } else null
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }

        fun registerUcRangeProxy(url: String, headers: Map<String, String>): String? {
            val port = currentPort
            if (port <= 0 || url.isBlank()) return null
            val mergedHeaders = LinkedHashMap<String, String>()
            headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank() && !k.equals("Range", true) && !k.equals("Host", true)) {
                    mergedHeaders[k] = v
                }
            }
            if (mergedHeaders.keys.none { it.equals("User-Agent", true) }) {
                mergedHeaders["User-Agent"] = UC_DEFAULT_UA
            }
            if (mergedHeaders.keys.none { it.equals("Referer", true) }) {
                mergedHeaders["Referer"] = "https://drive.uc.cn/"
            }

            return runCatching {
                val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 10000
                    readTimeout = 12000
                    setRequestProperty("Range", "bytes=0-0")
                    mergedHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                }
                val code = conn.responseCode
                val finalTargetUrl = conn.url?.toString()?.takeIf { it.startsWith("http", true) } ?: url
                var totalSize = -1L
                val cr = conn.getHeaderField("Content-Range")
                if (!cr.isNullOrBlank()) {
                    val slash = cr.lastIndexOf('/')
                    if (slash >= 0 && slash + 1 < cr.length) {
                        val tot = cr.substring(slash + 1).trim()
                        if (tot != "*") totalSize = tot.toLongOrNull() ?: -1L
                    }
                }
                if (totalSize <= 0L && code == 200) {
                    totalSize = conn.contentLengthLong
                }
                val ct = conn.contentType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
                runCatching {
                    val stream = if (code in 200..399) conn.inputStream else conn.errorStream
                    stream?.use { s ->
                        val tmp = ByteArray(256)
                        while (s.read(tmp) != -1) {}
                    }
                }
                conn.disconnect()

                if (code != 206 || totalSize <= 0L) return null
                val tokId = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
                UC_RANGE_SESSIONS[tokId] = UcRangeSession(finalTargetUrl, mergedHeaders, totalSize, ct)
                "http://$LOOPBACK_HOST:$port/uc_range_proxy?id=$tokId"
            }.getOrNull()
        }

        private fun downloadUcRangeBlock(
            sess: UcRangeSession,
            startByte: Long,
            endByte: Long,
            cancelled: AtomicBoolean,
            activeConns: MutableSet<java.net.HttpURLConnection>
        ): ByteArray? {
            val expectedLen = (endByte - startByte + 1L).toInt()
            for (attempt in 0 until 3) {
                if (cancelled.get()) return null
                var conn: java.net.HttpURLConnection? = null
                try {
                    conn = (java.net.URL(sess.url).openConnection() as java.net.HttpURLConnection).apply {
                        requestMethod = "GET"
                        instanceFollowRedirects = true
                        connectTimeout = 8000
                        readTimeout = 12000
                        setRequestProperty("Range", "bytes=$startByte-$endByte")
                        sess.headers.forEach { (k, v) -> setRequestProperty(k, v) }
                    }
                    activeConns.add(conn)
                    val code = conn.responseCode
                    if (code == 206 || code == 200) {
                        conn.inputStream.use { input ->
                            val bos = java.io.ByteArrayOutputStream(expectedLen)
                            val buf = ByteArray(16384)
                            while (true) {
                                if (cancelled.get()) return null
                                val n = input.read(buf)
                                if (n == -1) break
                                bos.write(buf, 0, n)
                            }
                            val out = bos.toByteArray()
                            if (out.size == expectedLen) return out
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    if (conn != null) {
                        activeConns.remove(conn)
                        runCatching { conn.disconnect() }
                    }
                }
            }
            return null
        }

        private fun getOrFetchUcRangeBlock(
            sess: UcRangeSession,
            blockIdx: Long,
            cancelled: AtomicBoolean,
            activeConns: MutableSet<java.net.HttpURLConnection>
        ): java.util.concurrent.CompletableFuture<ByteArray?>? {
            val startByte = blockIdx * UC_RANGE_BLOCK_SIZE.toLong()
            if (startByte >= sess.totalSize) return null
            val endByte = minOf(sess.totalSize - 1L, startByte + UC_RANGE_BLOCK_SIZE.toLong() - 1L)
            synchronized(sess.blockCache) {
                val existing = sess.blockCache[blockIdx]
                if (existing != null && !existing.isCompletedExceptionally) {
                    if (!existing.isDone || existing.getNow(null) != null) {
                        return existing
                    }
                }
                val fut = java.util.concurrent.CompletableFuture.supplyAsync({
                    val data = downloadUcRangeBlock(sess, startByte, endByte, cancelled, activeConns)
                    if (data == null) sess.blockCache.remove(blockIdx)
                    data
                }, UC_RANGE_POOL)
                sess.blockCache[blockIdx] = fut
                return fut
            }
        }

        private fun abortActiveUcConns(activeConns: MutableSet<java.net.HttpURLConnection>) {
            for (c in activeConns) {
                runCatching { c.disconnect() }
            }
            activeConns.clear()
        }

        private fun handleUcRangeProxy(
            method: String,
            rawPath: String,
            reqHeaders: Map<String, String>,
            out: java.io.OutputStream
        ) {
            val cancelled = AtomicBoolean(false)
            val activeConns = ConcurrentHashMap.newKeySet<java.net.HttpURLConnection>()
            try {
                val query = rawPath.substringAfter("?", "")
                var id = ""
                if (query.isNotEmpty()) {
                    for (pair in query.split("&")) {
                        val eq = pair.indexOf('=')
                        if (eq > 0 && pair.substring(0, eq) == "id") {
                            id = runCatching { java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
                            break
                        }
                    }
                }
                val sess = if (id.isNotEmpty()) UC_RANGE_SESSIONS[id] else null
                if (sess == null) {
                    out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    return
                }
                val total = sess.totalSize
                var reqStart = 0L
                var reqEnd = total - 1L
                var hasRange = false
                val rangeHdr = reqHeaders["range"]
                if (!rangeHdr.isNullOrBlank() && rangeHdr.lowercase().startsWith("bytes=")) {
                    hasRange = true
                    var spec = rangeHdr.substring(6).trim()
                    val comma = spec.indexOf(',')
                    if (comma > 0) spec = spec.substring(0, comma).trim()
                    val dash = spec.indexOf('-')
                    if (dash >= 0) {
                        val sPart = spec.substring(0, dash).trim()
                        val ePart = spec.substring(dash + 1).trim()
                        if (sPart.isNotEmpty()) {
                            reqStart = sPart.toLongOrNull() ?: 0L
                            if (ePart.isNotEmpty()) {
                                reqEnd = minOf(total - 1L, ePart.toLongOrNull() ?: (total - 1L))
                            }
                        } else if (ePart.isNotEmpty()) {
                            val suffix = ePart.toLongOrNull() ?: 0L
                            reqStart = maxOf(0L, total - suffix)
                        }
                    }
                }
                if (reqStart < 0L || reqStart >= total || reqEnd < reqStart) {
                    out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    return
                }
                val contentLen = reqEnd - reqStart + 1L
                val statusLine = if (hasRange) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
                val hdrSb = StringBuilder()
                    .append(statusLine).append("\r\n")
                    .append("Content-Type: ").append(sess.contentType).append("\r\n")
                    .append("Accept-Ranges: bytes\r\n")
                    .append("Content-Length: ").append(contentLen).append("\r\n")
                if (hasRange) {
                    hdrSb.append("Content-Range: bytes ").append(reqStart).append('-').append(reqEnd).append('/').append(total).append("\r\n")
                }
                hdrSb.append("Connection: close\r\n\r\n")
                out.write(hdrSb.toString().toByteArray(StandardCharsets.UTF_8))
                out.flush()
                if (method.equals("HEAD", true)) return

                val startBlock = reqStart / UC_RANGE_BLOCK_SIZE.toLong()
                val endBlock = reqEnd / UC_RANGE_BLOCK_SIZE.toLong()
                var nextToSchedule = startBlock
                val initialLimit = minOf(endBlock, startBlock + 3L)
                while (nextToSchedule <= initialLimit) {
                    getOrFetchUcRangeBlock(sess, nextToSchedule, cancelled, activeConns)
                    nextToSchedule++
                }
                for (b in startBlock..endBlock) {
                    val delivered = b - startBlock
                    val curWin = when {
                        delivered == 0L -> 4
                        delivered == 1L -> 16
                        delivered < 4L -> 32
                        else -> UC_RANGE_WINDOW
                    }
                    while (nextToSchedule <= endBlock && nextToSchedule <= b + curWin - 1L) {
                        getOrFetchUcRangeBlock(sess, nextToSchedule, cancelled, activeConns)
                        nextToSchedule++
                    }
                    val fut = getOrFetchUcRangeBlock(sess, b, cancelled, activeConns)
                    var block: ByteArray? = null
                    if (fut != null) {
                        block = try {
                            fut.get(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
                        } catch (_: java.util.concurrent.TimeoutException) {
                            val bStartH = b * UC_RANGE_BLOCK_SIZE.toLong()
                            val bEndH = minOf(total - 1L, bStartH + UC_RANGE_BLOCK_SIZE.toLong() - 1L)
                            val hedge = java.util.concurrent.CompletableFuture.supplyAsync({
                                downloadUcRangeBlock(sess, bStartH, bEndH, cancelled, activeConns)
                            }, UC_RANGE_POOL)
                            val first = runCatching {
                                java.util.concurrent.CompletableFuture.anyOf(fut, hedge)
                                    .get(20, java.util.concurrent.TimeUnit.SECONDS)
                            }.getOrNull()
                            val resBytes = (first as? ByteArray) ?: runCatching {
                                hedge.get(20, java.util.concurrent.TimeUnit.SECONDS)
                            }.getOrNull()
                            if (resBytes != null) {
                                sess.blockCache[b] = java.util.concurrent.CompletableFuture.completedFuture(resBytes)
                            }
                            resBytes
                        } catch (_: Throwable) {
                            null
                        }
                    }
                    if (block == null) {
                        val bStart = b * UC_RANGE_BLOCK_SIZE.toLong()
                        val bEnd = minOf(total - 1L, bStart + UC_RANGE_BLOCK_SIZE.toLong() - 1L)
                        block = downloadUcRangeBlock(sess, bStart, bEnd, cancelled, activeConns) ?: break
                    }
                    val bStart = b * UC_RANGE_BLOCK_SIZE.toLong()
                    val sliceStart = maxOf(0L, reqStart - bStart).toInt()
                    val sliceEnd = minOf(block.size.toLong() - 1L, reqEnd - bStart).toInt()
                    val len = sliceEnd - sliceStart + 1
                    if (len > 0) {
                        out.write(block, sliceStart, len)
                        if (delivered < 2L) out.flush()
                    }
                }
                out.flush()
            } catch (_: Throwable) {
                cancelled.set(true)
                abortActiveUcConns(activeConns)
            }
        }
    }

    private class LocalSpiderAdapter(
        private val context: Context,
        private val instance: Any,
        private val clazz: Class<*>
    ) {
        fun home(filter: Boolean): String {
            return mergeHomeVideo(invokeString("homeContent", arrayOf(Boolean::class.javaPrimitiveType!!), arrayOf(filter)))
        }
        private fun mergeHomeVideo(raw: String): String = runCatching { val json = JSONObject(raw); val list = json.optJSONArray("list"); if (list == null || list.length() == 0) { val v = runCatching { invokeString("homeVideoContent", emptyArray(), emptyArray()) }.getOrNull(); if (!v.isNullOrBlank()) { val vl = JSONObject(v).optJSONArray("list"); if (vl != null && vl.length() > 0) json.put("list", vl) } }; json.toString() }.getOrDefault(raw)
                fun category(tid: String, pg: String, filter: Boolean, extend: HashMap<String, String>): String = invokeString("categoryContent", arrayOf(String::class.java, String::class.java, Boolean::class.javaPrimitiveType!!, HashMap::class.java), arrayOf(tid, pg, filter, extend))
                
        fun detail(ids: List<String>): String {
            return invokeString("detailContent", arrayOf(List::class.java), arrayOf(ArrayList(ids)))
        }

        fun search(keyword: String, quick: Boolean, pg: String): String {
           val cleanPg = pg.trim()
           fun hasNonEmptyList(raw: String?): Boolean {
               val trimmed = raw?.trim().orEmpty()
               if (trimmed.isEmpty()) return false
               return runCatching {
                   if (trimmed.startsWith("{")) JSONObject(trimmed).let { (it.optJSONArray("list")?.length() ?: 0) > 0 || (it.optJSONObject("data")?.optJSONArray("list")?.length() ?: 0) > 0 } else if (trimmed.startsWith("[")) org.json.JSONArray(trimmed).length() > 0 else false
                   }.getOrDefault(false)
           }
            fun isJsonPayload(raw: String?): Boolean {
                val trimmed = raw?.trim().orEmpty()
                return trimmed.startsWith("{") || trimmed.startsWith("[")
            }
           fun callTwoArg(): Result<String> = runCatching { invokeString("searchContent", arrayOf(String::class.java, Boolean::class.javaPrimitiveType!!), arrayOf(keyword, quick)) }
           fun callThreeArg(page: String): Result<String> = runCatching { invokeString("searchContent", arrayOf(String::class.java, Boolean::class.javaPrimitiveType!!, String::class.java), arrayOf(keyword, quick, page)) }
            if (cleanPg.isEmpty() || cleanPg == "1") {
                val two = callTwoArg()
                val twoVal = two.getOrNull()
                if (hasNonEmptyList(twoVal) || isJsonPayload(twoVal)) return twoVal!!
                val three = callThreeArg("1")
                val threeVal = three.getOrNull()
                if (hasNonEmptyList(threeVal)) return threeVal!!
                val nonBlank = twoVal?.takeIf { it.isNotBlank() } ?: threeVal?.takeIf { it.isNotBlank() }
                if (nonBlank != null) return nonBlank
                val errors = listOfNotNull(two.exceptionOrNull(), three.exceptionOrNull())
                val preferred = errors.firstOrNull { it !is NoSuchMethodException && it.cause !is NoSuchMethodException } ?: errors.firstOrNull { it !is NoSuchMethodException } ?: errors.firstOrNull()
                if (preferred != null) throw (preferred.cause ?: preferred)
                return ""
            }
           val primary = if (cleanPg.isEmpty() || cleanPg == "1") callTwoArg() else callThreeArg(cleanPg)
        val primaryVal = primary.getOrNull()
        if (hasNonEmptyList(primaryVal)) return primaryVal!!
        val secondary = if (cleanPg.isEmpty() || cleanPg == "1") callThreeArg("1") else callTwoArg()
        val secondaryVal = secondary.getOrNull()
        if (hasNonEmptyList(secondaryVal)) return secondaryVal!!
        val nonBlank = primaryVal?.takeIf { it.isNotBlank() } ?: secondaryVal?.takeIf { it.isNotBlank() }
        if (nonBlank != null) return nonBlank
        val errors = listOfNotNull(primary.exceptionOrNull(), secondary.exceptionOrNull())
        val preferred = errors.firstOrNull { it !is NoSuchMethodException && it.cause !is NoSuchMethodException } ?: errors.firstOrNull { it !is NoSuchMethodException } ?: errors.firstOrNull()
        if (preferred != null) throw (preferred.cause ?: preferred)
        return ""
               
        }

        fun play(flag: String, id: String, vipFlags: List<String>): String {
            return invokeString(
                "playerContent",
                arrayOf(String::class.java, String::class.java, List::class.java),
                arrayOf(flag, id, vipFlags)
            )
        }

        fun proxy(params: Map<String, String>): Array<*>? {
    val direct = runCatching { clazz.getMethod("proxy", Map::class.java).invoke(instance, params) as? Array<*> }.getOrNull()
    if (direct != null) return direct
      return runCatching {
              val proxyClazz = clazz.classLoader?.loadClass("com.github.catvod.spider.Proxy") ?: Class.forName("com.github.catvod.spider.Proxy")
              proxyClazz.getMethod("proxy", Map::class.java).invoke(null, params) as? Array<*>
          }.getOrNull()
        }
        fun action(actionStr: String): String {
            clazz.classLoader?.let { syncInitActivity(it, resolveSpiderContext(context)) }
            fun invokeAction(): String {
                return invokeString(
                    "action",
                    arrayOf(String::class.java),
                    arrayOf(actionStr)
                )
            }
            return try {
                invokeAction()
            } catch (t: Throwable) {
                if (isUiThreadOrLooperException(t)) {
                    var mainResult: String? = null
                    var mainError: Throwable? = null
                    val latch = java.util.concurrent.CountDownLatch(1)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        try {
                            clazz.classLoader?.let { syncInitActivity(it, resolveSpiderContext(context)) }
                            mainResult = invokeAction()
                        } catch (e: Throwable) {
                            mainError = e
                        } finally {
                            latch.countDown()
                        }
                    }
                    try {
                        latch.await()
                    } catch (ie: InterruptedException) {
                        Thread.currentThread().interrupt()
                        mainError = ie
                    }
                    if (mainError == null) {
                        mainResult ?: JSONObject().toString()
                    } else {
                        val errMsg = mainError?.cause?.message ?: mainError?.message ?: mainError?.javaClass?.simpleName ?: "未知错误"
                        JSONObject().put("msg", "操作失败: $errMsg").toString()
                    }
                } else {
                    val errMsg = t.cause?.message ?: t.message ?: t.javaClass.simpleName
                    JSONObject().put("msg", "操作失败: $errMsg").toString()
                }
            }
        }

        private fun invokeString(name: String, paramTypes: Array<Class<*>>, args: Array<Any>): String {
            val method = try { clazz.getMethod(name, *paramTypes) } catch (_: NoSuchMethodException) { clazz.methods.firstOrNull { it.name == name && it.parameterTypes.size == args.size } ?: throw NoSuchMethodException(name) }
            val res = method.invoke(instance, *args)
            return res?.toString() ?: JSONObject().toString()
        }

        companion object {
            fun load(
                context: Context,
                siteId: String,
                jarPath: String,
                api: String,
                ext: String
            ): LocalSpiderAdapter {
                require(jarPath.isNotBlank()) { "jar_path is required for site $siteId" }
                require(api.isNotBlank()) { "api is required for site $siteId" }

               fun prepareReadOnlyJar(rawPath: String): File {
                var cleanPath = rawPath.trim()
                   cleanPath = cleanPath.substringBefore(";md5;").trim()
                   if (cleanPath.startsWith("file://")) cleanPath = cleanPath.removePrefix("file://")
                   else if (cleanPath.startsWith("clan://localhost/")) cleanPath = "/sdcard/" + cleanPath.removePrefix("clan://localhost/")
                   if (cleanPath.contains("%")) cleanPath = java.net.URLDecoder.decode(cleanPath, "UTF-8")
                   val src = File(cleanPath)
                require(src.exists()) { "Spider jar not found: $rawPath" }
                val target = File(context.codeCacheDir, "spider_jars/${src.name}_${src.length()}.jar")
                target.parentFile?.mkdirs()
                if (target.exists() && target.length() == src.length()) {
                    if (target.canWrite()) {
                        target.setWritable(false, false)
                        target.setReadOnly()
                    }
                    return target
                }
                if (target.exists() && !target.canWrite()) {
                    target.setWritable(true, false)
                }
                src.copyTo(target, overwrite = true)
                target.setWritable(false, false)
                target.setReadOnly()
                return target
            }

           val spiderContext = resolveSpiderContext(context)
            val classLoader = synchronized(jarLoadLock) {
               val loader =  loaderCache.getOrPut(jarPath) {
                    val target = prepareReadOnlyJar(jarPath)
                    val optimizedDir = File(context.codeCacheDir, "spider_opt").apply { mkdirs() }
                   val nativeSearchPath = listOfNotNull(context.applicationInfo?.nativeLibraryDir, context.cacheDir.absolutePath, context.codeCacheDir.absolutePath, context.filesDir.absolutePath).filter { it.isNotBlank() }.distinct().joinToString(File.pathSeparator)
                   DexClassLoader(
                        target.absolutePath,
                        optimizedDir.absolutePath,
                        nativeSearchPath,
                        context.classLoader
                    )
                }
                syncInitActivity(loader, spiderContext)
                if (!initializedJars.contains(jarPath)) {
               runCatching {
                   val initClass = loader.loadClass("com.github.catvod.spider.Init")
                   initClass.getMethod("init", Context::class.java).invoke(null, context.applicationContext)
                   initializedJars.add(jarPath)
                   currentActivityRef?.get()?.let { activity ->
                       runCatching {
                           initClass.getMethod("setActivity", android.app.Activity::class.java).invoke(null, activity)
                       }
                   }
               }
           } // sync Proxy port
                loader
            }
                runCatching {
                    val proxyClass = classLoader.loadClass("com.github.catvod.spider.Proxy")
                    val port = AndroidSpiderBridge.currentPort
                    runCatching { (runCatching { proxyClass.getMethod("set", Int::class.java) }.getOrNull() ?: proxyClass.getDeclaredMethod("set", Int::class.java)).apply { isAccessible = true }.invoke(null, port) }
                    runCatching { (runCatching { proxyClass.getField("port") }.getOrNull() ?: proxyClass.getDeclaredField("port")).apply { isAccessible = true }.set(null, port) }
                }
                val className = if (api.startsWith("csp_")) {
                    "com.github.catvod.spider.${api.removePrefix("csp_")}"
                } else {
                    api
                }

                val clazz = classLoader.loadClass(className)
                val instance = clazz.getDeclaredConstructor().newInstance()
                runCatching { (runCatching { clazz.getField("siteKey") }.getOrNull() ?: clazz.getDeclaredField("siteKey")).apply { isAccessible = true }.set(instance, siteId) }

                try {
                    clazz.getMethod("init", Context::class.java, String::class.java)
                        .invoke(instance, spiderContext, ext)
                } catch (_: NoSuchMethodException) {
                    try {
                        clazz.getMethod("init", Context::class.java).invoke(instance, spiderContext)
                    } catch (_: NoSuchMethodException) {
                    }
                }

                return LocalSpiderAdapter(spiderContext, instance, clazz)
            }
        }
    }

   
}
