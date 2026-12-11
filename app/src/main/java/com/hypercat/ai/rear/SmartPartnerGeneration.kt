package com.hypercat.ai.rear

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** Provider-neutral contracts: chat/vision endpoints are not image or video generators. */
data class ArtworkGenerationRequest(
    val prompt: String,
    val referenceImage: File? = null,
    val aspectRatio: String = "3:4",
    val outputSize: String = "1024"
)

data class MotionGenerationRequest(
    val prompt: String,
    val sourceImage: File,
    val durationSeconds: Int = 4,
    val aspectRatio: String = "9:16"
)

data class GeneratedMedia(
    val file: File,
    val mimeType: String,
    val providerId: String,
    val modelId: String,
    val requestId: String? = null
)

interface CharacterImageProvider {
    val providerId: String
    suspend fun generate(request: ArtworkGenerationRequest): Result<GeneratedMedia>
}

interface CharacterMotionProvider {
    val providerId: String
    suspend fun animate(request: MotionGenerationRequest): Result<GeneratedMedia>
}

enum class PartnerAssetKind { SOURCE_IMAGE, GENERATED_IMAGE, GENERATED_MOTION }

data class PartnerAsset(
    val id: String,
    val kind: PartnerAssetKind,
    val relativePath: String,
    val mimeType: String,
    val providerId: String = "local-import",
    val modelId: String = "",
    val prompt: String = ""
)

/** Stores original and generated media separately; generated motion is never faked with CSS. */
class SmartPartnerAssetStore(private val context: Context) {
    private val maxImageBytes = 20L * 1024L * 1024L
    private val maxVideoBytes = 80L * 1024L * 1024L

    fun importSourceImage(cardDir: File, uri: Uri): PartnerAsset {
        val mime = context.contentResolver.getType(uri).orEmpty()
        require(mime in setOf("image/png", "image/jpeg", "image/webp")) { "请选择 PNG、JPEG 或 WebP 图片" }
        val input = context.contentResolver.openInputStream(uri) ?: error("无法读取图片")
        return input.use { save(cardDir, it, mime, PartnerAssetKind.SOURCE_IMAGE, maxImageBytes) }
    }

    fun saveGenerated(cardDir: File, media: GeneratedMedia, kind: PartnerAssetKind, prompt: String): PartnerAsset {
        require(kind == PartnerAssetKind.GENERATED_IMAGE || kind == PartnerAssetKind.GENERATED_MOTION)
        val limit = if (kind == PartnerAssetKind.GENERATED_MOTION) maxVideoBytes else maxImageBytes
        require(media.file.isFile && media.file.length() in 1L..limit) { "生成媒体文件不存在或超出大小限制" }
        require(if (kind == PartnerAssetKind.GENERATED_MOTION) media.mimeType == "video/mp4"
            else media.mimeType in setOf("image/png", "image/jpeg", "image/webp")) { "生成结果格式不受支持" }
        return media.file.inputStream().use { input ->
            save(cardDir, input, media.mimeType, kind, limit, media.providerId, media.modelId, prompt)
        }
    }

    fun list(cardDir: File): List<PartnerAsset> {
        val manifest = File(cardDir, "partner-assets.json")
        if (!manifest.isFile || manifest.length() > 128_000) return emptyList()
        val array = runCatching { JSONObject(manifest.readText()).optJSONArray("assets") }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val path = item.optString("path")
            val file = File(cardDir, path)
            if (!path.startsWith("assets/partner/") || !file.canonicalPath.startsWith(cardDir.canonicalPath + File.separator) || !file.isFile) return@mapNotNull null
            val kind = runCatching { PartnerAssetKind.valueOf(item.optString("kind")) }.getOrNull() ?: return@mapNotNull null
            PartnerAsset(item.optString("id"), kind, path, item.optString("mimeType"), item.optString("providerId"), item.optString("modelId"), item.optString("prompt"))
        }
    }

    private fun save(
        cardDir: File, input: java.io.InputStream, mime: String, kind: PartnerAssetKind, limit: Long,
        providerId: String = "local-import", modelId: String = "", prompt: String = ""
    ): PartnerAsset {
        require(cardDir.isDirectory && cardDir.canonicalPath.startsWith(context.filesDir.canonicalPath + File.separator)) { "伙伴目录无效" }
        val extension = when (mime) { "image/png" -> "png"; "image/jpeg" -> "jpg"; "image/webp" -> "webp"; "video/mp4" -> "mp4"; else -> error("不支持的媒体格式") }
        val assetDir = File(cardDir, "assets/partner").apply { mkdirs() }
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val target = File(assetDir, "$id.$extension")
        var total = 0L
        try {
            FileOutputStream(target).use { output ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= limit) { "媒体文件超过大小限制" }
                    output.write(buffer, 0, count)
                }
            }
            require(total > 0L) { "媒体文件为空" }
            val asset = PartnerAsset(id, kind, "assets/partner/${target.name}", mime, providerId, modelId, prompt.take(1000))
            val manifest = File(cardDir, "partner-assets.json")
            val root = if (manifest.isFile && manifest.length() <= 128_000) JSONObject(manifest.readText()) else JSONObject()
            val assets = root.optJSONArray("assets") ?: org.json.JSONArray()
            assets.put(JSONObject().put("id", asset.id).put("kind", asset.kind.name).put("path", asset.relativePath)
                .put("mimeType", asset.mimeType).put("providerId", asset.providerId).put("modelId", asset.modelId).put("prompt", asset.prompt))
            manifest.writeText(JSONObject().put("version", 1).put("assets", assets).toString(2))
            return asset
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
    }
}

enum class XiaomiRegistrationState { NOT_CHECKED, READ_ONLY_DISCOVERY, READY_FOR_VERIFICATION, REGISTERED, FAILED }

data class XiaomiRegistrationReport(
    val state: XiaomiRegistrationState,
    val message: String,
    val backend: String? = null,
    val catalogContainsCard: Boolean = false,
    val launcherVerified: Boolean = false
)

/** Registration remains gated until a target-build package contract and rollback are verified. */
interface XiaomiNativeCardRegistration {
    suspend fun inspect(card: SmartPartnerCard): XiaomiRegistrationReport
    suspend fun register(card: SmartPartnerCard, backend: String): XiaomiRegistrationReport
    suspend fun rollback(cardId: String, backend: String): XiaomiRegistrationReport
}

object XiaomiRegistrationGate {
    fun blockedReport(): XiaomiRegistrationReport = XiaomiRegistrationReport(
        state = XiaomiRegistrationState.READY_FOR_VERIFICATION,
        message = "已识别本地伙伴资源；当前 HyperOS 版本的原生登记写入格式和回滚流程尚未验证，暂不写入系统目录。"
    )
}