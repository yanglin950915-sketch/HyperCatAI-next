package com.hypercat.ai.rear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Internal receiver for Xiaomi focus-notification and standard notification actions. */
class FocusNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_OPEN_AGENT -> {
                val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (launch != null) context.startActivity(launch)
            }
            ACTION_DISMISS -> AgentFocusNotificationManager.cancel(context)
        }
    }

    companion object {
        const val ACTION_OPEN_AGENT = "com.hypercat.ai.focus.ACTION_OPEN_AGENT"
        const val ACTION_DISMISS = "com.hypercat.ai.focus.ACTION_DISMISS"
    }
}
