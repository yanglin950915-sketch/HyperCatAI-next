package com.hypercat.ai.proxy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

private data class MihomoProxyGroup(
    val name: String,
    val type: String,
    val selected: String,
    val nodes: List<String>
)

private suspend fun loadMihomoProxyGroups(): List<MihomoProxyGroup> = withContext(Dispatchers.IO) {
    val response = MihomoCore.invoke("getProxies")
    val raw = response.opt("data")?.toString().orEmpty()
    val root = JSONObject(raw)
    val proxies = root.optJSONObject("proxies") ?: JSONObject()
    val result = mutableListOf<MihomoProxyGroup>()
    val keys = proxies.keys()
    while (keys.hasNext()) {
        val name = keys.next()
        val item = proxies.optJSONObject(name) ?: continue
        val type = item.optString("type")
        val all = item.optJSONArray("all") ?: continue
        val nodes = (0 until all.length()).mapNotNull { index ->
            all.optString(index).takeIf { it.isNotBlank() }
        }
        if (nodes.isEmpty()) continue
        if (type.equals("Selector", true) ||
            type.equals("URLTest", true) ||
            type.equals("Fallback", true) ||
            type.equals("LoadBalance", true)
        ) {
            result += MihomoProxyGroup(name, type, item.optString("now"), nodes)
        }
    }
    result.sortedBy { it.name.lowercase() }
}

private suspend fun changeMihomoProxy(group: String, proxy: String) {
    val params = JSONObject()
        .put("group-name", group)
        .put("proxy-name", proxy)
    withContext(Dispatchers.IO) {
        MihomoCore.invoke("changeProxy", params.toString())
    }
}

private suspend fun testMihomoProxyDelay(proxy: String): Int = withContext(Dispatchers.IO) {
    val params = JSONObject()
        .put("proxy-name", proxy)
        .put("test-url", "https://www.gstatic.com/generate_204")
        .put("timeout", 8000)
    val result = MihomoCore.invoke("testDelay", params.toString())
    result.optInt("data", -1)
}

private data class MihomoTrafficSnapshot(val uploadRate: Long, val downloadRate: Long, val uploadTotal: Long, val downloadTotal: Long)

private fun parseTrafficValue(json: String, vararg keys: String): Long {
    val value = JSONObject(json)
    for (key in keys) if (value.has(key) && !value.isNull(key)) return value.optDouble(key, 0.0).toLong().coerceAtLeast(0L)
    return 0L
}

private suspend fun readMihomoTraffic(): MihomoTrafficSnapshot = withContext(Dispatchers.IO) {
    val current = MihomoNativeBridge.getTraffic()
    val total = MihomoNativeBridge.getTotalTraffic()
    MihomoTrafficSnapshot(
        parseTrafficValue(current, "up", "upload", "uploadRate"),
        parseTrafficValue(current, "down", "download", "downloadRate"),
        parseTrafficValue(total, "upTotal", "up", "upload", "uploadTotal"),
        parseTrafficValue(total, "downTotal", "down", "download", "downloadTotal")
    )
}

private fun formatTrafficBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024.0 && unit < units.lastIndex) { value /= 1024.0; unit++ }
    return String.format(Locale.getDefault(), if (value >= 100.0) "%.0f %s" else "%.1f %s", value, units[unit])
}

