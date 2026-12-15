package tool.yike2api

import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object Upstream {
    const val IDENTITY = "https://id.seewo.com"
    const val SERVICE = "https://edu.seewo.com"
    const val GATEWAY = "https://easywork-ai-server.seewo.com/agent-work-ai/v1/ai"
    const val UA = "Yike/1.0.1.3167 (Windows NT 10.0; Win64; x64)"

    private val jsonMedia = "application/json".toMediaType()

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun gatewayHeaders(token: String, stream: Boolean): Headers = Headers.Builder()
        .add("cookie", "x-auth-token=$token; x-auth-app=EasiNote5")
        .add("x-auth-app", "EasiNote5")
        .add("accept", if (stream) "text/event-stream, application/json" else "application/json")
        .add("user-agent", UA)
        .build()

    fun userInfo(token: String): JSONObject {
        val request = Request.Builder()
            .url("$SERVICE/api/v1/auth/users/info")
            .addHeader("accept", "application/json")
            .addHeader("cookie", "x-token=$token; x-auth-token=$token; x-auth-app=seewo-easywork")
            .addHeader("x-auth-app", "seewo-easywork")
            .addHeader("x-auth-token", token)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val json = JSONObject(text)
            val code = json.optInt("error_code", 0)
            if (code != 0) throw IOException("账号校验失败($code)")
            return json.optJSONObject("data") ?: throw IOException("用户信息格式异常")
        }
    }

    fun models(token: String): List<String> {
        val request = Request.Builder()
            .url("$GATEWAY/models")
            .headers(gatewayHeaders(token, false))
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val json = JSONObject(text)
            val array = json.optJSONArray("data") ?: json.optJSONArray("models") ?: JSONArray()
            val out = ArrayList<String>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id", item.optString("modelId", ""))
                if (id.isNotEmpty()) out.add(id)
            }
            return out
        }
    }

    fun chat(token: String, body: String, stream: Boolean): Response {
        val request = Request.Builder()
            .url("$GATEWAY/chat/completions")
            .headers(gatewayHeaders(token, stream))
            .post(body.toRequestBody(jsonMedia))
            .build()
        return client.newCall(request).execute()
    }

    fun chatPooled(body: String): Pair<Response, Account>? {
        val accounts = App.instance.accounts.usables()
        for (account in accounts.take(5)) {
            val response = chat(account.token, body, true)
            when (response.code) {
                401, 403 -> {
                    response.close()
                    App.instance.accounts.mark(account.id, "invalid")
                    continue
                }
                429 -> {
                    response.close()
                    App.instance.accounts.mark(account.id, "limited")
                    Stats.limited.incrementAndGet()
                    continue
                }
                else -> {
                    App.instance.accounts.touch(account.id)
                    return response to account
                }
            }
        }
        return null
    }

    data class QrSession(val qrkey: String, val url: String, val cookie: String)

    fun qrCreate(): QrSession {
        val request = Request.Builder()
            .url("$IDENTITY/scan/qrcode?oriSys=seewo-easywork&type=text")
            .addHeader("accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val json = JSONObject(text)
            val data = json.optString("data")
            val qrkey = json.optString("qrkey")
            val cookie = response.headers("Set-Cookie").joinToString("; ") { it.substringBefore(";") }
            if (data.isEmpty() || qrkey.isEmpty()) throw IOException("二维码响应格式异常")
            return QrSession(qrkey, data, cookie)
        }
    }

    fun qrPoll(session: QrSession): JSONObject {
        val cookie = if (session.cookie.isEmpty()) "qrkey=${session.qrkey}" else "qrkey=${session.qrkey}; ${session.cookie}"
        val request = Request.Builder()
            .url("$IDENTITY/scan/pcCheckQrcode?type=long")
            .addHeader("accept", "application/json")
            .addHeader("cookie", cookie)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val json = JSONObject(text)
            return json.optJSONObject("data") ?: JSONObject()
        }
    }
}

