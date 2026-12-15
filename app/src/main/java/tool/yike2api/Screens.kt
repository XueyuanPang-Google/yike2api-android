package tool.yike2api

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

@Composable
fun YikeApp(app: App, unlock: ((() -> Unit) -> Unit)) {
    var locked by remember {
        mutableStateOf(app.settings.appLock && app.settings.pinHash.isNotEmpty())
    }
    if (locked) {
        LockScreen(app, unlock) { locked = false }
    } else {
        MainScaffold(app)
    }
}

@Composable
fun MainScaffold(app: App) {
    var tab by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> StatusScreen(app)
                1 -> AccountsScreen(app)
                2 -> ModelsScreen(app)
                else -> SettingsScreen(app)
            }
        }
        BottomBar(tab) { tab = it }
    }
}

@Composable
fun BottomBar(current: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("状态", "账号", "模型", "设置")
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            labels.forEachIndexed { index, label ->
                TextButton(onClick = { onSelect(index) }) {
                    Text(
                        label,
                        fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

@Composable
fun SectionCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

fun localIp(): String {
    try {
        Collections.list(NetworkInterface.getNetworkInterfaces()).forEach { nif ->
            if (nif.isUp && !nif.isLoopback) {
                Collections.list(nif.inetAddresses).forEach { address ->
                    if (address is Inet4Address && !address.isLoopbackAddress) {
                        return address.hostAddress ?: "127.0.0.1"
                    }
                }
            }
        }
    } catch (_: Exception) {
    }
    return "127.0.0.1"
}

fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("yike2api", text))
}

fun openWeChat(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(Intent(intent).setPackage("com.tencent.mm"))
    } catch (_: Exception) {
        try {
            context.startActivity(Intent.createChooser(intent, "打开登录页").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
}

@Composable
fun LockScreen(app: App, unlock: ((() -> Unit) -> Unit), onUnlocked: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("yike2api", style = MaterialTheme.typography.headlineMedium)
        Text("已锁定", color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it; error = "" },
            label = { Text("PIN") },
            singleLine = true,
            modifier = Modifier.padding(top = 20.dp)
        )
        if (error.isNotEmpty()) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = {
                if (Crypto.sha256(pin) == app.settings.pinHash) onUnlocked() else error = "PIN 错误"
            },
            modifier = Modifier.padding(top = 12.dp)
        ) { Text("解锁") }
        TextButton(onClick = { unlock { onUnlocked() } }) { Text("使用设备解锁") }
    }
}

@Composable
fun StatusScreen(app: App) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(app.server.running) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            running = app.server.running
            refresh++
            delay(1000)
        }
    }
    val settings = app.settings
    val host = if (settings.bindAll) "0.0.0.0" else "127.0.0.1"
    val base = "http://${if (settings.bindAll) localIp() else "127.0.0.1"}:${settings.port}/v1"
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("yike2api", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            if (running) "网关运行中" else "网关已停止",
            color = if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        )
        SectionCard("监听") {
            Text("$host:${settings.port}")
            Text(base, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("账号 ${app.accounts.list().size} 个")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { copyText(context, base) }) { Text("复制地址") }
                Button(onClick = {
                    if (running) GatewayService.stop(context) else GatewayService.start(context)
                    running = !running
                }) { Text(if (running) "停止" else "启动") }
            }
        }
        SectionCard("统计") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StatCell("请求", Stats.total.get().toString())
                StatCell("成功", Stats.ok.get().toString())
                StatCell("失败", Stats.fail.get().toString())
                StatCell("限流", Stats.limited.get().toString())
            }
            Text(
                "累计 tokens ${Stats.tokens.get()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (app.server.lastError.isNotEmpty()) {
            Text("启动错误：${app.server.lastError}", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun StatCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AccountsScreen(app: App) {
    var list by remember { mutableStateOf(app.accounts.list()) }
    var showAdd by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("账号", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Button(onClick = { showAdd = true }) { Text("添加") }
        }
        if (list.isEmpty()) {
            Text("还没有账号，点右上角添加", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list) { account ->
                SectionCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(account.nick.ifEmpty { account.uid }, fontWeight = FontWeight.SemiBold)
                            Text(account.unit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "…${account.token.takeLast(6)} · ${account.status}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = account.enabled, onCheckedChange = {
                            app.accounts.setEnabled(account.id, it)
                            list = app.accounts.list()
                        })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            app.accounts.remove(account.id)
                            list = app.accounts.list()
                        }) { Text("删除") }
                    }
                }
            }
        }
    }
    if (showAdd) {
        AddAccountDialog(
            app = app,
            onClose = { showAdd = false },
            onChanged = { list = app.accounts.list() }
        )
    }
}

