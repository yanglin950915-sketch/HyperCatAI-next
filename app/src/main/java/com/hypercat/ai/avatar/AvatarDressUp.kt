package com.hypercat.ai.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Path as NativePath
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberInfiniteTransition
import androidx.compose.runtime.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** A compact, fully local layered-avatar recipe. It contains no user image or cloud dependency. */
data class AvatarDressUpProfile(
    val id: String = "",
    val name: String = "我的形象",
    val personality: String = "友好、乐于助人。",
    val hairStyle: String = "long",
    val hairColor: String = "#563B55",
    val eyeColor: String = "#4A91B8",
    val outfitStyle: String = "dress",
    val outfitColor: String = "#8B78C8",
    val skinColor: String = "#F5CDBB",
    val accessory: String = "bow",
    val backgroundColor: String = "#F4EEF7"
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("personality", personality)
        .put("hairStyle", hairStyle).put("hairColor", hairColor)
        .put("eyeColor", eyeColor).put("outfitStyle", outfitStyle)
        .put("outfitColor", outfitColor).put("skinColor", skinColor)
        .put("accessory", accessory).put("backgroundColor", backgroundColor)

    companion object {
        fun fromJson(value: JSONObject) = AvatarDressUpProfile(
            id = value.optString("id"),
            name = value.optString("name", "我的形象").take(32),
            personality = value.optString("personality", "友好、乐于助人。").take(500),
            hairStyle = value.optString("hairStyle", "long"),
            hairColor = safeColor(value.optString("hairColor"), "#563B55"),
            eyeColor = safeColor(value.optString("eyeColor"), "#4A91B8"),
            outfitStyle = value.optString("outfitStyle", "dress"),
            outfitColor = safeColor(value.optString("outfitColor"), "#8B78C8"),
            skinColor = safeColor(value.optString("skinColor"), "#F5CDBB"),
            accessory = value.optString("accessory", "bow"),
            backgroundColor = safeColor(value.optString("backgroundColor"), "#F4EEF7")
        )
        private fun safeColor(value: String, fallback: String) =
            value.takeIf { it.matches(Regex("^#[0-9A-Fa-f]{6}$")) } ?: fallback
    }
}

/** Local wardrobe/profile store. The index is atomically replaced after each edit. */
object AvatarDressUpStore {
    private const val MAX_PROFILES = 100
    private fun root(context: Context) = File(context.filesDir, "avatar_dressup")
    private fun index(context: Context) = File(root(context), "profiles.json")

