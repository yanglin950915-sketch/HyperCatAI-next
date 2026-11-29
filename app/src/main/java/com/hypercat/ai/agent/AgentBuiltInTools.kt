package com.hypercat.ai.agent

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Concrete, bounded read-only tools plus a confirmation-gated local reminder action. */
object AgentBuiltInTools {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).build()

    suspend fun execute(context: Context, toolId: String, args: JSONObject): String =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            when (toolId) {
                "device_info" -> deviceInfo()
                "weather_query" -> weather(context, args)
                "web_search" -> webSearch(context, args)
                "knowledge_search", "file_search" -> knowledgeSearch(context, args)
                "create_reminder" -> createReminder(context, args)
                else -> error("工具没有可执行实现：$toolId")
            }
        }

    fun verify(context: Context, toolId: String, args: JSONObject, output: String): Boolean {
        return when (toolId) {
            "create_reminder" -> {
                val id = args.optString("reminder_id")
                if (id.isBlank() || !output.contains(id)) return false
                val record = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString("reminder_$id", null) ?: return false
                val triggerAt = record.substringBefore('|').toLongOrNull() ?: return false
                val title = record.substringAfter('|', "")
                val expectedTitle = args.optString("title").trim()
                val requestCode = id.hashCode()
                val pendingIntent = PendingIntent.getBroadcast(
                    context, requestCode,
                    Intent(context, AgentReminderReceiver::class.java),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                )
                val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                pendingIntent != null && triggerAt > System.currentTimeMillis() &&
                    title == expectedTitle && manager != null
            }
            else -> output.isNotBlank() && !output.startsWith("错误：")
        }
    }

    private fun deviceInfo(): String =
        "设备信息：Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}），设备型号 ${Build.MANUFACTURER} ${Build.MODEL}。仅返回系统公开的基础信息。"

    private fun weather(context: Context, args: JSONObject): String =
        ChinaServiceAdapter.weather(context, args)

    private fun webSearch(context: Context, args: JSONObject): String =
        ChinaServiceAdapter.webSearch(context, args)

    private fun knowledgeSearch(context: Context, args: JSONObject): String {
        val query = args.optString("query").trim()
        require(query.length in 1..500) { "检索词不能为空且不能超过 500 字" }
        val hits = AgentKnowledgeEngine(context).search(query, 5)
        if (hits.isEmpty()) return "本地已导入的资料中没有找到相关内容。"
        return hits.joinToString("\n\n") { hit ->
            "资料：${hit.title}\n来源：${hit.source}\n相关度：${"%.3f".format(Locale.US, hit.relevance)}\n摘录：${hit.excerpt}"
        }
    }

    private fun createReminder(context: Context, args: JSONObject): String {
        if (Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            error("尚未授予通知权限。请先在 Android 系统设置中允许 HyperCat AI 发送通知，提醒尚未创建。")
        }
        val title = args.optString("title").trim()
        val note = args.optString("note").trim()
        val delayMinutes = args.optLong("delay_minutes", -1)
        val id = args.optString("reminder_id").ifBlank { java.util.UUID.randomUUID().toString() }
        require(title.length in 1..80) { "提醒标题不能为空且不能超过 80 字" }
        require(delayMinutes in 1..525_600) { "提醒时间须在 1 分钟至 365 天之间" }
        val triggerAt = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(delayMinutes)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AgentReminderReceiver::class.java)
            .putExtra("id", id).putExtra("title", title).putExtra("note", note.take(300))
        val pending = PendingIntent.getBroadcast(context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("reminder_$id", "$triggerAt|$title").apply()
        args.put("reminder_id", id)
        return "提醒已加入本机计划：$title；约 ${delayMinutes} 分钟后触发。记录编号：$id"
    }

    private fun getJson(url: String): JSONObject = JSONObject(getText(url))
    private fun getText(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", "HyperCatAI/1.0 (Android)").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("查询服务返回 HTTP ${response.code}")
            return response.body?.string()?.take(1_500_000) ?: error("查询服务返回空内容")
        }
    }
    private fun decodeHtml(value: String): String = value.replace("&amp;", "&").replace("&quot;", "\"")
        .replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace("&#x2F;", "/").trim()

    private fun weatherDescription(code: Int): String = when (code) {
        0 -> "晴朗"; 1 -> "大致晴朗"; 2 -> "局部多云"; 3 -> "阴天"
        45, 48 -> "有雾"; 51, 53, 55 -> "毛毛雨"; 56, 57 -> "冻毛毛雨"
        61, 63, 65 -> "降雨"; 66, 67 -> "冻雨"; 71, 73, 75, 77 -> "降雪"
        80, 81, 82 -> "阵雨"; 85, 86 -> "阵雪"; 95, 96, 99 -> "雷暴"
        else -> "天气代码 $code"
    }
    private const val PREFS = "hypercat_agent_reminders"
}

class AgentReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "hypercat_agent_reminders"
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(channelId, "Agent 提醒", NotificationManager.IMPORTANCE_DEFAULT))
        val title = intent.getStringExtra("title") ?: "HyperCat AI 提醒"
        val note = intent.getStringExtra("note").orEmpty()
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title).setContentText(note.ifBlank { "你设置的提醒时间到了" })
            .setAutoCancel(true).build()
        runCatching { manager.notify(intent.getStringExtra("id").orEmpty().hashCode(), notification) }
    }
}
