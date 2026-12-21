package com.rimvydop.redboxpcemulator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure-Kotlin helpers for RedBox v2.0.0 Portal & AirView HTTP Server (JVM unit-testable).
 */
object RedBoxPortalHttpHelper {
    const val DEFAULT_PORT = 8787
    const val MAX_UPLOAD_BYTES = 100L * 1024L * 1024L // 100 MB safety cap
    const val MAX_CLIPBOARD_BYTES = 64 * 1024 // 64 KB clipboard cap

    fun sanitizeFileName(raw: String?): String {
        val base = raw.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .replace("..", "_")
            .trim('.', ' ')
            .take(120)
        return base.ifBlank { "redbox_upload_${System.currentTimeMillis()}.bin" }
    }

    fun parseHttpRequestLine(line: String): Triple<String, String, String>? {
        val parts = line.trim().split(' ')
        if (parts.size < 2) return null
        val method = parts[0].uppercase(Locale.US)
        val rawTarget = parts[1]
        val qIdx = rawTarget.indexOf('?')
        val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
        val query = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""
        return Triple(method, path, query)
    }

    fun parseQueryParam(query: String, key: String): String? {
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            val k = if (idx >= 0) pair.substring(0, idx) else pair
            if (k == key) {
                val rawVal = if (idx >= 0) pair.substring(idx + 1) else ""
                return runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
            }
        }
        return null
    }

    fun escapeHtml(text: String): String = buildString(text.length + 16) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    fun detectLanIpv4Address(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            var fallbackIp: String? = null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            if (iface.name.startsWith("wlan") || iface.name.startsWith("eth")) {
                                return ip
                            }
                            if (fallbackIp == null) fallbackIp = ip
                        }
                    }
                }
            }
            fallbackIp
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * RedBox v2.0.0 Built-In Host<->Guest Portal + Two-Way Clipboard + AirView Wi-Fi Stream Server.
 *
 * Inside Windows/Linux guest (via QEMU SLIRP NAT):
 *   http://10.0.2.2:8787          -> File Dropzone + Two-Way Clipboard Portal
 * On any laptop/tablet/TV on the same Wi-Fi (when AirView is enabled):
 *   http://<android-lan-ip>:8787/airview -> Live MJPEG VM Desktop Stream!
 */
class RedBoxPortalServer(private val context: Context) {
    companion object {
        private const val TAG = "RedBoxPortal"
    }

    private val running = AtomicBoolean(false)
    private val airViewEnabled = AtomicBoolean(false)
    private val activeSurfaceRef = AtomicReference<SurfaceView?>(null)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null
    @Volatile
    var activePort: Int = RedBoxPortalHttpHelper.DEFAULT_PORT
        private set

    val isRunning: Boolean
        get() = running.get()

    val isAirViewEnabled: Boolean
        get() = airViewEnabled.get()

    fun setActiveSurfaceView(surfaceView: SurfaceView?) {
        activeSurfaceRef.set(surfaceView)
    }

    fun setAirViewEnabled(enabled: Boolean) {
        airViewEnabled.set(enabled)
        if (enabled && !running.get()) {
            start(bindAllInterfaces = true)
        }
    }

    fun guestPortalUrl(): String = "http://10.0.2.2:$activePort"

    fun airViewUrl(): String {
        val ip = RedBoxPortalHttpHelper.detectLanIpv4Address() ?: "127.0.0.1"
        return "http://$ip:$activePort/airview"
    }

    fun start(bindAllInterfaces: Boolean = true): Boolean {
        if (running.get()) return true

        val pool = Executors.newFixedThreadPool(4)
        workerPool = pool

        val bindAddr = if (bindAllInterfaces) {
            InetAddress.getByName("0.0.0.0")
        } else {
            InetAddress.getByName("127.0.0.1")
        }

        val sock = try {
            ServerSocket(RedBoxPortalHttpHelper.DEFAULT_PORT, 16, bindAddr)
        } catch (_: Throwable) {
            try {
                ServerSocket(0, 16, bindAddr)
            } catch (e: Throwable) {
                Log.e(TAG, "Could not bind RedBox Portal ServerSocket", e)
                pool.shutdownNow()
                workerPool = null
                return false
            }
        }

        activePort = sock.localPort
        serverSocket = sock
        running.set(true)

        val t = Thread({
            Log.i(TAG, "RedBox Portal + AirView listening on port $activePort (guest: http://10.0.2.2:$activePort)")
            RedBoxSupportLog.add("RedBox Portal ready: http://10.0.2.2:$activePort")
            while (running.get()) {
                val client = try {
                    sock.accept()
                } catch (_: Throwable) {
                    if (!running.get()) break
                    continue
                }
                try {
                    pool.execute { handleClient(client) }
                } catch (_: Throwable) {
                    try { client.close() } catch (_: Throwable) {}
                }
            }
        }, "RedBoxPortalAccept").apply {
            isDaemon = true
            start()
        }
        acceptThread = t
        return true
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        airViewEnabled.set(false)
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        try { workerPool?.shutdownNow() } catch (_: Throwable) {}
        workerPool = null
        acceptThread = null
        Log.i(TAG, "RedBox Portal server stopped")
    }

