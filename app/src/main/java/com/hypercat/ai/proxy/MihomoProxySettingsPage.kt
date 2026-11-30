package com.hypercat.ai.proxy

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Composable
fun MihomoProxySettingsPage(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val runtime by ProxyRuntimeStore.state.collectAsState()
    var subscriptionUrl by remember { mutableStateOf(ProxyProfileStore.subscriptionUrl(context)) }
    var hasProfile by remember { mutableStateOf(ProxyProfileStore.hasProfile(context)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var trafficMode by remember { mutableStateOf(ProxyTrafficScopeStore.mode(context)) }
    var selectedPackages by remember { mutableStateOf(ProxyTrafficScopeStore.selectedPackages(context)) }
    val installedApps = remember(context) { ProxyTrafficScopeStore.launchableApps(context) }

    val vpnConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            MihomoVpnService.start(context)
        } else {
            message = "你取消了 Android VPN 授权，代理没有启动。"
        }
    }

    fun startVpn() {
        val consent = VpnService.prepare(context)
        if (consent == null) MihomoVpnService.start(context)
        else vpnConsentLauncher.launch(consent)
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            message = "正在导入并检查配置文件…"
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { ProxyProfileStore.importDocument(context, uri) }
                }.onSuccess {
                    hasProfile = true
                    message = "配置文件已导入。启动时还会由 mihomo 执行完整配置校验。"
                }.onFailure {
                    message = "导入失败：${it.message ?: "文件读取错误"}"
                }
                busy = false
            }
        }
    }

    val isConnected = runtime.status == ProxyRuntimeStatus.CONNECTED
    val isWorking = busy || runtime.status == ProxyRuntimeStatus.STARTING || runtime.status == ProxyRuntimeStatus.STOPPING

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Clash / Mihomo", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(
                        when (runtime.status) {
                            ProxyRuntimeStatus.CONNECTED -> "已连接"
                            ProxyRuntimeStatus.STARTING -> "启动中"
                            ProxyRuntimeStatus.STOPPING -> "断开中"
                            ProxyRuntimeStatus.ERROR -> "异常"
                            else -> "未连接"
                        },
                        color = when (runtime.status) {
                            ProxyRuntimeStatus.CONNECTED -> MaterialTheme.colorScheme.primary
                            ProxyRuntimeStatus.ERROR -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    runtime.detail,
                    fontSize = 12.sp,
                    color = if (runtime.status == ProxyRuntimeStatus.ERROR) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (runtime.status == ProxyRuntimeStatus.ERROR) {
                    Text(
                        "请记录以上完整错误信息；本版本会标明失败发生在哪个启动阶段。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (isWorking) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                        Text("正在处理，请稍候…", fontSize = 11.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { startVpn() },
                        enabled = !isConnected && !isWorking && hasProfile,
                        modifier = Modifier.weight(1f)
                    ) { Text("启动代理") }
                    OutlinedButton(
                        onClick = { MihomoVpnService.stop(context) },
                        enabled = isConnected || runtime.status == ProxyRuntimeStatus.ERROR,
                        modifier = Modifier.weight(1f)
                    ) { Text("断开代理") }
                }
            }
        }

        if (isConnected) {
            ProxyNodeSelector()
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("代理节点选择", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "节点选择入口已放在这里。请先成功启动代理；连接后会自动读取配置中的代理组和节点，可手动切换并测试延迟。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Text("配置管理", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = subscriptionUrl,
            onValueChange = { subscriptionUrl = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Clash 订阅 HTTPS 地址") },
            placeholder = { Text("https://example.com/subscribe?...") },
            singleLine = true
        )
        Button(
            onClick = {
                busy = true
                message = "正在下载订阅…"
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) { ProxyProfileStore.updateSubscription(context, subscriptionUrl) }
                    }.onSuccess {
                        hasProfile = true
                        message = "订阅更新成功，已保存到应用私有目录。"
                    }.onFailure {
                        message = "订阅更新失败：${it.message ?: "网络错误"}"
                    }
                    busy = false
                }
            },
            enabled = !busy && subscriptionUrl.isNotBlank() && !isConnected,
            modifier = Modifier.fillMaxWidth()
        ) { Text("更新订阅") }
        OutlinedButton(
            onClick = { importLauncher.launch(arrayOf("*/*")) },
            enabled = !busy && !isConnected,
            modifier = Modifier.fillMaxWidth()
        ) { Text("从本机导入 YAML 配置") }

        Text(
            if (hasProfile) "已检测到本地配置文件" else "尚未导入配置。请先填写订阅地址并更新，或导入 Clash/Mihomo YAML 文件。",
            color = if (hasProfile) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp
        )
        if (message.isNotBlank()) {
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }

        Text("流量范围", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "选择哪些应用的网络流量经过 Mihomo。更改后请保存；如果代理正在运行，需要断开并重新启动才能应用新范围。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            lineHeight = 16.sp
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { trafficMode = ProxyTrafficMode.HYPERCAT_ONLY }) {
                RadioButton(selected = trafficMode == ProxyTrafficMode.HYPERCAT_ONLY, onClick = { trafficMode = ProxyTrafficMode.HYPERCAT_ONLY })
                Column {
                    Text("仅 HyperCat AI", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Text("只有模型请求、Agent 搜索和应用内网络走代理。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { trafficMode = ProxyTrafficMode.ALL_APPS }) {
                RadioButton(selected = trafficMode == ProxyTrafficMode.ALL_APPS, onClick = { trafficMode = ProxyTrafficMode.ALL_APPS })
                Column {
                    Text("全部应用", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Text("手机应用流量均经过 VPN/Mihomo。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { trafficMode = ProxyTrafficMode.SELECTED_APPS }) {
                RadioButton(selected = trafficMode == ProxyTrafficMode.SELECTED_APPS, onClick = { trafficMode = ProxyTrafficMode.SELECTED_APPS })
                Column {
                    Text("指定应用", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Text("HyperCat AI 始终包含在内，另外勾选需要代理的应用。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (trafficMode == ProxyTrafficMode.SELECTED_APPS) {
            Text("选择需要代理的应用（${selectedPackages.size}）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                installedApps.forEach { app ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable {
                            selectedPackages = if (selectedPackages.contains(app.packageName)) selectedPackages - app.packageName
                            else selectedPackages + app.packageName
                        }.padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val iconBitmap = remember(app.packageName) { app.icon.toBitmap(48, 48).asImageBitmap() }
                        Image(bitmap = iconBitmap, contentDescription = app.label, modifier = Modifier.size(36.dp), contentScale = ContentScale.Fit)
                        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(app.label, fontSize = 12.sp, maxLines = 1)
                            Text(app.packageName, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Checkbox(
                            checked = selectedPackages.contains(app.packageName),
                            onCheckedChange = { checked ->
                                selectedPackages = if (checked) selectedPackages + app.packageName else selectedPackages - app.packageName
                            }
                        )
                    }
                }
            }
            if (installedApps.isEmpty()) {
                Text("没有找到可启动的已安装应用。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Button(
            onClick = {
                ProxyTrafficScopeStore.save(context, trafficMode, selectedPackages)
                message = if (isConnected) {
                    MihomoVpnService.stop(context)
                    "流量范围已保存。代理正在断开，请断开完成后重新启动代理，新范围才会生效。"
                } else {
                    "流量范围已保存，下次启动代理时生效。"
                }
            },
            enabled = !busy && !isWorking,
            modifier = Modifier.fillMaxWidth()
        ) { Text("保存流量范围") }
        Text(
            "首次启动会弹出 Android 系统 VPN 授权窗口。代理运行期间，系统状态栏会显示 VPN 图标及持续通知。请仅导入可信服务商的订阅或配置文件。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )
        Text(
            "开源许可：本功能包含 libmihomo-android v0.3.1 / Mihomo v1.19.28，采用 GPL-3.0 授权，按原样提供，不附带任何明示或默示保证。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )
        Text(
            "查看 GPL-3.0 许可证全文",
            color = MaterialTheme.colorScheme.primary,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 2.dp).clickable {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.gnu.org/licenses/gpl-3.0.txt")))
                }
            }
        )
        Text(
            "查看 libmihomo-android 对应源代码",
            color = MaterialTheme.colorScheme.primary,
            fontSize = 11.sp,
            modifier = Modifier.clickable {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/oviron/libmihomo-android/tree/v0.3.1")))
                }
            }
        )
    }
}
