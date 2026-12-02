package com.hypercat.ai.avatar

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.hypercat.ai.avatar.AvatarInteractionStateStore

/** Main-screen avatar gesture dispatcher; it has no rear-screen or MAML entry point. */
object AvatarInteractionDispatcher {
    private const val UNIQUE_WORK_NAME = "hypercat-main-avatar-interactions"
    private val supportedActions = setOf("avatar_touch", "avatar_happy", "avatar_long_press", "avatar_drag", "avatar_thinking", "avatar_rest", "avatar_voice")

    fun enqueue(context: Context, action: String): Boolean = enqueue(context, action, "")

    @Synchronized
    fun enqueue(context: Context, action: String, userText: String): Boolean {
        if (action !in supportedActions) return false
        if (action == "avatar_voice" && userText.isBlank()) return false
        val prefs = context.getSharedPreferences("hypercat_avatar", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val fingerprint = "$action|${userText.trim()}"
        val previousFingerprint = prefs.getString("last_app_interaction_fingerprint", null)
        val previousAt = prefs.getLong("last_app_interaction_at", 0L)
        if (previousFingerprint == fingerprint && now - previousAt in 0L..1800L) return false
        prefs.edit().putString("last_app_interaction_fingerprint", fingerprint).putLong("last_app_interaction_at", now).commit()
        val current = AvatarInteractionStateStore.read(context)
        val mood = when (action) {
            "avatar_thinking", "avatar_voice" -> "thinking"
            "avatar_rest" -> "sleepy"
            "avatar_drag" -> "curious"
            else -> "happy"
        }
        val reply = when (action) {
            "avatar_thinking" -> "让我想一想……"
            "avatar_rest" -> "我准备休息啦。"
            "avatar_long_press" -> "我在听，你想和我聊什么？"
            "avatar_voice" -> "我听到啦，正在回答你……"
            "avatar_drag" -> "咦？你在带动虚拟形象吗？"
            else -> "收到你的虚拟形象互动啦！"
        }
        AvatarInteractionStateStore.update(context, current.avatarName, current.avatarId, mood, reply, userText = userText)
        val interactionId = now
        prefs.edit().putLong("active_app_interaction_id", interactionId).commit()
        val request = OneTimeWorkRequestBuilder<AvatarInteractionWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(
                AvatarInteractionWorker.KEY_ACTION to action,
                AvatarInteractionWorker.KEY_USER_TEXT to userText.take(1000),
                AvatarInteractionWorker.KEY_INTERACTION_ID to interactionId
            )).build()
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        return true
    }
}
