package com.hypercat.ai.rear

import android.content.Context
import com.hypercat.ai.avatar.Live2DModelStore
import com.hypercat.ai.avatar.AvatarDressUpStore
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.ZipFile
import org.json.JSONObject

/** Builds the offline MAML carrier directly from this APK's bundled rear-screen assets. */
object RearCardPackageBuilder {
    fun build(context: Context): File {
        val outputDir = File(requireNotNull(context.getExternalFilesDir(null)), "rear-deploy")
        check(outputDir.isDirectory || outputDir.mkdirs()) { "无法创建背屏部署目录" }
        val output = File(outputDir, "HyperCatAI-rearscreen.zip")
        val partial = File(outputDir, ".HyperCatAI-rearscreen.partial")
        try {
            ZipOutputStream(partial.outputStream().buffered()).use { zip ->
                addAsset(context, zip, "manifest.xml", "manifest.xml")
                addAsset(context, zip, "var_config.xml", "var_config.xml")
                addTree(context, zip, "web", "web")
                addImportedLive2DModel(context, zip)
            }
            verifyPackage(partial, context)
            if (output.exists() && !output.delete()) error("无法替换旧的背屏资源包")
            check(partial.renameTo(output)) { "无法生成背屏资源包" }
            return output
        } catch (error: Exception) { partial.delete(); throw error }
    }

    private fun addTree(context: Context, zip: ZipOutputStream, assetPath: String, entryPath: String) {
        context.assets.list(assetPath).orEmpty().sorted().forEach { child ->
            val nextAsset = "$assetPath/$child"
            val nextEntry = "$entryPath/$child"
            if (context.assets.list(nextAsset).orEmpty().isEmpty()) addAsset(context, zip, nextAsset, nextEntry)
            else addTree(context, zip, nextAsset, nextEntry)
        }
    }

    /** Reject incomplete packages before exposing them to the Xiaomi theme manager. */
    private fun verifyPackage(file: File, context: Context) {
        val model = Live2DModelStore.currentRear(context)
        val root = "web/models/active/"
        ZipFile(file).use { archive ->
            val names = archive.entries().asSequence().map { it.name }.toHashSet()
            fun requireFile(path: String) {
                require(path.isNotBlank() && !path.startsWith("/") && ".." !in path.split("/")) { "模型资源路径无效：$path" }
                require(root + path in names) { "背屏资源包缺少模型文件：$path" }
            }
            require("manifest.xml" in names) { "背屏资源包缺少 manifest.xml" }
            require("var_config.xml" in names) { "背屏资源包缺少 var_config.xml（系统卡片设置配置）" }
            require("web/index.html" in names) { "背屏资源包缺少 web/index.html" }
            require("web/live2d/render.html" in names) { "背屏资源包缺少 Live2D 渲染器" }
            require("web/models/active/model-entry.js" in names) { "背屏资源包缺少模型入口脚本" }
            if (model.dressUpProfile != null) {
                listOf("avatar.png", "avatar_happy.png", "avatar_sad.png", "avatar_thinking.png", "avatar_speaking.png")
                    .forEach { require("web/models/active/$it" in names) { "背屏资源包缺少自定义形象表情素材：$it" } }
                val expectedMarker = "window.HyperCatLive2DModel=" +
                    JSONObject().put("staticAvatar", true).put("image", "avatar.png")
                .put("variants", JSONObject().put("happy", "avatar_happy.png")
                    .put("sad", "avatar_sad.png").put("thinking", "avatar_thinking.png")
                    .put("speaking", "avatar_speaking.png"))
                        .put("variants", JSONObject().put("happy", "avatar_happy.png")
                            .put("sad", "avatar_sad.png").put("thinking", "avatar_thinking.png")
                            .put("speaking", "avatar_speaking.png")).toString() + ";"
                val actualMarker = archive.getInputStream(
                    archive.getEntry("web/models/active/model-entry.js")
                ).bufferedReader().use { it.readText() }.trim()
                require(actualMarker == expectedMarker) { "背屏形象入口与当前搭配不一致" }
                return@use
            }
            val expectedMarker = "window.HyperCatLive2DModel=" +
                JSONObject().put("entry", model.entry).toString() + ";"
            val actualMarker = archive.getInputStream(
                archive.getEntry("web/models/active/model-entry.js")
            ).bufferedReader().use { it.readText() }.trim()
            require(actualMarker == expectedMarker) { "背屏模型入口与当前角色不一致" }
            requireFile(model.entry)
            val settings = JSONObject(archive.getInputStream(archive.getEntry(root + model.entry)).bufferedReader().use { it.readText() })
            val refs = settings.optJSONObject("FileReferences") ?: error("模型配置缺少 FileReferences")
            val moc = refs.optString("Moc")
            requireFile(moc)
            val textures = refs.optJSONArray("Textures") ?: error("模型配置缺少纹理列表")
            require(textures.length() > 0) { "模型配置没有纹理资源" }
            for (index in 0 until textures.length()) requireFile(textures.optString(index))

            // A model can have valid MOC/textures but still fail to initialize if an
            // auxiliary file referenced by the settings was omitted from the exported ZIP.
            listOf("Physics", "Pose", "UserData", "DisplayInfo").forEach { key ->
                val path = refs.optString(key)
                if (path.isNotBlank() && path != "null") requireFile(path)
            }
            val expressions = refs.optJSONArray("Expressions")
            if (expressions != null) for (index in 0 until expressions.length()) {
                val path = expressions.optJSONObject(index)?.optString("File").orEmpty()
                if (path.isNotBlank()) requireFile(path)
            }
            val motions = refs.optJSONObject("Motions")
            if (motions != null) {
                val groups = motions.keys()
                while (groups.hasNext()) {
                    val group = motions.getJSONArray(groups.next())
                    for (index in 0 until group.length()) {
                        val motion = group.optJSONObject(index) ?: continue
                        val path = motion.optString("File")
                        if (path.isNotBlank() && path != "null") requireFile(path)
                        val sound = motion.optString("Sound")
                        if (sound.isNotBlank() && sound != "null") requireFile(sound)
                    }
                }
            }
        }
    }

