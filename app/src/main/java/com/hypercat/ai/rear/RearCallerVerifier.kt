package com.hypercat.ai.rear

import android.content.Context

/**
 * Restricts exported MAML broadcasts to Theme Manager package candidates.
 *
 * Xiaomi's public MAML grammar documents IntentCommand broadcasts, but does not
 * document which process UID hosts a rear-screen card on every HyperOS build.
 * Never infer that SystemUI or UID 1000 is the sender. Confirm the actual sender
 * package on the target device before expanding this allowlist.
 */
internal object RearCallerVerifier {
    private val TRUSTED_PACKAGE_CANDIDATES = setOf(
        "com.android.thememanager",
        "com.miui.thememanager"
    )

    fun packagesForUid(context: Context, uid: Int): List<String> =
        if (uid >= 0) context.packageManager.getPackagesForUid(uid)?.toList().orEmpty() else emptyList()

    fun isTrustedUid(context: Context, uid: Int): Boolean =
        packagesForUid(context, uid).any { it in TRUSTED_PACKAGE_CANDIDATES }
}
