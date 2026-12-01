package com.hypercat.ai.rear

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

data class RearCardSettings(
    val showWeather: Boolean = true,
    val showBattery: Boolean = true,
    val showSteps: Boolean = true,
    val backgroundColor: String = "#080B12",
    val weatherX: Float = .06f, val weatherY: Float = .08f, val weatherScale: Float = 1f,
    val batteryX: Float = .70f, val batteryY: Float = .08f, val batteryScale: Float = 1f,
    val stepsX: Float = .38f, val stepsY: Float = .84f, val stepsScale: Float = 1f,
    val fontFamily: String = "sans", val fontSize: Float = 14f, val fontColor: String = "#FFFFFF",
    val spectrumColor: String = "#63D9FF", val spectrumEnabled: Boolean = true
)

object RearCardSettingsStore {
    private const val PREFS = "rear_card_settings"
    private fun color(value: String, fallback: String) =
        value.takeIf { it.matches(Regex("^#[0-9A-Fa-f]{6}$")) } ?: fallback
    private fun Context.prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(context: Context): RearCardSettings {
        val p = context.prefs()
        val legacy = AvatarStateStore.read(context).backgroundColor
        return RearCardSettings(
            showWeather = p.getBoolean("show_weather", true),
            showBattery = p.getBoolean("show_battery", true),
            showSteps = p.getBoolean("show_steps", true),
            backgroundColor = color(p.getString("background_color", legacy) ?: legacy, "#080B12"),
            weatherX = p.getFloat("weather_x", .06f).coerceIn(0f, .94f),
            weatherY = p.getFloat("weather_y", .08f).coerceIn(0f, .94f),
            weatherScale = p.getFloat("weather_scale", 1f).coerceIn(.5f, 2f),
            batteryX = p.getFloat("battery_x", .70f).coerceIn(0f, .94f),
            batteryY = p.getFloat("battery_y", .08f).coerceIn(0f, .94f),
            batteryScale = p.getFloat("battery_scale", 1f).coerceIn(.5f, 2f),
            stepsX = p.getFloat("steps_x", .38f).coerceIn(0f, .94f),
            stepsY = p.getFloat("steps_y", .84f).coerceIn(0f, .94f),
            stepsScale = p.getFloat("steps_scale", 1f).coerceIn(.5f, 2f),
            fontFamily = p.getString("font_family", "sans") ?: "sans",
            fontSize = p.getFloat("font_size", 14f).coerceIn(8f, 32f),
            fontColor = color(p.getString("font_color", "#FFFFFF") ?: "#FFFFFF", "#FFFFFF"),
            spectrumColor = color(p.getString("spectrum_color", "#63D9FF") ?: "#63D9FF", "#63D9FF"),
            spectrumEnabled = p.getBoolean("spectrum_enabled", true)
        )
    }

    fun save(context: Context, value: RearCardSettings) {
        val p = context.prefs()
        check(p.edit()
            .putBoolean("show_weather", value.showWeather).putBoolean("show_battery", value.showBattery)
            .putBoolean("show_steps", value.showSteps).putString("background_color", color(value.backgroundColor, "#080B12"))
            .putFloat("weather_x", value.weatherX.coerceIn(0f, .94f)).putFloat("weather_y", value.weatherY.coerceIn(0f, .94f)).putFloat("weather_scale", value.weatherScale.coerceIn(.5f, 2f))
            .putFloat("battery_x", value.batteryX.coerceIn(0f, .94f)).putFloat("battery_y", value.batteryY.coerceIn(0f, .94f)).putFloat("battery_scale", value.batteryScale.coerceIn(.5f, 2f))
            .putFloat("steps_x", value.stepsX.coerceIn(0f, .94f)).putFloat("steps_y", value.stepsY.coerceIn(0f, .94f)).putFloat("steps_scale", value.stepsScale.coerceIn(.5f, 2f))
            .putString("font_family", value.fontFamily).putFloat("font_size", value.fontSize)
            .putString("font_color", color(value.fontColor, "#FFFFFF")).putString("spectrum_color", color(value.spectrumColor, "#63D9FF"))
            .putBoolean("spectrum_enabled", value.spectrumEnabled).commit()) { "无法保存背屏显示设置" }
        AvatarStateStore.setBackgroundColor(context, color(value.backgroundColor, "#080B12"))
        context.contentResolver.notifyChange(AvatarStateStore.AVATAR_URI, null)
    }

