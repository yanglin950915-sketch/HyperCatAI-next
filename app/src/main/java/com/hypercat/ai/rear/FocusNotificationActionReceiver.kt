package com.hypercat.ai.rear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Handles only explicit, app-owned actions attached to HyperCat's Focus Notification. */
class FocusNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_INTERACT -> {
                val interactionId = intent.getLongExtra(EXTRA_INTERACTION_ID, 0L)
                val activeActionId = context.getSharedPreferences("hypercat_focus_notification", Context.MODE_PRIVATE)
                    .getLong("active_action_id", 0L)
                if (interactionId <= 0L || interactionId != activeActionId) return
                val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty().ifBlank { "背屏互动" }
                val modelId = intent.getStringExtra(EXTRA_MODEL_ID).orEmpty()
                val accepted = RearAgentInteractionDispatcher.enqueue(
                    context, "avatar_touch", "", sessionId, modelId, interactionId
                )
                if (accepted) {
                    val pendingResult = goAsync()
                    Thread {
                        try {
                            val state = AvatarStateStore.read(context)
                            AgentFocusNotificationManager.postAgentUpdate(
                                context, state.avatarName, "我收到啦，正在思考……", sessionId
                            )
                        } finally {
                            pendingResult.finish()
                        }
                    }.start()
                }
            }
            ACTION_OPEN_AGENT -> {
                val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (launch != null) context.startActivity(launch)
            }
            ACTION_DISMISS -> {
                val interactionId = intent.getLongExtra(EXTRA_INTERACTION_ID, 0L)
                val activeActionId = context.getSharedPreferences("hypercat_focus_notification", Context.MODE_PRIVATE)
                    .getLong("active_action_id", 0L)
                if (interactionId > 0L && interactionId == activeActionId) {
                    AgentFocusNotificationManager.cancel(context)
                }
            }
            ACTION_DISMISSED -> AgentFocusNotificationManager.cancel(context)
        }
    }

    companion object {
        const val ACTION_INTERACT = "com.hypercat.ai.focus.ACTION_INTERACT"
        const val ACTION_OPEN_AGENT = "com.hypercat.ai.focus.ACTION_OPEN_AGENT"
        const val ACTION_DISMISS = "com.hypercat.ai.focus.ACTION_DISMISS"
        const val ACTION_DISMISSED = "com.hypercat.ai.focus.ACTION_DISMISSED"
        const val EXTRA_SESSION_ID = "hypercat_focus_session_id"
        const val EXTRA_MODEL_ID = "hypercat_focus_model_id"
        const val EXTRA_INTERACTION_ID = "hypercat_focus_interaction_id"
    }
}
