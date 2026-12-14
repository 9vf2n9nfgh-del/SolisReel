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
            val rawJs = if (inlineCode.isNotBlank()) {
                inlineCode
            } else {
                loadScript(siteId, api, baseUrl)
            }
            val scriptCode = if (isLxMusicScript(rawJs)) rawJs else transformEsmToClassic(rawJs)
        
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

    private fun transformEsmToClassic(script: String): String {
    if (script.isBlank()) return script
    var result = script

val regexOptions = setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL)
fun formatNamedImports(rawSpecifiers: String): String {
val specifiers = rawSpecifiers.split(",").map { it.trim() }.filter { it.isNotEmpty() }
if (specifiers.isEmpty()) return ""
return specifiers.joinToString(" ") { spec ->
val parts = spec.split(Regex("""\s+as\s+"""))
val imported = parts[0].trim()
val local = if (parts.size > 1) parts[1].trim() else imported
"var $local = (typeof window !== \"undefined\" ? window[\"$imported\"] : undefined);"
} 
}
val importDefaultAndNamedRegex = Regex("""(^|;)\s*import\s+([A-Za-z_$][\w$]*)\s*,\s*\{([^}]*)\}\s*from\s*['"][^'"]+['"]\s*;?""", regexOptions)
result = importDefaultAndNamedRegex.replace(result) { match ->
val prefix = if (match.groupValues[1] == ";") "; " else ""
val defaultName = match.groupValues[2]
val defaultDecl = "var $defaultName = (typeof window !== \"undefined\" ? window[\"$defaultName\"] : undefined);"
val namedDecl = formatNamedImports(match.groupValues[3])
val combined = listOf(defaultDecl, namedDecl).filter { it.isNotBlank() }.joinToString(" ")
"$prefix$combined"
}

val importDefaultAndNamespaceRegex = Regex("""(^|;)\s*import\s+([A-Za-z_$][\w$]*)\s*,\s*\*\s*as\s+([A-Za-z_$][\w$]*)\s+from\s*['"][^'"]+['"]\s*;?""", regexOptions)
result = importDefaultAndNamespaceRegex.replace(result) { match ->
val prefix = if (match.groupValues[1] == ";") "; " else ""
val defaultName = match.groupValues[2]
val nsName = match.groupValues[3]
"${prefix}var $defaultName = (typeof window !== \"undefined\" ? window[\"$defaultName\"] : undefined); var $nsName = (typeof window !== \"undefined\" ? (window[\"$nsName\"] || window) : {});"
}

val importNamespaceRegex = Regex("""(^|;)\s*import\s*\*\s*as\s+([A-Za-z_$][\w$]*)\s+from\s*['"][^'"]+['"]\s*;?""", regexOptions)
result = importNamespaceRegex.replace(result) { match ->
val prefix = if (match.groupValues[1] == ";") "; " else ""
val name = match.groupValues[2]
"${prefix}var $name = (typeof window !== \"undefined\" ? (window[\"$name\"] || window) : {});"
}

val importNamedRegex = Regex("""(^|;)\s*import\s*\{([^}]*)\}\s*from\s*['"][^'"]+['"]\s*;?""", regexOptions)
result = importNamedRegex.replace(result) { match ->
val prefix = if (match.groupValues[1] == ";") "; " else ""
val namedDecl = formatNamedImports(match.groupValues[2])
if (namedDecl.isEmpty()) "${prefix}/* esm named import removed */" else "$prefix$namedDecl"
}

val importDefaultRegex = Regex("""(^|;)\s*import\s+([A-Za-z_$][\w$]*)\s+from\s*['"][^'"]+['"]\s*;?""", regexOptions)
result = importDefaultRegex.replace(result) { match ->
val prefix = if (match.groupValues[1] == ";") "; " else ""
val name = match.groupValues[2]
"${prefix}var $name = (typeof window !== \"undefined\" ? window[\"$name\"] : undefined);"
}

val importSideEffectRegex = Regex("""(^|;)\s*import\s*['"][^'"]+['"]\s*;?""", regexOptions)
result = importSideEffectRegex.replace(result) { match ->
val prefix = if (match.groupValues[1] == ";") "; " else ""
"${prefix}/* esm side-effect import removed */"
}

val importRemainingRegex = Regex("""(^|;)\s*import\b(?!\s*\(|\s*\.)[\s\S]*?\sfrom\s*['"][^'"]+['"]\s*;?""", regexOptions)
result = importRemainingRegex.replace(result) { match ->
val prefix = if (match.groupValues[1] == ";") "; " else ""
val body = match.value.removePrefix(match.groupValues[1]).trim().replace("*/", "* /")
"${prefix}/* $body */"
}


    

    val exportDefaultRegex = Regex("""^[ \t]*export[ \t]+default[ \t]+""", RegexOption.MULTILINE)
    result = exportDefaultRegex.replace(result, "var __solisDefaultExport = ")

    val exportAsyncFnRegex = Regex("""^[ \t]*export[ \t]+async[ \t]+function[ \t]+""", RegexOption.MULTILINE)
    result = exportAsyncFnRegex.replace(result, "async function ")

    val exportFnRegex = Regex("""^[ \t]*export[ \t]+function[ \t]+""", RegexOption.MULTILINE)
    result = exportFnRegex.replace(result, "function ")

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

        val code = when {
            api.startsWith("http://") || api.startsWith("https://") -> downloadText(api)
            api.startsWith("assets://") -> {
                val assetPath = api.removePrefix("assets://").trimStart('/')
                context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
            api.startsWith("file://") -> {
                val file = File(api.removePrefix("file://"))
                if (!file.exists()) throw IllegalArgumentException("Script file not found: $api")
                file.readText(Charsets.UTF_8)
            }
            File(api).exists() -> File(api).readText(Charsets.UTF_8)
            baseUrl.isNotBlank() -> {
                val resolvedUrl = URL(URL(baseUrl), api).toString()
                downloadText(resolvedUrl)
            }
            else -> throw IllegalArgumentException("Cannot resolve script: $api")
        }

        scriptCache[cacheKey] = code
        return code
    }

    private fun downloadText(url: String): String {
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Failed to fetch script ($url): HTTP ${response.code}")
            }
            return response.body?.string()
                ?: throw IllegalStateException("Empty script response from $url")
        }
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
                    val content = response.body?.string() ?: ""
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
        var homeRes = typeof spider.home === "function" ? safeParse(await spider.home(params.filter)) : {};
        if (!homeRes || typeof homeRes !== "object") homeRes = {};
        if (typeof spider.homeVod === "function") {
          var vodRes = safeParse(await spider.homeVod());
          if (vodRes && Array.isArray(vodRes.list)) {
            homeRes.list = vodRes.list;
          }
        }
        result = homeRes;
      } else if (action === "category") {
        result = safeParse(await spider.category(params.tid || "", params.pg || 1, params.filter, params.extend || {}));
      } else if (action === "detail") {
        result = safeParse(await spider.detail(params.id || ""));
      } else if (action === "search") {
        var kw = params.wd || params.keyword || ""; result = typeof spider.search === "function" ? safeParse(await spider.search(kw, params.quick || false, params.pg || 1)) : (typeof spider.searchContent === "function" ? safeParse(await spider.searchContent(kw, params.quick || false, params.pg || 1)) : {});
      } else if (action === "play") {
        result = safeParse(await spider.play(params.flag || "", params.id || "", params.vipFlags || []));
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