    @Synchronized
    fun list(context: Context): List<AvatarDressUpProfile> {
        val file = index(context)
        if (!file.isFile || file.length() > 2L * 1024 * 1024) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val profile = AvatarDressUpProfile.fromJson(item)
                    if (profile.id.matches(Regex("^dressup_[a-f0-9]{12}$"))) add(profile)
                }
            }.take(MAX_PROFILES)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(context: Context, draft: AvatarDressUpProfile): AvatarDressUpProfile {
        require(draft.name.isNotBlank()) { "请给虚拟形象起个名字" }
        val old = list(context)
        val id = draft.id.ifBlank { "dressup_" + UUID.randomUUID().toString().replace("-", "").take(12) }
        require(old.any { it.id == id } || old.size < MAX_PROFILES) { "最多保存 100 个形象，请先删除不需要的形象" }
        val saved = draft.copy(
            id = id, name = draft.name.trim().take(32), personality = draft.personality.trim().take(500)
        )
        val next = (old.filterNot { it.id == id } + saved).sortedBy { it.name }
        writePreview(context, saved)
        writeIndex(context, next)
        return saved
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        val old = list(context)
        require(old.any { it.id == id }) { "找不到这个形象" }
        writeIndex(context, old.filterNot { it.id == id })
        listOf("", "_happy", "_sad", "_thinking", "_speaking").forEach { suffix -> File(root(context), "$id$suffix.png").delete() }
    }

    fun previewFile(context: Context, id: String): File = File(root(context), "$id.png")
    fun variantPreviewFile(context: Context, id: String, variant: String): File {
        val safe = variant.takeIf { it in setOf("happy", "sad", "thinking", "speaking") }
        return File(root(context), if (safe == null) "$id.png" else "${id}_${safe}.png")
    }

    private fun writeIndex(context: Context, profiles: List<AvatarDressUpProfile>) {
        val directory = root(context)
        check(directory.isDirectory || directory.mkdirs()) { "无法创建形象目录" }
        val temp = File(directory, "profiles.json.tmp")
        temp.writeText(JSONArray().apply { profiles.forEach { put(it.toJson()) } }.toString())
        val target = index(context)
        check(temp.renameTo(target) || runCatching { target.writeText(temp.readText()); temp.delete(); true }.getOrDefault(false)) {
            "无法保存形象配置"
        }
    }

    private fun writePreview(context: Context, profile: AvatarDressUpProfile) {
        val directory = root(context)
        check(directory.isDirectory || directory.mkdirs()) { "无法创建形象目录" }
        val variants = listOf(
            "normal" to false, "happy" to false, "sad" to false,
            "thinking" to false, "normal" to true
        )
        variants.forEachIndexed { index, (mood, speaking) ->
            val bitmap = Bitmap.createBitmap(420, 640, Bitmap.Config.ARGB_8888)
            try {
                AvatarDressUpPainter.draw(NativeCanvas(bitmap), 420f, 640f, profile, mood, speaking, 0f)
                val suffix = when (index) { 1 -> "_happy"; 2 -> "_sad"; 3 -> "_thinking"; 4 -> "_speaking"; else -> "" }
                val target = File(directory, profile.id + suffix + ".png")
                val temp = File(directory, profile.id + suffix + ".png.tmp")
                FileOutputStream(temp).use { output ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "无法生成形象预览" }
                    output.fd.sync()
                }
                check(temp.renameTo(target) || runCatching { target.writeBytes(temp.readBytes()); temp.delete(); true }.getOrDefault(false)) {
                    "无法保存形象预览"
                }
            } finally { bitmap.recycle() }
        }
    }ge com.hypercat.ai.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Path as NativePath
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberInfiniteTransition
import androidx.compose.runtime.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** A compact, fully local layered-avatar recipe. It contains no user image or cloud dependency. */
data class AvatarDressUpProfile(
    val id: String = "",
    val name: String = "我的形象",
    val personality: String = "友好、乐于助人。",
    val hairStyle: String = "long",
    val hairColor: String = "#563B55",
    val eyeColor: String = "#4A91B8",
    val outfitStyle: String = "dress",
    val outfitColor: String = "#8B78C8",
    val skinColor: String = "#F5CDBB",
    val accessory: String = "bow",
    val backgroundColor: String = "#F4EEF7"
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("personality", personality)
        .put("hairStyle", hairStyle).put("hairColor", hairColor)
        .put("eyeColor", eyeColor).put("outfitStyle", outfitStyle)
        .put("outfitColor", outfitColor).put("skinColor", skinColor)
        .put("accessory", accessory).put("backgroundColor", backgroundColor)

    companion object {
        fun fromJson(value: JSONObject) = AvatarDressUpProfile(
            id = value.optString("id"),
            name = value.optString("name", "我的形象").take(32),
            personality = value.optString("personality", "友好、乐于助人。").take(500),
            hairStyle = value.optString("hairStyle", "long"),
            hairColor = safeColor(value.optString("hairColor"), "#563B55"),
            eyeColor = safeColor(value.optString("eyeColor"), "#4A91B8"),
            outfitStyle = value.optString("outfitStyle", "dress"),
            outfitColor = safeColor(value.optString("outfitColor"), "#8B78C8"),
            skinColor = safeColor(value.optString("skinColor"), "#F5CDBB"),
            accessory = value.optString("accessory", "bow"),
            backgroundColor = safeColor(value.optString("backgroundColor"), "#F4EEF7")
        )
        private fun safeColor(value: String, fallback: String) =
            value.takeIf { it.matches(Regex("^#[0-9A-Fa-f]{6}$")) } ?: fallback
    }
}

/** Local wardrobe/profile store. The index is atomically replaced after each edit. */
object AvatarDressUpStore {
    private const val MAX_PROFILES = 100
    private fun root(context: Context) = File(context.filesDir, "avatar_dressup")
    private fun index(context: Context) = File(root(context), "profiles.json")

