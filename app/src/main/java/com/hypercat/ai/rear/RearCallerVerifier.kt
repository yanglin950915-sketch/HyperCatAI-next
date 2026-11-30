package com.hypercat.ai.rear

import android.content.Context

/**
 * Verifies the OS-authenticated origin of an exported MAML broadcast.
 *
 * The public Xiaomi MAML grammar documents broadcast emission but does not
 * identify the host process used by every rear-display card implementation.
 * These package names are candidates only, not a claim that the device uses
 * either one. Add a package only after its sender identity is observed on the
 * target device and independently confirmed.
 */
internal object RearCallerVerifier {
    private val TRUSTED_PACKAGE_CANDIDATES = setOf(
        "com.android.thememanager",
        "com.miui.thememanager"
    )

    fun packagesForUid(context: Context, uid: Int): List<String> =
        if (uid >= 0) context.packageManager.getPackagesForUid(uid)?.toList().orEmpty() else emptyList()

    fun isTrustedSender(context: Context, packageName: String?, uid: Int): Boolean {
        if (packageName.isNullOrBlank() || packageName !in TRUSTED_PACKAGE_CANDIDATES) return false
        return packageName in packagesForUid(context, uid)
    }
}
