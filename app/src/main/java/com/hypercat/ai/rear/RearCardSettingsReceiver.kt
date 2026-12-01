package com.hypercat.ai.rear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/** Accepts display-only preferences from the verified Xiaomi MAML host. */
class RearCardSettingsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Log.w(TAG, "settings rejected: sender UID unavailable")
            return
        }
        val uid = sentFromUid
        if (!RearCallerVerifier.isTrustedUid(context, uid)) {
            Log.w(TAG, "settings rejected: untrusted sender uid=$uid")
            return
        }
        val action = intent.getStringExtra(EXTRA_ACTION).orEmpty()
        if (!RearCardSettingsStore.apply(context, action)) {
            Log.w(TAG, "settings rejected: unsupported action=$action")
            return
        }
        context.contentResolver.notifyChange(AvatarStateStore.AVATAR_URI, null)
        Log.i(TAG, "card setting applied: $action")
    }

    companion object {
        const val ACTION = "com.hypercat.ai.rear.CARD_SETTINGS"
        const val EXTRA_ACTION = "action"
        private const val TAG = "HyperCatRearSettings"
    }
}
