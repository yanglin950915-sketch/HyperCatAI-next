package com.hypercat.ai.rear

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.Settings

/** Runtime capability snapshot for Xiaomi HyperOS focus notifications and Super Island. */
data class AgentIslandCapability(
    val protocolVersion: Int,
    val supportsIsland: Boolean,
    val focusPermissionGranted: Boolean
) {
    val supportsFocusNotification: Boolean get() = protocolVersion >= 1
    val supportsSuperIsland: Boolean get() = protocolVersion >= 3 && supportsIsland

    companion object {
        private val FOCUS_PERMISSION_URI = Uri.parse("content://miui.statusbar.notification.public")

        fun detect(context: Context): AgentIslandCapability {
            val protocol = runCatching {
                Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
            }.getOrDefault(0)
            val island = readSystemProperty("persist.sys.feature.island", false)
            val focusPermission = runCatching {
                val extras = Bundle().apply { putString("package", context.packageName) }
                context.contentResolver.call(FOCUS_PERMISSION_URI, "canShowFocus", null, extras)
                    ?.getBoolean("canShowFocus", false) ?: false
            }.getOrDefault(false)
            return AgentIslandCapability(protocol, island, focusPermission)
        }

        private fun readSystemProperty(key: String, fallback: Boolean): Boolean = runCatching {
            val properties = Class.forName("android.os.SystemProperties")
            val getter = properties.getDeclaredMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
            getter.invoke(null, key, fallback) as? Boolean ?: fallback
        }.getOrDefault(fallback)
    }
}
