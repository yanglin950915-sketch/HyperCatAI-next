package com.hypercat.ai.avatar

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Live2DModel(
    val id: String,
    val directory: String,
    val entry: String,
    val displayName: String,
    val personality: String
)

/** Built-in Live2D characters. User-created models will be registered separately. */
object Live2DModelStore {
    private const val PREFS = "hypercat_avatar"
    private const val KEY_MODEL = "avatar_id"
    // Retained only for migration of older installs; rear selection now follows KEY_MODEL.
    private const val KEY_REAR_MODEL = "rear_avatar_id"

    val characters = listOf(
        Live2DModel("hiyori", "file:///android_asset/avatar/hiyori/", "Hiyori.model3.json", "日和", "活泼亲切、充满元气。喜欢分享日常与小惊喜，情绪表达丰富，能把平凡的小事变得有趣。"),
        Live2DModel("mao", "file:///android_asset/avatar/mao/", "Mao.model3.json", "真央", "自信俏皮、富有创造力。喜欢尝试新点子，偶尔有些小傲娇，但总会认真回应你的想法。")
    )

    private fun modelFor(id: String?): Live2DModel =
        characters.firstOrNull { it.id == id } ?: characters.first()

    private val mutableModel = MutableStateFlow(modelFor("hiyori"))
    val state = mutableModel.asStateFlow()

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = prefs.getString(KEY_MODEL, null)
            ?.takeIf { candidate -> characters.any { it.id == candidate } }
            ?: "hiyori"
        // Migrate old independently-selected rear avatar to the single shared selection.
        prefs.edit().putString(KEY_MODEL, id).putString(KEY_REAR_MODEL, id).apply()
        mutableModel.value = modelFor(id)
    }

    fun select(context: Context, id: String) {
        val model = modelFor(id)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODEL, model.id)
            .putString(KEY_REAR_MODEL, model.id)
            .apply()
        mutableModel.value = model
    }

    fun current(context: Context): Live2DModel {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODEL, "hiyori")
        return modelFor(id)
    }

    /** The rear card always projects the currently selected in-app character. */
    fun currentRear(context: Context): Live2DModel = current(context)

    /** Compatibility API for older callers; rear and main selection are now unified. */
    fun selectRear(context: Context, id: String) = select(context, id)
}