@Composable
private fun MihomoTrafficWindow(traffic: MihomoTrafficSnapshot, history: List<Pair<Long, Long>>, error: String) {
    val downloadColor = MaterialTheme.colorScheme.primary
    val uploadColor = MaterialTheme.colorScheme.tertiary
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("流量使用情况", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Text("实时 · 每秒刷新", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("↓ 下载速度", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    Text("${formatTrafficBytes(traffic.downloadRate)}/s", color = downloadColor, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text("累计 ${formatTrafficBytes(traffic.downloadTotal)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
                Column(Modifier.weight(1f)) {
                    Text("↑ 上传速度", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    Text("${formatTrafficBytes(traffic.uploadRate)}/s", color = uploadColor, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text("累计 ${formatTrafficBytes(traffic.uploadTotal)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
            Text("流量视窗 · 最近 60 秒", fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelMedium)
            Canvas(Modifier.fillMaxWidth().height(92.dp)) {
                if (history.size > 1) {
                    val maxValue = history.maxOf { maxOf(it.first, it.second) }.coerceAtLeast(1L).toFloat()
                    val xStep = size.width / (history.size - 1).toFloat()
                    fun point(index: Int, value: Long) = Offset(index * xStep, size.height - (value.toFloat() / maxValue * (size.height - 8f)) - 4f)
                    for (index in 1 until history.size) {
                        drawLine(downloadColor, point(index - 1, history[index - 1].second), point(index, history[index].second), strokeWidth = 3f)
                        drawLine(uploadColor, point(index - 1, history[index - 1].first), point(index, history[index].first), strokeWidth = 3f)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("● 下载", color = downloadColor, style = MaterialTheme.typography.labelSmall)
                Text("● 上传", color = uploadColor, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                Text("累计值为本次内核运行期间", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            if (error.isNotBlank()) Text("流量统计暂不可用：$error", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun ProxyNodeSelector(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf<List<MihomoProxyGroup>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var selectedLoading by remember { mutableStateOf("") }
    val delays = remember { mutableStateMapOf<String, Int>() }
    var traffic by remember { mutableStateOf(MihomoTrafficSnapshot(0L, 0L, 0L, 0L)) }
    var trafficError by remember { mutableStateOf("") }
    val trafficHistory = remember { mutableStateListOf<Pair<Long, Long>>() }

    fun refresh() {
        scope.launch {
            loading = true
            message = ""
            runCatching { loadMihomoProxyGroups() }
                .onSuccess {
                    groups = it
                    if (it.isEmpty()) message = "内核没有返回可手动选择的代理组。请确认订阅配置包含 proxy-groups。"
                }
                .onFailure { message = "读取代理组失败：${it.message ?: "未知错误"}" }
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        while (true) {
            runCatching { readMihomoTraffic() }
                .onSuccess { sample ->
                    traffic = sample
                    trafficError = ""
                    trafficHistory.add(sample.uploadRate to sample.downloadRate)
                    while (trafficHistory.size > 60) trafficHistory.removeAt(0)
                }
                .onFailure { trafficError = it.message ?: "读取内核流量数据失败" }
            delay(1_000L)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MihomoTrafficWindow(traffic, trafficHistory, trafficError)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("代理节点选择", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (loading) "正在刷新…" else "刷新",
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(enabled = !loading) { refresh() }.padding(4.dp)
            )
        }
        if (loading && groups.isEmpty()) CircularProgressIndicator()
        groups.forEach { group ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(group.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${group.type} · 当前：${group.selected.ifBlank { "未选择" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    group.nodes.forEach { node ->
                        val isSelected = node == group.selected
                        val key = "${group.name}::${node}"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = selectedLoading.isBlank() && !isSelected) {
                                    scope.launch {
                                        selectedLoading = key
                                        message = ""
                                        runCatching { changeMihomoProxy(group.name, node) }
                                            .onSuccess {
                                                message = "已切换到：$node"
                                                refresh()
                                            }
                                            .onFailure { message = "切换失败：${it.message ?: "未知错误"}" }
                                        selectedLoading = ""
                                    }
                                }
                                .padding(vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    (if (isSelected) "✓ " else "") + node,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                                val delay = delays[key]
                                if (delay != null) {
                                    Text(
                                        if (delay >= 0) "${delay} ms" else "延迟测试失败",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (selectedLoading == key) {
                                CircularProgressIndicator()
                            } else {
                                Text(
                                    if (isSelected) "当前使用" else "切换",
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "测试延迟",
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.clickable(enabled = selectedLoading.isBlank()) {
                                    scope.launch {
                                        selectedLoading = "test:$key"
                                        val delay = runCatching { testMihomoProxyDelay(node) }.getOrDefault(-1)
                                        delays[key] = delay
                                        selectedLoading = ""
                                    }.let { }
                                }.padding(vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }
        if (message.isNotBlank()) {
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "选择操作直接交给 Mihomo 内核执行，不需要重新更新订阅或重启 VPN。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
    }
}