@Composable
fun AddAccountDialog(app: App, onClose: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var loginUrl by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("添加账号") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("x-auth-token") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = {
                        scope.launch {
                            busy = true
                            try {
                                val info = withContext(Dispatchers.IO) { Upstream.userInfo(token.trim()) }
                                app.accounts.add(
                                    token.trim(),
                                    info.optString("uid"),
                                    info.optString("nickName"),
                                    info.optString("unitName")
                                )
                                status = "已添加"
                                token = ""
                                onChanged()
                            } catch (e: Exception) {
                                status = "失败：${e.message}"
                            }
                            busy = false
                        }
                    }) { Text("保存 token") }
                    TextButton(enabled = !busy, onClick = {
                        scope.launch {
                            busy = true
                            try {
                                val session = withContext(Dispatchers.IO) { Upstream.qrCreate() }
                                loginUrl = session.url
                                openWeChat(context, session.url)
                                status = "已拉起微信，等待确认"
                                var attempts = 0
                                while (attempts < 160) {
                                    attempts++
                                    delay(1500)
                                    val data = withContext(Dispatchers.IO) { Upstream.qrPoll(session) }
                                    val code = data.optInt("statusCode", -1)
                                    val t = data.optString("token")
                                    if (t.isNotEmpty()) {
                                        val info = withContext(Dispatchers.IO) { Upstream.userInfo(t) }
                                        app.accounts.add(
                                            t,
                                            info.optString("uid"),
                                            info.optString("nickName"),
                                            info.optString("unitName")
                                        )
                                        status = "登录成功"
                                        onChanged()
                                        break
                                    }
                                    status = when (code) {
                                        201 -> "已扫码，请在手机上确认"
                                        300, 501 -> "二维码已过期"
                                        else -> "等待扫码…"
                                    }
                                    if (code == 300 || code == 501) break
                                }
                            } catch (e: Exception) {
                                status = "失败：${e.message}"
                            }
                            busy = false
                        }
                    }) { Text("微信登录") }
                }
                if (loginUrl.isNotEmpty()) {
                    Text(loginUrl, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    TextButton(onClick = { copyText(context, loginUrl) }) { Text("复制登录链接") }
                }
                if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("关闭") } }
    )
}

