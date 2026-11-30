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
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Publishes meaningful Agent state changes as ordinary notifications with optional Xiaomi extras. */
object AgentFocusNotificationManager {
    private const val CHANNEL_ID = "hypercat_agent_focus"
    private const val NOTIFICATION_ID = 1601

    fun postAgentUpdate(context: Context, avatarName: String, reply: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Agent 状态通知", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "显示背屏虚拟形象与 Agent 的重要回复"
                }
            )
        }

        val capability = AgentIslandCapability.detect(context)
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(avatarName.ifBlank { "HyperCat AI" })
            .setContentText(reply.take(120))
            .setStyle(Notification.BigTextStyle().bigText(reply.take(400)))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAgentPendingIntent(context))

        val openIntent = actionPendingIntent(context, FocusNotificationActionReceiver.ACTION_OPEN_AGENT, 1602)
        val dismissIntent = actionPendingIntent(context, FocusNotificationActionReceiver.ACTION_DISMISS, 1603)
        val openAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_view), "打开 Agent", openIntent
        ).build()
        val dismissAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel), "收起", dismissIntent
        ).build()
        builder.addAction(openAction).addAction(dismissAction)

        val notification = builder.build()
        if (capability.supportsFocusNotification && capability.focusPermissionGranted) {
            notification.extras.putString(
                "miui.focus.param",
                AgentFocusNotificationTemplate.create(avatarName.ifBlank { "HyperCat AI" }, reply, capability.protocolVersion)
            )
            val actions = Bundle().apply {
                putParcelable(AgentFocusNotificationTemplate.ACTION_OPEN, openAction)
                putParcelable(AgentFocusNotificationTemplate.ACTION_DISMISS, dismissAction)
            }
            notification.extras.putBundle("miui.focus.actions", actions)
        }
        manager.notify(NOTIFICATION_ID, notification)
    }

    fun cancel(context: Context) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
    }

    private fun openAgentPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, com.hypercat.ai.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, 1601, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, FocusNotificationActionReceiver::class.java).apply {
            this.action = action
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        return PendingIntent.getBroadcast(
            context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
