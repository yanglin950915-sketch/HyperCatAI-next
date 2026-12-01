package com.hypercat.ai.rear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/** Converts a verified native MAML rear-screen gesture into a durable Agent interaction. */
class RearAvatarInteractionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(ACTION_AVATAR_INTERACTION, ACTION_PET_INTERACTION, ACTION_MEDIA_CONTROL)) return

        // getSentFromUid is available from Android 14 (API 34). Fail closed on
        // older releases rather than accepting spoofable exported broadcasts.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            record(context, -1, emptySet(), intent, false, "sender_uid_unavailable")
            return
        }
        val senderUid = sentFromUid
        val senderPackages = RearCallerVerifier.packagesForUid(context, senderUid)
        if (!RearCallerVerifier.isTrustedUid(context, senderUid)) {
            record(context, senderUid, senderPackages, intent, false, "untrusted_or_non_system_sender")
            return
        }

        val action = intent.getStringExtra(EXTRA_ACTION).orEmpty()
        if (action in MEDIA_ACTIONS) {
            com.hypercat.ai.avatar.AvatarDeviceStateStore.handleMediaAction(context, action)
            record(context, senderUid, senderPackages, intent, true, "media_action_dispatched")
            return
        }
        if (action !in SUPPORTED_ACTIONS) {
            record(context, senderUid, senderPackages, intent, false, "unsupported_action")
            return
        }
        val queued = RearAgentInteractionDispatcher.enqueue(context, action)
        record(context, senderUid, senderPackages, intent, queued, if (queued) "agent_enqueued" else "agent_rejected_or_deduplicated")
    }

    private fun record(
        context: Context,
        uid: Int,
        packages: Set<String>,
        intent: Intent,
        accepted: Boolean,
        reason: String
    ) {
        val action = intent.getStringExtra(EXTRA_ACTION).orEmpty()
        val packageList = packages.sorted().joinToString(",").take(300)
        context.getSharedPreferences(DIAGNOSTICS_PREFS, Context.MODE_PRIVATE).edit()
            .putLong("last_event_at", System.currentTimeMillis())
            .putInt("last_sender_uid", uid)
            .putString("last_sender_packages", packageList)
            .putString("last_action", action)
            .putBoolean("last_accepted", accepted)
            .putString("last_result", reason)
            .apply()
        val message = "uid=" + uid + " packages=" + packageList +
            " intent=" + intent.action + " action=" + action +
            " accepted=" + accepted + " result=" + reason
        if (accepted) Log.i(TAG, message) else Log.w(TAG, message)
    }

    companion object {
        const val ACTION_AVATAR_INTERACTION = "com.hypercat.ai.rear.AVATAR_INTERACTION"
        const val ACTION_MEDIA_CONTROL = "com.hypercat.ai.rear.MEDIA_CONTROL"
        const val DIAGNOSTICS_PREFS = "rear_bridge_diagnostics"
        private const val TAG = "HyperCatRearBridge"
        private val MEDIA_ACTIONS = setOf("media_toggle", "media_next", "media_previous", "music_settings")
        @Deprecated("Legacy MAML action retained for already-deployed cards")
        const val ACTION_PET_INTERACTION = "com.hypercat.ai.rear.PET_INTERACTION"
        const val EXTRA_ACTION = "action"
        private val SUPPORTED_ACTIONS = setOf(
            "avatar_touch", "avatar_happy", "avatar_long_press", "avatar_drag", "avatar_thinking", "avatar_rest",
            "pet_touch", "pet_happy", "pet_long_press", "pet_drag", "pet_thinking", "pet_rest"
        )
    }
}
