package com.hypercat.ai.rear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/** Converts a verified native MAML rear-screen gesture into a durable Agent interaction. */
class RearAvatarInteractionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.getStringExtra(EXTRA_ACTION).orEmpty()
        if (intent.action !in setOf(ACTION_AVATAR_INTERACTION, ACTION_PET_INTERACTION, ACTION_MEDIA_CONTROL)) {
            record(context, "ignored_action", "unexpected=${intent.action}")
            return
        }
        // Android 14+ exposes the OS-authenticated originating package and UID.
        // Do not infer the sender from the Intent's package field or its extras.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            record(context, "rejected_unsupported_api", "api=${Build.VERSION.SDK_INT}; action=$action")
            return
        }
        val senderUid = sentFromUid
        val senderPackage = sentFromPackage
        val packages = RearCallerVerifier.packagesForUid(context, senderUid)
        if (!RearCallerVerifier.isTrustedSender(context, senderPackage, senderUid)) {
            record(
                context,
                "rejected_unverified_sender",
                "senderPackage=$senderPackage uid=$senderUid uidPackages=${packages.joinToString()}; action=$action"
            )
            return
        }
        if (action == ACTION_SHOW_FOCUS_PANEL) {
            val pendingResult = goAsync()
            Thread {
                try {
                    val shown = runCatching { AgentFocusNotificationManager.showInteractionPanel(context) }.getOrDefault(false)
                    record(context, if (shown) "focus_panel_shown" else "focus_panel_unavailable",
                        "senderPackage=$senderPackage; notificationsEnabled=$shown")
                } finally {
                    pendingResult.finish()
                }
            }.start()
            return
        }
        if (action in MEDIA_ACTIONS) {
            com.hypercat.ai.avatar.AvatarDeviceStateStore.handleMediaAction(context, action)
            record(context, "media_action_accepted", "senderPackage=$senderPackage action=$action")
            return
        }
        if (action !in SUPPORTED_ACTIONS) {
            record(context, "rejected_unknown_gesture", "senderPackage=$senderPackage action=$action")
            return
        }
        val accepted = RearAgentInteractionDispatcher.enqueue(context, action)
        record(
            context,
            if (accepted) "gesture_enqueued" else "gesture_deduplicated_or_rejected",
            "action=$action senderPackage=$senderPackage uid=$senderUid"
        )
    }

    private fun record(context: Context, status: String, detail: String) {
        Log.i(TAG, "$status: $detail")
        context.getSharedPreferences("hypercat_rear_diagnostics", Context.MODE_PRIVATE).edit()
            .putString("last_event", status)
            .putString("last_detail", detail.take(500))
            .putLong("last_event_at", System.currentTimeMillis())
            .apply()
    }

    companion object {
        private const val TAG = "HyperCatRearTouch"
        const val ACTION_AVATAR_INTERACTION = "com.hypercat.ai.rear.AVATAR_INTERACTION"
        const val ACTION_MEDIA_CONTROL = "com.hypercat.ai.rear.MEDIA_CONTROL"
        const val ACTION_SHOW_FOCUS_PANEL = "focus_panel"
        private val MEDIA_ACTIONS = setOf("media_toggle", "media_next", "media_previous", "music_settings")
        @Deprecated("Legacy MAML action retained for already-deployed cards")
        const val ACTION_PET_INTERACTION = "com.hypercat.ai.rear.PET_INTERACTION"
        const val EXTRA_ACTION = "action"
        private val SUPPORTED_ACTIONS = setOf(
            "avatar_touch", "avatar_happy", "avatar_long_press", "avatar_drag", "avatar_thinking", "avatar_rest",
            "pet_touch", "pet_happy", "pet_long_press", "pet_drag", "pet_thinking", "pet_rest",
            ACTION_SHOW_FOCUS_PANEL
        )
    }
}
