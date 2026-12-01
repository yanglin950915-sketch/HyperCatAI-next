package com.hypercat.ai.rear

import android.content.Context

/** Preferences owned by the deployed MAML card, not by the main app settings page. */
object RearCardSettingsStore {
    private const val PREFS = "rear_card_settings"
    private const val WEATHER = "show_weather"
    private const val BATTERY = "show_battery"
    private const val STEPS = "show_steps"
    private const val BACKGROUND = "background_color"

    data class Settings(
        val showWeather: Boolean,
        val showBattery: Boolean,
        val showSteps: Boolean,
        val backgroundColor: String
    )

    fun read(context: Context): Settings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val legacyColor = AvatarStateStore.read(context).backgroundColor
        return Settings(
            showWeather = p.getBoolean(WEATHER, true),
            showBattery = p.getBoolean(BATTERY, true),
            showSteps = p.getBoolean(STEPS, true),
            backgroundColor = p.getString(BACKGROUND, legacyColor)
                ?.takeIf { it.matches(Regex("^#[0-9A-Fa-f]{6}$")) } ?: "#080B12"
        )
    }

    fun apply(context: Context, action: String): Boolean {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val edit = p.edit()
        when (action) {
            "rear_weather_on" -> edit.putBoolean(WEATHER, true)
            "rear_weather_off" -> edit.putBoolean(WEATHER, false)
            "rear_battery_on" -> edit.putBoolean(BATTERY, true)
            "rear_battery_off" -> edit.putBoolean(BATTERY, false)
            "rear_steps_on" -> edit.putBoolean(STEPS, true)
            "rear_steps_off" -> edit.putBoolean(STEPS, false)
            "rear_color_midnight" -> edit.putString(BACKGROUND, "#080B12")
            "rear_color_black" -> edit.putString(BACKGROUND, "#000000")
            "rear_color_blue" -> edit.putString(BACKGROUND, "#14243D")
            "rear_color_purple" -> edit.putString(BACKGROUND, "#30213F")
            "rear_color_green" -> edit.putString(BACKGROUND, "#18352F")
            "rear_color_warm" -> edit.putString(BACKGROUND, "#3A3028")
            else -> return false
        }
        return edit.commit()
    }
}
