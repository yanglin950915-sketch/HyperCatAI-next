package com.hypercat.ai.rear

import android.content.Context

/** Authenticates MAML broadcasts using the OS supplied sender UID, never Intent extras. */
internal object RearCallerVerifier {
    // Xiaomi ROM variants have used both package names for Theme Manager.
    private val TRUSTED_PACKAGES = setOf("com.android.thememanager", "com.miui.thememanager")

    fun packagesForUid(context: Context, uid: Int): List<String> =
        if (uid > 0) context.packageManager.getPackagesForUid(uid)?.toList().orEmpty() else emptyList()

    fun isTrustedUid(context: Context, uid: Int): Boolean =
        packagesForUid(context, uid).any { it in TRUSTED_PACKAGES }
}
