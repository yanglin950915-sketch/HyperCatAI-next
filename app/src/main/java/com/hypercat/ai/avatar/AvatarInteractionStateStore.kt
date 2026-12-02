package com.hypercat.ai.avatar

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AvatarInteractionState(
    val avatarName: String = "小橘",
    val avatarId: String = "haru",
    val mood: String = "normal",
    val reply: String = "",
    val updatedAt: Long = 0L,
    val userText: String = ""
)

/** Local state for main-screen avatar presentation; it is never exposed to Xiaomi rear services. */
object AvatarInteractionStateStore {
    private const val PREFS = "hypercat_main_avatar_interaction"
    private val mutableState = MutableStateFlow(AvatarInteractionState())
    val state = mutableState.asStateFlow()

    fun read(context: Context): AvatarInteractionState {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AvatarInteractionState(
            avatarName = prefs.getString("avatar_name", "小橘") ?: "小橘",
            avatarId = prefs.getString("avatar_id", "haru") ?: "haru",
            mood = prefs.getString("mood", "normal") ?: "normal",
            reply = prefs.getString("reply", "") ?: "",
            updatedAt = prefs.getLong("updated_at", 0L),
            userText = prefs.getString("user_text", "") ?: ""
        ).also { mutableState.value = it }
    }

    fun update(
        context: Context,
        name: String,
        avatarId: String,
        mood: String,
        reply: String,
        userText: String = "",
        updatedAt: Long? = null
    ) {
        val next = AvatarInteractionState(
            avatarName = name.ifBlank { "小橘" }.take(16),
            avatarId = avatarId.ifBlank { "haru" }.take(32),
            mood = mood.ifBlank { "normal" }.take(24),
            reply = reply.take(240),
            updatedAt = updatedAt ?: System.currentTimeMillis(),
            userText = userText.take(1000)
        )
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("avatar_name", next.avatarName)
            .putString("avatar_id", next.avatarId)
            .putString("mood", next.mood)
            .putString("reply", next.reply)
            .putLong("updated_at", next.updatedAt)
            .putString("user_text", next.userText)
            .apply()
        mutableState.value = next
    }
}
