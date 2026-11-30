package com.hypercat.ai.rear

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * Xiaomi HyperOS client-side Focus Notification / Super Island integration.
 * Uses Xiaomi's documented param_v2 + miui.focus.actions structure. OS capability
 * and app authorization are recorded separately; no-permission fallback is explicit.
 */
object AgentFocusNotificationManager {
    private const val CHANNEL_ID = "hypercat_agent_focus"
    private const val NOTIFICATION_ID = 1601
    private const val ACTION_INTERACT_KEY = "miui.focus.action_interact"
    private const val ACTION_DISMISS_KEY = "miui.focus.action_dismiss"

    @Synchronized
    fun showInteractionPanel(context: Context): Boolean {
        val app = context.applicationContext
        val focusPrefs = app.getSharedPreferences("hypercat_focus_notification", Context.MODE_PRIVATE)
        focusPrefs.edit().putBoolean("panel_active", true).commit()
        val prefs = app.getSharedPreferences("hypercat_agent_config", Context.MODE_PRIVATE)
        val sessionId = prefs.getString("current_session_title", "").orEmpty().ifBlank { "背屏互动" }
        val modelId = prefs.getString("model", "").orEmpty()
        val shown = publish(app, "准备好和你互动啦", "点按「和我互动」即可唤起 Agent。", sessionId, modelId)
        if (!shown) focusPrefs.edit().putBoolean("panel_active", false).putLong("active_action_id", 0L).commit()
        return shown
    }

    @Synchronized
    fun postAgentUpdate(context: Context, avatarName: String, reply: String, sessionId: String? = null) {
        val app = context.applicationContext
        val focusPrefs = app.getSharedPreferences("hypercat_focus_notification", Context.MODE_PRIVATE)
        // Background Agent events may update an explicitly opened panel, but may never open it.
        if (!focusPrefs.getBoolean("panel_active", false)) return
        val prefs = app.getSharedPreferences("hypercat_agent_config", Context.MODE_PRIVATE)
        val resolvedSession = sessionId?.takeIf { it.isNotBlank() }
            ?: prefs.getString("current_session_title", "").orEmpty().ifBlank { "背屏互动" }
        publish(app, avatarName.ifBlank { "HyperCat AI" }, reply, resolvedSession, prefs.getString("model", "").orEmpty())
    }

    @Synchronized
    fun refreshActivePanel(context: Context) {
        val app = context.applicationContext
        val focusPrefs = app.getSharedPreferences("hypercat_focus_notification", Context.MODE_PRIVATE)
        if (!focusPrefs.getBoolean("panel_active", false)) return
        val state = AvatarStateStore.read(app)
        val sessionId = focusPrefs.getString("active_session_id", null)
        postAgentUpdate(app, state.avatarName, state.reply, sessionId)
    }

