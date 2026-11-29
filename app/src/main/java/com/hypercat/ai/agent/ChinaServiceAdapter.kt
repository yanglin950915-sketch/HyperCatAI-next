package com.hypercat.ai.agent

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Mainland-China service routing for Agent tools.
 *
 * Provider choice is user-configurable. "auto" prefers configured mainland providers,
 * then falls back to Open-Meteo / DuckDuckGo. Credentials are read only from the app's
 * private SharedPreferences and are never sent to an unrelated provider.
 */
internal object ChinaServiceAdapter {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .build()

    fun weather(context: Context, args: JSONObject): String {
        val location = args.optString("location").trim()
        require(location.length in 1..100) { "天气查询地点不能为空且不能超过 100 字" }
        val prefs = context.getSharedPreferences("hypercat_agent_config", Context.MODE_PRIVATE)
        val selected = prefs.getString("weather_provider", "auto") ?: "auto"
        val amapKey = prefs.getString("amap_weather_key", "").orEmpty().trim()
        val caiyunToken = prefs.getString("caiyun_weather_token", "").orEmpty().trim()
        val providers = when (selected) {
            "amap" -> listOf("amap")
            "caiyun" -> listOf("caiyun")
            "openmeteo" -> listOf("openmeteo")
            else -> buildList {
                if (amapKey.isNotBlank()) add("amap")
                if (caiyunToken.isNotBlank()) add("caiyun")
                add("openmeteo")
            }
        }
        val errors = mutableListOf<String>()
        for (provider in providers) {
            try {
                return when (provider) {
                    "amap" -> amapWeather(location, amapKey)
                    "caiyun" -> caiyunWeather(location, caiyunToken, amapKey)
                    else -> openMeteoWeather(location)
                }
            } catch (error: Exception) {
                errors += "$provider: ${error.message ?: "请求失败"}"
                if (selected != "auto") throw IllegalStateException(errors.last())
            }
        }
        error("天气服务暂不可用：${errors.joinToString("；")}")
    }

    fun webSearch(context: Context, args: JSONObject): String {
        val query = args.optString("query").trim()
        require(query.length in 2..200) { "搜索词长度须为 2～200 字" }
        val selected = context.getSharedPreferences("hypercat_agent_config", Context.MODE_PRIVATE)
            .getString("search_provider", "auto") ?: "auto"
        val providers = when (selected) {
            "bing_cn" -> listOf("bing_cn")
            "duckduckgo" -> listOf("duckduckgo")
            else -> listOf("bing_cn", "duckduckgo")
        }
        val errors = mutableListOf<String>()
        for (provider in providers) {
            try {
                val results = if (provider == "bing_cn") bingSearch(query) else duckDuckGoSearch(query)
                if (results.isNotEmpty()) {
                    return buildString {
                        append("网页搜索：").append(query).append('\n')
                        results.take(5).forEachIndexed { index, item ->
                            append(index + 1).append(". ").append(item.first)
                                .append("\n来源：").append(item.second).append('\n')
                        }
                        append("搜索来源：").append(if (provider == "bing_cn") "Bing 中国版" else "DuckDuckGo")
                        append("\n说明：以上为公开搜索结果链接，请打开原网页核实细节与时效。")
                    }
                }
                errors += "$provider: 没有可用结果"
            } catch (error: Exception) {
                errors += "$provider: ${error.message ?: "请求失败"}"
                if (selected != "auto") throw IllegalStateException(errors.last())
            }
        }
        error("网页搜索暂不可用：${errors.joinToString("；")}")
    }

    private fun amapWeather(location: String, key: String): String {
        require(key.isNotBlank()) { "尚未配置高德 Web 服务 Key" }
        val geo = getJson("https://restapi.amap.com/v3/geocode/geo?address=${enc(location)}&key=${enc(key)}")
        require(geo.optString("status") == "1") { "高德地理编码失败：${geo.optString("info")}" }
        val place = geo.optJSONArray("geocodes")?.optJSONObject(0) ?: error("高德没有找到地点：$location")
        val adcode = place.optString("adcode")
        require(adcode.isNotBlank()) { "高德未返回行政区编码，无法查询天气" }
        val weather = getJson("https://restapi.amap.com/v3/weather/weatherInfo?city=${enc(adcode)}&extensions=all&key=${enc(key)}")
        require(weather.optString("status") == "1") { "高德天气查询失败：${weather.optString("info")}" }
        val forecast = weather.optJSONArray("forecasts")?.optJSONObject(0) ?: error("高德天气服务未返回预报")
        val casts = forecast.optJSONArray("casts")
        val today = casts?.optJSONObject(0)
        val tomorrow = casts?.optJSONObject(1)
        return buildString {
            append("地点：").append(place.optString("formatted_address", location)).append('\n')
            append("当前：").append(forecast.optString("province")).append(forecast.optString("city"))
                .append("；天气预报发布日期：").append(forecast.optString("reporttime"))
            if (today != null) append("\n今天：").append(today.optString("dayweather"))
                .append("，").append(today.optString("nighttemp")).append("～").append(today.optString("daytemp")).append("℃")
                .append("，风向 ").append(today.optString("daywind")).append("，风力 ").append(today.optString("daypower"))
            if (tomorrow != null) append("\n明天：").append(tomorrow.optString("dayweather"))
                .append("，").append(tomorrow.optString("nighttemp")).append("～").append(tomorrow.optString("daytemp")).append("℃")
            append("\n数据来源：高德地图天气")
        }
    }

