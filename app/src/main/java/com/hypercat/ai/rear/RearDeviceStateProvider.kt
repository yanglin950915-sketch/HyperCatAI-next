package com.hypercat.ai.rear

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import com.hypercat.ai.avatar.AvatarDeviceStateStore
import org.json.JSONObject

/** Read-only device/media snapshot for the optional legacy rear media card; contains no Agent state. */
class RearDeviceStateProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val appContext = requireNotNull(context)
        if (!RearCallerVerifier.isTrustedUid(appContext, Binder.getCallingUid())) {
            throw SecurityException("Only Xiaomi Theme Manager may read rear-card device state")
        }
        if (uri.authority != AUTHORITY || uri.path != "/device-state") {
            throw IllegalArgumentException("Unknown rear-card state URI")
        }
        AvatarDeviceStateStore.resume(appContext)
        val device = AvatarDeviceStateStore.state.value
        val json = JSONObject()
            .put("battery", device.battery)
            .put("charging", device.charging)
            .put("steps", device.steps)
            .put("weather", device.weather)
            .put("temperature", device.temperature)
            .put("music", device.music)
            .put("music_active", device.musicActive)
            .put("track", device.track)
            .put("artist", device.artist)
            .put("lyrics", device.lyrics)
            .put("current_lyric", device.currentLyric)
            .put("music_beat", device.musicBeat.toDouble())
            .put("music_spectrum", org.json.JSONArray(device.musicSpectrum))
            .toString()
        return MatrixCursor(arrayOf("result")).apply { addRow(arrayOf(json)) }
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.hypercat.rear-device-state"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object { private const val AUTHORITY = "com.hypercat.ai.rear.provider" }
}
