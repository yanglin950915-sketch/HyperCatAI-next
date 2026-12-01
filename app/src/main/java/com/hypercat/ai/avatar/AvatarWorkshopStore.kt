package com.hypercat.ai.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.FileInputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.ZipInputStream

data class AvatarDraftProject(
    val id: String,
    val name: String,
    val prompt: String,
    val imagePath: String,
    val createdAt: Long,
    val updatedAt: Long
)

data class AvatarDraftLayer(
    val id: String,
    val name: String,
    val imagePath: String,
    val order: Int,
    val x: Int,
    val y: Int,
    val sourceWidth: Int,
    val sourceHeight: Int
)

/**
 * Local source-project store. Drafts are deliberately separate from runnable
 * Live2DModel entries: a PNG is not a compiled Cubism model.
 */
object AvatarWorkshopStore {
    private const val MAX_PROJECTS = 100
    private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024

    private fun root(context: Context) = File(context.filesDir, "avatar_workshop").apply { mkdirs() }
    private fun index(context: Context) = File(root(context), "projects.json")

    @Synchronized
    fun list(context: Context): List<AvatarDraftProject> {
        val base = root(context).canonicalFile
        val file = index(context)
        if (!file.isFile || file.length() > 2L * 1024 * 1024) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val project = AvatarDraftProject(
                        item.optString("id"), item.optString("name", "未命名角色"),
                        item.optString("prompt"), item.optString("imagePath"),
                        item.optLong("createdAt"), item.optLong("updatedAt")
                    )
                    val image = File(project.imagePath).canonicalFile
                    if (project.id.isNotBlank() &&
                        image.path.startsWith(base.path + File.separator) &&
                        image.isFile && image.length() in 1..MAX_IMAGE_BYTES.toLong()
                    ) add(project)
                }
            }.sortedByDescending { it.updatedAt }.take(MAX_PROJECTS)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun importImage(context: Context, bytes: ByteArray, name: String, prompt: String = ""): AvatarDraftProject {
        require(bytes.isNotEmpty()) { "图片内容为空" }
        require(bytes.size <= MAX_IMAGE_BYTES) { "图片不能超过 20 MB" }
        require(bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        )) { "素材必须是经过处理的 PNG 图片" }
        val existing = list(context)
        require(existing.size < MAX_PROJECTS) { "本地素材工程最多保存 100 个，请先清理不需要的工程" }
        val id = UUID.randomUUID().toString()
        val dir = File(root(context), id).apply { check(mkdirs()) { "无法创建角色工程目录" } }
        val image = File(dir, "source.png")
        val tempImage = File(dir, "source.png.tmp")
        try {
            FileOutputStream(tempImage).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            check(tempImage.renameTo(image)) { "无法保存角色图片" }
            val now = System.currentTimeMillis()
            val project = AvatarDraftProject(
                id, name.trim().ifBlank { "我的虚拟形象" }.take(32),
                prompt.take(1000), image.absolutePath, now, now
            )
            saveIndex(context, existing + project)
            return project
        } catch (error: Throwable) {
            dir.deleteRecursively()
            throw error
        }
    }

    @Synchronized
    fun rename(context: Context, id: String, name: String) {
        require(name.isNotBlank()) { "名称不能为空" }
        updateProject(context, id) { it.copy(name = name.trim().take(32)) }
    }

    @Synchronized
    fun update(context: Context, id: String, name: String, prompt: String) {
        require(name.isNotBlank()) { "名称不能为空" }
        updateProject(context, id) { it.copy(name = name.trim().take(32), prompt = prompt.take(1000)) }
    }

    private fun updateProject(context: Context, id: String, transform: (AvatarDraftProject) -> AvatarDraftProject) {
        val projects = list(context)
        require(projects.any { it.id == id }) { "找不到这个素材工程，可能已被删除" }
        val now = System.currentTimeMillis()
        saveIndex(context, projects.map {
            if (it.id == id) transform(it).copy(updatedAt = now) else it
        })
    }

    @Synchronized
    fun listLayers(context: Context, projectId: String): List<AvatarDraftLayer> {
        val project = list(context).firstOrNull { it.id == projectId } ?: return emptyList()
        val dir = File(project.imagePath).canonicalFile.parentFile ?: return emptyList()
        val metadata = File(dir, "layers.json")
        if (!metadata.isFile || metadata.length() > 512 * 1024) return emptyList()
        return runCatching {
            val array = JSONArray(metadata.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val image = File(dir, item.optString("file")).canonicalFile
                    if (image.path.startsWith(dir.path + File.separator) && image.isFile) {
                        add(AvatarDraftLayer(
                            item.optString("id"), item.optString("name"), image.absolutePath, item.optInt("order", i),
                            item.optInt("x"), item.optInt("y"), item.optInt("sourceWidth"), item.optInt("sourceHeight")
                        ))
                    }
                }
            }.sortedBy { it.order }
        }.getOrDefault(emptyList())
    }

    /**
     * Cuts a user-drawn polygon from the source into a transparent PNG layer.
     * Coordinates are normalized to the source image (0..1). This is manual
     * masking, not AI semantic segmentation or hidden-area reconstruction.
     */
    @Synchronized
    fun addPolygonLayer(
        context: Context,
        projectId: String,
        layerName: String,
        normalizedPoints: List<Pair<Float, Float>>
    ): AvatarDraftLayer {
        require(layerName.isNotBlank()) { "请填写图层名称" }
        require(normalizedPoints.size in 3..500) { "请沿角色部件轮廓圈选至少 3 个点" }
        require(normalizedPoints.all { it.first.isFinite() && it.second.isFinite() && it.first in 0f..1f && it.second in 0f..1f }) {
            "图层选区超出图片范围"
        }
        val project = list(context).firstOrNull { it.id == projectId }
            ?: throw IllegalArgumentException("找不到这个素材工程")
        val dir = File(project.imagePath).canonicalFile.parentFile
            ?: throw IllegalStateException("素材工程目录无效")
        val source = BitmapFactory.decodeFile(project.imagePath)
            ?: throw IllegalArgumentException("源图片无法解码")
        try {
            require(source.width.toLong() * source.height <= 8_000_000L) { "源图片尺寸过大，请重新导入并缩小图片" }
            val path = Path()
            normalizedPoints.forEachIndexed { index, point ->
                val x = point.first * source.width
                val y = point.second * source.height
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            val bounds = RectF()
            path.computeBounds(bounds, true)
            val left = bounds.left.toInt().coerceIn(0, source.width - 1)
            val top = bounds.top.toInt().coerceIn(0, source.height - 1)
            val right = kotlin.math.ceil(bounds.right.toDouble()).toInt().coerceIn(left + 1, source.width)
            val bottom = kotlin.math.ceil(bounds.bottom.toDouble()).toInt().coerceIn(top + 1, source.height)
            val output = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888)
            try {
                val matrix = android.graphics.Matrix().apply { setTranslate(-left.toFloat(), -top.toFloat()) }
                path.transform(matrix)
                val canvas = Canvas(output)
                canvas.save()
                canvas.clipPath(path)
                canvas.drawBitmap(source, -left.toFloat(), -top.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                canvas.restore()
                val layerId = UUID.randomUUID().toString()
                val fileName = "layer_$layerId.png"
                val image = File(dir, fileName)
                FileOutputStream(image).use { stream ->
                    check(output.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "图层图片保存失败" }
                    stream.fd.sync()
                }
                val current = listLayers(context, projectId)
                val layer = AvatarDraftLayer(
                    layerId, layerName.trim().take(40), image.absolutePath, current.size,
                    left, top, source.width, source.height
                )
                val metadata = JSONArray()
                (current + layer).forEach { item ->
                    metadata.put(JSONObject().put("id", item.id).put("name", item.name)
                         .put("file", File(item.imagePath).name).put("order", item.order)
                        .put("x", item.x).put("y", item.y)
                        .put("sourceWidth", item.sourceWidth).put("sourceHeight", item.sourceHeight))
                }
                writeAtomic(File(dir, "layers.json"), metadata.toString().toByteArray(Charsets.UTF_8))
                return layer
            } catch (error: Throwable) {
                output.recycle()
                throw error
            } finally {
                if (!output.isRecycled) output.recycle()
            }
        } finally {
            source.recycle()
        }
    }

    @Synchronized
    fun moveLayer(context: Context, projectId: String, layerId: String, direction: Int) {
        require(direction == -1 || direction == 1) { "图层移动方向无效" }
        val project = list(context).firstOrNull { it.id == projectId } ?: return
        val dir = File(project.imagePath).canonicalFile.parentFile ?: return
        val layers = listLayers(context, projectId).toMutableList()
        val index = layers.indexOfFirst { it.id == layerId }
        if (index < 0) return
        val target = (index + direction).coerceIn(0, layers.lastIndex)
        if (target == index) return
        val moved = layers.removeAt(index)
        layers.add(target, moved)
        val metadata = JSONArray()
        layers.forEachIndexed { order, item ->
            metadata.put(JSONObject().put("id", item.id).put("name", item.name)
                .put("file", File(item.imagePath).name).put("order", order)
                .put("x", item.x).put("y", item.y)
                .put("sourceWidth", item.sourceWidth).put("sourceHeight", item.sourceHeight))
        }
        writeAtomic(File(dir, "layers.json"), metadata.toString().toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun deleteLayer(context: Context, projectId: String, layerId: String) {
        val project = list(context).firstOrNull { it.id == projectId } ?: return
        val dir = File(project.imagePath).canonicalFile.parentFile ?: return
        val layers = listLayers(context, projectId)
        val target = layers.firstOrNull { it.id == layerId } ?: return
        val next = JSONArray()
        layers.filterNot { it.id == layerId }.forEachIndexed { index, item ->
            next.put(JSONObject().put("id", item.id).put("name", item.name)
                 .put("file", File(item.imagePath).name).put("order", index)
                .put("x", item.x).put("y", item.y)
                .put("sourceWidth", item.sourceWidth).put("sourceHeight", item.sourceHeight))
        }
        writeAtomic(File(dir, "layers.json"), next.toString().toByteArray(Charsets.UTF_8))
        File(target.imagePath).delete()
    }

    private fun writeAtomic(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file)
        var output: FileOutputStream? = null
        try {
            output = atomic.startWrite()
            output.write(bytes)
            atomic.finishWrite(output)
        } catch (error: Throwable) {
            if (output != null) atomic.failWrite(output)
            throw IllegalStateException("保存图层数据失败", error)
        }
    }

    @Synchronized
    fun importProjectArchive(context: Context, archive: File): AvatarDraftProject {
        require(archive.isFile && archive.length() in 1..(120L * 1024 * 1024)) { "素材工程 ZIP 不存在或超过 120 MB" }
        val staging = File(root(context), ".import-${UUID.randomUUID()}").apply { check(mkdirs()) }
        var imported: AvatarDraftProject? = null
        try {
            val seen = HashSet<String>()
            var entries = 0
            var total = 0L
            ZipInputStream(FileInputStream(archive)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries++
                    require(entries <= 200) { "素材工程包含过多文件" }
                    val raw = entry.name.replace('\\', '/')
                    require(raw.isNotBlank() && !raw.startsWith("/") && !raw.contains('\\') &&
                        raw.split('/').none { it == "." || it == ".." }) { "素材工程包含不安全路径" }
                    if (entry.isDirectory) {
                        require(raw == "layers/") { "素材工程包含不支持的目录" }
                        zip.closeEntry()
                        continue
                    }
                    require(raw == "project.json" || raw == "source.png" ||
                        (raw.startsWith("layers/") && raw.count { it == '/' } == 1 && raw.endsWith(".png", true))) {
                        "素材工程包含不支持的文件：$raw"
                    }
                    require(seen.add(raw)) { "素材工程包含重复文件：$raw" }
                    val output = File(staging, raw)
                    val base = staging.canonicalFile
                    require(output.canonicalFile.path.startsWith(base.path + File.separator)) { "素材工程包含越界路径" }
                    output.parentFile?.mkdirs()
                    var entryBytes = 0L
                    FileOutputStream(output).use { stream ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            entryBytes += count
                            total += count
                            require(entryBytes <= MAX_IMAGE_BYTES.toLong() && total <= 120L * 1024 * 1024) {
                                "素材工程解压后超过安全限制"
                            }
                            stream.write(buffer, 0, count)
                        }
                        stream.fd.sync()
                    }
                    zip.closeEntry()
                }
            }
            val metadataFile = File(staging, "project.json")
            require(metadataFile.isFile && metadataFile.length() in 1..(512L * 1024)) { "素材工程缺少有效的 project.json" }
            val metadata = JSONObject(metadataFile.readText())
            require(metadata.optString("format") == "hypercat-avatar-source" && metadata.optInt("schemaVersion") == 1) {
                "不支持的素材工程格式或版本"
            }
            require(metadata.optString("sourceImage") == "source.png") { "素材工程源图引用无效" }
            val source = File(staging, "source.png")
            require(source.isFile && source.length() in 1..MAX_IMAGE_BYTES.toLong()) { "素材工程源图片缺失或过大" }
            val sourceBytes = source.readBytes()
            val name = metadata.optString("name", "导入的虚拟形象").ifBlank { "导入的虚拟形象" }
            val prompt = metadata.optString("prompt")
            imported = importImage(context, sourceBytes, name, prompt)

            val sourceOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imported.imagePath, sourceOptions)
            require(sourceOptions.outMimeType == "image/png" &&
                sourceOptions.outWidth in 1..16384 && sourceOptions.outHeight in 1..16384 &&
                sourceOptions.outWidth.toLong() * sourceOptions.outHeight <= 8_000_000L) {
                "素材工程源图片格式或尺寸无效"
            }
            val layerArray = metadata.optJSONArray("layers") ?: JSONArray()
            require(layerArray.length() <= 80) { "素材工程图层数量超过 80 个" }
            val projectDir = File(imported.imagePath).canonicalFile.parentFile!!
            val newLayers = JSONArray()
            for (i in 0 until layerArray.length()) {
                val item = layerArray.optJSONObject(i) ?: error("图层元数据格式无效")
                val relative = item.optString("file")
                require(relative.startsWith("layers/") && relative.count { it == '/' } == 1 &&
                    relative.endsWith(".png", true)) { "图层文件引用无效" }
                val originalLayer = File(staging, relative).canonicalFile
                require(originalLayer.path.startsWith(staging.canonicalPath + File.separator) &&
                    originalLayer.isFile && originalLayer.length() in 1..MAX_IMAGE_BYTES.toLong()) {
                    "素材工程缺少图层文件：$relative"
                }
                val layerOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(originalLayer.absolutePath, layerOptions)
                require(layerOptions.outMimeType == "image/png" &&
                    layerOptions.outWidth > 0 && layerOptions.outHeight > 0) { "图层图片损坏或不是 PNG：$relative" }
                val x = item.optInt("x", -1)
                val y = item.optInt("y", -1)
                val layerWidth = item.optInt("sourceWidth", -1)
                val layerHeight = item.optInt("sourceHeight", -1)
                require(layerWidth == sourceOptions.outWidth && layerHeight == sourceOptions.outHeight &&
                    x >= 0 && y >= 0 && x + layerOptions.outWidth <= layerWidth &&
                    y + layerOptions.outHeight <= layerHeight) { "图层坐标与源图不匹配" }
                val layerId = UUID.randomUUID().toString()
                val fileName = "layer_$layerId.png"
                val target = File(projectDir, fileName)
                originalLayer.copyTo(target, overwrite = false)
                newLayers.put(JSONObject().put("id", layerId).put("name", item.optString("name", "图层").take(40))
                    .put("file", fileName).put("order", i).put("x", x).put("y", y)
                    .put("sourceWidth", layerWidth).put("sourceHeight", layerHeight))
            }
            if (newLayers.length() > 0) writeAtomic(File(projectDir, "layers.json"), newLayers.toString().toByteArray(Charsets.UTF_8))
            return imported
        } catch (error: Throwable) {
            imported?.let { runCatching { delete(context, it.id) } }
            throw error
        } finally {
            staging.deleteRecursively()
        }
    }

    @Synchronized
    fun exportProject(context: Context, id: String, destination: java.io.OutputStream) {
        val project = list(context).firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("找不到这个素材工程，可能已被删除")
        val image = File(project.imagePath)
        val metadata = JSONObject()
            .put("format", "hypercat-avatar-source")
            .put("schemaVersion", 1)
            .put("id", project.id)
            .put("name", project.name)
            .put("prompt", project.prompt)
            .put("createdAt", project.createdAt)
            .put("updatedAt", project.updatedAt)
            .put("sourceImage", "source.png")
        val layers = listLayers(context, id)
        val layerArray = JSONArray()
        layers.forEach { layer ->
            layerArray.put(JSONObject().put("id", layer.id).put("name", layer.name)
                 .put("file", "layers/${File(layer.imagePath).name}").put("order", layer.order)
                .put("x", layer.x).put("y", layer.y)
                .put("sourceWidth", layer.sourceWidth).put("sourceHeight", layer.sourceHeight))
        }
        metadata.put("layers", layerArray)
        ZipOutputStream(destination.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("project.json"))
            zip.write(metadata.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("source.png"))
            image.inputStream().buffered().use { input -> input.copyTo(zip) }
            zip.closeEntry()
            layers.forEach { layer ->
                zip.putNextEntry(ZipEntry("layers/${File(layer.imagePath).name}"))
                File(layer.imagePath).inputStream().buffered().use { input -> input.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        val projects = list(context)
        val target = projects.firstOrNull { it.id == id } ?: return
        val base = root(context).canonicalFile
        val dir = File(target.imagePath).canonicalFile.parentFile
        require(dir != null && dir.path.startsWith(base.path + File.separator)) { "工程目录无效，已阻止删除" }
        saveIndex(context, projects.filterNot { it.id == id })
        dir.deleteRecursively()
    }

    private fun saveIndex(context: Context, projects: List<AvatarDraftProject>) {
        require(projects.size <= MAX_PROJECTS) { "素材工程数量超过限制" }
        val array = JSONArray()
        projects.forEach { p ->
            array.put(JSONObject().put("id", p.id).put("name", p.name).put("prompt", p.prompt)
                .put("imagePath", p.imagePath).put("createdAt", p.createdAt).put("updatedAt", p.updatedAt))
        }
        val atomic = AtomicFile(index(context))
        var output: FileOutputStream? = null
        try {
            output = atomic.startWrite()
            output.write(array.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        } catch (error: Throwable) {
            if (output != null) atomic.failWrite(output)
            throw IllegalStateException("保存角色工程失败", error)
        }
    }
}