    private fun caiyunWeather(location: String, token: String, amapKey: String): String {
        require(token.isNotBlank()) { "尚未配置彩云天气 Token" }
        val (lat, lon, displayName) = if (amapKey.isNotBlank()) {
            val geo = getJson("https://restapi.amap.com/v3/geocode/geo?address=${enc(location)}&key=${enc(amapKey)}")
            require(geo.optString("status") == "1") { "高德地理编码失败：${geo.optString("info")}" }
            val place = geo.optJSONArray("geocodes")?.optJSONObject(0) ?: error("没有找到地点：$location")
            val coordinate = place.optString("location").split(',')
            require(coordinate.size == 2) { "高德没有返回有效坐标" }
            Triple(coordinate[1].toDouble(), coordinate[0].toDouble(), place.optString("formatted_address", location))
        } else {
            val geo = getJson("https://geocoding-api.open-meteo.com/v1/search?name=${enc(location)}&count=1&language=zh&format=json")
            val place = geo.optJSONArray("results")?.optJSONObject(0) ?: error("没有找到地点：$location")
            Triple(place.optDouble("latitude"), place.optDouble("longitude"), place.optString("name", location))
        }
        require(lat.isFinite() && lon.isFinite()) { "地点坐标无效" }
        val data = getJson("https://api.caiyunapp.com/v2.6/${enc(token)}/$lon,$lat/realtime,daily?dailysteps=2")
        require(data.optString("status") == "ok") { "彩云天气返回错误状态：${data.optString("status")}" }
        val result = data.optJSONObject("result") ?: error("彩云天气没有返回数据")
        val realtime = result.optJSONObject("realtime") ?: error("彩云天气没有返回实时天气")
        val daily = result.optJSONObject("daily")
        val temperature = realtime.optDouble("temperature", Double.NaN)
        val apparent = realtime.optDouble("apparent_temperature", Double.NaN)
        return buildString {
            append("地点：").append(displayName).append('\n')
            append("当前：").append(number(temperature)).append("℃，体感 ").append(number(apparent))
                .append("℃，").append(caiyunSky(realtime.optString("skycon")))
                .append("，湿度 ").append(number(realtime.optDouble("humidity") * 100)).append("%")
            val temp = daily?.optJSONObject("temperature")
            val sky = daily?.optJSONObject("skycon")
            val precipitation = daily?.optJSONObject("precipitation")
            for (i in 0..1) {
                val min = temp?.optJSONArray("min")?.optDouble(i, Double.NaN) ?: Double.NaN
                val max = temp?.optJSONArray("max")?.optDouble(i, Double.NaN) ?: Double.NaN
                val desc = sky?.optJSONArray("value")?.optString(i).orEmpty()
                if (min.isFinite() && max.isFinite()) append("\n").append(if (i == 0) "今天" else "明天")
                    .append("：").append(caiyunSky(desc)).append("，").append(number(min)).append("～").append(number(max)).append("℃")
                    .append("，降雨概率 ").append(number((precipitation?.optJSONArray("probability")?.optDouble(i, Double.NaN) ?: Double.NaN) * 100)).append("%")
            }
            append("\n数据来源：彩云天气")
        }
    }

