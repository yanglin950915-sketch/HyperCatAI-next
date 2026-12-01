package com.hypercat.ai.avatar

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Imports a real Cubism runtime model package. A PNG or a model3.json without
 * its referenced MOC3/texture files is intentionally rejected.
 */
object Live2DModelPackageImporter {
    private const val MAX_ARCHIVE_BYTES = 120L * 1024 * 1024
    private const val MAX_UNPACKED_BYTES = 300L * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 80L * 1024 * 1024
    private const val MAX_ENTRIES = 2500

    fun install(context: Context, archive: File, displayName: String, personality: String = ""): Live2DModel {
        require(displayName.isNotBlank()) { "请填写角色名称" }
        require(archive.isFile && archive.length() in 1..MAX_ARCHIVE_BYTES) { "模型压缩包不存在或超过 120 MB" }
        val root = File(context.filesDir, "avatar_models")
        root.mkdirs()
        val id = "user_" + UUID.randomUUID().toString().replace("-", "").take(16)
        val staging = File(root, ".$id.tmp").apply { deleteRecursively(); mkdirs() }
        val target = File(root, id)
        try {
            var entries = 0
            var total = 0L
            val extractedPaths = HashSet<String>()
            ZipInputStream(FileInputStream(archive)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries++
                    require(entries <= MAX_ENTRIES) { "模型包文件数量过多" }
                    val raw = entry.name.replace('\\', '/')
                    require(raw.isNotBlank() && !raw.startsWith("/") && !Regex("^[A-Za-z]:").containsMatchIn(raw)) {
                        "模型包包含不安全的文件路径"
                    }
                    val parts = raw.split('/')
                    require(parts.none { it == ".." || it == "." }) { "模型包包含越界路径" }
                    val out = File(staging, raw)
                    val canonicalRoot = staging.canonicalFile
                    val canonicalOut = out.canonicalFile
                    require(canonicalOut.path.startsWith(canonicalRoot.path + File.separator) || canonicalOut == canonicalRoot) {
                        "模型包包含越界路径"
                    }
                    require(extractedPaths.add(canonicalOut.path)) { "模型包包含重复文件路径：$raw" }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        var entryBytes = 0L
                        FileOutputStream(out).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                entryBytes += count
                                total += count
                                require(entryBytes <= MAX_ENTRY_BYTES && total <= MAX_UNPACKED_BYTES) {
                                    "模型包解压后超过安全限制"
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val modelEntries = staging.walkTopDown().filter { it.isFile && it.name.endsWith(".model3.json", true) }.toList()
            require(modelEntries.size == 1) {
                if (modelEntries.isEmpty()) "压缩包中没有 .model3.json 模型入口文件"
                else "压缩包中包含多个模型入口，请每次导入一个角色模型"
            }
            val modelFile = modelEntries.single()
            validateModelFiles(staging, modelFile)
            check(!target.exists())
            check(staging.renameTo(target)) { "无法保存模型文件，请检查手机剩余空间" }
            val relativeModel = modelFile.relativeTo(staging).path
            val installedModelFile = File(target, relativeModel)
            val model = Live2DModel(
                id = id,
                directory = installedModelFile.parentFile!!.toURI().toString().let { if (it.endsWith("/")) it else "$it/" },
                entry = installedModelFile.name,
                displayName = displayName.trim().take(32),
                personality = personality.trim().take(500).ifBlank { "由你创建的虚拟形象。" }
            )
            register(context, model, target.absolutePath)
            return model
        } catch (error: Throwable) {
            staging.deleteRecursively()
            target.deleteRecursively()
            throw error
        }
    }

    private fun validateModelFiles(root: File, modelFile: File) {
        require(modelFile.length() in 1..(2L * 1024 * 1024)) { "模型入口文件异常过大或为空" }
        val json = JSONObject(modelFile.readText(Charsets.UTF_8))
        val references = json.optJSONObject("FileReferences") ?: error("模型入口缺少 FileReferences")
        val moc = references.optString("Moc")
        require(moc.isNotBlank() && moc.endsWith(".moc3", true)) { "模型入口没有指定真正的 .moc3 文件" }
        requireReferencedFile(modelFile, moc, "MOC3")
        val textures = references.optJSONArray("Textures") ?: error("模型入口没有纹理列表")
        require(textures.length() > 0) { "模型没有纹理贴图" }
        for (i in 0 until textures.length()) requireReferencedFile(modelFile, textures.optString(i), "纹理")
        listOf("Physics", "Pose", "UserData", "DisplayInfo").forEach { key ->
            val value = references.optString(key)
            if (value.isNotBlank() && value != "null") requireReferencedFile(modelFile, value, key)
        }
        val expressions = references.optJSONArray("Expressions")
        if (expressions != null) for (i in 0 until expressions.length()) {
            val file = expressions.optJSONObject(i)?.optString("File").orEmpty()
            if (file.isNotBlank()) requireReferencedFile(modelFile, file, "表情")
        }
        val motions = references.optJSONObject("Motions")
        if (motions != null) {
            val groups = motions.keys()
            while (groups.hasNext()) {
                val group = motions.optJSONArray(groups.next()) ?: continue
                for (i in 0 until group.length()) {
                    val motion = group.optJSONObject(i) ?: continue
                    val file = motion.optString("File")
                    if (file.isNotBlank() && file != "null") requireReferencedFile(modelFile, file, "动作")
                    val sound = motion.optString("Sound")
                    if (sound.isNotBlank() && sound != "null") requireReferencedFile(modelFile, sound, "动作音频")
                }
            }
        }
        val mocFile = File(modelFile.parentFile, moc).canonicalFile
        require(mocFile.length() >= 4) { "MOC3 模型数据不完整" }
        val signature = ByteArray(4)
        FileInputStream(mocFile).use { input ->
            require(input.read(signature) == 4 && signature.contentEquals(byteArrayOf(0x4d, 0x4f, 0x43, 0x33))) {
                "MOC3 文件头无效，文件可能不是 Cubism 模型数据"
            }
        }
        // Validate referenced Cubism JSON resources before installation. This catches
        // truncated or malformed motion/expression/physics files before runtime loading.
        val jsonReferences = mutableListOf<String>()
        listOf("Physics", "Pose", "UserData", "DisplayInfo").forEach { key ->
            references.optString(key).takeIf { it.isNotBlank() && it != "null" }?.let(jsonReferences::add)
        }
        expressions?.let { array ->
            for (i in 0 until array.length()) array.optJSONObject(i)?.optString("File")
                ?.takeIf { it.isNotBlank() && it != "null" }?.let(jsonReferences::add)
        }
        motions?.let { groups ->
            val keys = groups.keys()
            while (keys.hasNext()) {
                val group = groups.optJSONArray(keys.next()) ?: continue
                for (i in 0 until group.length()) group.optJSONObject(i)?.optString("File")
                    ?.takeIf { it.isNotBlank() && it != "null" }?.let(jsonReferences::add)
            }
        }
        jsonReferences.distinct().filter { it.endsWith(".json", true) }.forEach { relative ->
            val resource = File(modelFile.parentFile, relative)
            require(resource.length() in 1..(4L * 1024 * 1024)) { "Cubism JSON 资源异常大小或为空：$relative" }
            runCatching { JSONObject(resource.readText(Charsets.UTF_8)) }
                .getOrElse { throw IllegalArgumentException("Cubism JSON 资源格式无效：$relative") }
        }
    }

    private fun requireReferencedFile(modelFile: File, relative: String, label: String) {
        require(relative.isNotBlank() && !relative.startsWith("/") && !relative.contains('\\')) {
            "模型引用的${label}路径无效"
        }
        val base = modelFile.parentFile!!.canonicalFile
        val file = File(base, relative).canonicalFile
        require(file.path.startsWith(base.path + File.separator) && file.isFile && file.length() > 0) {
            "模型缺少${label}文件：$relative"
        }
    }

    private fun register(context: Context, model: Live2DModel, installPath: String) {
        val file = File(context.filesDir, "avatar_models/index.json")
        val old = runCatching { JSONArray(file.takeIf { it.isFile }?.readText().orEmpty().ifBlank { "[]" }) }.getOrDefault(JSONArray())
        val next = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("id") != model.id) next.put(item)
        }
        next.put(JSONObject()
            .put("id", model.id).put("directory", model.directory).put("entry", model.entry)
            .put("displayName", model.displayName).put("personality", model.personality)
            .put("installPath", installPath))
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "index.json.tmp")
        temp.writeText(next.toString())
        check(temp.renameTo(file) || runCatching { file.writeText(temp.readText()); temp.delete(); true }.getOrDefault(false)) {
            "模型已解压，但模型列表保存失败"
        }
        Live2DModelStore.reload(context)
    }
}