@Composable
fun ModelsScreen(app: App) {
    var models by remember { mutableStateOf(listOf<String>()) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("模型", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Button(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    status = "加载中…"
                    try {
                        val account = app.accounts.usables().firstOrNull()
                        if (account == null) {
                            status = "没有可用账号"
                        } else {
                            models = withContext(Dispatchers.IO) { Upstream.models(account.token) }
                            status = "共 ${models.size} 个模型"
                        }
                    } catch (e: Exception) {
                        status = "失败：${e.message}"
                    }
                    busy = false
                }
            }) { Text("拉取") }
        }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
        if (result.isNotEmpty()) Text(result, style = MaterialTheme.typography.bodySmall)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(models) { model ->
                SectionCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(model, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            app.settings.defaultModel = model
                        }) { Text(if (app.settings.defaultModel == model) "默认" else "设为默认") }
                        TextButton(enabled = !busy, onClick = {
                            scope.launch {
                                busy = true
                                result = "测试 $model …"
                                val account = app.accounts.usables().firstOrNull()
                                if (account == null) {
                                    result = "没有可用账号"
                                } else {
                                    val started = System.currentTimeMillis()
                                    try {
                                        val payload = JSONObject()
                                            .put("model", model)
                                            .put("stream", true)
                                            .put(
                                                "messages",
                                                JSONArray().put(
                                                    JSONObject().put("role", "user").put("content", "1")
                                                )
                                            )
                                            .put("max_tokens", 1)
                                        val elapsed = withContext(Dispatchers.IO) {
                                            Upstream.chat(account.token, payload.toString(), true).use { response ->
                                                if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
                                                Sse.aggregate(response.body!!.source(), model)
                                            }
                                            System.currentTimeMillis() - started
                                        }
                                        result = "$model 正常，${elapsed}ms"
                                    } catch (e: Exception) {
                                        result = "$model 失败：${e.message}"
                                    }
                                }
                                busy = false
                            }
                        }) { Text("测试") }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(app: App) {
    val context = LocalContext.current
    var developerClicks by remember { mutableStateOf(0) }
    var pinDialog by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    val settings = app.settings
    var refresh by remember { mutableStateOf(0) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("设置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        SectionCard("监听") {
            SwitchRow("绑定 0.0.0.0", "开启后局域网可访问", settings.bindAll) {
                settings.bindAll = it
                refresh++
            }
            SwitchRow("本机免鉴权", "仅 127.0.0.1 生效", settings.localNoAuth) {
                settings.localNoAuth = it
                refresh++
            }
            SwitchRow("启用 sk 鉴权", "关闭后任何人可调用", settings.skEnabled) {
                settings.skEnabled = it
                refresh++
            }
            Text("默认 sk：${settings.defaultKey}", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { copyText(context, settings.defaultKey) }) { Text("复制 sk") }
        }

        SectionCard("接口") {
            SwitchRow("启用 /v1/responses", "默认关闭", settings.responsesEnabled) {
                settings.responsesEnabled = it
                refresh++
            }
            SwitchRow("未知模型回落默认", null, settings.fallbackUnknown) {
                settings.fallbackUnknown = it
                refresh++
            }
            SwitchRow("失败自动换号重试", "默认关闭", settings.autoRetry) {
                settings.autoRetry = it
                refresh++
            }
        }

        SectionCard("保活") {
            SwitchRow("保持唤醒 (wakelock)", "参考 Termux", settings.wakeLock) {
                settings.wakeLock = it
                refresh++
            }
            SwitchRow("无声音频", null, settings.silentAudio) {
                settings.silentAudio = it
                refresh++
            }
            SwitchRow("1px 悬浮窗", "需要悬浮窗权限", settings.pixelWindow) {
                settings.pixelWindow = it
                refresh++
            }
        }

        SectionCard("安全") {
            SwitchRow("应用锁", "PIN + 设备解锁", settings.appLock) {
                settings.appLock = it
                if (it && settings.pinHash.isEmpty()) pinDialog = true
                refresh++
            }
            TextButton(onClick = { pinDialog = true }) { Text("设置 / 修改 PIN") }
        }

        SectionCard("导出") {
            Button(onClick = {
                copyText(context, app.accounts.export())
            }) { Text("复制账号 JSON") }
        }

        TextButton(onClick = {
            developerClicks++
            if (developerClicks >= 7) {
                settings.developer = true
                developerClicks = 0
            }
        }) {
            Text("版本 0.1.0" + if (settings.developer) " · 开发者模式" else "")
        }
    }

    if (pinDialog) {
        AlertDialog(
            onDismissRequest = { pinDialog = false },
            title = { Text("设置 PIN") },
            text = {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    label = { Text("至少 4 位") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pin.length >= 4) {
                        settings.pinHash = Crypto.sha256(pin)
                        settings.appLock = true
                        pin = ""
                        pinDialog = false
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { pinDialog = false }) { Text("取消") } }
        )
    }
}
