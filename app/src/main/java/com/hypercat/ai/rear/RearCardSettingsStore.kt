package com.hypercat.ai.rear

import android.content.Context

data class RearCardSettings(
    val showWeather: Boolean = true, val showBattery: Boolean = true, val showSteps: Boolean = true,
    val backgroundColor: String = "#080B12",
    val weatherX: Float = .06f, val weatherY: Float = .08f, val weatherScale: Float = 1f,
    val batteryX: Float = .70f, val batteryY: Float = .08f, val batteryScale: Float = 1f,
    val stepsX: Float = .38f, val stepsY: Float = .84f, val stepsScale: Float = 1f,
    val fontFamily: String = "sans", val fontSize: Float = 14f, val fontColor: String = "#FFFFFF",
    val spectrumColor: String = "#63D9FF", val spectrumEnabled: Boolean = true
)

/** Persistent appearance and visibility settings for the exported Xiaomi rear-screen card. */
object RearCardSettingsStore {
    private const val PREFS = "rear_card_settings"
    private fun Context.prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun validColor(value: String, fallback: String) =
        value.takeIf { it.matches(Regex("^#[0-9A-Fa-f]{6}$")) } ?: fallback

    fun read(context: Context): RearCardSettings {
        val p = context.prefs()
        val legacy = AvatarStateStore.read(context).backgroundColor
        return RearCardSettings(
            showWeather=p.getBoolean("show_weather",true), showBattery=p.getBoolean("show_battery",true),
            showSteps=p.getBoolean("show_steps",true),
            backgroundColor=validColor(p.getString("background_color",legacy) ?: legacy,"#080B12"),
            weatherX=p.getFloat("weather_x",.06f).coerceIn(0f,.94f), weatherY=p.getFloat("weather_y",.08f).coerceIn(0f,.94f), weatherScale=p.getFloat("weather_scale",1f).coerceIn(.5f,2f),
            batteryX=p.getFloat("battery_x",.70f).coerceIn(0f,.94f), batteryY=p.getFloat("battery_y",.08f).coerceIn(0f,.94f), batteryScale=p.getFloat("battery_scale",1f).coerceIn(.5f,2f),
            stepsX=p.getFloat("steps_x",.38f).coerceIn(0f,.94f), stepsY=p.getFloat("steps_y",.84f).coerceIn(0f,.94f), stepsScale=p.getFloat("steps_scale",1f).coerceIn(.5f,2f),
            fontFamily=p.getString("font_family","sans") ?: "sans", fontSize=p.getFloat("font_size",14f).coerceIn(8f,32f),
            fontColor=validColor(p.getString("font_color","#FFFFFF") ?: "#FFFFFF","#FFFFFF"),
            spectrumColor=validColor(p.getString("spectrum_color","#63D9FF") ?: "#63D9FF","#63D9FF"),
            spectrumEnabled=p.getBoolean("spectrum_enabled",true)
        )
    }

    fun save(context: Context, value: RearCardSettings) {
        val saved=context.prefs().edit()
            .putBoolean("show_weather",value.showWeather).putBoolean("show_battery",value.showBattery).putBoolean("show_steps",value.showSteps)
            .putString("background_color",validColor(value.backgroundColor,"#080B12"))
            .putFloat("weather_x",value.weatherX.coerceIn(0f,.94f)).putFloat("weather_y",value.weatherY.coerceIn(0f,.94f)).putFloat("weather_scale",value.weatherScale.coerceIn(.5f,2f))
            .putFloat("battery_x",value.batteryX.coerceIn(0f,.94f)).putFloat("battery_y",value.batteryY.coerceIn(0f,.94f)).putFloat("battery_scale",value.batteryScale.coerceIn(.5f,2f))
            .putFloat("steps_x",value.stepsX.coerceIn(0f,.94f)).putFloat("steps_y",value.stepsY.coerceIn(0f,.94f)).putFloat("steps_scale",value.stepsScale.coerceIn(.5f,2f))
            .putString("font_family",value.fontFamily).putFloat("font_size",value.fontSize)
            .putString("font_color",validColor(value.fontColor,"#FFFFFF")).putString("spectrum_color",validColor(value.spectrumColor,"#63D9FF"))
            .putBoolean("spectrum_enabled",value.spectrumEnabled).commit()
        check(saved) { "无法保存背屏显示设置" }
        AvatarStateStore.setBackgroundColor(context,validColor(value.backgroundColor,"#080B12"))
        context.contentResolver.notifyChange(AvatarStateStore.AVATAR_URI,null)
    }

    /** Backward compatibility for the older MAML card's native switch/color actions. */
    fun apply(context: Context, action: String): Boolean {
        val s=read(context)
        val next=when(action) {
            "rear_weather_on"->s.copy(showWeather=true); "rear_weather_off"->s.copy(showWeather=false)
            "rear_battery_on"->s.copy(showBattery=true); "rear_battery_off"->s.copy(showBattery=false)
            "rear_steps_on"->s.copy(showSteps=true); "rear_steps_off"->s.copy(showSteps=false)
            "rear_color_midnight"->s.copy(backgroundColor="#080B12"); "rear_color_black"->s.copy(backgroundColor="#000000")
            "rear_color_blue"->s.copy(backgroundColor="#14243D"); "rear_color_purple"->s.copy(backgroundColor="#30213F")
            "rear_color_green"->s.copy(backgroundColor="#18352F"); "rear_color_warm"->s.copy(backgroundColor="#3A3028")
            else->return false
        }
        save(context,next); return true
    }
}
