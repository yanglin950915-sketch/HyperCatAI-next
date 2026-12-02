package com.hypercat.ai.avatar

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.hardware.*
import android.media.MediaMetadata
import android.media.audiofx.Visualizer
import android.media.session.*
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.provider.Settings
import android.service.notification.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*

data class AvatarDeviceState(
    val battery: Int = -1, val charging: Boolean = false, val steps: Int = -1,
    val weather: String = "", val temperature: String = "", val music: Boolean = false,
    val track: String = "", val artist: String = "", val lyrics: String = "",
    val currentLyric: String = "", val musicActive: Boolean = false, val musicBeat: Float = 0f, val musicSpectrum: List<Float> = emptyList()
)

object AvatarDeviceStateStore : SensorEventListener {
    private val mutable = MutableStateFlow(AvatarDeviceState())
    val state = mutable.asStateFlow()
    private var app: Context? = null
    private var sensorManager: SensorManager? = null
    private var sensor: Sensor? = null
    @Volatile private var sensorRegistered = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var weatherStarted = false
    @Volatile private var lastWeatherRefreshAt = 0L
    @Volatile private var requestedLyricsKey = ""
    @Volatile private var lyricLines: List<Pair<Long, String>> = emptyList()

    fun start(context: Context) {
        if (app != null) return
        app = context.applicationContext
        sensorManager = app!!.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { updateBattery(i) }
        }
        @Suppress("DEPRECATION")
        val stickyBattery = app!!.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        updateBattery(stickyBattery)
        refreshWeather()
    }

    fun resume(context: Context) {
        start(context)
        refreshWeather()
        refreshBattery(context)
        if (!sensorRegistered && sensor != null && ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED) {
            sensorRegistered = sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL) == true
        }
    }

    private fun refreshBattery(context: Context) {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        updateBattery(intent)
    }

    private fun updateBattery(intent: Intent?) {
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        if (level >= 0 && scale > 0) mutable.value = mutable.value.copy(
            battery = level * 100 / scale,
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        )
    }
    fun pause() {
        if (sensorRegistered) sensorManager?.unregisterListener(this)
        sensorRegistered = false
    }

    private fun refreshWeather() {
        val ctx = app ?: return
        if (!com.hypercat.ai.AgentDeviceTools.hasLocationPermission(ctx)) {
            mutable.value = mutable.value.copy(weather = "开启定位显示天气", temperature = "")
        } else {
            val now = System.currentTimeMillis()
            if (now - lastWeatherRefreshAt >= 10 * 60 * 1000L) {
                lastWeatherRefreshAt = now
                scope.launch { updateWeather(ctx) }
            }
        }
        if (weatherStarted) return
        weatherStarted = true
        scope.launch {
            while (isActive) {
                delay(10 * 60 * 1000L)
                val current = app ?: continue
                if (com.hypercat.ai.AgentDeviceTools.hasLocationPermission(current)) {
                    lastWeatherRefreshAt = System.currentTimeMillis()
                    updateWeather(current)
                } else mutable.value = mutable.value.copy(weather = "开启定位显示天气", temperature = "")
            }
        }
    }

    private suspend fun updateWeather(ctx: Context) {
        val result = runCatching { com.hypercat.ai.AgentDeviceTools.currentWeather(ctx) }.getOrElse { "天气获取失败：网络或定位异常" }
        val description = Regex("当前天气[：:]\\s*([^\\n，,；;]+)", RegexOption.IGNORE_CASE).find(result)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val temp = Regex("(?:气温|temperature_2m)[：:\\s]*([+-]?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE).find(result)?.groupValues?.getOrNull(1).orEmpty()
        val failed = description.isBlank()
        mutable.value = mutable.value.copy(
            weather = if (!failed) description else if (result.contains("需要位置权限") || result.contains("位置权限")) "开启定位显示天气" else "天气暂不可用",
            temperature = temp
        )
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type != Sensor.TYPE_STEP_COUNTER || e.values.isEmpty()) return
        val total = e.values[0].toInt()
        val p = app?.getSharedPreferences("hypercat_avatar_steps", Context.MODE_PRIVATE) ?: return
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        if (p.getString("day", "") != day) p.edit().putString("day", day).putInt("base", total).apply()
        mutable.value = mutable.value.copy(steps = (total - p.getInt("base", total)).coerceAtLeast(0))
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit

    fun setMusic(playing: Boolean, title: String = "", artist: String = "", metadataLyrics: String = "", positionMs: Long = 0L) {
        if (!playing) {
            requestedLyricsKey = ""
            lyricLines = emptyList()
            mutable.value = mutable.value.copy(music = false, track = "", artist = "", lyrics = "", currentLyric = "", musicActive = false, musicBeat = 0f, musicSpectrum = emptyList())
            return
        }
        val safeTitle = title.take(100)
        val safeArtist = artist.take(100)
        val key = safeTitle + "\u0000" + safeArtist
        val previous = mutable.value
        val changed = key != previous.track + "\u0000" + previous.artist
        if (changed) {
            requestedLyricsKey = key
            lyricLines = parseLrc(metadataLyrics)
            mutable.value = previous.copy(
                music = true, musicActive = true, track = safeTitle, artist = safeArtist, lyrics = metadataLyrics.take(12000),
                currentLyric = lyricAt(metadataLyrics, positionMs).ifBlank { "正在获取歌词…" }
            )
            if (metadataLyrics.isBlank()) scope.launch {
                val found = fetchLyrics(safeTitle, safeArtist)
                if (requestedLyricsKey != key) return@launch
                lyricLines = parseLrc(found)
                mutable.value = mutable.value.copy(lyrics = found.take(12000), currentLyric = lyricAt(found, positionMs).ifBlank { "暂无可用歌词" })
            }
        } else {
            val lyrics = previous.lyrics
            val current = lyricAt(lyrics, positionMs).ifBlank { if (lyrics.isBlank()) previous.currentLyric.ifBlank { "正在获取歌词…" } else "暂无可用歌词" }
            mutable.value = previous.copy(music = true, musicActive = true, track = safeTitle, artist = safeArtist, currentLyric = current)
        }
    }

    /**
     * Some players produce output audio without publishing a MediaSession.
     * In that case keep the output-mix Visualizer's FFT samples alive while
     * clearing only track metadata; setMusic(false) intentionally clears FFT
     * for a real stop and must not be used for this metadata-only condition.
     */
    fun setMusicMetadataUnavailable(playing: Boolean) {
        mutable.value = mutable.value.copy(
            music = false,
            musicActive = playing,
            track = "",
            artist = "",
            lyrics = "",
            currentLyric = ""
        )
    }

    fun setMusicLevel(level: Float) { mutable.value = mutable.value.copy(musicBeat = level.coerceIn(0f, 1f)) }
    fun setMusicSpectrum(values: List<Float>) { mutable.value = mutable.value.copy(musicSpectrum = values.take(40).map { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }) }

    private fun parseLrc(value: String): List<Pair<Long, String>> {
        if (value.isBlank()) return emptyList()
        val pattern = Regex("^\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\](.*)$")
        return value.lineSequence().mapNotNull { line ->
            val match = pattern.matchEntire(line.trim()) ?: return@mapNotNull null
            val minutes = match.groupValues[1].toLongOrNull() ?: 0L
            val seconds = match.groupValues[2].toLongOrNull() ?: 0L
            val fraction = match.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            val text = match.groupValues[4].trim()
            if (text.isBlank()) null else (minutes * 60_000L + seconds * 1_000L + fraction) to text
        }.sortedBy { it.first }.toList()
    }

    private fun lyricAt(value: String, positionMs: Long): String {
        val lines = lyricLines.ifEmpty { parseLrc(value) }
        if (lines.isNotEmpty()) return lines.lastOrNull { it.first <= positionMs }?.second.orEmpty()
        return value.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() && !it.startsWith("[") }.orEmpty()
    }

    private fun fetchLyrics(title: String, artist: String): String {
        if (title.isBlank()) return ""
        val query = URLEncoder.encode(listOf(title, artist).filter { it.isNotBlank() }.joinToString(" "), Charsets.UTF_8.name())
        val connection = (URL("https://lrclib.net/api/search?q=$query").openConnection() as HttpURLConnection).apply {
            connectTimeout = 7000; readTimeout = 9000; setRequestProperty("User-Agent", "HyperCatAI/0.9.88")
        }
        return try {
            if (connection.responseCode !in 200..299) return ""
            val results = org.json.JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            var fallback = ""
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val synced = item.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                if (synced != null) return synced
                if (fallback.isBlank()) fallback = item.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            }
            fallback
        } catch (_: Exception) { "" } finally { connection.disconnect() }
    }

    fun handleMediaAction(context: Context, action: String) {
        if (action == "music_settings") {
            runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        runCatching {
            val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val sessions = manager.getActiveSessions(ComponentName(context, AvatarMediaNotificationListener::class.java))
            val controller = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: sessions.firstOrNull() ?: return@runCatching
            when (action) {
                "media_toggle" -> if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) controller.transportControls.pause() else controller.transportControls.play()
                "media_next" -> controller.transportControls.skipToNext()
                "media_previous" -> controller.transportControls.skipToPrevious()
            }
        }
    }
}

