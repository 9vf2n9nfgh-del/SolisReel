package com.solisreel.android.tv

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * TV 局域网扫码推源服务：
 * 在电视上打开二维码弹窗后，同一局域网下的手机浏览器扫码即可粘贴 TVBox/猫源/直播订阅链接推送到电视。
 */
class TvLanPushServer(
    private val onPushSubscription: (name: String, url: String) -> Pair<Boolean, String>
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun start(): String {
        if (running.get() && serverSocket != null) {
            return buildUrl(serverSocket!!.localPort)
        }
        val socket = try {
            ServerSocket(19988)
        } catch (_: Exception) {
            ServerSocket(0)
        }
        serverSocket = socket
        running.set(true)
        pool.execute {
            while (running.get() && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    pool.execute { handleClient(client) }
                } catch (_: Throwable) {
                    if (!running.get()) break
                }
            }
        }
        return buildUrl(socket.localPort)
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        pool.shutdownNow()
    }

    private fun buildUrl(port: Int): String {
        val ip = detectLanIpv4() ?: "127.0.0.1"
        return "http://$ip:$port/"
    }

    private fun detectLanIpv4(): String? {
        return runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
            var fallback: String? = null
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                        if (fallback == null) fallback = ip
                    }
                }
            }
            fallback
        }.getOrNull()
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            runCatching {
                val input = BufferedInputStream(client.getInputStream())
                val reqLine = readLine(input) ?: return
                val parts = reqLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore("?")
                var contentLength = 0
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0 && line.substring(0, idx).trim().equals("content-length", true)) {
                        contentLength = line.substring(idx + 1).trim().toIntOrNull() ?: 0
                    }
                }
                val out = client.getOutputStream()
                if (method == "POST" && path == "/api/push") {
                    val bodyBytes = ByteArray(contentLength.coerceIn(0, 256 * 1024))
                    var off = 0
                    while (off < bodyBytes.size) {
                        val n = input.read(bodyBytes, off, bodyBytes.size - off)
                        if (n <= 0) break
                        off += n
                    }
                    val body = String(bodyBytes, 0, off, StandardCharsets.UTF_8)
                    val obj = runCatching { JSONObject(body) }.getOrNull() ?: JSONObject()
                    val name = obj.optString("name", "").trim()
                    val url = obj.optString("url", "").trim()
                    val (ok, msg) = if (url.isBlank()) {
                        false to "订阅地址不能为空"
                    } else {
                        onPushSubscription(name, url)
                    }
                    val respJson = JSONObject().put("ok", ok).put("message", msg).toString()
                    writeHttp(out, 200, "application/json; charset=utf-8", respJson)
                } else {
                    writeHttp(out, 200, "text/html; charset=utf-8", PUSH_PAGE_HTML)
                }
            }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun writeHttp(out: java.io.OutputStream, code: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 $code OK\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    companion object {
        fun generateQrBitmap(content: String, sizePx: Int = 360): Bitmap? {
            return runCatching {
                val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
                val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                for (x in 0 until sizePx) {
                    for (y in 0 until sizePx) {
                        bmp.setPixel(x, y, if (bitMatrix[x, y]) Color.BLACK else Color.WHITE)
                    }
                }
                bmp
            }.getOrNull()
        }

        private const val PUSH_PAGE_HTML = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>SolisReel 曜影 TV · 扫码推送订阅</title>
<style>
  body { margin:0; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; background:#09131a; color:#eef6fb; padding:22px; }
  .card { max-width:480px; margin:20px auto; background:#10202b; border:1px solid rgba(255,255,255,0.12); border-radius:16px; padding:22px; box-shadow:0 16px 40px rgba(0,0,0,0.4); }
  h2 { margin:0 0 6px; font-size:20px; color:#6ee7b7; }
  p { margin:0 0 16px; font-size:13px; color:#9eb7c7; line-height:1.5; }
  label { display:block; font-size:13px; margin:12px 0 6px; color:#cfe3ef; }
  input, textarea { width:100%; box-sizing:border-box; padding:11px 12px; border-radius:10px; border:1px solid rgba(255,255,255,0.16); background:#09151d; color:#fff; font-size:14px; }
  textarea { min-height:84px; resize:vertical; }
  button { margin-top:16px; width:100%; padding:12px; border:none; border-radius:10px; background:#10b981; color:#042016; font-size:15px; font-weight:700; cursor:pointer; }
  button:disabled { opacity:0.6; }
  #msg { margin-top:14px; font-size:13px; line-height:1.5; }
</style>
</head>
<body>
  <div class="card">
    <h2>SolisReel 曜影 TV · 推送订阅</h2>
    <p>粘贴 TVBox 单仓 / 多仓、猫源或直播源地址，点击推送后电视端将自动导入。</p>
    <label>订阅名称（可选）</label>
    <input id="name" placeholder="例如：王二小 / 饭太硬 / 猫源" />
    <label>订阅地址（必填）</label>
    <textarea id="url" placeholder="https://..."></textarea>
    <button id="btn" onclick="pushSub()">推送到电视</button>
    <div id="msg"></div>
  </div>
<script>
async function pushSub() {
  var btn = document.getElementById('btn');
  var msg = document.getElementById('msg');
  var name = document.getElementById('name').value.trim();
  var url = document.getElementById('url').value.trim();
  if (!url) { msg.style.color='#f87171'; msg.textContent='请先粘贴订阅地址'; return; }
  btn.disabled = true; btn.textContent = '推送中，电视正在解析导入...';
  msg.style.color = '#9eb7c7'; msg.textContent = '';
  try {
    var r = await fetch('/api/push', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({ name: name, url: url }) });
    var j = await r.json();
    msg.style.color = j.ok ? '#34d399' : '#f87171';
    msg.textContent = j.message || (j.ok ? '推送成功！' : '推送失败');
  } catch (e) {
    msg.style.color = '#f87171'; msg.textContent = '连接电视失败：' + e;
  } finally {
    btn.disabled = false; btn.textContent = '推送到电视';
  }
}
</script>
</body>
</html>"""
    }
}

@Composable
fun TvQrPushDialog(
    onPushSubscription: (name: String, url: String) -> Pair<Boolean, String>,
    onDismiss: () -> Unit
) {
    var pushUrl by remember { mutableStateOf("正在启动局域网推源服务...") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var lastStatus by remember { mutableStateOf("请用手机扫描下方二维码，免遥控器输入订阅地址") }

    DisposableEffect(Unit) {
        val server = TvLanPushServer { name, url ->
            val res = onPushSubscription(name, url)
            lastStatus = if (res.first) "已接收推送：${res.second}" else "导入失败：${res.second}"
            res
        }
        val startedUrl = runCatching { server.start() }.getOrElse { "启动失败：${it.message}" }
        pushUrl = startedUrl
        if (startedUrl.startsWith("http")) {
            qrBitmap = TvLanPushServer.generateQrBitmap(startedUrl, 340)
        }
        onDispose {
            server.stop()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手机扫码推送订阅到电视", fontWeight = FontWeight.Bold) },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.size(164.dp).padding(6.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        val bmp = qrBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "扫码推源二维码",
                                modifier = Modifier.size(152.dp).clip(RoundedCornerShape(8.dp))
                            )
                        } else {
                            Text("生成中...", color = androidx.compose.ui.graphics.Color.DarkGray, fontSize = 12.sp)
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "1. 确保手机与电视处于同一 Wi-Fi / 局域网",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "2. 手机微信或浏览器扫描二维码，或在浏览器输入：",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        Text(
                            text = pushUrl,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = lastStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成关闭")
            }
        }
    )
}