    private fun sharedFolder(): File {
        val dir = File(context.filesDir, "redbox_shared")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 15_000
            val inp = BufferedInputStream(socket.getInputStream(), 16 * 1024)
            val out = BufferedOutputStream(socket.getOutputStream(), 16 * 1024)

            val requestLine = readAsciiLine(inp) ?: return
            val parsed = RedBoxPortalHttpHelper.parseHttpRequestLine(requestLine) ?: return
            val (method, path, query) = parsed

            val headers = mutableMapOf<String, String>()
            var headerLines = 0
            while (headerLines < 48) {
                val line = readAsciiLine(inp) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val k = line.substring(0, colon).trim().lowercase(Locale.US)
                    val v = line.substring(colon + 1).trim()
                    headers[k] = v
                }
                headerLines++
            }

            val contentLength = headers["content-length"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    servePortalHome(out)
                }
                method == "GET" && path == "/api/clipboard" -> {
                    val text = readAndroidClipboard()
                    sendResponse(out, 200, "text/plain; charset=utf-8", text.toByteArray(Charsets.UTF_8))
                }
                method == "POST" && path == "/api/clipboard" -> {
                    val clamped = contentLength.coerceAtMost(RedBoxPortalHttpHelper.MAX_CLIPBOARD_BYTES.toLong()).toInt()
                    val bodyBytes = readExactBytes(inp, clamped)
                    val clipText = String(bodyBytes, Charsets.UTF_8)
                    writeAndroidClipboard(clipText)
                    sendResponse(out, 200, "text/plain; charset=utf-8", "Clipboard synced to Android".toByteArray())
                }
                method == "POST" && path == "/upload" -> {
                    handleFileUpload(inp, out, query, contentLength)
                }
                method == "GET" && path.startsWith("/files/") -> {
                    val rawName = runCatching {
                        URLDecoder.decode(path.removePrefix("/files/"), "UTF-8")
                    }.getOrDefault("")
                    serveSharedFile(out, rawName)
                }
                method == "GET" && path == "/airview" -> {
                    serveAirViewPage(out)
                }
                method == "GET" && path == "/stream.mjpeg" -> {
                    serveMjpegStream(socket, out)
                }
                else -> {
                    sendResponse(out, 404, "text/plain; charset=utf-8", "Not found".toByteArray())
                }
            }
            out.flush()
        } catch (_: Throwable) {
            // Client closed or timed out cleanly
        } finally {
            try { socket.close() } catch (_: Throwable) {}
        }
    }

    private fun handleFileUpload(
        inp: InputStream,
        out: OutputStream,
        query: String,
        contentLength: Long
    ) {
        if (contentLength <= 0L || contentLength > RedBoxPortalHttpHelper.MAX_UPLOAD_BYTES) {
            sendResponse(out, 413, "text/plain; charset=utf-8", "File size must be between 1 B and 100 MB".toByteArray())
            return
        }
        val safeName = RedBoxPortalHttpHelper.sanitizeFileName(
            RedBoxPortalHttpHelper.parseQueryParam(query, "name")
        )
        val dir = sharedFolder()
        val dest = File(dir, safeName)
        val tmp = File(dir, ".${safeName}.tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                val buf = ByteArray(64 * 1024)
                var remaining = contentLength
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val n = inp.read(buf, 0, toRead)
                    if (n < 0) break
                    fos.write(buf, 0, n)
                    remaining -= n
                }
                fos.flush()
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            RedBoxSupportLog.add("Portal Dropzone received from guest: $safeName (${dest.length()} bytes)")
            sendResponse(out, 200, "text/plain; charset=utf-8", "Uploaded $safeName to Android Shared Folder".toByteArray())
        } catch (t: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            sendResponse(out, 500, "text/plain; charset=utf-8", "Upload failed: ${t.message}".toByteArray())
        }
    }

    private fun serveSharedFile(out: OutputStream, rawName: String) {
        val safeName = RedBoxPortalHttpHelper.sanitizeFileName(rawName)
        val file = File(sharedFolder(), safeName)
        if (!file.exists() || !file.isFile) {
            sendResponse(out, 404, "text/plain; charset=utf-8", "File not found".toByteArray())
            return
        }
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Disposition: attachment; filename=\"$safeName\"\r\n")
            append("Content-Length: ${file.length()}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
        FileInputStream(file).use { fis ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = fis.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
        }
        out.flush()
    }

    private fun servePortalHome(out: OutputStream) {
        val files = sharedFolder().listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

        val fileRows = if (files.isEmpty()) {
            "<p class='muted'>No files in RedBox Shared Folder yet. Drop a file above or import from Android!</p>"
        } else {
            files.joinToString("\n") { f ->
                val safeLabel = RedBoxPortalHttpHelper.escapeHtml(f.name)
                val encoded = URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")
                val sizeLabel = formatDiskBytes(f.length())
                "<div class='row'><span>$safeLabel <small class='muted'>($sizeLabel)</small></span><a class='btn' href='/files/$encoded'>Download</a></div>"
            }
        }

        val html = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>RedBox v2.0 Host↔Guest Portal</title>
<style>
  body{margin:0;padding:20px;font-family:-apple-system,Segoe UI,Roboto,sans-serif;background:#080a0f;color:#eef2fa}
  .wrap{max-width:740px;margin:0 auto;display:grid;gap:16px}
  .card{background:#121723;border:1px solid rgba(255,255,255,.12);border-radius:18px;padding:18px}
  h1{margin:0 0 4px;font-size:20px} h2{margin:0 0 10px;font-size:15px;color:#00e5ff}
  .muted{color:#8e9ab2;font-size:12px}
  textarea{width:100%;min-height:92px;box-sizing:border-box;background:#090c14;color:#fff;border:1px solid rgba(255,255,255,.16);border-radius:12px;padding:10px;font-family:inherit}
  .actions{display:flex;gap:8px;flex-wrap:wrap;margin-top:10px}
  button,.btn{background:#ff2a42;color:#fff;border:0;border-radius:10px;padding:9px 14px;font-weight:700;cursor:pointer;text-decoration:none;font-size:12px}
  .btn2{background:#1c2536;border:1px solid rgba(255,255,255,.16)}
  .row{display:flex;justify-content:space-between;align-items:center;padding:8px 0;border-bottom:1px solid rgba(255,255,255,.07);gap:10px}
  .drop{border:2px dashed rgba(0,229,255,.4);border-radius:14px;padding:16px;text-align:center}
  #status{font-size:12px;color:#00e676;margin-top:8px}
</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <h1>RedBox PC Emulator v2.0 — Host ↔ Guest Portal</h1>
    <div class="muted">Instant file dropzone & two-way clipboard between your VM and Android host (10.0.2.2:$activePort).</div>
  </div>
  <div class="card">
    <h2>Two-Way Clipboard</h2>
    <textarea id="clip" placeholder="Paste text here to send to Android, or pull Android clipboard..."></textarea>
    <div class="actions">
      <button onclick="pullClip()">Pull from Android</button>
      <button class="btn2" onclick="pushClip()">Send to Android</button>
      <a class="btn btn2" href="/airview">Open AirView Live Stream</a>
    </div>
    <div id="clipStatus" class="muted"></div>
  </div>
  <div class="card">
    <h2>Drop File -> Android Shared Folder</h2>
    <div class="drop">
      <input type="file" id="fileInput">
      <button onclick="uploadFile()">Upload to Android</button>
      <div id="status"></div>
    </div>
  </div>
  <div class="card">
    <h2>Android Shared Folder Files</h2>
    $fileRows
  </div>
</div>
<script>
async function pullClip(){
  const r = await fetch('/api/clipboard');
  document.getElementById('clip').value = await r.text();
  document.getElementById('clipStatus').textContent = 'Pulled latest Android clipboard.';
}
async function pushClip(){
  const txt = document.getElementById('clip').value;
  const r = await fetch('/api/clipboard', {method:'POST', body:txt});
  document.getElementById('clipStatus').textContent = await r.text();
}
async function uploadFile(){
  const inp = document.getElementById('fileInput');
  if(!inp.files.length) return;
  const f = inp.files[0];
  document.getElementById('status').textContent = 'Uploading ' + f.name + '...';
  const r = await fetch('/upload?name=' + encodeURIComponent(f.name), {method:'POST', body:f});
  document.getElementById('status').textContent = await r.text();
  setTimeout(()=>location.reload(), 800);
}
</script>
</body>
</html>
        """.trimIndent()
        sendResponse(out, 200, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))
    }

    private fun serveAirViewPage(out: OutputStream) {
        val html = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>RedBox AirView — Live Wi-Fi VM Stream</title>
<style>
  html,body{margin:0;padding:0;width:100%;height:100%;background:#05070b;color:#fff;font-family:-apple-system,Segoe UI,sans-serif;overflow:hidden}
  .bar{position:fixed;top:12px;left:50%;transform:translateX(-50%);background:rgba(15,19,28,.82);backdrop-filter:blur(12px);border:1px solid rgba(255,255,255,.18);border-radius:999px;padding:7px 16px;font-size:12px;display:flex;gap:12px;align-items:center;z-index:2}
  .dot{width:8px;height:8px;border-radius:50%;background:#00e676}
  .wrap{width:100%;height:100%;display:flex;align-items:center;justify-content:center}
  img{max-width:100%;max-height:100%;object-fit:contain}
  a{color:#00e5ff;text-decoration:none;font-weight:700}
</style>
</head>
<body>
  <div class="bar"><span class="dot"></span><b>RedBox AirView Live</b><a href="/">Portal & Clipboard</a></div>
  <div class="wrap"><img src="/stream.mjpeg" alt="Waiting for active VM display..."></div>
</body>
</html>
        """.trimIndent()
        sendResponse(out, 200, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))
    }

    private fun serveMjpegStream(socket: Socket, out: OutputStream) {
        if (!airViewEnabled.get()) {
            sendResponse(out, 403, "text/plain; charset=utf-8", "Enable AirView Wi-Fi Stream inside RedBox VM toolbar first.".toByteArray())
            return
        }
        socket.soTimeout = 0
        val header = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: multipart/x-mixed-replace; boundary=redboxframe\r\n" +
            "Cache-Control: no-cache, no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.flush()

        val jpegOut = ByteArrayOutputStream(64 * 1024)
        while (running.get() && airViewEnabled.get() && !socket.isClosed) {
            val sv = activeSurfaceRef.get()
            if (sv == null || sv.width <= 0 || sv.height <= 0 || !sv.holder.surface.isValid) {
                Thread.sleep(300L)
                continue
            }
            val frameBytes = captureSurfaceJpeg(sv, jpegOut)
            if (frameBytes != null && frameBytes.isNotEmpty()) {
                val partHeader = "--redboxframe\r\nContent-Type: image/jpeg\r\nContent-Length: ${frameBytes.size}\r\n\r\n"
                out.write(partHeader.toByteArray(Charsets.US_ASCII))
                out.write(frameBytes)
                out.write("\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
            }
            Thread.sleep(90L) // ~11 FPS crisp, low-latency LAN stream with minimal CPU overhead
        }
    }

    private fun captureSurfaceJpeg(surfaceView: SurfaceView, reusableOut: ByteArrayOutputStream): ByteArray? {
        val sw = surfaceView.width
        val sh = surfaceView.height
        if (sw <= 0 || sh <= 0) return null
        val scale = minOf(1.0f, 960f / maxOf(sw, sh).toFloat())
        val tw = (sw * scale).toInt().coerceIn(320, 960)
        val th = (sh * scale).toInt().coerceIn(240, 720)
        val bmp = try {
            Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return null
        }

        val latch = CountDownLatch(1)
        val ok = AtomicBoolean(false)
        try {
            PixelCopy.request(
                surfaceView,
                bmp,
                { res ->
                    ok.set(res == PixelCopy.SUCCESS)
                    latch.countDown()
                },
                mainHandler
            )
            latch.await(350L, TimeUnit.MILLISECONDS)
            return if (ok.get()) {
                reusableOut.reset()
                bmp.compress(Bitmap.CompressFormat.JPEG, 72, reusableOut)
                reusableOut.toByteArray()
            } else null
        } catch (_: Throwable) {
            return null
        } finally {
            try { bmp.recycle() } catch (_: Throwable) {}
        }
    }

    private fun readAndroidClipboard(): String {
        val latch = CountDownLatch(1)
        val ref = AtomicReference("")
        mainHandler.post {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val txt = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                ref.set(txt.take(RedBoxPortalHttpHelper.MAX_CLIPBOARD_BYTES))
            } catch (_: Throwable) {
            } finally {
                latch.countDown()
            }
        }
        latch.await(1, TimeUnit.SECONDS)
        return ref.get()
    }

    private fun writeAndroidClipboard(text: String) {
        mainHandler.post {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("RedBox VM Clipboard", text.take(RedBoxPortalHttpHelper.MAX_CLIPBOARD_BYTES)))
            } catch (_: Throwable) {}
        }
    }

    private fun sendResponse(out: OutputStream, statusCode: Int, contentType: String, body: ByteArray) {
        val statusText = when (statusCode) {
            200 -> "OK"
            403 -> "Forbidden"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            else -> "Error"
        }
        val header = "HTTP/1.1 $statusCode $statusText\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    private fun readAsciiLine(inp: InputStream): String? {
        val sb = StringBuilder(128)
        while (sb.length < 4096) {
            val b = inp.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun readExactBytes(inp: InputStream, count: Int): ByteArray {
        if (count <= 0) return ByteArray(0)
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = inp.read(out, offset, count - offset)
            if (n < 0) break
            offset += n
        }
        return if (offset == count) out else out.copyOf(offset)
    }
}