    @Synchronized
    fun cancel(context: Context) {
        val prefs = context.getSharedPreferences("hypercat_focus_notification", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("panel_active", false).putLong("active_action_id", 0L).commit()
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
    }

    @Synchronized
    private fun publish(context: Context, title: String, content: String, sessionId: String, modelId: String): Boolean {
        val focusPrefs = context.getSharedPreferences("hypercat_focus_notification", Context.MODE_PRIVATE)
        if (!focusPrefs.getBoolean("panel_active", false)) return false
        val thinking = context.getSharedPreferences("hypercat_rear_interaction", Context.MODE_PRIVATE)
            .getBoolean("is_thinking", false)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Agent 背屏交互", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "用户主动唤起的 HyperCat AI 背屏交互面板"
                }
            )
        }

        val interactionId = System.currentTimeMillis() * 1000L + (System.nanoTime() % 1000L)
        focusPrefs.edit()
            .putLong("active_action_id", interactionId)
            .putString("active_session_id", sessionId)
            .putString("active_model_id", modelId)
            .commit()
        val interactIntent = actionPendingIntent(context, FocusNotificationActionReceiver.ACTION_INTERACT, sessionId, modelId, interactionId, 1602)
        val dismissIntent = actionPendingIntent(context, FocusNotificationActionReceiver.ACTION_DISMISS, sessionId, modelId, interactionId, 1603)
        val actions = Bundle().apply {
            if (!thinking) putParcelable(ACTION_INTERACT_KEY, Notification.Action.Builder(
                Icon.createWithResource(context, android.R.drawable.ic_dialog_info), "和我互动", interactIntent
            ).build())
            putParcelable(ACTION_DISMISS_KEY, Notification.Action.Builder(
                Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel), "收起", dismissIntent
            ).build())
        }

        val capability = AgentIslandCapability.detect(context)
        // OS capability and app authorization are separate in Xiaomi's official guide.
        // Attach the OS2/OS3 Focus payload when its protocol is supported; add island-only
        // fields only on OS3. filterWhenNoPermission=false requests normal-notification fallback.
        val supportsSuperIsland = capability.supportsSuperIsland
        val supportsFocusPayload = capability.supportsFocusNotification
        context.getSharedPreferences("hypercat_focus_notification", Context.MODE_PRIVATE).edit()
            .putInt("protocol_version", capability.protocolVersion)
            .putBoolean("focus_notification_supported", capability.supportsFocusNotification)
            .putBoolean("supports_island", capability.supportsIsland)
            .putBoolean("focus_permission_granted", capability.focusPermissionGranted)
            .putBoolean("super_island_payload_attached", supportsSuperIsland)
            .putBoolean("focus_payload_attached", supportsFocusPayload)
            .putLong("last_notification_at", System.currentTimeMillis())
            .apply()
        Log.i("HyperCatFocus", "notify: protocol=${capability.protocolVersion}, island=${capability.supportsIsland}, permission=${capability.focusPermissionGranted}, focusPayload=$supportsFocusPayload, superIslandPayload=$supportsSuperIsland")
        val fallbackReason = when {
            !capability.supportsFocusNotification -> "当前系统协议版本不支持 OS2/OS3 焦点通知"
            !capability.focusPermissionGranted -> "应用尚未获得小米焦点通知权限"
            else -> null
        }
        val panelContent = if (thinking) "Agent 正在思考，请稍候……" else content
        val visibleContent = fallbackReason?.let { "$panelContent（$it，当前显示普通通知）" } ?: panelContent
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info)
            .setContentTitle(title.take(60))
            .setContentText(visibleContent.take(120))
            .setStyle(Notification.BigTextStyle().bigText(visibleContent.take(400)))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(720L * 60L * 1000L)
            .setDeleteIntent(deletePendingIntent(context))
            .setContentIntent(openAgentPendingIntent(context))
        // Use Notification.Builder's stable three-argument overload for Android's
        // standard notification actions. Xiaomi's Focus action Bundle above still carries
        // the Notification.Action objects required by its documented protocol.
        if (!thinking) {
            builder.addAction(android.R.drawable.ic_dialog_info, "和我互动", interactIntent)
        }
        builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "收起", dismissIntent)

        if (supportsFocusPayload) {
            val imageKey = "miui.focus.pic_imageText"
            val imageIcon = Icon.createWithResource(
                context, context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info
            )
            builder.addExtras(Bundle().apply {
                putBundle("miui.focus.actions", actions)
                putBundle("miui.focus.pics", Bundle().apply { putParcelable(imageKey, imageIcon) })
            })
        }

        val notification = builder.build()
        if (supportsFocusPayload) {
            val summary = content.take(36).ifBlank { "点按按钮开始互动" }
            val paramV2 = JSONObject()
                .put("protocol", 1)
                .put("business", "assistant")
                .put("filterWhenNoPermission", false)
                .put("updatable", true)
                .put("reopen", "reopen")
                .put("timeout", 720)
                .put("ticker", "HyperCat AI：点按背屏开始互动")
                .put("baseInfo", JSONObject()
                    .put("title", title.take(32))
                    .put("content", content.take(80))
                    .put("colorTitle", "#FFFFFF")
                    .put("type", 2)
                )
                .put("actions", JSONArray().apply {
                    if (!thinking) put(JSONObject().put("action", ACTION_INTERACT_KEY))
                    put(JSONObject().put("action", ACTION_DISMISS_KEY))
                })
            if (!thinking) {
                paramV2.put("hintInfo", JSONObject()
                    .put("type", 1)
                    .put("title", "点按和我互动")
                    .put("actionInfo", JSONObject().put("action", ACTION_INTERACT_KEY)))
            }
            if (supportsSuperIsland) {
                paramV2
                    .put("islandFirstFloat", true)
                    .put("enableFloat", true)
                    .put("param_island", JSONObject()
                        .put("islandProperty", 2)
                        .put("islandTimeout", 3600)
                        .put("dismissIsland", false)
                        .put("bigIslandArea", JSONObject()
                            .put("imageTextInfoLeft", JSONObject()
                                .put("type", 1)
                                .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_imageText"))
                                .put("textInfo", JSONObject()
                                    .put("frontTitle", "HyperCat AI")
                                    .put("title", "虚拟形象")
                                    .put("content", summary)
                                    .put("useHighLight", false)
                                )
                            )
                            .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_imageText"))
                        )
                        .put("smallIslandArea", JSONObject()
                            .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_imageText"))
                        )
                    )
            }
            notification.extras.putString("miui.focus.param", JSONObject().put("param_v2", paramV2).toString())
        }
        // Reuse one notification ID so Agent state/replies update the same panel.
        // Xiaomi documents 720 minutes for notification timeout and 3600 seconds for island timeout.
        manager.notify(NOTIFICATION_ID, notification)
        return true
    }

    private fun deletePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, FocusNotificationActionReceiver::class.java).apply {
            action = FocusNotificationActionReceiver.ACTION_DISMISSED
            data = Uri.parse("hypercat://focus/dismissed")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        return PendingIntent.getBroadcast(context, 1604, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun openAgentPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, com.hypercat.ai.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, 1601, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionPendingIntent(
        context: Context, action: String, sessionId: String, modelId: String, interactionId: Long, requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, FocusNotificationActionReceiver::class.java).apply {
            this.action = action
            data = Uri.parse("hypercat://focus/" + action.substringAfterLast('.') + "/" + Uri.encode(sessionId) + "/" + interactionId)
            putExtra(FocusNotificationActionReceiver.EXTRA_SESSION_ID, sessionId)
            putExtra(FocusNotificationActionReceiver.EXTRA_MODEL_ID, modelId)
            putExtra(FocusNotificationActionReceiver.EXTRA_INTERACTION_ID, interactionId)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
