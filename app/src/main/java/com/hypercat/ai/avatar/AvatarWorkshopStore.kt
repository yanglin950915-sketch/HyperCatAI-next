package com.hypercat.ai.avatar

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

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
    private fun root(context: Context) = File(context.filesDir, "avatar_workshop").apply { mkdirs() }
    private fun index(context: Context) = File(root(context), "projects.json")

    @Synchronized
    fun list(context: Context): List<AvatarDraftProject> {
        val file = index(context)
        if (!file.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    val project = AvatarDraftProject(
                        item.getString("id"), item.optString("name", "未命名角色"),
                        item.optString("prompt"), item.getString("imagePath"),
                        item.optLong("createdAt"), item.optLong("updatedAt")
                    )
                    if (File(project.imagePath).isFile) add(project)
                }
            }.sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun importImage(context: Context, bytes: ByteArray, name: String, prompt: String = ""): AvatarDraftProject {
        require(bytes.isNotEmpty()) { "图片内容为空" }
        require(bytes.size <= 20 * 1024 * 1024) { "图片不能超过 20 MB" }
        val id = UUID.randomUUID().toString()
        val dir = File(root(context), id).apply { mkdirs() }
        val image = File(dir, "source.png")
        image.writeBytes(bytes)
        val now = System.currentTimeMillis()
        val project = AvatarDraftProject(id, name.trim().ifBlank { "我的虚拟形象" }.take(32), prompt.take(1000), image.absolutePath, now, now)
        saveIndex(context, list(context) + project)
        return project
    }

    @Synchronized
    fun rename(context: Context, id: String, name: String) {
        require(name.isNotBlank()) { "名称不能为空" }
        saveIndex(context, list(context).map {
            if (it.id == id) it.copy(name = name.trim().take(32), updatedAt = System.currentTimeMillis()) else it
        })
    }

    @Synchronized
    fun update(context: Context, id: String, name: String, prompt: String) {
        require(name.isNotBlank()) { "名称不能为空" }
        saveIndex(context, list(context).map {
            if (it.id == id) it.copy(name = name.trim().take(32), prompt = prompt.take(1000), updatedAt = System.currentTimeMillis()) else it
        })
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        val projects = list(context)
        projects.firstOrNull { it.id == id }?.let { File(it.imagePath).parentFile?.deleteRecursively() }
        saveIndex(context, projects.filterNot { it.id == id })
    }

    private fun saveIndex(context: Context, projects: List<AvatarDraftProject>) {
        val array = JSONArray()
        projects.forEach { p ->
            array.put(JSONObject().put("id", p.id).put("name", p.name).put("prompt", p.prompt)
                .put("imagePath", p.imagePath).put("createdAt", p.createdAt).put("updatedAt", p.updatedAt))
        }
        val target = index(context)
        val temp = File(target.parentFile, "projects.json.tmp")
        temp.writeText(array.toString())
        check(temp.renameTo(target) || runCatching { target.writeText(temp.readText()); temp.delete(); true }.getOrDefault(false)) {
            "保存角色工程失败"
        }
    }
}