    @Synchronized
    fun list(context: Context): List<AvatarDressUpProfile> {
        val file = index(context)
        if (!file.isFile || file.length() > 2L * 1024 * 1024) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val profile = AvatarDressUpProfile.fromJson(item)
                    if (profile.id.matches(Regex("^dressup_[a-f0-9]{12}$"))) add(profile)
                }
            }.take(MAX_PROFILES)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(context: Context, draft: AvatarDressUpProfile): AvatarDressUpProfile {
        require(draft.name.isNotBlank()) { "请给虚拟形象起个名字" }
        val old = list(context)
        val id = draft.id.ifBlank { "dressup_" + UUID.randomUUID().toString().replace("-", "").take(12) }
        require(old.any { it.id == id } || old.size < MAX_PROFILES) { "最多保存 100 个形象，请先删除不需要的形象" }
        val saved = draft.copy(
            id = id, name = draft.name.trim().take(32), personality = draft.personality.trim().take(500)
        )
        val next = (old.filterNot { it.id == id } + saved).sortedBy { it.name }
        writePreview(context, saved)
        writeIndex(context, next)
        return saved
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        val old = list(context)
        require(old.any { it.id == id }) { "找不到这个形象" }
        writeIndex(context, old.filterNot { it.id == id })
        listOf("", "_happy", "_sad", "_thinking", "_speaking").forEach { suffix -> File(root(context), "$id$suffix.png").delete() }
    }

    fun previewFile(context: Context, id: String): File = File(root(context), "$id.png")
    fun variantPreviewFile(context: Context, id: String, variant: String): File {
        val safe = variant.takeIf { it in setOf("happy", "sad", "thinking", "speaking") }
        return File(root(context), if (safe == null) "$id.png" else "${id}_${safe}.png")
    }

    private fun writeIndex(context: Context, profiles: List<AvatarDressUpProfile>) {
        val directory = root(context)
        check(directory.isDirectory || directory.mkdirs()) { "无法创建形象目录" }
        val temp = File(directory, "profiles.json.tmp")
        temp.writeText(JSONArray().apply { profiles.forEach { put(it.toJson()) } }.toString())
        val target = index(context)
        check(temp.renameTo(target) || runCatching { target.writeText(temp.readText()); temp.delete(); true }.getOrDefault(false)) {
            "无法保存形象配置"
        }
    }

    private fun writePreview(context: Context, profile: AvatarDressUpProfile) {
        val directory = root(context)
        check(directory.isDirectory || directory.mkdirs()) { "无法创建形象目录" }
        val bitmap = Bitmap.createBitmap(420, 640, Bitmap.Config.ARGB_8888)
        try {
            AvatarDressUpPainter.draw(NativeCanvas(bitmap), 420f, 640f, profile, "normal", false, 0f)
            val target = previewFile(context, profile.id)
            val temp = File(directory, "${profile.id}.png.tmp")
            FileOutputStream(temp).use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "无法生成形象预览" }
                output.fd.sync()
            }
            check(temp.renameTo(target) || runCatching { target.writeBytes(temp.readBytes()); temp.delete(); true }.getOrDefault(false)) {
                "无法保存形象预览"
            }
        } finally { bitmap.recycle() }
    }
}

/** Original vector wardrobe artwork; each visual part is drawn as an independent layer. */
object AvatarDressUpPainter {
    private fun color(hex: String, fallback: Int): Int = runCatching { android.graphics.Color.parseColor(hex) }.getOrDefault(fallback)
    private fun paint(c: Int, style: Paint.Style = Paint.Style.FILL, width: Float = 1f) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c; this.style = style; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private fun path(block: NativePath.() -> Unit) = NativePath().apply(block)

