package com.hypercat.ai.proxy

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build

enum class ProxyTrafficMode {
    HYPERCAT_ONLY,
    ALL_APPS,
    SELECTED_APPS
}

data class ProxyLaunchableApp(
    val packageName: String,
    val label: String,
    val icon: Drawable
)

/** Persists per-app VPN routing preferences. */
object ProxyTrafficScopeStore {
    private const val PREFS = "hypercat_proxy_traffic_scope"
    private const val KEY_MODE = "mode"
    private const val KEY_SELECTED = "selected_packages"

    fun mode(context: Context): ProxyTrafficMode {
        val value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, ProxyTrafficMode.HYPERCAT_ONLY.name)
        return runCatching { ProxyTrafficMode.valueOf(value.orEmpty()) }
            .getOrDefault(ProxyTrafficMode.HYPERCAT_ONLY)
    }

    fun selectedPackages(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_SELECTED, emptySet())
            ?.toSet()
            .orEmpty()

    fun save(context: Context, mode: ProxyTrafficMode, selectedPackages: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, mode.name)
            .putStringSet(KEY_SELECTED, selectedPackages.toSet())
            .apply()
    }

    @Suppress("DEPRECATION")
    fun launchableApps(context: Context): List<ProxyLaunchableApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = context.packageManager
        val resolved = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            pm.queryIntentActivities(intent, 0)
        }
        return resolved.asSequence()
            .mapNotNull { info ->
                val activity = info.activityInfo ?: return@mapNotNull null
                val packageName = activity.packageName
                if (packageName == context.packageName) return@mapNotNull null
                runCatching {
                    ProxyLaunchableApp(packageName, info.loadLabel(pm).toString(), info.loadIcon(pm))
                }.getOrNull()
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .toList()
    }
}
