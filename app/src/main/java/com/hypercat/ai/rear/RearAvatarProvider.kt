package com.hypercat.ai.rear

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import org.json.JSONObject

/** Read-only virtual-avatar state bridge for Xiaomi's native MAML host. */
class RearAvatarProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val appContext = requireNotNull(context)
        val callerUid = Binder.getCallingUid()
        if (!RearCallerVerifier.isTrustedUid(appContext, callerUid)) {
            val packages = RearCallerVerifier.packagesForUid(appContext, callerUid).sorted().joinToString(",")
            android.util.Log.w("HyperCatRearBridge", "provider_denied uid=" + callerUid + " packages=" + packages + " uri=" + uri)
            throw SecurityException("Only verified Xiaomi rear-screen system hosts may read HyperCat AI avatar state")
        }
        if (uri.authority != AUTHORITY || uri.path != "/avatar-state" && uri.path != "/pet-state") {
            throw IllegalArgumentException("Unknown HyperCat avatar-state URI")
        }
        return cursor(readAvatarJson())
    }

    private fun readAvatarJson(): String {
        val appContext = requireNotNull(context)
        com.hypercat.ai.avatar.AvatarDeviceStateStore.resume(appContext)
        val state = AvatarStateStore.read(appContext)
        val device = com.hypercat.ai.avatar.AvatarDeviceStateStore.state.value
        val cardSettings = RearCardSettingsStore.read(appContext)
        val diagnostics = appContext.getSharedPreferences(
            RearAvatarInteractionReceiver.DIAGNOSTICS_PREFS,
            android.content.Context.MODE_PRIVATE
        )
        return JSONObject()
            .put("avatar_name", state.avatarName)
            .put("avatar_id", state.avatarId)
            // Compatibility aliases for MAML cards deployed by older app versions.
            .put("pet_name", state.avatarName)
            .put("pet_emoji", state.avatarId)
            .put("mood", state.mood)
            .put("reply", state.reply)
            .put("updated_at", state.updatedAt.toString())
            .put("enabled", state.enabled)
            .put("user_text", state.userText)
            .put("background_color", cardSettings.backgroundColor)
            .put("show_weather", cardSettings.showWeather)
            .put("show_battery", cardSettings.showBattery)
            .put("show_steps", cardSettings.showSteps)
            .put("weather_x", cardSettings.weatherX).put("weather_y", cardSettings.weatherY).put("weather_scale", cardSettings.weatherScale)
            .put("battery_x", cardSettings.batteryX).put("battery_y", cardSettings.batteryY).put("battery_scale", cardSettings.batteryScale)
            .put("steps_x", cardSettings.stepsX).put("steps_y", cardSettings.stepsY).put("steps_scale", cardSettings.stepsScale)
            .put("font_family", cardSettings.fontFamily).put("font_size", cardSettings.fontSize).put("font_color", cardSettings.fontColor)
            .put("spectrum_color", cardSettings.spectrumColor).put("spectrum_enabled", cardSettings.spectrumEnabled)
            .put("battery", device.battery)
            .put("charging", device.charging)
            .put("steps", device.steps)
            .put("weather", device.weather)
            .put("temperature", device.temperature)
            .put("music", device.music)
            .put("track", device.track)
            .put("artist", device.artist)
            .put("lyrics", device.lyrics)
            .put("current_lyric", device.currentLyric)
            .put("music_beat", device.musicBeat.toDouble())
            .put("music_spectrum", org.json.JSONArray(device.musicSpectrum))
            // Diagnostic fields are safe metadata and help distinguish a failed
            // touch dispatch from an Agent/renderer failure during device testing.
            .put("bridge_last_event_at", diagnostics.getLong("last_event_at", 0L).toString())
            .put("bridge_last_sender", diagnostics.getString("last_sender_packages", "").orEmpty())
            .put("bridge_last_action", diagnostics.getString("last_action", "").orEmpty())
            .put("bridge_last_accepted", diagnostics.getBoolean("last_accepted", false))
            .put("bridge_last_result", diagnostics.getString("last_result", "").orEmpty())
            .toString()
    }

    private fun cursor(json: String): Cursor = MatrixCursor(arrayOf("result")).apply { addRow(arrayOf(json)) }
    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.hypercat.avatar-state"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val AUTHORITY = "com.hypercat.ai.rear.provider"
    }
}