    private fun openMeteoWeather(location: String): String {
        val geo = getJson("https://geocoding-api.open-meteo.com/v1/search?name=${enc(location)}&count=1&language=zh&format=json")
        val place = geo.optJSONArray("results")?.optJSONObject(0) ?: error("没有找到地点：$location")
        val lat = place.optDouble("latitude", Double.NaN)
        val lon = place.optDouble("longitude", Double.NaN)
        require(lat.isFinite() && lon.isFinite()) { "地点坐标无效" }
        val forecast = getJson("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=2")
        val current = forecast.optJSONObject("current") ?: error("天气服务没有返回当前天气")
        val units = forecast.optJSONObject("current_units")
        val daily = forecast.optJSONObject("daily")
        return buildString {
            append("地点：").append(place.optString("name")).append("（").append(place.optString("admin1")).append("）\n")
            append("当前：").append(number(current.optDouble("temperature_2m"))).append(units?.optString("temperature_2m", "°C"))
                .append("，体感 ").append(number(current.optDouble("apparent_temperature"))).append(units?.optString("apparent_temperature", "°C"))
                .append("，").append(openMeteoSky(current.optInt("weather_code", -1)))
                .append("，湿度 ").append(current.optInt("relative_humidity_2m")).append("%")
                .append("，风速 ").append(number(current.optDouble("wind_speed_10m"))).append(units?.optString("wind_speed_10m", " km/h"))
            if (daily != null) for (i in 0..1) {
                append("\n").append(if (i == 0) "今天" else "明天").append("：")
                    .append(openMeteoSky(daily.optJSONArray("weather_code")?.optInt(i, -1) ?: -1))
                    .append("，").append(number(daily.optJSONArray("temperature_2m_min")?.optDouble(i, Double.NaN) ?: Double.NaN))
                    .append("～").append(number(daily.optJSONArray("temperature_2m_max")?.optDouble(i, Double.NaN) ?: Double.NaN)).append("°C")
                    .append("，降雨概率 ").append(daily.optJSONArray("precipitation_probability_max")?.optInt(i)).append("%")
            }
            append("\n数据来源：Open-Meteo（备用）")
        }
    }

    private fun bingSearch(query: String): List<Pair<String, String>> {
        val html = getText("https://cn.bing.com/search?q=${enc(query)}&ensearch=0")
        val block = Regex("(?is)<li[^>]+class=[\"']b_algo[\"'][^>]*>(.*?)</li>")
        return block.findAll(html).mapNotNull { match ->
            val anchor = Regex("(?is)<h2[^>]*>\\s*<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>").find(match.groupValues[1])
                ?: return@mapNotNull null
            val url = decodeHtml(anchor.groupValues[1])
            val title = decodeHtml(anchor.groupValues[2].replace(Regex("<[^>]+>"), "")).trim()
            if (title.isBlank() || !url.startsWith("http")) null else title to url
        }.take(5).toList()
    }

    private fun duckDuckGoSearch(query: String): List<Pair<String, String>> {
        val html = getText("https://html.duckduckgo.com/html/?q=${enc(query)}")
        val pattern = Regex("(?is)<a[^>]*class=[\"'][^\\"']*result__a[^\\"']*[\"'][^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>")
        return pattern.findAll(html).take(5).mapNotNull { match ->
            val url = decodeHtml(match.groupValues[1])
            val title = decodeHtml(match.groupValues[2].replace(Regex("<[^>]+>"), "")).trim()
            if (title.isBlank() || url.isBlank()) null else title to url
        }.toList()
    }

    private fun getJson(url: String) = JSONObject(getText(url))
    private fun getText(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36 HyperCatAI/1.0").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return response.body?.string()?.take(1_500_000) ?: error("服务返回空内容")
        }
    }
    private fun enc(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())
    private fun number(value: Double): String = if (value.isFinite()) String.format(Locale.US, "%.1f", value) else "暂无"
    private fun decodeHtml(value: String): String = value.replace("&amp;", "&").replace("&quot;", "\"")
        .replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace("&#x2F;", "/").trim()
    private fun openMeteoSky(code: Int) = when (code) {
        0 -> "晴朗"; 1 -> "大致晴朗"; 2 -> "局部多云"; 3 -> "阴天"
        45, 48 -> "有雾"; 51, 53, 55 -> "毛毛雨"; 56, 57 -> "冻毛毛雨"
        61, 63, 65 -> "降雨"; 66, 67 -> "冻雨"; 71, 73, 75, 77 -> "降雪"
        80, 81, 82 -> "阵雨"; 85, 86 -> "阵雪"; 95, 96, 99 -> "雷暴"
        else -> "天气代码 $code"
    }
    private fun caiyunSky(code: String) = when (code.uppercase(Locale.ROOT)) {
        "CLEAR_DAY", "CLEAR_NIGHT" -> "晴"; "PARTLY_CLOUDY_DAY", "PARTLY_CLOUDY_NIGHT" -> "多云"
        "CLOUDY" -> "阴"; "LIGHT_HAZE", "MODERATE_HAZE", "HEAVY_HAZE" -> "霾"
        "LIGHT_RAIN", "MODERATE_RAIN", "HEAVY_RAIN", "STORM_RAIN" -> "降雨"
        "LIGHT_SNOW", "MODERATE_SNOW", "HEAVY_SNOW", "STORM_SNOW" -> "降雪"
        "FOG" -> "雾"; "WIND" -> "大风"; else -> code.ifBlank { "天气数据" }
    }
}