object Sse {
    fun aggregate(source: BufferedSource, fallbackModel: String): JSONObject {
        var id = ""
        var model = fallbackModel
        var created = 0L
        var finish: String? = null
        var usage: JSONObject? = null
        var content = StringBuilder()
        var reasoning = StringBuilder()
        val tools = LinkedHashMap<Int, JSONObject>()

        while (true) {
            val line = source.readUtf8Line() ?: break
            if (!line.startsWith("data:")) continue
            val data = line.substring(5).trim()
            if (data.isEmpty() || data == "[DONE]") continue
            val chunk = try {
                JSONObject(data)
            } catch (_: Exception) {
                continue
            }
            if (chunk.has("error")) {
                val message = chunk.optJSONObject("error")?.optString("message").orEmpty()
                throw IOException(if (message.isEmpty()) "上游流式调用失败" else message)
            }
            if (chunk.optString("id").isNotEmpty()) id = chunk.optString("id")
            if (chunk.optString("model").isNotEmpty()) model = chunk.optString("model")
            if (chunk.has("created")) created = chunk.optLong("created")
            if (chunk.has("usage") && !chunk.isNull("usage")) usage = chunk.optJSONObject("usage")
            val choices = chunk.optJSONArray("choices")
            if (choices != null && choices.length() > 0) {
                val choice = choices.optJSONObject(0)
                if (choice != null) {
                    val fr = choice.optString("finish_reason")
                    if (fr.isNotEmpty() && fr != "null") finish = fr
                    val delta = choice.optJSONObject("delta")
                    if (delta != null) {
                        if (delta.has("content") && !delta.isNull("content")) content.append(delta.optString("content"))
                        val rc = delta.optString("reasoning_content") + delta.optString("reasoning")
                        reasoning.append(rc)
                        val calls = delta.optJSONArray("tool_calls")
                        if (calls != null) {
                            for (i in 0 until calls.length()) {
                                val call = calls.optJSONObject(i) ?: continue
                                val index = call.optInt("index", 0)
                                val current = tools[index] ?: JSONObject()
                                    .put("id", "")
                                    .put("type", "function")
                                    .put("function", JSONObject().put("name", "").put("arguments", ""))
                                if (call.optString("id").isNotEmpty()) current.put("id", call.optString("id"))
                                if (call.optString("type").isNotEmpty()) current.put("type", call.optString("type"))
                                val fn = call.optJSONObject("function")
                                if (fn != null) {
                                    val target = current.getJSONObject("function")
                                    target.put("name", target.optString("name") + fn.optString("name"))
                                    target.put("arguments", target.optString("arguments") + fn.optString("arguments"))
                                }
                                tools[index] = current
                            }
                        }
                    }
                }
            }
        }

        val message = JSONObject().put("role", "assistant")
        message.put("content", if (content.isEmpty() && tools.isNotEmpty()) JSONObject.NULL else content.toString())
        if (reasoning.isNotEmpty()) message.put("reasoning_content", reasoning.toString())
        if (tools.isNotEmpty()) {
            val arr = JSONArray()
            tools.toSortedMap().values.forEach { arr.put(it) }
            message.put("tool_calls", arr)
        }

        val choice = JSONObject()
            .put("index", 0)
            .put("message", message)
            .put("logprobs", JSONObject.NULL)
            .put("finish_reason", finish ?: if (tools.isEmpty()) "stop" else "tool_calls")

        val result = JSONObject()
            .put("id", if (id.isEmpty()) "chatcmpl-" + java.util.UUID.randomUUID().toString() else id)
            .put("object", "chat.completion")
            .put("created", if (created == 0L) System.currentTimeMillis() / 1000 else created)
            .put("model", model)
            .put("choices", JSONArray().put(choice))
        if (usage != null) {
            result.put("usage", usage)
            val total = usage.optInt("total_tokens", 0)
            if (total > 0) Stats.tokens.addAndGet(total.toLong())
        }
        return result
    }
}
