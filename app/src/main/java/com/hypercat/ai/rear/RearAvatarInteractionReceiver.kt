package com.hypercat.ai.rear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.hypercat.ai.avatar.AvatarDeviceStateStore

/** Handles only media controls from the legacy MAML card; rear gestures no longer enter HyperCat Agent. */
class RearAvatarInteractionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MEDIA_CONTROL) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (!RearCallerVerifier.isTrustedUid(context, sentFromUid)) return
        val action = intent.getStringExtra(EXTRA_ACTION).orEmpty()
        if (action in MEDIA_ACTIONS) AvatarDeviceStateStore.handleMediaAction(context, action)
    }

    companion object {
        const val ACTION_MEDIA_CONTROL = "com.hypercat.ai.rear.MEDIA_CONTROL"
        const val EXTRA_ACTION = "action"
        private val MEDIA_ACTIONS = setOf("media_toggle", "media_next", "media_previous", "music_settings")
    }
}
