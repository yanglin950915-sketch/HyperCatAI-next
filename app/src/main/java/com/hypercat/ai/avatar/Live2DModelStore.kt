package com.hypercat.ai.avatar

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File

data class Live2DModel(
    val id: String,
    val directory: String,
    val entry: String,
    val displayName: String,
    val personality: String,
    val dressUpProfile: AvatarDressUpProfile? = null
)

/** Built-in and validated user-imported Cubism models share one selection. */
object Live2DModelStore {
    private const val PREFS = "hypercat_avatar"
    private const val KEY_MODEL = "avatar_id"
    private const val KEY_REAR_MODEL = "rear_avatar_id"

    private val builtInCharacters = listOf(
        Live2DModel("hiyori", "file:///android_asset/avatar/hiyori/", "Hiyori.model3.json", "日和", "活泼亲切、充满元气。喜欢分享日常与小惊喜，情绪表达丰富，能把平凡的小事变得有趣。"),
        Live2DModel("mao", "file:///android_asset/avatar/mao/", "Mao.model3.json", "真央", "自信俏皮、富有创造力。喜欢尝试新点子，偶尔有些小傲娇，但总会认真回应你的想法。")
    )
    @Volatile private var userCharacters: List<Live2DModel> = emptyList()
    private val mutableCharacters = MutableStateFlow(builtInCharacters)
    val modelsState = mutableCharacters.asStateFlow()
    val characters: List<Live2DModel> get() = mutableCharacters.value

    private fun modelFor(id: String?): Live2DModel =
        characters.firstOrNull { it.id == id } ?: builtInCharacters.first()

    private val mutableModel = MutableStateFlow(builtInCharacters.first())
    val state = mutableModel.asStateFlow()

    fun load(context: Context) {
        userCharacters = readUserModels(context)
        mutableCharacters.value = builtInCharacters + userCharacters + readDressUpModels(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = prefs.getString(KEY_MODEL, null)
            ?.takeIf { candidate -> characters.any { it.id == candidate } }
            ?: builtInCharacters.first().id
        prefs.edit().putString(KEY_MODEL, id).putString(KEY_REAR_MODEL, id).apply()
        mutableModel.value = modelFor(id)
        val active = mutableModel.value
        val rearState = com.hypercat.ai.rear.AvatarStateStore.read(context)
        if (rearState.avatarId != active.id || rearState.avatarName != active.displayName) {
            com.hypercat.ai.rear.AvatarStateStore.update(
                context, active.displayName, active.id, rearState.mood, rearState.reply,
                rearState.enabled, rearState.userText, active.dressUpProfile?.backgroundColor ?: rearState.backgroundColor, rearState.updatedAt
            )
        }
    }

    fun reload(context: Context) = load(context)

    fun select(context: Context, id: String) {
        val model = modelFor(id)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODEL, model.id).putString(KEY_REAR_MODEL, model.id).apply()
        mutableModel.value = model
        val rearState = com.hypercat.ai.rear.AvatarStateStore.read(context)
        com.hypercat.ai.rear.AvatarStateStore.update(
            context, model.displayName, model.id, rearState.mood, rearState.reply,
            rearState.enabled, rearState.userText, model.dressUpProfile?.backgroundColor ?: rearState.backgroundColor, rearState.updatedAt
        )
    }

    fun current(context: Context): Live2DModel {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODEL, builtInCharacters.first().id)
        return modelFor(id)
    }

    fun currentRear(context: Context): Live2DModel = current(context)
    fun selectRear(context: Context, id: String) = select(context, id)

    fun renameUserModel(context: Context, id: String, name: String, personality: String) {
        require(name.isNotBlank()) { "名称不能为空" }
        val file = indexFile(context)
        val array = readIndex(file)
        var found = false
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("id") == id) {
                item.put("displayName", name.trim().take(32))
                item.put("personality", personality.trim().take(500))
                found = true
            }
        }
        require(found) { "找不到这个自定义角色" }
        writeIndex(file, array)
        reload(context)
    }

    fun deleteUserModel(context: Context, id: String) {
        val file = indexFile(context)
        val array = readIndex(file)
        var installPath: String? = null
        val next = JSONArray()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("id") == id) installPath = item.optString("installPath")
            else next.put(item)
        }
        require(installPath != null) { "找不到这个自定义角色" }
        val root = File(context.filesDir, "avatar_models").canonicalFile
        val target = File(installPath!!).canonicalFile
        require(target.path.startsWith(root.path + File.separator)) { "角色目录无效，已阻止删除" }
        writeIndex(file, next)
        target.deleteRecursively()
        if (current(context).id == id) select(context, builtInCharacters.first().id)
        reload(context)
    }

    private fun readUserModels(context: Context): List<Live2DModel> {
        val array = readIndex(indexFile(context))
        val models = mutableListOf<Live2DModel>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val directory = item.optString("directory")
            val entry = item.optString("entry")
            val installPath = item.optString("installPath")
            val id = item.optString("id")
            if (!id.startsWith("user_") || directory.isBlank() || entry.isBlank() || installPath.isBlank()) continue
            // Model entry may be nested. Resolve it from the stored model directory URI.
            val uri = runCatching { android.net.Uri.parse(directory).path }.getOrNull()
            val dir = uri?.let(::File) ?: continue
            if (!dir.isDirectory || !File(dir, entry).isFile) continue
            models += Live2DModel(id, directory, entry, item.optString("displayName", "我的虚拟形象"), item.optString("personality"))
        }
        return models
    }

    private fun readDressUpModels(context: Context): List<Live2DModel> =
        AvatarDressUpStore.list(context).map { profile ->
            Live2DModel(
                id = profile.id,
                directory = "dressup://local/${profile.id}",
                entry = "avatar.png",
                displayName = profile.name,
                personality = profile.personality,
                dressUpProfile = profile
            )
        }
    private fun indexFile(context: Context) = File(context.filesDir, "avatar_models/index.json")
    private fun readIndex(file: File): JSONArray = runCatching {
        JSONArray(file.takeIf { it.isFile }?.readText().orEmpty().ifBlank { "[]" })
    }.getOrDefault(JSONArray())

    private fun writeIndex(file: File, array: JSONArray) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "index.json.tmp")
        temp.writeText(array.toString())
        check(temp.renameTo(file) || runCatching { file.writeText(temp.readText()); temp.delete(); true }.getOrDefault(false)) {
            "无法保存角色列表"
        }
    }
}
