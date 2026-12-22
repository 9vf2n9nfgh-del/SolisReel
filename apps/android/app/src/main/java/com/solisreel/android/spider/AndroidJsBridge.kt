package com.solisreel.android.spider

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class AndroidJsBridge(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val scriptCache = ConcurrentHashMap<String, String>()
    private val pendingCalls = ConcurrentHashMap<String, CompletableFuture<String>>()
    private val asyncHttpExecutor = Executors.newCachedThreadPool()
    private val prefs by lazy {
        context.getSharedPreferences("solis_js_local", Context.MODE_PRIVATE)
    }

    @Volatile
    private var webView: WebView? = null
    private val initLock = Any()

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun ensureWebView(): WebView {
        webView?.let { return it }
        synchronized(initLock) {
            webView?.let { return it }
            val readyLatch = CountDownLatch(1)
            var created: WebView? = null
            mainHandler.post {
                val wv = WebView(context.applicationContext).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = true
                    addJavascriptInterface(JsHostInterface(), "SolisJsHost")
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            readyLatch.countDown()
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean = true
                    }
                    val lxAdapterJs = runCatching {
                        context.assets.open("solis_lx_adapter.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
                    }.getOrDefault("")
                    val bootstrapHtml = if (lxAdapterJs.isNotBlank()) {
                        BOOTSTRAP_HTML.replace("</body>", "<script>\n$lxAdapterJs\n</script>\n</body>")
                    } else {
                        BOOTSTRAP_HTML
                    }
                    loadDataWithBaseURL(
                        "https://solisreel.local/",
                        bootstrapHtml,
                        "text/html",
                        "UTF-8",
                        null
                    )
                }
                created = wv
            }
            if (!readyLatch.await(10, TimeUnit.SECONDS)) {
                throw IllegalStateException("Headless WebView initialization timed out")
            }
            webView = created
            return created!!
        }
    }

    fun invoke(bodyText: String): String {
        return try {
            val req = JSONObject(bodyText)
            val siteId = req.optString("site_id", req.optString("siteKey", "default"))
            val api = req.optString("api", "")
            val baseUrl = req.optString("base_url", "")
            val ext = req.optString("ext", "")
            val action = req.optString("action", "")
            val paramsObj = req.optJSONObject("params") ?: JSONObject().apply {
                val keys = listOf("tid", "pg", "filter", "extend", "id", "wd", "quick", "flag", "vipFlags")
                for (k in keys) {
                    if (req.has(k)) put(k, req.get(k))
                }
            }

            if (action.isBlank()) {
                return errorJson("Missing action")
            }

            val inlineCode = req.optString("script", req.optString("code", ""))
            val scriptLocation = if (inlineCode.isNotBlank()) baseUrl else resolveScriptLocation(api, baseUrl)
            val rawJs = if (inlineCode.isNotBlank()) {
                inlineCode
            } else {
                loadScript(siteId, api, baseUrl)
            }
            val scriptCode = if (isLxMusicScript(rawJs)) rawJs else bundleEsmScript(rawJs, scriptLocation)
        
            val wv = ensureWebView()
            val callId = UUID.randomUUID().toString()
            val future = CompletableFuture<String>()
            pendingCalls[callId] = future

            val jsCall = buildString {
                append("window.__solisInvoke(")
                append(JSONObject.quote(callId)).append(", ")
                append(JSONObject.quote(siteId)).append(", ")
                append(JSONObject.quote(scriptCode)).append(", ")
                append(JSONObject.quote(ext)).append(", ")
                append(JSONObject.quote(action)).append(", ")
                append(JSONObject.quote(paramsObj.toString()))
                append(");")
            }

            mainHandler.post {
                wv.evaluateJavascript(jsCall, null)
            }

            try {
                future.get(20, TimeUnit.SECONDS)
            } finally {
                pendingCalls.remove(callId)
            }
        } catch (e: Exception) {
            errorJson(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun isLxMusicScript(code: String): Boolean {
        if (code.length < 40) return false
        return code.contains("globalThis.lx") ||
            code.contains("EVENT_NAMES.inited") ||
            code.contains("globalThis['SERVER_SCRIPT_CONFIG']") ||
            code.contains("globalThis[\"SERVER_SCRIPT_CONFIG\"]") ||
            (Regex("""\blx\.on\s*\(""").containsMatchIn(code) && Regex("""\blx\.send\s*\(""").containsMatchIn(code))
    }

    private fun resolveScriptLocation(api: String, baseUrl: String): String {
        val trimmed = api.trim()
        if (trimmed.isBlank()) return ""
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("assets://") -> trimmed
            trimmed.startsWith("file://") -> trimmed
            File(trimmed).exists() -> trimmed
            baseUrl.isNotBlank() -> {
                if (baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) {
                    val looksLikeForeignLocalPath =
                        trimmed.startsWith("/") ||
                            (trimmed.length >= 3 && trimmed[0].isLetter() && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')) ||
                            trimmed.contains("solis_lx_")
                    if (looksLikeForeignLocalPath) {
                        baseUrl
                    } else {
                        runCatching { URL(URL(baseUrl), trimmed).toString() }.getOrDefault(trimmed)
                    }
                } else {
                    val baseFile = if (baseUrl.startsWith("file://")) File(baseUrl.removePrefix("file://")) else File(baseUrl)
                    val baseDir = if (baseFile.isDirectory) baseFile else baseFile.parentFile
                    runCatching { File(baseDir, trimmed).canonicalPath }.getOrDefault(trimmed)
                }
            }
            else -> trimmed
        }
    }

    private fun resolveRelativeModule(parentLocation: String, specifier: String): String? {
        val spec = specifier.trim()
        if (!spec.startsWith("./") && !spec.startsWith("../")) return null
        if (parentLocation.isBlank()) return null
        return when {
            parentLocation.startsWith("http://") || parentLocation.startsWith("https://") -> {
                runCatching { URL(URL(parentLocation), spec).toString() }.getOrNull()
            }
            parentLocation.startsWith("file://") -> {
                val parentDir = File(parentLocation.removePrefix("file://")).parentFile ?: return null
                runCatching { File(parentDir, spec).canonicalPath }.getOrNull()
            }
            parentLocation.startsWith("assets://") -> {
                val basePath = parentLocation.removePrefix("assets://").substringBeforeLast('/', "")
                val parts = (if (basePath.isEmpty()) emptyList() else basePath.split('/')).toMutableList()
                for (seg in spec.split('/')) {
                    when (seg) {
                        "", "." -> {}
                        ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                        else -> parts.add(seg)
                    }
                }
                "assets://" + parts.joinToString("/")
            }
            else -> {
                val parentDir = File(parentLocation).parentFile ?: return null
                runCatching { File(parentDir, spec).canonicalPath }.getOrNull()
            }
        }
    }

    private fun loadRawByLocation(location: String): String {
        val cacheKey = "raw::$location"
        scriptCache[cacheKey]?.let { return it }
        val code = when {
            location.startsWith("http://") || location.startsWith("https://") -> downloadText(location)
            location.startsWith("assets://") -> {
                val assetPath = location.removePrefix("assets://").trimStart('/')
                context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
            location.startsWith("file://") -> {
                val file = File(location.removePrefix("file://"))
                if (!file.exists()) throw IllegalArgumentException("Script file not found: $location")
                file.readText(Charsets.UTF_8)
            }
            File(location).exists() -> File(location).readText(Charsets.UTF_8)
            else -> throw IllegalArgumentException("Cannot resolve script: $location")
        }
        scriptCache[cacheKey] = code
        return code
    }

    private fun bundleEsmScript(entryScript: String, entryLocation: String): String {
        if (entryScript.isBlank()) return entryScript
        val hasRelativeImport = Regex("""\b(?:import|export)\b[\s\S]*?from\s*['"]\.\.?/""").containsMatchIn(entryScript) ||
            Regex("""(^|;|\n)\s*import\s*['"]\.\.?/""").containsMatchIn(entryScript)
        if (!hasRelativeImport || entryLocation.isBlank()) {
            return transformEsmToClassic(entryScript, emptyMap(), isDependency = false)
        }

        val bundleCacheKey = "bundle::$entryLocation::${entryScript.hashCode()}"
        scriptCache[bundleCacheKey]?.let { return it }

        val moduleIds = LinkedHashMap<String, Int>()
        val moduleBodies = ArrayList<Pair<Int, String>>()
        val visiting = HashSet<String>()

        val specExtractor = Regex("""(?:^|[;\n])\s*(?:import|export)\s+(?:[^;'"]*?\s+from\s+)?['"](\.\.?/[^'"]+)['"]""")

        fun collectDep(modLocation: String): Int {
            moduleIds[modLocation]?.let { return it }
            val id = moduleIds.size
            moduleIds[modLocation] = id
            if (!visiting.add(modLocation)) return id

            val depRaw = runCatching { loadRawByLocation(modLocation) }.getOrNull() ?: ""
            val childMap = HashMap<String, Int>()
            if (depRaw.isNotBlank()) {
                for (m in specExtractor.findAll(depRaw)) {
                    val relSpec = m.groupValues[1]
                    val childLoc = resolveRelativeModule(modLocation, relSpec) ?: continue
                    childMap[relSpec] = collectDep(childLoc)
                }
            }
            val transformed = transformEsmToClassic(depRaw, childMap, isDependency = true)
            moduleBodies.add(id to transformed)
            visiting.remove(modLocation)
            return id
        }

        val entryChildMap = HashMap<String, Int>()
        for (m in specExtractor.findAll(entryScript)) {
            val relSpec = m.groupValues[1]
            val childLoc = resolveRelativeModule(entryLocation, relSpec) ?: continue
            entryChildMap[relSpec] = collectDep(childLoc)
        }

        val entryTransformed = transformEsmToClassic(entryScript, entryChildMap, isDependency = false)
        val bundled = buildString {
            append("var __solisMods = {};\n")
            for ((id, body) in moduleBodies) {
                append("__solisMods[").append(id).append("] = (function(){\n")
                append("var __exports = {};\n")
                append(body).append("\n")
                append("return __exports;\n")
                append("})();\n")
            }
            append(entryTransformed)
        }
        scriptCache[bundleCacheKey] = bundled
        return bundled
    }

    private fun transformEsmToClassic(
        script: String,
        depMap: Map<String, Int> = emptyMap(),
        isDependency: Boolean = false
    ): String {
        if (script.isBlank()) return script
        var result = script

        val regexOptions = setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL)

        fun formatNamedImports(rawSpecifiers: String, modId: Int?): String {
            val specifiers = rawSpecifiers.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (specifiers.isEmpty()) return ""
            return specifiers.joinToString(" ") { spec ->
                val parts = spec.split(Regex("""\s+as\s+"""))
                val imported = parts[0].trim()
                val local = if (parts.size > 1) parts[1].trim() else imported
                if (modId != null) {
                    "var $local = (__solisMods[$modId] ? __solisMods[$modId][\"$imported\"] : undefined);"
                } else {
                    "var $local = (typeof window !== \"undefined\" ? window[\"$imported\"] : undefined);"
                }
            }
        }

        val importDefaultAndNamedRegex = Regex("""(^|;)\s*import\s+([A-Za-z_$][\w$]*)\s*,\s*\{([^}]*)\}\s*from\s*['"]([^'"]+)['"]\s*;?""", regexOptions)
        result = importDefaultAndNamedRegex.replace(result) { match ->
            val prefix = if (match.groupValues[1] == ";") "; " else ""
            val defaultName = match.groupValues[2]
            val spec = match.groupValues[4]
            val modId = depMap[spec]
            val defaultDecl = if (modId != null) {
                "var $defaultName = (__solisMods[$modId] ? (__solisMods[$modId].default !== undefined ? __solisMods[$modId].default : __solisMods[$modId]) : undefined);"
            } else {
                "var $defaultName = (typeof window !== \"undefined\" ? window[\"$defaultName\"] : undefined);"
            }
            val namedDecl = formatNamedImports(match.groupValues[3], modId)
            val combined = listOf(defaultDecl, namedDecl).filter { it.isNotBlank() }.joinToString(" ")
            "$prefix$combined"
        }

        val importDefaultAndNamespaceRegex = Regex("""(^|;)\s*import\s+([A-Za-z_$][\w$]*)\s*,\s*\*\s*as\s+([A-Za-z_$][\w$]*)\s+from\s*['"]([^'"]+)['"]\s*;?""", regexOptions)
        result = importDefaultAndNamespaceRegex.replace(result) { match ->
            val prefix = if (match.groupValues[1] == ";") "; " else ""
            val defaultName = match.groupValues[2]
            val nsName = match.groupValues[3]
            val spec = match.groupValues[4]
            val modId = depMap[spec]
            if (modId != null) {
                "${prefix}var $defaultName = (__solisMods[$modId] ? (__solisMods[$modId].default !== undefined ? __solisMods[$modId].default : __solisMods[$modId]) : undefined); var $nsName = (__solisMods[$modId] || {});"
            } else {
                "${prefix}var $defaultName = (typeof window !== \"undefined\" ? window[\"$defaultName\"] : undefined); var $nsName = (typeof window !== \"undefined\" ? (window[\"$nsName\"] || {}) : {});"
            }
        }

        val importNamespaceRegex = Regex("""(^|;)\s*import\s*\*\s*as\s+([A-Za-z_$][\w$]*)\s+from\s*['"]([^'"]+)['"]\s*;?""", regexOptions)
        result = importNamespaceRegex.replace(result) { match ->
            val prefix = if (match.groupValues[1] == ";") "; " else ""
            val name = match.groupValues[2]
            val spec = match.groupValues[3]
            val modId = depMap[spec]
            if (modId != null) {
                "${prefix}var $name = (__solisMods[$modId] || {});"
            } else {
                "${prefix}var $name = (typeof window !== \"undefined\" ? (window[\"$name\"] || {}) : {});"
            }
        }

        val importNamedRegex = Regex("""(^|;)\s*import\s*\{([^}]*)\}\s*from\s*['"]([^'"]+)['"]\s*;?""", regexOptions)
        result = importNamedRegex.replace(result) { match ->
            val prefix = if (match.groupValues[1] == ";") "; " else ""
            val spec = match.groupValues[3]
            val modId = depMap[spec]
            val namedDecl = formatNamedImports(match.groupValues[2], modId)
            if (namedDecl.isEmpty()) "${prefix}/* esm named import removed */" else "$prefix$namedDecl"
        }

        val importDefaultRegex = Regex("""(^|;)\s*import\s+([A-Za-z_$][\w$]*)\s+from\s*['"]([^'"]+)['"]\s*;?""", regexOptions)
        result = importDefaultRegex.replace(result) { match ->
            val prefix = if (match.groupValues[1] == ";") "; " else ""
            val name = match.groupValues[2]
            val spec = match.groupValues[3]
            val modId = depMap[spec]
            if (modId != null) {
                "${prefix}var $name = (__solisMods[$modId] ? (__solisMods[$modId].default !== undefined ? __solisMods[$modId].default : __solisMods[$modId]) : undefined);"
            } else {
                "${prefix}var $name = (typeof window !== \"undefined\" ? window[\"$name\"] : undefined);"
            }
        }

        val importSideEffectRegex = Regex("""(^|;)\s*import\s*['"][^'"]+['"]\s*;?""", regexOptions)
        result = importSideEffectRegex.replace(result) { match ->
            val prefix = if (match.groupValues[1] == ";") "; " else ""
            "${prefix}/* esm side-effect import removed */"
        }

        val importRemainingRegex = Regex("""(^|;)\s*import\b(?!\s*\(|\s*\.)[^;'"]*?\sfrom\s*['"][^'"]+['"]\s*;?""", regexOptions)
        result = importRemainingRegex.replace(result) { match ->
            val prefix = if (match.groupValues[1] == ";") "; " else ""
            val body = match.value.removePrefix(match.groupValues[1]).trim().replace("*/", "* /")
            "${prefix}/* $body */"
        }

        val depExportNames = LinkedHashSet<String>()

        if (isDependency) {
            val exportReExportRegex = Regex("""^[ \t]*export\s*\{([^}]*)\}\s*from\s*['"]([^'"]+)['"]\s*;?""", regexOptions)
            result = exportReExportRegex.replace(result) { match ->
                val modId = depMap[match.groupValues[2]]
                if (modId == null) {
                    "/* re-export skipped */"
                } else {
                    match.groupValues[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ") { spec ->
                        val parts = spec.split(Regex("""\s+as\s+"""))
                        val orig = parts[0].trim()
                        val alias = if (parts.size > 1) parts[1].trim() else orig
                        "__exports[\"$alias\"] = (__solisMods[$modId] ? __solisMods[$modId][\"$orig\"] : undefined);"
                    }
                }
            }

            val exportAllRegex = Regex("""^[ \t]*export\s*\*\s*from\s*['"]([^'"]+)['"]\s*;?""", regexOptions)
            result = exportAllRegex.replace(result) { match ->
                val modId = depMap[match.groupValues[1]]
                if (modId != null) "Object.assign(__exports, __solisMods[$modId] || {});" else "/* export * skipped */"
            }

            val exportDefaultRegex = Regex("""^[ \t]*export[ \t]+default[ \t]+""", RegexOption.MULTILINE)
            result = exportDefaultRegex.replace(result, "__exports.default = ")

            val exportAsyncFnRegex = Regex("""^[ \t]*export[ \t]+async[ \t]+function[ \t]+([A-Za-z_$][\w$]*)""", RegexOption.MULTILINE)
            result = exportAsyncFnRegex.replace(result) { match ->
                depExportNames.add(match.groupValues[1])
                "async function ${match.groupValues[1]}"
            }

            val exportFnRegex = Regex("""^[ \t]*export[ \t]+function[ \t]+([A-Za-z_$][\w$]*)""", RegexOption.MULTILINE)
            result = exportFnRegex.replace(result) { match ->
                depExportNames.add(match.groupValues[1])
                "function ${match.groupValues[1]}"
            }

            val exportClassRegex = Regex("""^[ \t]*export[ \t]+class[ \t]+([A-Za-z_$][\w$]*)""", RegexOption.MULTILINE)
            result = exportClassRegex.replace(result) { match ->
                depExportNames.add(match.groupValues[1])
                "class ${match.groupValues[1]}"
            }

            val exportVarRegex = Regex("""^[ \t]*export[ \t]+(?:const|let|var)[ \t]+([A-Za-z_$][\w$]*)""", RegexOption.MULTILINE)
            result = exportVarRegex.replace(result) { match ->
                depExportNames.add(match.groupValues[1])
                "var ${match.groupValues[1]}"
            }

            val exportListRegex = Regex("""^[ \t]*export[ \t]*\{([^}]*)\}[ \t]*;?""", regexOptions)
            result = exportListRegex.replace(result) { match ->
                match.groupValues[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ") { spec ->
                    val parts = spec.split(Regex("""\s+as\s+"""))
                    val local = parts[0].trim()
                    val exported = if (parts.size > 1) parts[1].trim() else local
                    "__exports[\"$exported\"] = $local;"
                }
            }

            if (depExportNames.isNotEmpty()) {
                result += "\n" + depExportNames.joinToString("\n") { n ->
                    "if (typeof $n !== \"undefined\") __exports[\"$n\"] = $n;"
                } + "\n"
            }
            return result
        }

        val exportDefaultRegex = Regex("""^[ \t]*export[ \t]+default[ \t]+""", RegexOption.MULTILINE)
        result = exportDefaultRegex.replace(result, "var __solisDefaultExport = ")

        val exportAsyncFnRegex = Regex("""^[ \t]*export[ \t]+async[ \t]+function[ \t]+""", RegexOption.MULTILINE)
        result = exportAsyncFnRegex.replace(result, "async function ")

        val exportFnRegex = Regex("""^[ \t]*export[ \t]+function[ \t]+""", RegexOption.MULTILINE)
        result = exportFnRegex.replace(result, "function ")

        val exportClassRegex = Regex("""^[ \t]*export[ \t]+class[ \t]+""", RegexOption.MULTILINE)
        result = exportClassRegex.replace(result, "class ")

        val exportVarRegex = Regex("""^[ \t]*export[ \t]+(?:const|let|var)[ \t]+""", RegexOption.MULTILINE)
        result = exportVarRegex.replace(result, "var ")

        val exportListRegex = Regex("""^[ \t]*export[ \t]*\{[^}]*\}[ \t]*;?""", RegexOption.MULTILINE)
        result = exportListRegex.replace(result) { match ->
            match.value.lines().joinToString("\n") { "// $it" }
        }

        val hasDefaultExport = Regex("""\b__solisDefaultExport\b""").containsMatchIn(result)
        val hasJsEvalReturn = Regex("""\bfunction[ \t]+__jsEvalReturn\b""").containsMatchIn(result) ||
            Regex("""\b(?:var|let|const)[ \t]+__jsEvalReturn\b""").containsMatchIn(result)
        if (hasDefaultExport && !hasJsEvalReturn) {
            result += "\nfunction __jsEvalReturn(){ return __solisDefaultExport; }\n"
        }

        return result
    }

    private fun loadScript(siteId: String, api: String, baseUrl: String): String {
        if (api.isBlank()) {
            throw IllegalArgumentException("Missing api script path or URL")
        }
        val cacheKey = "$siteId::$api"
        scriptCache[cacheKey]?.let { return it }

        val resolvedLocation = resolveScriptLocation(api, baseUrl)
        val code = loadRawByLocation(resolvedLocation)

        scriptCache[cacheKey] = code
        return code
    }

    private fun buildGithubMirrorCandidates(url: String): List<String> {
        val list = mutableListOf(url)
        if (url.startsWith("https://raw.githubusercontent.com/")) {
            val rest = url.removePrefix("https://raw.githubusercontent.com/")
            list.add("https://ghfast.top/$url")
            list.add("https://gh-proxy.com/$url")
            list.add("https://raw.gitmirror.com/$rest")
            val parts = rest.split("/", limit = 4)
            if (parts.size == 4) {
                list.add("https://cdn.jsdelivr.net/gh/${parts[0]}/${parts[1]}@${parts[2]}/${parts[3]}")
            }
        } else if (url.startsWith("https://github.com/")) {
            list.add("https://ghfast.top/$url")
            list.add("https://gh-proxy.com/$url")
        }
        return list
    }

    private fun downloadText(url: String): String {
        val candidates = buildGithubMirrorCandidates(url)
        var lastError: Throwable? = null
        for (candidate in candidates) {
            try {
                val request = Request.Builder().url(candidate).get().build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastError = IllegalStateException("Failed to fetch script ($candidate): HTTP ${response.code}")
                    } else {
                        val body = response.body?.string()
                        if (!body.isNullOrBlank()) {
                            return body
                        }
                        lastError = IllegalStateException("Empty script response from $candidate")
                    }
                }
            } catch (e: Throwable) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Failed to fetch script ($url)")
    }

    private fun errorJson(message: String): String {
        return JSONObject()
            .put("ok", false)
            .put("error", message)
            .toString()
    }

    inner class JsHostInterface {

        @JavascriptInterface
        fun req(url: String, optionsJson: String): String {
            return try {
                val opts = if (optionsJson.isBlank() || optionsJson == "undefined" || optionsJson == "null") {
                    JSONObject()
                } else {
                    JSONObject(optionsJson)
                }

                val method = opts.optString("method", "GET").uppercase()
                val headersObj = opts.optJSONObject("headers")
                val builder = Request.Builder().url(url)

                if (headersObj != null) {
                    val keys = headersObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        builder.header(k, headersObj.optString(k, ""))
                    }
                }

                if (method == "POST" || method == "PUT") {
                    val postType = opts.optString("postType", "")
                    val rawData = opts.opt("data") ?: opts.opt("body")
                    val requestBody = when {
                        postType.equals("form", ignoreCase = true) && rawData is JSONObject -> {
                            val formBuilder = FormBody.Builder()
                            val dKeys = rawData.keys()
                            while (dKeys.hasNext()) {
                                val k = dKeys.next()
                                formBuilder.add(k, rawData.optString(k, ""))
                            }
                            formBuilder.build()
                        }
                        rawData is JSONObject || rawData is JSONArray -> {
                            rawData.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
                        }
                        rawData != null && rawData != JSONObject.NULL -> {
                            val contentType = headersObj?.optString("Content-Type")
                                ?: headersObj?.optString("content-type")
                                ?: if (postType.equals("form", ignoreCase = true)) {
                                    "application/x-www-form-urlencoded; charset=utf-8"
                                } else {
                                    "text/plain; charset=utf-8"
                                }
                            rawData.toString().toRequestBody(contentType.toMediaTypeOrNull())
                        }
                        else -> ByteArray(0).toRequestBody(null)
                    }
                    if (method == "PUT") builder.put(requestBody) else builder.post(requestBody)
                } else {
                    builder.get()
                }

                httpClient.newCall(builder.build()).execute().use { response ->
                    val respHeaders = JSONObject()
                    for (name in response.headers.names()) {
                        val values = response.headers.values(name)
                        respHeaders.put(name, if (values.size == 1) values[0] else JSONArray(values))
                    }
                    val bufferMode = opts.optInt("buffer", 0)
                    val content = if (bufferMode == 2) {
                        val rawBytes = response.body?.bytes() ?: ByteArray(0)
                        Base64.encodeToString(rawBytes, Base64.NO_WRAP)
                    } else {
                        response.body?.string() ?: ""
                    }
                    JSONObject()
                        .put("code", response.code)
                        .put("content", content)
                        .put("headers", respHeaders)
                        .toString()
                }
            } catch (e: Exception) {
                JSONObject()
                    .put("code", 0)
                    .put("content", "")
                    .put("headers", JSONObject())
                    .put("error", e.message ?: "Request failed")
                    .toString()
            }
        }

        @JavascriptInterface
        fun localGet(key: String): String {
            return prefs.getString(key, "") ?: ""
        }

        @JavascriptInterface
        fun localSet(key: String, value: String) {
            prefs.edit().putString(key, value).apply()
        }

        @JavascriptInterface
        fun reqAsync(reqId: String, url: String, optionsJson: String) {
            asyncHttpExecutor.execute {
                val respJson = req(url, optionsJson)
                mainHandler.post {
                    webView?.evaluateJavascript(
                        "window.__solisHttpResolve && window.__solisHttpResolve(${JSONObject.quote(reqId)}, ${JSONObject.quote(respJson)});",
                        null
                    )
                }
            }
        }

        @JavascriptInterface
        fun randomBytesBase64(size: Int): String {
            val bytes = ByteArray(size.coerceIn(1, 1024))
            SecureRandom().nextBytes(bytes)
            return Base64.encodeToString(bytes, Base64.NO_WRAP)
        }

        @JavascriptInterface
        fun aesEncryptBase64(dataB64: String, mode: String, keyB64: String, ivB64: String): String {
            return try {
                val data = Base64.decode(dataB64, Base64.DEFAULT)
                val keyBytes = Base64.decode(keyB64, Base64.DEFAULT)
                val m = mode.lowercase()
                val transform = when {
                    m.contains("cbc") -> "AES/CBC/PKCS5Padding"
                    m.contains("ctr") -> "AES/CTR/NoPadding"
                    else -> "AES/ECB/PKCS5Padding"
                }
                val cipher = Cipher.getInstance(transform)
                val keySpec = SecretKeySpec(keyBytes, "AES")
                if (m.contains("cbc") || m.contains("ctr")) {
                    val ivBytes = if (ivB64.isNotBlank()) Base64.decode(ivB64, Base64.DEFAULT) else ByteArray(16)
                    cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(ivBytes))
                } else {
                    cipher.init(Cipher.ENCRYPT_MODE, keySpec)
                }
                Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP)
            } catch (_: Exception) {
                dataB64
            }
        }

        @JavascriptInterface
        fun md5(text: String): String {
            val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        @JavascriptInterface
        fun resolveCall(callId: String, resultJson: String) {
            pendingCalls.remove(callId)?.complete(resultJson)
        }
    }

    companion object {
        private const val BOOTSTRAP_HTML = """<!DOCTYPE html>
<html>
<head><meta charset="utf-8"></head>
<body>
<script>
(function() {
  window.__solisSpiders = window.__solisSpiders || {};

  window.req = function(url, options) {
    try {
      var optStr = options ? JSON.stringify(options) : "{}";
      var raw = SolisJsHost.req(String(url), optStr);
      return JSON.parse(raw);
    } catch (e) {
      return { code: 0, content: "", headers: {}, error: String(e) };
    }
  };

  window.local = {
    get: function(siteKey, key) {
      var fullKey = arguments.length >= 2 ? (String(siteKey) + ":" + String(key)) : String(siteKey);
      return SolisJsHost.localGet(fullKey);
    },
    set: function(siteKey, key, value) {
      if (arguments.length >= 3) {
        SolisJsHost.localSet(String(siteKey) + ":" + String(key), value == null ? "" : String(value));
      } else {
        SolisJsHost.localSet(String(siteKey), key == null ? "" : String(key));
      }
    }
  };

  window.md5X = function(text) {
    return SolisJsHost.md5(text == null ? "" : String(text));
  };

  function safeParse(val) {
    if (typeof val === "string") {
      try { return JSON.parse(val); } catch (_) { return val; }
    }
    return val;
  }

  function buildDrPyAdapter(rule) {
    return {
      init: async function() {},
      home: async function() {
        var classes = [];
        if (typeof rule.class_name === "string" && typeof rule.class_url === "string") {
          var names = rule.class_name.split("&");
          var urls = rule.class_url.split("&");
          for (var i = 0; i < names.length; i++) {
            classes.push({ type_name: names[i], type_id: urls[i] || names[i] });
          }
        } else if (Array.isArray(rule.classes)) {
          classes = rule.classes;
        }
        return { class: classes, filters: rule.filter || {} };
      },
      homeVod: async function() {
        if (typeof rule.推荐 === "function") return await rule.推荐();
        return { list: [] };
      },
      category: async function(tid, pg, filter, extend) {
        if (typeof rule.一级 === "function") return await rule.一级(tid, pg, filter, extend);
        return { list: [], page: Number(pg) || 1 };
      },
      detail: async function(id) {
        if (typeof rule.二级 === "function") return await rule.二级(id);
        return { list: [] };
      },
      search: async function(wd, quick, pg) {
        if (typeof rule.搜索 === "function") return await rule.搜索(wd, quick, pg);
        return { list: [] };
      },
      play: async function(flag, id, vipFlags) {
        if (typeof rule.lazy === "function") return await rule.lazy(flag, id, vipFlags);
        return { parse: 0, url: id };
      }
    };
  }

  async function loadSpider(siteKey, scriptCode, ext) {
    if (window.__solisSpiders[siteKey]) {
      return window.__solisSpiders[siteKey];
    }

    if (typeof window.__solisTryLoadLxSpider === "function") {
      var lxSpider = await window.__solisTryLoadLxSpider(scriptCode);
      if (lxSpider) {
        window.__solisSpiders[siteKey] = lxSpider;
        return lxSpider;
      }
    }

    var spider = null;
    var hasExport = /(?:^|\n)\s*export\s+/m.test(scriptCode);

    if (hasExport) {
      var blob = new Blob([scriptCode], { type: "text/javascript" });
      var blobUrl = URL.createObjectURL(blob);
      try {
        var mod = await import(blobUrl);
        if (typeof mod.__jsEvalReturn === "function") {
          spider = mod.__jsEvalReturn();
        } else if (mod.default) {
          spider = typeof mod.default === "function" ? mod.default() : mod.default;
        } else {
          spider = mod;
        }
      } finally {
        URL.revokeObjectURL(blobUrl);
      }
    } else {
      var fn = new Function(
        scriptCode + "\n; return (typeof __jsEvalReturn === 'function') ? __jsEvalReturn() : (typeof rule !== 'undefined' ? { __isDrPy: true, rule: rule } : null);"
      );
      var res = fn();
      if (res && res.__isDrPy) {
        spider = buildDrPyAdapter(res.rule);
      } else {
        spider = res;
      }
    }

    if (typeof spider === "function") {
      try { spider = new spider(); } catch (_) { spider = spider(); }
    }
    if (!spider) {
      throw new Error("Unable to resolve CatVodOpen or DrPy spider from script");
    }
    if (typeof spider.init === "function") {
      await spider.init(ext || "");
    }
    window.__solisSpiders[siteKey] = spider;
    return spider;
  }

  window.__solisInvoke = async function(callId, siteKey, scriptCode, ext, action, paramsJson) {
    try {
      var params = paramsJson ? JSON.parse(paramsJson) : {};
      var spider = await loadSpider(siteKey, scriptCode, ext);
      var result;

      if (action === "home") {
        var homeFn = typeof spider.home === "function" ? spider.home.bind(spider) : (typeof spider.homeContent === "function" ? spider.homeContent.bind(spider) : null);
        var homeRes = homeFn ? safeParse(await homeFn(params.filter)) : {};
        if (!homeRes || typeof homeRes !== "object") homeRes = {};
        var homeVodFn = typeof spider.homeVod === "function" ? spider.homeVod.bind(spider) : (typeof spider.homeVideoContent === "function" ? spider.homeVideoContent.bind(spider) : null);
        if (homeVodFn) {
          var vodRes = safeParse(await homeVodFn());
          if (vodRes && Array.isArray(vodRes.list)) {
            homeRes.list = vodRes.list;
          }
        }
        result = homeRes;
      } else if (action === "category") {
        var catFn = typeof spider.category === "function" ? spider.category.bind(spider) : (typeof spider.categoryContent === "function" ? spider.categoryContent.bind(spider) : null);
        result = catFn ? safeParse(await catFn(params.tid || "", params.pg || 1, params.filter, params.extend || {})) : {};
      } else if (action === "detail") {
        var detFn = typeof spider.detail === "function" ? spider.detail.bind(spider) : (typeof spider.detailContent === "function" ? spider.detailContent.bind(spider) : null);
        result = detFn ? safeParse(await detFn(params.id || "")) : {};
      } else if (action === "search") {
        var kw = params.wd || params.keyword || "";
        var searchFn = typeof spider.search === "function" ? spider.search.bind(spider) : (typeof spider.searchContent === "function" ? spider.searchContent.bind(spider) : null);
        result = searchFn ? safeParse(await searchFn(kw, params.quick || false, params.pg || 1)) : {};
      } else if (action === "play") {
        var playFn = typeof spider.play === "function" ? spider.play.bind(spider) : (typeof spider.playerContent === "function" ? spider.playerContent.bind(spider) : null);
        result = playFn ? safeParse(await playFn(params.flag || "", params.id || "", params.vipFlags || [])) : {};
      } else {
        throw new Error("Unsupported action: " + action);
      }

      SolisJsHost.resolveCall(callId, JSON.stringify({ ok: true, data: result }));
    } catch (err) {
      SolisJsHost.resolveCall(callId, JSON.stringify({ ok: false, error: (err && err.message) ? err.message : String(err) }));
    }
  };
})();
</script>
</body>
</html>"""
    }
}