class AvatarMediaNotificationListener : NotificationListenerService() {
    companion object {
        private const val ACTION_MUSIC_SPECTRUM = "com.hypercat.ai.rear.MUSIC_SPECTRUM"
        private const val EXTRA_MUSIC_SPECTRUM = "music_spectrum_json"
        // MAML can be hosted by the rear-display service or the theme process,
        // depending on the HyperOS card entry point. Send only to these two system hosts.
        private val REAR_SCREEN_HOST_PACKAGES = arrayOf(
            "com.xiaomi.subscreencenter",
            "com.android.thememanager"
        )
    }
    @Volatile private var lastSpectrumBroadcastAt = 0L
    private fun publishSpectrumToRear(values: List<Float>) {
        // MAML's DateTime.Second provider refresh is too slow for an audio visualizer.
        // Keep updates near the card's 30 fps and always allow the empty/stop event through.
        val now = SystemClock.elapsedRealtime()
        if (values.isNotEmpty() && now - lastSpectrumBroadcastAt < 33L) return
        lastSpectrumBroadcastAt = now
        val payload = org.json.JSONArray(values).toString()
        REAR_SCREEN_HOST_PACKAGES.forEach { hostPackage ->
            val intent = Intent(ACTION_MUSIC_SPECTRUM)
                .setPackage(hostPackage)
                .putExtra(EXTRA_MUSIC_SPECTRUM, payload)
            runCatching { sendBroadcast(intent) }
                .onFailure { Log.w("HyperCatSpectrum", "Unable to publish spectrum to $hostPackage", it) }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var musicVisualizer: Visualizer? = null
    @Volatile private var lastFftAt = 0L
    private val poll = object : Runnable {
        override fun run() { refresh(); handler.postDelayed(this, 1200L) }
    }
    private fun refresh() {
        AvatarDeviceStateStore.resume(applicationContext)
        runCatching {
            val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val controller = manager.getActiveSessions(ComponentName(this, AvatarMediaNotificationListener::class.java))
                .firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            if (controller == null) {
                // Keep playback detection separate from MediaSession metadata:
                // many players output audio without publishing a session.
                val audioManager = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                val musicActive = audioManager.isMusicActive
                AvatarDeviceStateStore.setMusicMetadataUnavailable(musicActive)
                if (musicActive) startMusicVisualizer() else stopMusicVisualizer()
                return
            }
            val metadata = controller.metadata
            val playback = controller.playbackState
            val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
            val position = playback?.let {
                if (it.state == PlaybackState.STATE_PLAYING && it.lastPositionUpdateTime > 0L)
                    it.position + ((SystemClock.elapsedRealtime() - it.lastPositionUpdateTime) * it.playbackSpeed).toLong()
                else it.position
            } ?: 0L
            val lyrics = metadata?.getString("android.media.metadata.LYRICS").orEmpty()
            AvatarDeviceStateStore.setMusic(true, title, artist, lyrics, position)
            startMusicVisualizer()
        }.onFailure { AvatarDeviceStateStore.setMusic(false); stopMusicVisualizer() }
    }
    private fun startMusicVisualizer() {
        if (musicVisualizer != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            AvatarDeviceStateStore.setMusicSpectrum(emptyList())
            Log.w("HyperCatSpectrum", "FFT capture skipped: RECORD_AUDIO runtime permission is not granted")
            return
        }
        // A new capture session must not inherit the previous track's FFT timestamp.
        lastFftAt = 0L
        runCatching {
            Visualizer(0).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1]
                scalingMode = Visualizer.SCALING_MODE_NORMALIZED
                val captureRate = minOf(Visualizer.getMaxCaptureRate(), 30_000) // 30 Hz is enough for a 30 fps rear card
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer, waveform: ByteArray, samplingRate: Int) {
                        if (waveform.size < 64) return
                        var energy = 0.0
                        for (sample in waveform) {
                            val normalized = ((sample.toInt() and 0xFF) - 128) / 128.0
                            energy += normalized * normalized
                        }
                        AvatarDeviceStateStore.setMusicLevel(
                            (kotlin.math.sqrt(energy / waveform.size) * 2.6).coerceIn(0.02, 1.0).toFloat()
                        )
                        // Certain HyperOS audio HALs omit FFT callbacks. Calculate a real,
                        // windowed spectrum from the same playback waveform in that case.
                        val now = SystemClock.elapsedRealtime()
                        if (lastFftAt == 0L || now - lastFftAt > 450L) {
                            spectrumFromWaveform(waveform).also { AvatarDeviceStateStore.setMusicSpectrum(it); publishSpectrumToRear(it) }
                        }
                    }

                    override fun onFftDataCapture(v: Visualizer, fft: ByteArray, samplingRate: Int) {
                        lastFftAt = SystemClock.elapsedRealtime()
                        // Android Visualizer FFT layout: DC at [0], Nyquist at [1],
                        // then interleaved real/imaginary values from bin 1 onward.
                        val maxBin = (fft.size - 2) / 2
                        if (maxBin < 2) return
                        val bands = ArrayList<Float>(40)
                        val logMax = kotlin.math.ln(maxBin.toDouble())
                        for (band in 0 until 40) {
                            val low = kotlin.math.exp(logMax * band / 40.0)
                            val high = kotlin.math.exp(logMax * (band + 1) / 40.0)
                            val start = kotlin.math.max(1, kotlin.math.floor(low).toInt())
                            val endExclusive = kotlin.math.min(maxBin + 1, kotlin.math.max(start + 1, kotlin.math.ceil(high).toInt()))
                            var peak = 0.0
                            for (bin in start until endExclusive) {
                                val offset = bin * 2
                                if (offset + 1 >= fft.size) break
                                val magnitude = kotlin.math.hypot(fft[offset].toDouble(), fft[offset + 1].toDouble())
                                if (magnitude > peak) peak = magnitude
                            }
                            // Log compression preserves quiet bass/mid detail without clipping peaks.
                            bands += (kotlin.math.ln(1.0 + peak) / kotlin.math.ln(181.0)).coerceIn(0.0, 1.0).toFloat()
                        }
                        AvatarDeviceStateStore.setMusicSpectrum(bands)
                        publishSpectrumToRear(bands)
                    }
                }, captureRate, true, true)
                enabled = true
            }
        }.onSuccess {
            musicVisualizer = it
            Log.i("HyperCatSpectrum", "Playback-mix Visualizer started; captureSize=${it.captureSize}, captureRate=${captureRate}mHz, platformMax=${Visualizer.getMaxCaptureRate()}mHz")
        }.onFailure { error ->
            AvatarDeviceStateStore.setMusicSpectrum(emptyList())
            Log.e("HyperCatSpectrum", "Playback-mix Visualizer/FFT initialization failed", error)
        }
    }

    /**
     * ROM fallback: a Hann-windowed DFT over actual playback waveform samples.
     * This is real captured audio, never a synthetic/random animation.
     */
    private fun spectrumFromWaveform(waveform: ByteArray): List<Float> {
        val size = minOf(waveform.size, 256)
        if (size < 64) return emptyList()
        val samples = DoubleArray(size) { index ->
            val sourceIndex = index * waveform.size / size
            val value = ((waveform[sourceIndex].toInt() and 0xFF) - 128) / 128.0
            value * (0.5 - 0.5 * kotlin.math.cos(2.0 * Math.PI * index / (size - 1)))
        }
        val maxBin = size / 2
        val logMax = kotlin.math.ln(maxBin.toDouble())
        return List(40) { band ->
            val start = maxOf(1, kotlin.math.floor(kotlin.math.exp(logMax * band / 40.0)).toInt())
            val endExclusive = minOf(maxBin + 1, maxOf(start + 1, kotlin.math.ceil(kotlin.math.exp(logMax * (band + 1) / 40.0)).toInt()))
            var peak = 0.0
            for (bin in start until endExclusive) {
                var real = 0.0
                var imaginary = 0.0
                for (sampleIndex in samples.indices) {
                    val angle = 2.0 * Math.PI * bin * sampleIndex / size
                    real += samples[sampleIndex] * kotlin.math.cos(angle)
                    imaginary -= samples[sampleIndex] * kotlin.math.sin(angle)
                }
                peak = maxOf(peak, kotlin.math.hypot(real, imaginary) * 2.0 / size)
            }
            (kotlin.math.ln(1.0 + peak * 9.0) / kotlin.math.ln(10.0)).coerceIn(0.0, 1.0).toFloat()
        }
    }

    private fun stopMusicVisualizer() {
        runCatching { musicVisualizer?.enabled = false }
        runCatching { musicVisualizer?.release() }
        musicVisualizer = null
        AvatarDeviceStateStore.setMusicLevel(0f)
        AvatarDeviceStateStore.setMusicSpectrum(emptyList())
        publishSpectrumToRear(emptyList())
    }
    override fun onListenerConnected() {
        super.onListenerConnected()
        // refresh() decides whether playback is active before attaching session 0.
        handler.removeCallbacks(poll)
        refresh()
        handler.postDelayed(poll, 1200L)
    }
    override fun onNotificationPosted(s: StatusBarNotification?) { refresh() }
    override fun onNotificationRemoved(s: StatusBarNotification?) { refresh() }
    override fun onListenerDisconnected() { handler.removeCallbacks(poll); stopMusicVisualizer(); AvatarDeviceStateStore.setMusic(false); super.onListenerDisconnected() }
    override fun onDestroy() { handler.removeCallbacks(poll); stopMusicVisualizer(); super.onDestroy() }
}

