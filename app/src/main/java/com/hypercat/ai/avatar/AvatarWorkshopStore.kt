package com.hypercat.ai.avatar

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class AvatarDraftProject(
    val id: String,
    val name: String,
    val prompt: String,
    val imagePath: String,
    val createdAt: Long,
    val updatedAt: Long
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
        ZipOutputStream(destination.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("project.json"))
            zip.write(metadata.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("source.png"))
            image.inputStream().buffered().use { input -> input.copyTo(zip) }
            zip.closeEntry()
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