    fun draw(canvas: NativeCanvas, width: Float, height: Float, profile: AvatarDressUpProfile, mood: String, speaking: Boolean, blink: Float) {
        val save = canvas.save()
        val scale = minOf(width / 420f, height / 640f)
        canvas.translate((width - 420f * scale) / 2f, (height - 640f * scale) / 2f)
        canvas.scale(scale, scale)
        val hair = color(profile.hairColor, 0xff563b55.toInt())
        val skin = color(profile.skinColor, 0xfff5cdbb.toInt())
        val outfit = color(profile.outfitColor, 0xff8b78c8.toInt())
        val eye = color(profile.eyeColor, 0xff4a91b8.toInt())
        val outline = 0xff493d50.toInt()
        val white = 0xfffffbff.toInt()
        val shade = 0x553a2c45

        // Rear hair layer.
        val backHair = path {
            moveTo(126f, 190f); cubicTo(90f, 240f, 82f, 330f, 104f, 405f)
            cubicTo(120f, 465f, 145f, 480f, 160f, 425f)
            lineTo(260f, 425f); cubicTo(278f, 482f, 310f, 455f, 322f, 390f)
            cubicTo(345f, 285f, 320f, 205f, 286f, 170f); close()
        }
        canvas.drawPath(backHair, paint(hair))
        if (profile.hairStyle == "twin") {
            canvas.drawOval(RectF(72f, 210f, 150f, 430f), paint(hair))
            canvas.drawOval(RectF(270f, 210f, 348f, 430f), paint(hair))
        }
        // Legs and shoes.
        canvas.drawRoundRect(RectF(169f, 448f, 205f, 565f), 16f, 16f, paint(skin))
        canvas.drawRoundRect(RectF(215f, 448f, 251f, 565f), 16f, 16f, paint(skin))
        canvas.drawOval(RectF(148f, 545f, 211f, 585f), paint(0xff66536e.toInt()))
        canvas.drawOval(RectF(210f, 545f, 274f, 585f), paint(0xff66536e.toInt()))
        // Arms behind clothing.
        canvas.drawRoundRect(RectF(112f, 305f, 164f, 435f), 24f, 24f, paint(skin))
        canvas.drawRoundRect(RectF(256f, 305f, 308f, 435f), 24f, 24f, paint(skin))
        // Neck and torso.
        canvas.drawRoundRect(RectF(185f, 258f, 235f, 330f), 18f, 18f, paint(skin))
        val torso = path {
            moveTo(150f, 300f); cubicTo(165f, 278f, 185f, 274f, 210f, 274f)
            cubicTo(238f, 274f, 260f, 286f, 270f, 310f)
            lineTo(292f, 435f); cubicTo(260f, 466f, 160f, 466f, 128f, 435f); close()
        }
        canvas.drawPath(torso, paint(outfit))
        if (profile.outfitStyle == "dress") {
            val skirt = path { moveTo(137f, 395f); cubicTo(120f, 450f, 110f, 493f, 105f, 510f); cubicTo(170f, 536f, 250f, 536f, 315f, 510f); cubicTo(310f, 470f, 295f, 425f, 278f, 395f); close() }
            canvas.drawPath(skirt, paint(outfit))
            canvas.drawPath(path { moveTo(137f, 408f); cubicTo(180f, 426f, 240f, 426f, 278f, 408f) }, paint(white, Paint.Style.STROKE, 5f))
        } else {
            canvas.drawRoundRect(RectF(132f, 394f, 288f, 470f), 16f, 16f, paint(outfit))
            if (profile.outfitStyle == "jacket") {
                canvas.drawLine(210f, 300f, 210f, 464f, paint(white, Paint.Style.STROKE, 4f))
                canvas.drawCircle(198f, 365f, 4f, paint(white))
                canvas.drawCircle(222f, 365f, 4f, paint(white))
            }
        }
        // Hands.
        canvas.drawCircle(138f, 431f, 19f, paint(skin))
        canvas.drawCircle(282f, 431f, 19f, paint(skin))
        // Face and ears.
        canvas.drawOval(RectF(112f, 70f, 308f, 300f), paint(skin))
        canvas.drawOval(RectF(99f, 170f, 132f, 225f), paint(skin))
        canvas.drawOval(RectF(288f, 170f, 321f, 225f), paint(skin))
        // Hair fringe variants.
        val fringe = when (profile.hairStyle) {
            "bob" -> path { moveTo(112f, 190f); cubicTo(105f, 70f, 150f, 36f, 212f, 38f); cubicTo(288f, 36f, 318f, 92f, 308f, 195f); cubicTo(274f, 160f, 266f, 138f, 250f, 116f); cubicTo(228f, 160f, 193f, 167f, 165f, 122f); cubicTo(151f, 162f, 136f, 180f, 112f, 190f); close() }
            "twin" -> path { moveTo(112f, 190f); cubicTo(108f, 64f, 154f, 34f, 212f, 38f); cubicTo(280f, 34f, 315f, 86f, 308f, 190f); cubicTo(277f, 154f, 264f, 126f, 245f, 111f); cubicTo(224f, 156f, 189f, 161f, 165f, 120f); cubicTo(148f, 161f, 130f, 178f, 112f, 190f); close() }
            else -> path { moveTo(110f, 194f); cubicTo(95f, 65f, 150f, 28f, 214f, 34f); cubicTo(292f, 26f, 324f, 88f, 310f, 205f); cubicTo(284f, 168f, 271f, 132f, 250f, 110f); cubicTo(232f, 158f, 195f, 168f, 169f, 120f); cubicTo(151f, 168f, 130f, 185f, 110f, 194f); close() }
        }
        canvas.drawPath(fringe, paint(hair))
        // Eyes and expressions.
        val eyeY = 205f
        val eyeH = if (blink > 0.75f) 3f else 28f
        canvas.drawOval(RectF(151f, eyeY - eyeH / 2f, 190f, eyeY + eyeH / 2f), paint(white))
        canvas.drawOval(RectF(230f, eyeY - eyeH / 2f, 269f, eyeY + eyeH / 2f), paint(white))
        if (eyeH > 5f) {
            canvas.drawOval(RectF(161f, 190f, 184f, 222f), paint(eye))
            canvas.drawOval(RectF(239f, 190f, 262f, 222f), paint(eye))
            canvas.drawCircle(171f, 198f, 7f, paint(white))
            canvas.drawCircle(249f, 198f, 7f, paint(white))
        }
        canvas.drawLine(151f, 182f, 189f, 178f, paint(outline, Paint.Style.STROKE, 5f))
        canvas.drawLine(231f, 178f, 269f, 182f, paint(outline, Paint.Style.STROKE, 5f))
        canvas.drawOval(RectF(128f, 231f, 153f, 243f), paint(0x55ef7893))
        canvas.drawOval(RectF(267f, 231f, 292f, 243f), paint(0x55ef7893))
        if (speaking) {
            canvas.drawOval(RectF(194f, 245f, 226f, 267f), paint(0xff9d536b.toInt()))
        } else {
            val mouth = path { moveTo(193f, 250f); cubicTo(203f, if (mood == "sad") 246f else 270f, 218f, if (mood == "sad") 246f else 270f, 228f, 250f) }
            canvas.drawPath(mouth, paint(0xff9d536b.toInt(), Paint.Style.STROKE, 5f))
        }
        if (profile.accessory == "bow") {
            canvas.drawCircle(288f, 95f, 18f, paint(0xffef8eae.toInt()))
            canvas.drawCircle(320f, 95f, 18f, paint(0xffef8eae.toInt()))
            canvas.drawCircle(304f, 95f, 9f, paint(0xffffd7e4.toInt()))
        } else if (profile.accessory == "glasses") {
            val frame = paint(0xff55475f.toInt(), Paint.Style.STROKE, 5f)
            canvas.drawCircle(171f, 205f, 27f, frame); canvas.drawCircle(249f, 205f, 27f, frame)
            canvas.drawLine(198f, 205f, 222f, 205f, frame)
        } else if (profile.accessory == "star") {
            canvas.drawCircle(300f, 112f, 14f, paint(0xffffd166.toInt()))
        }
        canvas.restoreToCount(save)
    }
}

@Composable
fun AvatarDressUpRenderer(
    profile: AvatarDressUpProfile,
    mood: String = "normal",
    speaking: Boolean = false,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null
) {
    val transition = rememberInfiniteTransition(label = "avatarBlink")
    val blink by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(260, delayMillis = 2400), repeatMode = RepeatMode.Reverse),
        label = "blink"
    )
    Canvas(
        modifier = modifier.aspectRatio(420f / 640f).then(
            if (onTap != null) Modifier.pointerInput(onTap) { detectTapGestures(onTap = { onTap() }) } else Modifier
        )
    ) {
        drawIntoCanvas { canvas ->
            AvatarDressUpPainter.draw(canvas.nativeCanvas, size.width, size.height, profile, mood, speaking, blink)
        }
    }
}
