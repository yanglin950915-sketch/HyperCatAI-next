package com.hypercat.ai.rear

import android.content.Context
import android.content.pm.ApplicationInfo

/**
 * Authenticates Xiaomi's rear-screen hosts using the Binder UID, package ownership,
 * and the system-app flag. Intent extras are never used as caller identity.
 *
 * SubScreenCenter participates in the rear-screen runtime on newer HyperOS builds;
 * Theme Manager remains supported for the MAML/theme resource host.
 */
internal object RearCallerVerifier {
    private val TRUSTED_PACKAGES = setOf(
        "com.android.thememanager",
        "com.xiaomi.subscreencenter"
    )

    internal fun isTrustedPackageName(packageName: String): Boolean = packageName in TRUSTED_PACKAGES

    fun packagesForUid(context: Context, uid: Int): Set<String> {
        if (uid <= 0) return emptySet()
        return context.packageManager.getPackagesForUid(uid)?.toSet().orEmpty()
    }

    fun isTrustedUid(context: Context, uid: Int): Boolean {
        val packageManager = context.packageManager
        return packagesForUid(context, uid).any { packageName ->
            if (!isTrustedPackageName(packageName)) return@any false
            val flags = runCatching {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(packageName, 0).flags
            }.getOrDefault(0)
            flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        }
    }
}
