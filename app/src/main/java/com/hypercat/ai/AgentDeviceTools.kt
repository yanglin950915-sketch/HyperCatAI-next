package com.hypercat.ai

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import android.location.LocationListener
import android.location.Location
import android.location.Geocoder
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object AgentDeviceTools {
    /** Recognize supported device actions in user wording and model-generated tool arguments. */
    fun isDeviceActionRequest(text: String): Boolean = normalizedDeviceCommand(text) != null

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasPreciseLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun freshestRecentLocation(context: Context, precise: Boolean): Location? {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val now = System.currentTimeMillis()
        val providers = if (precise) listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            else listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        return providers.mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .filter { it.latitude.isFinite() && it.longitude.isFinite() && now - it.time in 0L..600_000L }
            .maxByOrNull { it.time }
    }

    private suspend fun requestSingleLocation(manager: LocationManager, provider: String): Location? =
        withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<Location?> { continuation ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (continuation.isActive) continuation.resume(location)
                        runCatching { manager.removeUpdates(this) }
                    }
                    override fun onProviderDisabled(name: String) {
                        if (continuation.isActive) continuation.resume(null)
                        runCatching { manager.removeUpdates(this) }
                    }
                    override fun onProviderEnabled(name: String) = Unit
                    @Deprecated("Deprecated in Android")
                    override fun onStatusChanged(providerName: String?, status: Int, extras: android.os.Bundle?) = Unit
                }
                continuation.invokeOnCancellation { runCatching { manager.removeUpdates(listener) } }
                try {
                    manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                } catch (_: SecurityException) {
                    if (continuation.isActive) continuation.resume(null)
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }

    private suspend fun currentDeviceLocation(context: Context): Location? {
        // Android approximate location can be deliberately displaced to another city.
        // Require a fresh precise fix for city-level weather; never use cached coordinates.
        if (!hasPreciseLocationPermission(context)) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        for (provider in providers) {
            val enabled = runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
            if (!enabled) continue
            val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                withTimeoutOrNull(15_000L) {
                    suspendCancellableCoroutine<Location?> { continuation ->
                        try {
                            manager.getCurrentLocation(provider, null, context.mainExecutor) { result ->
                                if (continuation.isActive) continuation.resume(result)
                            }
                        } catch (_: SecurityException) { if (continuation.isActive) continuation.resume(null) }
                          catch (_: Exception) { if (continuation.isActive) continuation.resume(null) }
                    }
                }
            } else requestSingleLocation(manager, provider)
            if (location != null && location.latitude.isFinite() && location.longitude.isFinite() &&
                location.latitude in -90.0..90.0 && location.longitude in -180.0..180.0 &&
                System.currentTimeMillis() - location.time in 0L..120_000L) return location
        }
        return null
    }

    private fun resolveNamedAddress(geocoder: Geocoder, requestedPlace: String): android.location.Address? {
        val query = requestedPlace.trim().replace(Regex("\\s+"), "")
        if (query.isBlank()) return null
        @Suppress("DEPRECATION")
        val candidates = geocoder.getFromLocationName(requestedPlace.trim(), 8).orEmpty()
        fun normalize(value: String) = value.replace(Regex("[\\s,，省市区县特别行政区]"), "")
        val target = normalize(query)
        return candidates.mapNotNull { address ->
            val parts = buildList {
                address.featureName?.let(::add)
                address.subLocality?.let(::add)
                address.locality?.let(::add)
                address.subAdminArea?.let(::add)
                address.adminArea?.let(::add)
                address.countryName?.let(::add)
                for (i in 0 until address.maxAddressLineIndex + 1) address.getAddressLine(i)?.let(::add)
            }
            val combined = normalize(parts.joinToString(""))
            val score = when {
                parts.any { normalize(it) == target } -> 100
                combined.contains(target) -> 90
                parts.any { target.contains(normalize(it)) && normalize(it).length >= 2 } -> 65
                else -> 0
            }
            if (score == 0) null else score to address
        }.maxByOrNull { it.first }?.second
    }

    fun normalizedDeviceCommand(text: String): String? {
        val value = text.trim()
            .replace(Regex("^[，,。.!！?？\\s]*(?:请问|麻烦帮我|请帮我|帮我|麻烦|请)+"), "")
            .replace(Regex("[，。！？、,.!?；;]+$"), "")
            .trim()
        val lower = value.lowercase(Locale.ROOT)
        return when {
            value.contains("返回上一页") || value == "返回" || value == "后退" || value.contains("返回上一级") ||
                value.contains("关闭当前页面") || value.contains("退出当前页面") -> "返回"
            value.contains("回到桌面") || value.contains("返回桌面") || value == "主页" || value.contains("返回主屏") || value.contains("回到主屏幕") ||
                lower in setOf("home", "go_home") -> "回到桌面"
            value.contains("最近任务") || value.contains("多任务界面") || lower in setOf("recents", "recent_apps") -> "最近任务"
            value.contains("下拉通知栏") || value.contains("打开通知栏") || value.contains("通知中心") ||
                lower in setOf("notifications", "open_notifications") -> "下拉通知栏"
            value.contains("快捷设置") || value.contains("快速设置") || value.contains("控制中心") ||
                lower in setOf("quick_settings", "open_quick_settings") -> "打开快速设置"
            value.contains("向上滑动") || value.contains("向上滚动") || value == "上滑" || lower in setOf("swipe_up", "scroll_up") -> "向上滑动"
            value.contains("向下滑动") || value.contains("向下滚动") || value == "下滑" || lower in setOf("swipe_down", "scroll_down") -> "向下滑动"
            value.contains("向左滑动") || value.contains("左滑") || lower == "swipe_left" -> "向左滑动"
            value.contains("向右滑动") || value.contains("右滑") || lower == "swipe_right" -> "向右滑动"
            (value.contains("打开") && value.contains("设置")) || value == "系统设置" || lower in setOf("open_settings", "settings") -> "打开设置"
            value.contains("打开网络设置") || value.contains("打开 wifi 设置") || value.contains("打开无线网络设置") || lower in setOf("open_wifi_settings", "wifi_settings") -> "打开网络设置"
            value.contains("打开蓝牙设置") || lower in setOf("open_bluetooth_settings", "bluetooth_settings") -> "打开蓝牙设置"
            value.startsWith("点击") || value.startsWith("点按") || value.startsWith("按下") || lower.startsWith("tap:") -> value
            (value.startsWith("打开") || value.startsWith("启动")) && value.length > 2 -> "打开应用:" + value.substring(2).trim()
            else -> null
        }
    }

    fun verifyDeviceAction(command: String, output: String): Boolean {
        val normalized = normalizedDeviceCommand(command) ?: return false
        if (normalized == "打开设置" || normalized == "打开网络设置" || normalized == "打开蓝牙设置") return output.startsWith("已打开")
        if (normalized.startsWith("打开应用:")) return output.startsWith("已打开应用：")
        return output.startsWith("已执行手机操作：") && HyperCatAccessibilityService.verifyLastAction(normalized)
    }

    private fun openInstalledApp(context: Context, requestedName: String): String {
        val query = requestedName.trim()
        if (query.isBlank()) return "请提供要打开的应用名称。"
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = runCatching { context.packageManager.queryIntentActivities(launcher, 0) }
            .getOrDefault(emptyList())
            .mapNotNull { info ->
                val label = info.loadLabel(context.packageManager)?.toString()?.trim().orEmpty()
                if (label.isBlank()) null else label to info.activityInfo.packageName
            }
        val exact = matches.filter { it.first.equals(query, ignoreCase = true) }
        val candidates = if (exact.isNotEmpty()) exact else matches.filter {
            it.first.contains(query, ignoreCase = true) || query.contains(it.first, ignoreCase = true)
        }
        val unique = candidates.distinctBy { it.second }
        if (unique.isEmpty()) return "没有找到名称为“$query”的已安装应用。请确认应用已安装，或提供更准确的应用名称。"
        if (unique.size > 1) return "找到多个名称相近的应用：${unique.take(5).joinToString("、") { it.first }}。请指定完整应用名称。"
        val app = unique.first()
        return try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(app.second)
                ?: return "应用“${app.first}”没有可启动的主界面。"
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            "已打开应用：${app.first}"
        } catch (_: Exception) {
            "启动应用“${app.first}”失败，请检查系统是否限制了应用启动。"
        }
    }
    fun handleSystemAction(context: Context, text: String): String? {
        val value = text.trim()
        val alarm = Regex("(?:设置|添加|帮我)?(?:一个)?(?:闹钟|提醒我)(?:在|到|为)?\\s*(上午|下午|晚上)?\\s*(\\d{1,2})(?:[:：点时](\\d{1,2})分?)?").find(value)
        if (alarm != null) {
            var hour = alarm.groupValues[2].toIntOrNull() ?: return "没有识别出闹钟时间，请说例如：明天早上 7:30 叫我起床。"
            val minute = alarm.groupValues[3].toIntOrNull() ?: 0
            if (hour !in 0..23 || minute !in 0..59) return "闹钟时间无效，请重新说出小时和分钟。"
            when (alarm.groupValues[1]) {
                "下午", "晚上" -> if (hour in 1..11) hour += 12
                "上午" -> if (hour == 12) hour = 0
            }
            val label = value.substringAfter("闹钟", "").substringAfter("叫我", "HyperCat AI 闹钟").trim().ifBlank { "HyperCat AI 闹钟" }.take(40)
            val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, label)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return try {
                context.startActivity(intent)
                "已打开系统闹钟确认页面：${hour}:${minute.toString().padStart(2, '0')}。请在系统页面确认保存。"
            } catch (_: Exception) { "无法打开系统闹钟应用，请确认设备已安装闹钟应用。" }
        }

        if (listOf("日历", "日程", "会议", "日历事件").any { value.contains(it) } &&
            listOf("创建", "添加", "安排", "设置", "新建").any { value.contains(it) }) {
            val title = value.substringAfter("日历", "").substringAfter("日程", "").trim()
                .ifBlank { value.removePrefix("帮我").take(60) }.take(80)
            val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.Events.DESCRIPTION, "由 HyperCat AI 创建，请确认时间和日历后保存。")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return try {
                context.startActivity(intent)
                "已打开系统日历新建事件页面，并填入标题。请核对日期、时间和日历后保存。"
            } catch (_: Exception) { "无法打开日历应用，请先安装或启用系统日历。" }
        }

        val deviceCommand = normalizedDeviceCommand(value)
        if (deviceCommand != null) {
            if (deviceCommand.startsWith("打开应用:")) return openInstalledApp(context, deviceCommand.removePrefix("打开应用:"))
            val settingsAction = when (deviceCommand) {
                "打开设置" -> android.provider.Settings.ACTION_SETTINGS
                "打开网络设置" -> android.provider.Settings.ACTION_WIFI_SETTINGS
                "打开蓝牙设置" -> android.provider.Settings.ACTION_BLUETOOTH_SETTINGS
                else -> null
            }
            if (settingsAction != null) {
                return try {
                    context.startActivity(Intent(settingsAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    val page = when (deviceCommand) { "打开网络设置" -> "网络设置"; "打开蓝牙设置" -> "蓝牙设置"; else -> "系统设置" }
                    "已打开${page}页面。"
                } catch (_: Exception) { "无法打开对应的系统设置页面，请检查 Android 系统是否提供该页面。" }
            }
            if (!HyperCatAccessibilityService.isEnabled()) {
                return "无障碍服务当前未连接。请在系统设置中确认已启用 HyperCat AI 手机操作服务；如果刚启用，请返回应用后重试。"
            }
            return if (HyperCatAccessibilityService.executeCommand(deviceCommand)) "已执行手机操作：$deviceCommand"
            else "无障碍服务已连接，但当前页面未能执行“$deviceCommand”。请确认页面可交互后重试。"
        }
        return null
    }

    fun extractWeatherPlace(text: String): String {
        var place = text.trim()
        // Remove conversational greetings only at the beginning, before extracting the place.
        // This prevents phrases such as "你好，今天新加坡天气怎么样" from becoming "你好新加坡".
        place = place.replace(
            Regex("(?i)^\\s*(?:(?:你好|您好|嗨|哈喽|hello|hi|早上好|下午好|晚上好)[呀啊喂，,。.!！?？\\s]*)+"),
            ""
        )
        place = place.replace(
            Regex("^\\s*(?:(?:请问|麻烦问一下|麻烦帮我|请帮我|帮我|我想知道|我想查询|我想查)[，,。.!！?？\\s]*)+"),
            ""
        )
        listOf(
            "帮我查询", "帮我查一下", "帮我查", "查询一下", "查询", "查一下", "查下",
            "告诉我", "我想知道", "我想查", "看看", "现在", "今天", "明天", "后天",
            "天气预报", "天气", "气温", "温度", "多少度", "怎么样", "如何", "的天气", "的",
            "附近", "当地", "这边", "吧", "呢", "吗"
        ).sortedByDescending { it.length }.forEach { place = place.replace(it, "") }
        place = place.replace(Regex("[，。！？、,.!?：:;；\\s]"), "").trim()
        return place.takeIf { it.length >= 2 && it.any { c -> c.isLetter() } }.orEmpty()
    }

    private fun encode(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")

    suspend fun currentWeatherWithFallback(
        context: Context,
        requestedPlace: String? = null,
        modelWeatherFallback: (suspend (String) -> String)? = null
    ): String {
        val prefs = context.getSharedPreferences("hypercat_agent_config", Context.MODE_PRIVATE)
        val selected = prefs.getString("weather_provider", "openmeteo") ?: "openmeteo"
        val primary = currentWeather(context, requestedPlace, selected)
        if (!isWeatherFailure(primary)) return primary
        val fallback = if (selected == "openmeteo") primary else currentWeather(context, requestedPlace, "openmeteo")
        if (!isWeatherFailure(fallback)) {
            return if (selected == "openmeteo") fallback else
                fallback + "\n备用来源：Open-Meteo（首选天气服务不可用后自动切换）"
        }

        // Only call the reasoning model after obtaining live web-search evidence.
        // A plain completion request without search results must never invent current conditions.
        if (modelWeatherFallback != null) {
            val evidence = searchCurrentWeather(context, requestedPlace)
            if (evidence != null) {
                val summary = runCatching { modelWeatherFallback(evidence) }.getOrNull()
                if (!summary.isNullOrBlank()) {
                    return summary.trim() + "\n数据来源：Agent 联网搜索（DuckDuckGo 搜索结果）" +
                        "\n参考来源：\n" + evidence.substringAfter("搜索结果：").take(1800)
                }
            }
        }

        val deviceHandoff = openDeviceWeatherApp(context)
        return (deviceHandoff ?: "当前天气服务均不可用，且未检测到可打开的手机天气应用。") +
            "\n天气服务诊断：${primary.take(150)}" +
            (if (selected == "openmeteo") "" else "\nOpen-Meteo 备用查询：${fallback.take(150)}") +
            "\n联网搜索未能取得可用天气证据，或当前没有配置可用的 Agent 模型。"
    }

    private suspend fun searchCurrentWeather(context: Context, requestedPlace: String?): String? = withContext(Dispatchers.IO) {
        val place = requestedPlace?.trim()?.takeIf { it.isNotBlank() } ?: run {
            if (!hasPreciseLocationPermission(context)) return@withContext null
            val location = currentDeviceLocation(context) ?: return@withContext null
            val address = runCatching {
                @Suppress("DEPRECATION")
                Geocoder(context, Locale.getDefault()).getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()
            }.getOrNull() ?: return@withContext null
            listOf(address.adminArea, address.locality, address.subLocality)
                .filterNotNull().filter { it.isNotBlank() }.distinct().joinToString("")
                .ifBlank { return@withContext null }
        }
        try {
            val query = encode("current weather $place today temperature forecast")
            val connection = (URL("https://html.duckduckgo.com/html/?q=$query").openConnection() as HttpURLConnection)
            try {
                connection.connectTimeout = 10000
                connection.readTimeout = 12000
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                connection.setRequestProperty("Accept", "text/html")
                val code = connection.responseCode
                if (code !in 200..299) return@withContext null
                val html = connection.inputStream.bufferedReader().use { it.readText() }.take(900_000)
                fun clean(value: String): String = value
                    .replace(Regex("(?is)<script.*?</script>|<style.*?</style>"), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "'")
                    .replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">")
                    .replace(Regex("\\s+"), " ").trim()
                val titleMatches = Regex("""(?is)<a[^>]*class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""").findAll(html).toList()
                val snippets = Regex("""(?is)<(?:a|div)[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</(?:a|div)>""").findAll(html).map { clean(it.groupValues[1]) }.toList()
                val entries = titleMatches.take(5).mapIndexedNotNull { index, match ->
                    val title = clean(match.groupValues[2])
                    val rawUrl = match.groupValues[1].replace("&amp;", "&")
                    val url = if (rawUrl.startsWith("//")) "https:$rawUrl" else rawUrl
                    val snippet = snippets.getOrNull(index).orEmpty()
                    if (title.isBlank() || snippet.length < 20 || !url.startsWith("http")) null
                    else "$title：$snippet（$url）"
                }
                if (entries.isEmpty()) null else "查询地点：$place\n搜索结果：\n" + entries.joinToString("\n")
            } finally { connection.disconnect() }
        } catch (_: Exception) { null }
    }

    private fun isWeatherFailure(result: String): Boolean {
        val value = result.trim()
        return value.startsWith("高德") || value.startsWith("彩云") || value.startsWith("Open-Meteo") ||
            value.startsWith("地点解析失败") || value.startsWith("无法可靠匹配") ||
            value.startsWith("无法获取当前") || value.startsWith("查询当前位置天气需要") ||
            value.startsWith("系统无法识别") || value.startsWith("地点坐标无效")
    }

    /** Android has no public cross-vendor weather-data API; this is an explicit app hand-off only. */
    fun openDeviceWeatherApp(context: Context): String? {
        val packages = listOf(
            "com.miui.weather2", "com.huawei.android.totemweather", "com.coloros.weather2",
            "com.oppo.weather", "com.sec.android.daemonapp", "com.google.android.apps.weather",
            "com.asus.weathertime", "com.vivo.weather"
        )
        for (packageName in packages) {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: continue
            return try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                "已切换到手机天气应用（设备天气应用）。Android 未提供统一接口读取其他天气应用的实时数据，请以天气应用内显示为准。"
            } catch (_: Exception) { null }
        }
        return null
    }

    suspend fun currentWeather(context: Context, requestedPlace: String? = null, providerOverride: String? = null): String = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("hypercat_agent_config", Context.MODE_PRIVATE)
        val configuredProvider = providerOverride ?: (prefs.getString("weather_provider", "openmeteo") ?: "openmeteo")
        val amapKey = prefs.getString("amap_weather_key", "").orEmpty().trim()
        val caiyunToken = prefs.getString("caiyun_weather_token", "").orEmpty().trim()
        // Weather requests are handled locally before the Agent model request. If an
        // optional provider has no credential configured, use no-key Open-Meteo and
        // the device's current location rather than returning a setup error.
        val provider = when {
            configuredProvider == "amap" && amapKey.isBlank() -> "openmeteo"
            configuredProvider == "caiyun" && caiyunToken.isBlank() -> "openmeteo"
            else -> configuredProvider
        }
        val weatherPlace = requestedPlace?.trim()?.takeIf { it.isNotBlank() }
        fun json(url: String): JSONObject {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15000; c.readTimeout = 15000
                c.setRequestProperty("Accept", "application/json")
                val code = c.responseCode
                val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw IllegalStateException("HTTP " + code + ": " + body.take(160))
                return JSONObject(body)
            } finally { c.disconnect() }
        }
        if (provider == "amap") {
            if (amapKey.isBlank()) return@withContext "高德天气尚未配置 API Key，请在设置 → 天气服务中填写。"
            val place = if (!weatherPlace.isNullOrBlank()) weatherPlace.trim() else {
                if (!hasLocationPermission(context))
                    return@withContext "查询当前位置天气需要位置权限，或直接告诉我城市/区县名称。"
                val loc = currentDeviceLocation(context)
                    ?: return@withContext "无法获取当前实时位置。请开启系统定位并稍后重试，或直接告诉我城市/区县名称。"
                val a = runCatching { @Suppress("DEPRECATION") Geocoder(context, Locale.CHINA).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull() }.getOrNull()
                listOf(a?.adminArea, a?.locality, a?.subLocality, a?.subAdminArea).filterNotNull().filter { it.isNotBlank() }.distinct().joinToString("")
                    .ifBlank { return@withContext "无法识别当前位置区域，请直接告诉我城市/区县名称。" }
            }
            return@withContext try {
                val g = json("https://restapi.amap.com/v3/geocode/geo?address=" + encode(place) + "&key=" + encode(amapKey))
                if (g.optString("status") != "1") return@withContext "高德无法识别区域：" + g.optString("info")
                val geo = g.optJSONArray("geocodes")?.optJSONObject(0) ?: return@withContext "没有找到区域：" + place
                val adcode = geo.optString("adcode")
                if (adcode.isBlank() || adcode == "100000") return@withContext "未取得有效市/区县编码，请补充更具体的区域名称。"
                val name = listOf(geo.optString("province"), geo.optString("city").ifBlank { geo.optString("district") }, geo.optString("district")).filter { it.isNotBlank() }.distinct().joinToString("")
                val w = json("https://restapi.amap.com/v3/weather/weatherInfo?city=" + encode(adcode) + "&extensions=all&key=" + encode(amapKey))
                if (w.optString("status") != "1") return@withContext "高德天气查询失败：" + w.optString("info")
                val live = w.optJSONArray("lives")?.optJSONObject(0)
                val casts = w.optJSONArray("forecasts")?.optJSONObject(0)?.optJSONArray("casts")
                val out = StringBuilder("天气区域：" + name)
                if (live != null) out.append("\n当前天气：" + live.optString("weather") + "，气温 " + live.optString("temperature") + "°C，湿度 " + live.optString("humidity") + "%")
                if (casts != null) {
                    out.append("\n未来天气预报：")
                    for (i in 0 until minOf(4, casts.length())) {
                        val d = casts.optJSONObject(i) ?: continue
                        out.append("\n" + d.optString("date") + "：白天" + d.optString("dayweather") + " " + d.optString("daytemp") + "°C；夜间" + d.optString("nightweather") + " " + d.optString("nighttemp") + "°C")
                    }
                }
                out.append("\n数据来源：高德地图天气服务").toString()
            } catch (e: Exception) { "高德天气查询失败：" + (e.message ?: "网络异常") }
        }
        if (provider == "caiyun" && caiyunToken.isBlank()) return@withContext "彩云天气尚未配置 Token，请在设置 → 天气服务中填写。"
        if (weatherPlace.isNullOrBlank() && !hasLocationPermission(context))
            return@withContext "查询当前位置天气需要位置权限，或直接告诉我城市/区县名称。"
        val geocoder = Geocoder(context, Locale.CHINA)
        val address = try {
            if (!weatherPlace.isNullOrBlank()) {
                resolveNamedAddress(geocoder, weatherPlace.trim())
            } else {
                val loc = currentDeviceLocation(context)
                    ?: return@withContext "无法获取当前实时位置。请开启系统定位并稍后重试，或直接告诉我城市/区县名称。"
                @Suppress("DEPRECATION")
                // Use the closest reverse-geocoded result; do not choose a farther candidate by field completeness.
                geocoder.getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
                    ?: return@withContext "系统无法识别当前坐标对应的城市，请检查定位服务后重试。"
            }
        } catch (e: Exception) { return@withContext "地点解析失败：" + (e.message ?: "系统地理编码不可用") }
            ?: return@withContext "无法可靠匹配地点“" + (weatherPlace ?: "当前位置") + "”。请补充省份、城市和区县名称，避免使用同名地区。"
        val lat = address.latitude
        val lon = address.longitude
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0)
            return@withContext "地点坐标无效，请重新提供城市或区县名称。"
        val placeName = listOf(address.adminArea, address.locality, address.subLocality, address.subAdminArea).filterNotNull().filter { it.isNotBlank() }.distinct().joinToString("").ifBlank { weatherPlace ?: "当前位置" }
        if (provider == "caiyun") {
            // WGS84 -> GCJ-02 conversion for mainland China, as required by Caiyun v2.x.
            fun transform(x: Double, y: Double, latitude: Boolean): Double {
                var v = if (latitude) -100.0 + 2*x + 3*y + 0.2*y*y + 0.1*x*y + 0.2*kotlin.math.sqrt(kotlin.math.abs(x)) else 300.0 + x + 2*y + 0.1*x*x + 0.1*x*y + 0.1*kotlin.math.sqrt(kotlin.math.abs(x))
                v += (20*kotlin.math.sin(6*x*Math.PI) + 20*kotlin.math.sin(2*x*Math.PI))*2/3
                v += (20*kotlin.math.sin(y*Math.PI) + 40*kotlin.math.sin(y/3*Math.PI))*2/3
                v += (if (latitude) 160*kotlin.math.sin(y/12*Math.PI) + 320*kotlin.math.sin(y*Math.PI/30) else 150*kotlin.math.sin(x/12*Math.PI) + 300*kotlin.math.sin(x/30*Math.PI))*2/3
                return v
            }
            val inChina = lon in 72.004..137.8347 && lat in 0.8293..55.8271
            val pair = if (!inChina) lon to lat else {
                val a = 6378245.0; val ee = 0.00669342162296594323
                val x = lon - 105.0; val y = lat - 35.0
                var dLat = transform(x,y,true); var dLon = transform(x,y,false)
                val rad = lat / 180 * Math.PI
                val magic = 1 - ee*kotlin.math.sin(rad)*kotlin.math.sin(rad)
                val root = kotlin.math.sqrt(magic)
                dLat = dLat*180/((a*(1-ee))/(magic*root)*Math.PI)
                dLon = dLon*180/(a/root*kotlin.math.cos(rad)*Math.PI)
                (lon+dLon) to (lat+dLat)
            }
            return@withContext try {
                val data = json("https://api.caiyunapp.com/v2.6/" + encode(caiyunToken) + "/" + pair.first + "," + pair.second + "/weather?alert=true&dailysteps=5&lang=zh_CN")
                if (data.optString("status") != "ok") return@withContext "彩云天气返回失败：" + data.optString("error", "请检查 Token 或套餐权限")
                val result = data.optJSONObject("result") ?: return@withContext "彩云天气没有返回有效数据。"
                val live = result.optJSONObject("realtime") ?: return@withContext "彩云天气暂未返回实时天气。"
                val names = mapOf("CLEAR_DAY" to "晴", "CLEAR_NIGHT" to "晴", "PARTLY_CLOUDY_DAY" to "多云", "PARTLY_CLOUDY_NIGHT" to "多云", "CLOUDY" to "阴", "LIGHT_RAIN" to "小雨", "MODERATE_RAIN" to "中雨", "HEAVY_RAIN" to "大雨", "STORM_RAIN" to "暴雨", "FOG" to "雾", "LIGHT_SNOW" to "小雪", "MODERATE_SNOW" to "中雪", "HEAVY_SNOW" to "大雪", "STORM_SNOW" to "暴雪", "WIND" to "大风", "LIGHT_HAZE" to "轻度霾", "MODERATE_HAZE" to "中度霾", "HEAVY_HAZE" to "重度霾")
                val sky = live.optString("skycon")
                val temp = live.optDouble("temperature", Double.NaN)
                val out = StringBuilder("天气区域：" + placeName + "\n当前天气：" + (names[sky] ?: sky) + "，气温 " + if (temp.isNaN()) "未知" else "%.1f".format(Locale.ROOT,temp) + "°C")
                val feels = live.optDouble("apparent_temperature", Double.NaN)
                if (!feels.isNaN()) out.append("，体感 " + "%.1f".format(Locale.ROOT,feels) + "°C")
                val humidity = live.optDouble("humidity", Double.NaN)
                if (!humidity.isNaN()) out.append("，湿度 " + (humidity*100).toInt() + "%")
                val wind = live.optJSONObject("wind")
                if (wind != null) out.append("，风速 " + wind.optDouble("speed",0.0) + " m/s")
                result.optString("forecast_keypoint").takeIf { it.isNotBlank() }?.let { out.append("\n天气提示：" + it) }
                val daily = result.optJSONObject("daily")
                val skyArray = daily?.optJSONArray("skycon")
                val temps = daily?.optJSONArray("temperature")
                if (skyArray != null) {
                    out.append("\n未来天气预报：")
                    for (i in 0 until minOf(5,skyArray.length())) {
                        val day = skyArray.optJSONObject(i) ?: continue
                        val t = temps?.optJSONObject(i)
                        out.append("\n" + day.optString("date") + "：" + (names[day.optString("value")] ?: day.optString("value")) + "，" + (t?.optDouble("min")?.toInt()?.toString() ?: "?") + "～" + (t?.optDouble("max")?.toInt()?.toString() ?: "?") + "°C")
                    }
                }
                val alerts = result.optJSONObject("alert")?.optJSONArray("content")
                if (alerts != null && alerts.length() > 0) {
                    out.append("\n天气预警：")
                    for (i in 0 until minOf(3,alerts.length())) { val a = alerts.optJSONObject(i) ?: continue; out.append("\n" + a.optString("title") + "：" + a.optString("description")) }
                }
                out.append("\n数据来源：彩云天气").toString()
            } catch (e: Exception) { "彩云天气查询失败：" + (e.message ?: "网络异常") + "。请检查 Token。" }
        }
        // Original Open-Meteo service is retained and requires no API key.
        try {
            val data = json("https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,wind_speed_10m&daily=weather_code,temperature_2m_max,temperature_2m_min&forecast_days=5&timezone=auto")
            val current = data.optJSONObject("current") ?: return@withContext "Open-Meteo 暂未返回当前天气。"
            val code = current.optInt("weather_code",-1)
            val desc = when (code) { 0 -> "晴朗"; 1,2 -> "多云"; 3 -> "阴"; 45,48 -> "有雾"; 51,53,55 -> "毛毛雨"; 61,63,65,80,81,82 -> "降雨"; 71,73,75,77,85,86 -> "降雪"; 95,96,99 -> "雷暴"; else -> "未知" }
            val out = StringBuilder("天气区域：" + placeName + "\n当前天气：" + desc + "\n气温：" + current.optString("temperature_2m") + "°C；体感：" + current.optString("apparent_temperature") + "°C\n湿度：" + current.optString("relative_humidity_2m") + "%；风速：" + current.optString("wind_speed_10m") + " km/h；降水：" + current.optString("precipitation") + " mm")
            val daily = data.optJSONObject("daily")
            val dates = daily?.optJSONArray("time"); val highs = daily?.optJSONArray("temperature_2m_max"); val lows = daily?.optJSONArray("temperature_2m_min"); val codes = daily?.optJSONArray("weather_code")
            if (dates != null) {
                out.append("\n未来天气预报：")
                for (i in 0 until minOf(5,dates.length())) {
                    val c = codes?.optInt(i,-1) ?: -1
                    val d = when (c) { 0 -> "晴"; 1,2 -> "多云"; 3 -> "阴"; 45,48 -> "雾"; 51,53,55 -> "毛毛雨"; 61,63,65,80,81,82 -> "降雨"; 71,73,75,77,85,86 -> "降雪"; 95,96,99 -> "雷暴"; else -> "未知" }
                    out.append("\n" + dates.optString(i) + "：" + d + "，" + lows?.optDouble(i)?.toInt() + "～" + highs?.optDouble(i)?.toInt() + "°C")
                }
            }
            out.append("\n数据来源：Open-Meteo").toString()
        } catch (e: Exception) { "Open-Meteo 天气查询失败：" + (e.message ?: "网络异常") }
    }}
