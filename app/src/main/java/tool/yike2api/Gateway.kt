package tool.yike2api

import android.content.Context
import okhttp3.Response
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class GatewayServer(private val ctx: Context) {
    private var socket: ServerSocket? = null
    private var worker: Thread? = null

    @Volatile
    var running: Boolean = false
        private set

    @Volatile
    var lastError: String = ""
        private set

    fun start() {
        if (running) return
        val settings = App.instance.settings
        val host = if (settings.bindAll) "0.0.0.0" else "127.0.0.1"
        lastError = ""
        try {
            val server = ServerSocket()
            server.reuseAddress = true
            server.bind(InetSocketAddress(host, settings.port), 50)
            socket = server
            running = true
            worker = thread(name = "yike-gateway", isDaemon = true) { acceptLoop(server) }
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            running = false
        }
    }

    fun stop() {
        running = false
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running) {
            val client = try {
                server.accept()
            } catch (_: Exception) {
                break
            }
            thread(isDaemon = true) { handle(client) }
        }
    }

    private fun handle(client: Socket) {
        try {
            client.use { sock ->
                sock.soTimeout = 30000
                val input = sock.getInputStream()
                val output = sock.getOutputStream()
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val target = parts[1]
                val path = target.substringBefore('?')
                val query = if (target.contains('?')) target.substringAfter('?') else ""
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                val body = if (length > 0) readBody(input, length) else ""
                route(method, path, query, headers, body, sock, output)
            }
        } catch (_: Exception) {
        }
    }

    private fun route(
        method: String,
        path: String,
        query: String,
        headers: Map<String, String>,
        body: String,
        sock: Socket,
        out: OutputStream
    ) {
        if (method == "OPTIONS") {
            val head = "HTTP/1.1 204 No Content\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Allow-Headers: authorization, content-type, x-api-key\r\nAccess-Control-Allow-Methods: GET, POST, OPTIONS\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            out.write(head.toByteArray())
            out.flush()
            return
        }

        if (path == "/") {
            writeHtml(out, HOME)
            return
        }
        if (path == "/health") {
            writeJson(out, 200, statusJson())
            return
        }
        if (path == "/api/status") {
            writeJson(out, 200, statusJson())
            return
        }
        if (path == "/api/accounts") {
            val arr = JSONArray()
            App.instance.accounts.list().forEach { account ->
                arr.put(
                    JSONObject()
                        .put("id", account.id)
                        .put("nick", account.nick)
                        .put("uid", account.uid)
                        .put("unit", account.unit)
                        .put("status", account.status)
                        .put("enabled", account.enabled)
                        .put("tokenTail", account.token.takeLast(6))
                )
            }
            writeJson(out, 200, JSONObject().put("accounts", arr).toString())
            return
        }

        if (path.startsWith("/v1/")) {
            Stats.total.incrementAndGet()
            if (!authorize(headers, sock.inetAddress.isLoopbackAddress)) {
                Stats.fail.incrementAndGet()
                writeJson(out, 401, error("本地 API Key 无效", "invalid_api_key"))
                return
            }
            when {
                path == "/v1/models" && method == "GET" -> handleModels(out)
                path == "/v1/stats" && method == "GET" -> writeJson(out, 200, statsJson())
                path == "/v1/chat/completions" && method == "POST" -> handleChat(out, body)
                path == "/v1/responses" && method == "POST" -> {
                    if (App.instance.settings.responsesEnabled) handleChat(out, body) else {
                        Stats.fail.incrementAndGet()
                        writeJson(out, 404, error("/v1/responses 未启用", "not_supported"))
                    }
                }
                path == "/v1/embeddings" -> {
                    Stats.fail.incrementAndGet()
                    writeJson(out, 404, error("希沃网关不支持 embeddings", "not_supported"))
                }
                else -> {
                    Stats.fail.incrementAndGet()
                    writeJson(out, 404, error("未知接口 $method $path", "not_found"))
                }
            }
            return
        }

        writeJson(out, 404, JSONObject().put("error", "Not Found").toString())
    }

    private fun authorize(headers: Map<String, String>, loopback: Boolean): Boolean {
        val settings = App.instance.settings
        if (!settings.skEnabled) return true
        if (loopback && settings.localNoAuth) return true
        val auth = headers["authorization"] ?: ""
        val candidate = if (auth.startsWith("Bearer ")) auth.substring(7) else headers["x-api-key"] ?: ""
        return Keys.valid(candidate)
    }

    private fun handleModels(out: OutputStream) {
        val accounts = App.instance.accounts.usables()
        if (accounts.isEmpty()) {
            Stats.fail.incrementAndGet()
            writeJson(out, 401, error("账号池为空或全部失效", "yike_login_required"))
            return
        }
        var lastError = ""
        for (account in accounts.take(3)) {
            try {
                val list = Upstream.models(account.token)
                val arr = JSONArray()
                list.forEach { arr.put(JSONObject().put("id", it).put("object", "model").put("owned_by", "seewo")) }
                Stats.ok.incrementAndGet()
                writeJson(out, 200, JSONObject().put("object", "list").put("data", arr).toString())
                return
            } catch (e: Exception) {
                lastError = e.message ?: "未知错误"
            }
        }
        Stats.fail.incrementAndGet()
        writeJson(out, 502, error("获取模型失败：$lastError", "yike_upstream_error"))
    }

    private fun handleChat(out: OutputStream, body: String) {
        val settings = App.instance.settings
        val payload = try {
            JSONObject(body)
        } catch (_: Exception) {
            Stats.fail.incrementAndGet()
            writeJson(out, 400, error("请求体不是合法 JSON", "invalid_json"))
            return
        }
        if (!payload.has("model") || payload.optString("model").isEmpty()) {
            val fallback = settings.defaultModel
            if (fallback.isNotEmpty()) payload.put("model", fallback) else {
                Stats.fail.incrementAndGet()
                writeJson(out, 400, error("缺少 model 字段", "model_required"))
                return
            }
        }
        val clientStream = payload.optBoolean("stream", false)
        payload.put("stream", true)
        val bodyText = payload.toString()

        val result = try {
            Upstream.chatPooled(bodyText)
        } catch (e: Exception) {
            Stats.fail.incrementAndGet()
            writeJson(out, 502, error("连接上游失败：${e.message}", "yike_network_error"))
            return
        }
        if (result == null) {
            Stats.fail.incrementAndGet()
            writeJson(out, 401, error("账号池为空或全部失效", "yike_login_required"))
            return
        }

        val response = result.first
        if (!response.isSuccessful) {
            val text = try {
                response.body?.string().orEmpty()
            } catch (_: Exception) {
                ""
            }
            val code = response.code
            response.close()
            Stats.fail.incrementAndGet()
            writeJson(out, code, error(mapError(code, text), mapCode(code)))
            return
        }

        Stats.ok.incrementAndGet()
        if (clientStream) {
            stream(out, response)
            response.close()
        } else {
            val model = payload.optString("model")
            try {
                val source = response.body!!.source()
                val json = Sse.aggregate(source, model)
                response.close()
                writeJson(out, 200, json.toString())
            } catch (e: Exception) {
                response.close()
                Stats.fail.incrementAndGet()
                writeJson(out, 502, error("上游调用失败：${e.message}", "yike_stream_error"))
            }
        }
    }

    private fun stream(out: OutputStream, response: Response) {
        val head = "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nCache-Control: no-store\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray())
        out.flush()
        val source = response.body?.source() ?: return
        val buffer = Buffer()
        while (true) {
            val read = source.read(buffer, 8192)
            if (read == -1L) break
            out.write(buffer.readByteArray())
            out.flush()
        }
    }

    private fun mapError(code: Int, text: String): String {
        val detail = try {
            JSONObject(text).optJSONObject("error")?.optString("message").orEmpty()
        } catch (_: Exception) {
            ""
        }
        return when (code) {
            401, 403 -> "希沃登录态失效，请重新添加账号"
            429 -> "请求过于频繁或额度不足"
            else -> "上游返回 HTTP $code" + if (detail.isEmpty()) "" else "：$detail"
        }
    }

    private fun mapCode(code: Int): String = when (code) {
        401, 403 -> "yike_token_invalid"
        429 -> "yike_rate_limited"
        else -> "yike_upstream_error"
    }

    private fun statusJson(): String {
        val settings = App.instance.settings
        val host = if (settings.bindAll) "0.0.0.0" else "127.0.0.1"
        return JSONObject()
            .put("status", if (running) "ok" else "stopped")
            .put("host", host)
            .put("port", settings.port)
            .put("accounts", App.instance.accounts.list().size)
            .put("version", "0.1.0")
            .put("uptimeSeconds", (System.currentTimeMillis() - Stats.startedAt.get()) / 1000)
            .toString()
    }

    private fun statsJson(): String = JSONObject()
        .put("requests", Stats.total.get())
        .put("success", Stats.ok.get())
        .put("failed", Stats.fail.get())
        .put("rateLimited", Stats.limited.get())
        .put("tokens", Stats.tokens.get())
        .put("uptimeSeconds", (System.currentTimeMillis() - Stats.startedAt.get()) / 1000)
        .toString()

    private fun error(message: String, code: String): String = JSONObject()
        .put("error", JSONObject().put("message", message).put("type", "api_error").put("code", code))
        .toString()

    private fun writeJson(out: OutputStream, status: Int, body: String) {
        val bytes = body.toByteArray()
        val head = "HTTP/1.1 $status ${reason(status)}\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun writeHtml(out: OutputStream, body: String) {
        val bytes = body.toByteArray()
        val head = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        404 -> "Not Found"
        429 -> "Too Many Requests"
        502 -> "Bad Gateway"
        else -> "Error"
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == 10) return sb.toString()
            if (b == 13) continue
            sb.append(b.toChar())
        }
    }

    private fun readBody(input: InputStream, length: Int): String {
        val bytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(bytes, offset, length - offset)
            if (read < 0) break
            offset += read
        }
        return String(bytes, 0, offset)
    }

    companion object {
        private const val HOME = """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>yike2api</title><style>body{margin:0;background:#0b0f14;color:#e6edf3;font:15px/1.6 -apple-system,'PingFang SC','Microsoft YaHei',sans-serif;padding:32px}h1{font-size:20px;margin:0 0 8px}p{color:#8b9bb0;margin:4px 0}code{background:#161e28;padding:2px 6px;border-radius:6px;color:#4cc2ff}</style></head><body><h1>yike2api 运行中</h1><p>OpenAI 兼容地址：<code id="b">/v1</code></p><p>接口：/v1/models · /v1/chat/completions · /v1/stats</p><script>document.getElementById('b').textContent=location.origin+'/v1'</script></body></html>"""
    }
}
