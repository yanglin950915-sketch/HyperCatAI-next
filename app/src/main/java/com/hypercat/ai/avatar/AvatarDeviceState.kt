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
import kotlinx.coroutines.flow.update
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
            mutable.update {
                it.copy(
                    music = false,
                    track = "",
                    artist = "",
                    lyrics = "",
                    currentLyric = "",
                    musicActive = false,
                    musicBeat = 0f,
                    musicSpectrum = emptyList()
                )
            }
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
            mutable.update { current ->
                current.copy(
                    music = true,
                    musicActive = true,
                    track = safeTitle,
                    artist = safeArtist,
                    lyrics = metadataLyrics.take(12000),
                    currentLyric = lyricAt(metadataLyrics, positionMs)
                        .ifBlank { "正在获取歌词…" }
                )
            }

            if (metadataLyrics.isBlank()) scope.launch {
                val found = fetchLyrics(safeTitle, safeArtist)
                if (requestedLyricsKey != key) return@launch
                lyricLines = parseLrc(found)
                mutable.update { current ->
                    current.copy(
                        lyrics = found.take(12000),
                        currentLyric = lyricAt(found, positionMs)
                            .ifBlank { "暂无可用歌词" }
                    )
                }
            }
        } else {
            mutable.update { current ->
                val currentLyric = lyricAt(current.lyrics, positionMs)
                    .ifBlank {
                        if (current.lyrics.isBlank()) {
                            current.currentLyric.ifBlank { "正在获取歌词…" }
                        } else {
                            "暂无可用歌词"
                        }
                    }
                current.copy(
                    music = true,
                    musicActive = true,
                    track = safeTitle,
                    artist = safeArtist,
                    currentLyric = currentLyric
                )
            }
        }
    }

    /**
     * Some players output audio without publishing MediaSession metadata.
     * Keep playback/FFT state but clear stale track and lyric information.
     */
    fun setMusicMetadataUnavailable(playing: Boolean) {
        mutable.update {
            it.copy(
                music = false,
                musicActive = playing,
                track = "",
                artist = "",
                lyrics = "",
                currentLyric = ""
            )
        }
    }

    fun setMusicLevel(level: Float) {
        val safe = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
        mutable.update { it.copy(musicBeat = safe) }
    }

    fun setMusicSpectrum(values: List<Float>) {
        val clean = values.take(40).map { value ->
            if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
        }
        mutable.update { it.copy(musicSpectrum = clean) }
    }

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
    private var lastFallbackAt = 0L
    @Volatile private var spectrumPeak = 0.08f

    private fun startMusicVisualizer() {
        if (musicVisualizer != null) return

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            AvatarDeviceStateStore.setMusicSpectrum(emptyList())
            Log.w("HyperCatSpectrum", "Capture skipped: RECORD_AUDIO permission is not granted")
            return
        }

        var candidate: Visualizer? = null
        val listener = object : Visualizer.OnDataCaptureListener {
            override fun onWaveFormDataCapture(
                visualizer: Visualizer,
                waveform: ByteArray,
                samplingRate: Int
            ) {
                if (waveform.isEmpty()) return

                var energy = 0.0
                for (sample in waveform) {
                    val normalized = ((sample.toInt() and 0xFF) - 128) / 128.0
                    energy += normalized * normalized
                }
                AvatarDeviceStateStore.setMusicLevel(
                    (kotlin.math.sqrt(energy / waveform.size) * 2.6)
                        .coerceIn(0.02, 1.0).toFloat()
                )

                val now = SystemClock.elapsedRealtime()
                if (now - lastFftAt > 800L && now - lastFallbackAt >= 200L) {
                    lastFallbackAt = now
                    val fallback = spectrumFromWaveform(waveform)
                    if (fallback.isNotEmpty()) {
                        AvatarDeviceStateStore.setMusicSpectrum(fallback)
                    }
                }
            }

            override fun onFftDataCapture(
                visualizer: Visualizer,
                fft: ByteArray,
                samplingRate: Int
            ) {
                val bands = fftToBands(fft) ?: return
                lastFftAt = SystemClock.elapsedRealtime()
                AvatarDeviceStateStore.setMusicSpectrum(bands)
            }
        }

        try {
            // Keep a strong reference before configuring: any later failure must
            // still release the partially initialized native Visualizer.
            val visualizer = Visualizer(0)
            candidate = visualizer
            musicVisualizer = visualizer
            visualizer.apply {
                val range = Visualizer.getCaptureSizeRange()
                captureSize = range[1]
                scalingMode = Visualizer.SCALING_MODE_NORMALIZED
                setDataCaptureListener(
                    listener,
                    (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(1),
                    true,
                    true
                )
                enabled = true
            }
            lastFftAt = 0L
            lastFallbackAt = 0L
            Log.i(
                "HyperCatSpectrum",
                "Visualizer(0) enabled; captureSize=${visualizer.captureSize}"
            )
        } catch (error: Exception) {
            Log.e("HyperCatSpectrum", "Visualizer(0) initialization failed", error)
            runCatching { candidate?.enabled = false }
            runCatching { candidate?.release() }
            musicVisualizer = null
            lastFftAt = 0L
            lastFallbackAt = 0L
            AvatarDeviceStateStore.setMusicLevel(0f)
            AvatarDeviceStateStore.setMusicSpectrum(emptyList())
        }
    }

    /**
     * Android Visualizer FFT data stores signed real/imaginary byte pairs for
     * bins 1..N/2-1. Byte 0 and byte 1 are the special DC and Nyquist values;
     * they are deliberately excluded from the complex-bin loop.
     */
    private fun fftToBands(fft: ByteArray): List<Float>? {
        val maxBin = fft.size / 2 - 1
        if (maxBin < 2) return null

        val maxLog = kotlin.math.ln(maxBin.toDouble())
        val raw = FloatArray(40)

        for (band in 0 until 40) {
            val start = kotlin.math.floor(
                kotlin.math.exp(maxLog * band / 40.0)
            ).toInt().coerceIn(1, maxBin)
            val end = if (band == 39) {
                maxBin + 1
            } else {
                kotlin.math.ceil(
                    kotlin.math.exp(maxLog * (band + 1) / 40.0)
                ).toInt().coerceIn(start + 1, maxBin + 1)
            }

            var peakMagnitude = 0.0
            for (bin in start until end) {
                val offset = bin * 2
                if (offset + 1 >= fft.size) break
                val real = fft[offset].toDouble()
                val imaginary = fft[offset + 1].toDouble()
                val magnitude = kotlin.math.hypot(real, imaginary)
                if (magnitude > peakMagnitude) peakMagnitude = magnitude
            }

            // Convert linear complex magnitude to a stable 0..1 display value.
            val normalizedMagnitude = (peakMagnitude / 181.0).coerceIn(0.0, 1.0)
            raw[band] = (
                kotlin.math.ln(1.0 + normalizedMagnitude * 12.0) /
                    kotlin.math.ln(13.0)
                ).toFloat()
        }

        val framePeak = raw.maxOrNull() ?: 0f
        spectrumPeak = maxOf(framePeak, spectrumPeak * 0.92f).coerceAtLeast(0.06f)
        val gain = (0.90f / spectrumPeak).coerceIn(1f, 4f)
        return raw.map { value ->
            val amplified = (value * gain).coerceIn(0f, 1f)
            if (amplified < 0.025f) 0f else amplified
        }
    }

    /**
     * Low-cost radix-2 FFT fallback for devices that provide waveform callbacks
     * but no Visualizer FFT callbacks. Uses 512 samples and runs at most 5 Hz.
     */
    private fun spectrumFromWaveform(waveform: ByteArray): List<Float> {
        val size = 512
        if (waveform.size < 64) return emptyList()

        val real = DoubleArray(size)
        val imaginary = DoubleArray(size)
        for (index in 0 until size) {
            val sourceIndex = index * waveform.size / size
            val sample = ((waveform[sourceIndex].toInt() and 0xFF) - 128) / 128.0
            val window = 0.5 - 0.5 * kotlin.math.cos(
                2.0 * Math.PI * index / (size - 1)
            )
            real[index] = sample * window
        }

        // In-place iterative radix-2 Cooley-Tukey FFT.
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tempReal = real[i]
                real[i] = real[j]
                real[j] = tempReal
                val tempImaginary = imaginary[i]
                imaginary[i] = imaginary[j]
                imaginary[j] = tempImaginary
            }
        }

        var length = 2
        while (length <= size) {
            val angle = -2.0 * Math.PI / length
            val stepReal = kotlin.math.cos(angle)
            val stepImaginary = kotlin.math.sin(angle)
            val half = length / 2
            var base = 0
            while (base < size) {
                var twiddleReal = 1.0
                var twiddleImaginary = 0.0
                for (offset in 0 until half) {
                    val even = base + offset
                    val odd = even + half
                    val oddReal = real[odd] * twiddleReal -
                        imaginary[odd] * twiddleImaginary
                    val oddImaginary = real[odd] * twiddleImaginary +
                        imaginary[odd] * twiddleReal
                    real[odd] = real[even] - oddReal
                    imaginary[odd] = imaginary[even] - oddImaginary
                    real[even] += oddReal
                    imaginary[even] += oddImaginary
                    val nextTwiddleReal =
                        twiddleReal * stepReal - twiddleImaginary * stepImaginary
                    twiddleImaginary =
                        twiddleReal * stepImaginary + twiddleImaginary * stepReal
                    twiddleReal = nextTwiddleReal
                }
                base += length
            }
            length = length shl 1
        }

        val maxBin = size / 2 - 1
        val maxLog = kotlin.math.ln(maxBin.toDouble())
        return List(40) { band ->
            val start = kotlin.math.floor(
                kotlin.math.exp(maxLog * band / 40.0)
            ).toInt().coerceIn(1, maxBin)
            val end = if (band == 39) {
                maxBin + 1
            } else {
                kotlin.math.ceil(
                    kotlin.math.exp(maxLog * (band + 1) / 40.0)
                ).toInt().coerceIn(start + 1, maxBin + 1)
            }

            var peak = 0.0
            for (bin in start until end) {
                val magnitude = kotlin.math.hypot(real[bin], imaginary[bin]) * 2.0 / size
                if (magnitude > peak) peak = magnitude
            }
            val normalized = (
                kotlin.math.ln(1.0 + peak * 12.0) / kotlin.math.ln(13.0)
            ).coerceIn(0.0, 1.0).toFloat()
            if (normalized < 0.025f) 0f else normalized
        }
    }

    private fun stopMusicVisualizer() {
        val current = musicVisualizer
        musicVisualizer = null
        runCatching { current?.enabled = false }
        runCatching { current?.release() }
        lastFftAt = 0L
        lastFallbackAt = 0L
        spectrumPeak = 0.08f
        AvatarDeviceStateStore.setMusicLevel(0f)
        AvatarDeviceStateStore.setMusicSpectrum(emptyList())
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