    fun apply(context: Context, action: String): Boolean {
        val current = read(context)
        val next = when (action) {
            "rear_weather_on" -> current.copy(showWeather = true)
            "rear_weather_off" -> current.copy(showWeather = false)
            "rear_battery_on" -> current.copy(showBattery = true)
            "rear_battery_off" -> current.copy(showBattery = false)
            "rear_steps_on" -> current.copy(showSteps = true)
            "rear_steps_off" -> current.copy(showSteps = false)
            "rear_color_midnight" -> current.copy(backgroundColor = "#080B12")
            "rear_color_black" -> current.copy(backgroundColor = "#000000")
            "rear_color_blue" -> current.copy(backgroundColor = "#14243D")
            "rear_color_purple" -> current.copy(backgroundColor = "#30213F")
            "rear_color_green" -> current.copy(backgroundColor = "#18352F")
            "rear_color_warm" -> current.copy(backgroundColor = "#3A3028")
            else -> return false
        }
        save(context, next)
        return true
    }
}

@Composable
fun RearAvatarDisplaySettingsDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var settings by remember { mutableStateOf(RearCardSettingsStore.read(context)) }
    fun update(next: RearCardSettings) { settings = next }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.92f), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("背屏虚拟形象显示设置", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("实时预览", style = MaterialTheme.typography.titleMedium)
                    RearCardPreview(settings)
                    Text("预览会同步显示天气、步数、电量的位置、大小和字体样式。保存后才会应用到已部署的背屏卡片。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("显示开关", style = MaterialTheme.typography.titleMedium)
                    SettingSwitch("天气", settings.showWeather) { update(settings.copy(showWeather = it)) }
                    SettingSwitch("步数", settings.showSteps) { update(settings.copy(showSteps = it)) }
                    SettingSwitch("电量", settings.showBattery) { update(settings.copy(showBattery = it)) }
                    SettingSwitch("播放音乐时显示频谱", settings.spectrumEnabled) { update(settings.copy(spectrumEnabled = it)) }
                    Text("背屏背景颜色（无极调节）", style = MaterialTheme.typography.titleMedium)
                    ColorTuning("色相", settings.backgroundColor) { update(settings.copy(backgroundColor = it)) }
                    Text("信息位置与大小", style = MaterialTheme.typography.titleMedium)
                    PositionSizeControls("天气", settings.weatherX, settings.weatherY, settings.weatherScale, { x,y,s -> update(settings.copy(weatherX=x,weatherY=y,weatherScale=s)) })
                    PositionSizeControls("步数", settings.stepsX, settings.stepsY, settings.stepsScale, { x,y,s -> update(settings.copy(stepsX=x,stepsY=y,stepsScale=s)) })
                    PositionSizeControls("电量", settings.batteryX, settings.batteryY, settings.batteryScale, { x,y,s -> update(settings.copy(batteryX=x,batteryY=y,batteryScale=s)) })
                    Text("字体样式", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("sans" to "无衬线", "serif" to "衬线", "mono" to "等宽").forEach { (id,label) ->
                            FilterChip(selected=settings.fontFamily==id,onClick={update(settings.copy(fontFamily=id))},label={Text(label)})
                        }
                    }
                    Text("字号：${settings.fontSize.roundToInt()} sp")
                    Slider(value=settings.fontSize,onValueChange={update(settings.copy(fontSize=it))},valueRange=8f..32f)
                    ColorTuning("字体颜色", settings.fontColor) { update(settings.copy(fontColor=it)) }
                    Text("频谱颜色", style = MaterialTheme.typography.titleMedium)
                    ColorTuning("频谱色相", settings.spectrumColor) { update(settings.copy(spectrumColor=it)) }
                    Text("提示：频谱读取系统音乐会话的音频可视化数据；部分播放器或系统限制下可能无法提供实时数据。", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick={settings=RearCardSettings()}, modifier=Modifier.weight(1f)) { Text("恢复默认") }
                    Button(onClick={RearCardSettingsStore.save(context,settings);onDismiss()}, modifier=Modifier.weight(1f)) { Text("保存并应用") }
                }
            }
        }
    }
}