@Composable
fun AvatarStatusBadges(modifier: Modifier = Modifier, rearControls: Boolean = false) {
    val s by AvatarDeviceStateStore.state.collectAsState()
    val context = LocalContext.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        AvatarStatusBadge(
            if (s.battery >= 0) (if (s.charging) "⚡" else "🔋") + s.battery + "%" else "🔋 --",
            Modifier
        )
        AvatarStatusBadge(
            if (s.temperature.isNotBlank()) "☀ " + s.temperature + "°" else if (s.weather.isNotBlank()) "☀ " + s.weather.take(4) else "☀ --",
            Modifier.clickable {
                runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        )
    }
    if (rearControls) {
        Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AvatarStatusBadge("⏮ 上一首", Modifier.weight(1f).clickable { AvatarDeviceStateStore.handleMediaAction(context, "media_previous") })
            AvatarStatusBadge(if (s.music) "⏸ 暂停" else "▶ 播放", Modifier.weight(1f).clickable { AvatarDeviceStateStore.handleMediaAction(context, "media_toggle") })
            AvatarStatusBadge("⏭ 下一首", Modifier.weight(1f).clickable { AvatarDeviceStateStore.handleMediaAction(context, "media_next") })
        }
    }
}
@Composable
private fun AvatarStatusBadge(t: String, modifier: Modifier = Modifier) {
    Text(t, color = Color.White, fontSize = 8.5.sp, maxLines = 1,
        modifier = modifier.background(Color(0xB8222B3B), RoundedCornerShape(20.dp)).padding(horizontal = 5.dp, vertical = 3.dp))
}
