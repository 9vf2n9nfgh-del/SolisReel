package com.solisreel.android.tv

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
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
 * TV 局域网扫码推源与备份恢复服务：
 * 在电视上打开二维码弹窗后，同一局域网下的手机浏览器扫码即可：
 * 1) 粘贴 TVBox / 猫源 / 直播订阅链接推送到电视；
 * 2) 选择或粘贴四端通用 .json 备份文件一键推送到电视恢复。
 */
class TvLanPushServer(
    private val onPushSubscription: (name: String, url: String) -> Pair<Boolean, String>,
    private val onPushBackup: ((rawJson: String) -> Pair<Boolean, String>)? = null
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

    private fun readBody(input: BufferedInputStream, contentLength: Int, maxBytes: Int): String {
        val target = contentLength.coerceIn(0, maxBytes)
        val bodyBytes = ByteArray(target)
        var off = 0
        while (off < bodyBytes.size) {
            val n = input.read(bodyBytes, off, bodyBytes.size - off)
            if (n <= 0) break
            off += n
        }
        return String(bodyBytes, 0, off, StandardCharsets.UTF_8)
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
                    val body = readBody(input, contentLength, 512 * 1024)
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
                } else if (method == "POST" && path == "/api/push_backup") {
                    val body = readBody(input, contentLength, 10 * 1024 * 1024)
                    val trimmed = body.trim()
                    val rawJson = runCatching {
                        val obj = JSONObject(trimmed)
                        if (obj.has("raw_json") && obj.optString("raw_json").isNotBlank()) {
                            obj.optString("raw_json")
                        } else {
                            trimmed
                        }
                    }.getOrElse { trimmed }
                    val (ok, msg) = when {
                        rawJson.isBlank() -> false to "备份 JSON 内容不能为空"
                        onPushBackup == null -> false to "当前版本未启用扫码恢复备份"
                        else -> onPushBackup.invoke(rawJson)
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
<title>SolisReel 曜影 TV · 扫码推送订阅与备份</title>
<style>
  body { margin:0; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; background:#09131a; color:#eef6fb; padding:18px; }
  .card { max-width:500px; margin:16px auto; background:#10202b; border:1px solid rgba(255,255,255,0.12); border-radius:16px; padding:22px; box-shadow:0 16px 40px rgba(0,0,0,0.4); }
  h2 { margin:0 0 6px; font-size:20px; color:#6ee7b7; }
  p { margin:0 0 14px; font-size:13px; color:#9eb7c7; line-height:1.5; }
  .tabs { display:flex; gap:8px; margin-bottom:16px; }
  .tab { flex:1; padding:10px 8px; border-radius:10px; border:1px solid rgba(255,255,255,0.14); background:#09151d; color:#b6ccd9; font-size:14px; font-weight:600; cursor:pointer; text-align:center; }
  .tab.active { background:#10b981; color:#042016; border-color:#34d399; }
  .pane { display:none; }
  .pane.active { display:block; }
  label { display:block; font-size:13px; margin:12px 0 6px; color:#cfe3ef; }
  input, textarea { width:100%; box-sizing:border-box; padding:11px 12px; border-radius:10px; border:1px solid rgba(255,255,255,0.16); background:#09151d; color:#fff; font-size:14px; }
  textarea { min-height:88px; resize:vertical; }
  .file-box { border:1px dashed rgba(110,231,183,0.45); border-radius:10px; padding:12px; background:rgba(16,185,129,0.06); margin-bottom:10px; }
  .file-box input[type=file] { border:none; background:transparent; padding:0; font-size:13px; }
  button.primary { margin-top:14px; width:100%; padding:12px; border:none; border-radius:10px; background:#10b981; color:#042016; font-size:15px; font-weight:700; cursor:pointer; }
  button.primary:disabled { opacity:0.6; }
  .msg { margin-top:14px; font-size:13px; line-height:1.5; white-space:pre-wrap; }
</style>
</head>
<body>
  <div class="card">
    <h2>SolisReel 曜影 TV · 扫码推送</h2>
    <p>同一局域网下，可向电视推送订阅链接，或直接上传四端通用 .json 备份文件一键恢复配置与网盘 Cookie。</p>
    <div class="tabs">
      <button type="button" class="tab active" id="tab-sub" onclick="switchTab('sub')">推送订阅链接</button>
      <button type="button" class="tab" id="tab-bak" onclick="switchTab('bak')">推送备份文件 (.json)</button>
    </div>

    <div id="pane-sub" class="pane active">
      <label>订阅名称（可选）</label>
      <input id="name" placeholder="例如：王二小 / 饭太硬 / 猫源" />
      <label>订阅地址（必填）</label>
      <textarea id="url" placeholder="https://..."></textarea>
      <button class="primary" id="btn-sub" onclick="pushSub()">推送订阅到电视</button>
      <div class="msg" id="msg-sub"></div>
    </div>

    <div id="pane-bak" class="pane">
      <label>选择手机/电脑导出的备份文件 (.json)</label>
      <div class="file-box">
        <input type="file" id="bak-file" accept=".json,application/json,text/plain" onchange="loadBackupFile(event)" />
      </div>
      <label>或直接粘贴备份 JSON 内容</label>
      <textarea id="bak-json" style="min-height:120px;" placeholder='{"schema":"solisreel-backup-v1", ...}'></textarea>
      <button class="primary" id="btn-bak" onclick="pushBackup()">一键推送备份并恢复到电视</button>
      <div class="msg" id="msg-bak"></div>
    </div>
  </div>
<script>
function switchTab(t) {
  document.getElementById('tab-sub').className = 'tab' + (t === 'sub' ? ' active' : '');
  document.getElementById('tab-bak').className = 'tab' + (t === 'bak' ? ' active' : '');
  document.getElementById('pane-sub').className = 'pane' + (t === 'sub' ? ' active' : '');
  document.getElementById('pane-bak').className = 'pane' + (t === 'bak' ? ' active' : '');
}
function loadBackupFile(ev) {
  var file = ev.target.files && ev.target.files[0];
  if (!file) return;
  var msg = document.getElementById('msg-bak');
  var reader = new FileReader();
  reader.onload = function() {
    document.getElementById('bak-json').value = String(reader.result || '');
    msg.style.color = '#6ee7b7';
    msg.textContent = '已读取文件：' + file.name + '（' + Math.round(file.size / 1024) + ' KB），点击下方按钮即可推送恢复。';
  };
  reader.onerror = function() {
    msg.style.color = '#f87171';
    msg.textContent = '读取文件失败，请重试或手动粘贴 JSON。';
  };
  reader.readAsText(file, 'utf-8');
}
async function pushSub() {
  var btn = document.getElementById('btn-sub');
  var msg = document.getElementById('msg-sub');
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
    btn.disabled = false; btn.textContent = '推送订阅到电视';
  }
}
async function pushBackup() {
  var btn = document.getElementById('btn-bak');
  var msg = document.getElementById('msg-bak');
  var raw = document.getElementById('bak-json').value.trim();
  if (!raw) { msg.style.color='#f87171'; msg.textContent='请先选择 .json 备份文件或粘贴 JSON 内容'; return; }
  btn.disabled = true; btn.textContent = '正在推送并恢复备份...';
  msg.style.color = '#9eb7c7'; msg.textContent = '';
  try {
    var r = await fetch('/api/push_backup', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({ raw_json: raw }) });
    var j = await r.json();
    msg.style.color = j.ok ? '#34d399' : '#f87171';
    msg.textContent = j.message || (j.ok ? '备份恢复成功！' : '备份恢复失败');
  } catch (e) {
    msg.style.color = '#f87171'; msg.textContent = '连接电视失败：' + e;
  } finally {
    btn.disabled = false; btn.textContent = '一键推送备份并恢复到电视';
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
    onPushBackup: ((rawJson: String) -> Pair<Boolean, String>)? = null,
    onDismiss: () -> Unit
) {
    var pushUrl by remember { mutableStateOf("正在启动局域网推源服务...") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var lastStatus by remember { mutableStateOf("支持手机扫码推送订阅链接，或直接上传 .json 备份文件一键恢复") }

    DisposableEffect(Unit) {
        val server = TvLanPushServer(
            onPushSubscription = { name, url ->
                val res = onPushSubscription(name, url)
                lastStatus = if (res.first) "已接收订阅：${res.second}" else "订阅导入失败：${res.second}"
                res
            },
            onPushBackup = if (onPushBackup != null) { rawJson ->
                val res = onPushBackup(rawJson)
                lastStatus = if (res.first) "已恢复备份：${res.second}" else "备份恢复失败：${res.second}"
                res
            } else null
        )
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
        title = { Text("手机扫码推送订阅 / 恢复备份", fontWeight = FontWeight.Bold) },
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
                        text = "2. 手机扫码打开页面，可推订阅链接或上传四端通用 .json 备份文件：",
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