@Composable private fun SettingSwitch(title: String, checked: Boolean, onChange: (Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
        Text(title, modifier=Modifier.weight(1f))
        Switch(checked=checked,onCheckedChange=onChange)
    }
}
@Composable private fun PositionSizeControls(title:String,x:Float,y:Float,scale:Float,onChange:(Float,Float,Float)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Text("$title 位置与大小", style=MaterialTheme.typography.labelLarge)
        Text("水平位置：${(x*100).roundToInt()}%")
        Slider(value=x,onValueChange={onChange(it,y,scale)},valueRange=0f..0.94f)
        Text("垂直位置：${(y*100).roundToInt()}%")
        Slider(value=y,onValueChange={onChange(x,it,scale)},valueRange=0f..0.94f)
        Text("显示大小：${(scale*100).roundToInt()}%")
        Slider(value=scale,onValueChange={onChange(x,y,it)},valueRange=.5f..2f)
    }
}
@Composable private fun ColorTuning(title:String,value:String,onChange:(String)->Unit) {
    val parsed = runCatching { android.graphics.Color.parseColor(value) }.getOrDefault(android.graphics.Color.WHITE)
    var hue by remember(value) { mutableFloatStateOf(android.graphics.Color.colorToHSV(parsed, FloatArray(3)).let { hsv -> FloatArray(3).also { android.graphics.Color.colorToHSV(parsed,it) } }[0]) }
    Text("$title · ${value.uppercase()}")
    Slider(value=hue,onValueChange={hue=it; val rgb=android.graphics.Color.HSVToColor(floatArrayOf(it, .72f, .28f + .72f));onChange("#%06X".format(0xFFFFFF and rgb))},valueRange=0f..360f)
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Color(parsed)).border(1.dp,MaterialTheme.colorScheme.outline,CircleShape))
        Text("色相连续可调；拖动滑块即可预览颜色",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable private fun RearCardPreview(s:RearCardSettings) {
    val bg=runCatching { Color(android.graphics.Color.parseColor(s.backgroundColor)) }.getOrDefault(Color(0xFF080B12))
    val fg=runCatching { Color(android.graphics.Color.parseColor(s.fontColor)) }.getOrDefault(Color.White)
    val spec=runCatching { Color(android.graphics.Color.parseColor(s.spectrumColor)) }.getOrDefault(Color.Cyan)
    BoxWithConstraints(Modifier.fillMaxWidth().height(178.dp).clip(RoundedCornerShape(14.dp)).background(bg).border(1.dp,MaterialTheme.colorScheme.outline,RoundedCornerShape(14.dp))) {
        Text("虚拟形象",Modifier.align(Alignment.Center),color=fg.copy(alpha=.9f),fontSize=20.sp)
        @Composable fun badge(label:String,x:Float,y:Float,scale:Float) {
            Text(label,Modifier.offset(x=maxWidth*x,y=maxHeight*y).background(Color.Transparent).padding(2.dp),color=fg,fontSize=(s.fontSize*scale*.55f).sp,fontFamily=when(s.fontFamily){"serif"->FontFamily.Serif;"mono"->FontFamily.Monospace;else->FontFamily.SansSerif},maxLines=1)
        }
        if(s.showWeather) badge("☀ 26° 多云",s.weatherX,s.weatherY,s.weatherScale)
        if(s.showBattery) badge("▰ 86%",s.batteryX,s.batteryY,s.batteryScale)
        if(s.showSteps) badge("步数 6,820",s.stepsX,s.stepsY,s.stepsScale)
        if(s.spectrumEnabled) Canvas(Modifier.fillMaxWidth(.7f).height(22.dp).align(Alignment.BottomCenter).padding(bottom=3.dp)) {
            val bars=24
            for(i in 0 until bars) {
                val h=size.height*(.18f+((i*17)%13)/16f)
                drawLine(spec,androidx.compose.ui.geometry.Offset(i*size.width/bars,size.height),androidx.compose.ui.geometry.Offset(i*size.width/bars,size.height-h),strokeWidth=3.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}