    private fun addImportedLive2DModel(context: Context, zip: ZipOutputStream) {
        val model = Live2DModelStore.currentRear(context)
        val targetRoot = "web/models/active"
        if (model.dressUpProfile != null) {
            val preview = AvatarDressUpStore.previewFile(context, model.id)
            require(preview.isFile && preview.length() in 1..(12L * 1024 * 1024)) {
                "找不到自定义形象预览，请重新保存形象"
            }
            val variants = listOf(
                "avatar.png" to "normal",
                "avatar_happy.png" to "happy",
                "avatar_sad.png" to "sad",
                "avatar_thinking.png" to "thinking",
                "avatar_speaking.png" to "speaking"
            )
            variants.forEach { (name, variant) ->
                val image = if (variant == "normal") preview else AvatarDressUpStore.variantPreviewFile(context, model.id, variant)
                require(image.isFile && image.length() in 1..(12L * 1024 * 1024)) { "自定义形象表情素材缺失：$variant" }
                zip.putNextEntry(ZipEntry("$targetRoot/$name"))
                image.inputStream().buffered().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        } else if (model.directory.startsWith("file:///android_asset/")) {
            val assetDirectory = model.directory.removePrefix("file:///android_asset/").trim('/')
            require(assetDirectory.startsWith("avatar/") && ".." !in assetDirectory.split("/")) {
                "内置 Live2D 模型资源路径无效"
            }
            addAssetTree(context, zip, assetDirectory, targetRoot)
        } else {
            val sourcePath = android.net.Uri.parse(model.directory).path ?: error("自定义角色目录无效")
            val source = File(sourcePath).canonicalFile
            val allowedRoot = File(context.filesDir, "avatar_models").canonicalFile
            require(source.path.startsWith(allowedRoot.path + File.separator) && source.isDirectory) {
                "自定义角色资源目录不在应用私有模型目录内"
            }
            var totalBytes = 0L
            source.walkTopDown().filter { it.isFile }.forEach { file ->
                val canonical = file.canonicalFile
                require(canonical.path.startsWith(source.path + File.separator)) { "模型资源包含越界文件" }
                totalBytes += file.length()
                require(totalBytes <= 120L * 1024 * 1024) { "角色模型超过背屏卡片 120 MB 打包限制" }
                val relative = file.relativeTo(source).invariantSeparatorsPath
                require(relative.isNotBlank() && ".." !in relative.split("/")) { "模型资源路径无效" }
                zip.putNextEntry(ZipEntry("$targetRoot/$relative"))
                file.inputStream().buffered().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        zip.putNextEntry(ZipEntry("$targetRoot/model-entry.js"))
        val markerData = if (model.dressUpProfile != null) {
            JSONObject().put("staticAvatar", true).put("image", "avatar.png")
        } else {
            JSONObject().put("entry", model.entry)
        }
        val marker = "window.HyperCatLive2DModel=" + markerData.toString() + ";"
        zip.write(marker.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun addAssetTree(context: Context, zip: ZipOutputStream, assetPath: String, entryRoot: String) {
        context.assets.list(assetPath).orEmpty().sorted().forEach { child ->
            val nextAsset = "$assetPath/$child"
            val nextEntry = "$entryRoot/$child"
            if (context.assets.list(nextAsset).orEmpty().isEmpty()) {
                addAsset(context, zip, nextAsset, nextEntry)
            } else {
                addAssetTree(context, zip, nextAsset, nextEntry)
            }
        }
    }

    private fun addAsset(context: Context, zip: ZipOutputStream, assetPath: String, entryPath: String) {
        require(!entryPath.startsWith("/") && ".." !in entryPath.split("/")) { "非法资源路径" }
        zip.putNextEntry(ZipEntry(entryPath))
        context.assets.open(assetPath).use { it.copyTo(zip) }
        zip.closeEntry()
    }
}
