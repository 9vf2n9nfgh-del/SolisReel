package com.solisreel.android.spider

import android.content.Context
import com.solisreel.android.core.SolisNative
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL

class AndroidCatPawBridge(private val context: Context) {
    companion object {
        @Volatile
        var activeBaseUrl: String? = null
    }
    
    fun start(): String? {
        return try {
            activeBaseUrl?.let { existing ->
                if (probeHealth("$existing/health")) return existing
            }
            val baseDir = File(context.filesDir, "catpaw")
            val dataDir = File(baseDir, "data")
            if (!dataDir.exists()) dataDir.mkdirs()

            val scriptFile = File(baseDir, "catpaw-android-bridge.js")
            context.assets.open("catpaw-android-bridge.js").use { input ->
                scriptFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            val mkzFile = File(baseDir, "mkz-runtime.js")
            context.assets.open("mkz-runtime.js").use { input ->
                mkzFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            val port = allocateLocalPort()
            val started = SolisNative.nativeStartNodeBridge(
                scriptFile.absolutePath,
                port,
                dataDir.absolutePath
            )
            if (!started) return null

            val baseUrl = "http://127.0.0.1:$port"
            val healthUrl = "$baseUrl/health"
            repeat(50) {
                if (probeHealth(healthUrl)) {
                    activeBaseUrl = baseUrl
                    return baseUrl
                }
                Thread.sleep(200)
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun allocateLocalPort(): Int {
        return try {
            ServerSocket(0).use { socket -> socket.localPort }
        } catch (_: Throwable) {
            19803
        }
    }

    private fun probeHealth(url: String): Boolean {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 800
                readTimeout = 800
                requestMethod = "GET"
            }
            try {
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
            false
        }
    }
}
