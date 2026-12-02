package com.hypercat.ai.rear

import android.content.Context

data class RearCardPreferenceState(val enabled: Boolean = false)

/** Local toggle for the optional non-Agent rear media card. */
object RearCardPreferences {
    private const val PREFS = "hypercat_rear_card"
    fun read(context: Context): RearCardPreferenceState =
        RearCardPreferenceState(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", false))

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply()
    }
}
