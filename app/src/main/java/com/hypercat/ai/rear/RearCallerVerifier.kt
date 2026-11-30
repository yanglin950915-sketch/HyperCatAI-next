package com.hypercat.ai.rear

import android.content.Context
import android.os.Process

/** Authenticates MAML broadcasts using the OS supplied sender UID, never Intent extras. */
internal object RearCallerVerifier {
    // MAML lock-screen execution is hosted by SystemUI on Xiaomi builds; Theme Manager
    // package names are retained for ROM variants that dispatch from their own process.
    private val TRUSTED_PACKAGES = setOf(
        "com.android.systemui",
        "com.android.thememanager",
        "com.miui.thememanager"
    )

    fun packagesForUid(context: Context, uid: Int): List<String> =
        if (uid > 0) context.packageManager.getPackagesForUid(uid)?.toList().orEmpty() else emptyList()

    fun isTrustedUid(context: Context, uid: Int): Boolean =
        uid == Process.SYSTEM_UID || packagesForUid(context, uid).any { it in TRUSTED_PACKAGES }
}
