package com.hypercat.ai.rear

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf

/** Shared entry point for touch and voice interactions from the rear display. */
object RearAgentInteractionDispatcher {
    private const val UNIQUE_WORK_NAME = "hypercat-rear-agent-interactions"
    private val supportedActions = setOf("avatar_touch", "avatar_happy", "avatar_long_press", "avatar_drag", "avatar_thinking", "avatar_rest", "avatar_voice")

    fun enqueue(context: Context, action: String): Boolean = enqueue(context, action, "", "")

    fun enqueue(context: Context, action: String, userText: String): Boolean =
        enqueue(context, action, userText, "")

    @Synchronized
    fun enqueue(context: Context, action: String, userText: String, conversationId: String): Boolean =
        enqueue(context, action, userText, conversationId, "")

    @Synchronized
    fun enqueue(context: Context, action: String, userText: String, conversationId: String, modelId: String): Boolean =
        enqueue(context, action, userText, conversationId, modelId, 0L)

    @Synchronized
    fun enqueue(context: Context, action: String, userText: String, conversationId: String, modelId: String, requestedInteractionId: Long): Boolean {
        // Normalize historical MAML action names so already-deployed cards keep working.
        val normalizedAction = if (action.startsWith("pet_")) "avatar_" + action.removePrefix("pet_") else action
        if (normalizedAction !in supportedActions) return false
        if (normalizedAction == "avatar_voice" && userText.isBlank()) return false
        // A single physical gesture may arrive through both the card bridge and native receiver.
        // Debounce identical repeats so one touch creates only one Agent turn.
        val dedupePrefs = context.getSharedPreferences("hypercat_avatar", Context.MODE_PRIVATE)
        val thinkingPrefs = context.getSharedPreferences("hypercat_rear_interaction", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val thinkingAt = thinkingPrefs.getLong("thinking_started_at", 0L)
        if (thinkingPrefs.getBoolean("is_thinking", false) && now - thinkingAt < 15 * 60 * 1000L) {
            return false
        }
        val fingerprint = "$normalizedAction|${userText.trim()}"
        val previousFingerprint = dedupePrefs.getString("last_interaction_fingerprint", null)
        val previousAt = dedupePrefs.getLong("last_interaction_at", 0L)
        if (requestedInteractionId <= 0L) {
            if (previousFingerprint == fingerprint && now - previousAt in 0L..1800L) return false
            dedupePrefs.edit().putString("last_interaction_fingerprint", fingerprint).putLong("last_interaction_at", now).commit()
        }
        val interactionId = requestedInteractionId.takeIf { it > 0L } ?: now
        thinkingPrefs.edit()
            .putBoolean("is_thinking", true)
            .putLong("thinking_interaction_id", interactionId)
            .putLong("thinking_started_at", now)
            .commit()
        val current = AvatarStateStore.read(context)
        val immediateMood = when (normalizedAction) {
            "avatar_thinking" -> "thinking"
            "avatar_rest" -> "sleepy"
            "avatar_voice" -> "thinking"
            "avatar_drag" -> "curious"
            else -> "happy"
        }
        val immediateReply = when (normalizedAction) {
            "avatar_thinking" -> "让我想一想……"
            "avatar_rest" -> "我准备休息啦。"
            "avatar_long_press" -> "我在听，你想和我聊什么？"
            "avatar_voice" -> "我听到啦，正在回答你……"
            "avatar_drag" -> "咦？你在带动虚拟形象吗？"
            else -> "收到你的虚拟形象互动啦！"
        }
        val eventId = "rear-$interactionId"
        RearInteractionEventBus.publish(RearInteractionEvent(eventId, normalizedAction, "rear"))
        AvatarStateStore.update(
            context, current.avatarName, current.avatarId, immediateMood, immediateReply,
            userText = userText, agentPhase = "thinking", animationAction = normalizedAction,
            expression = immediateMood, speaking = false, taskProgress = 0,
            interactionSource = "rear", eventId = eventId
        )
        context.getSharedPreferences("hypercat_avatar", Context.MODE_PRIVATE)
            .edit().putLong("active_interaction_id", interactionId).commit()
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = OneTimeWorkRequestBuilder<RearAgentInteractionWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(
                RearAgentInteractionWorker.KEY_ACTION to normalizedAction,
                RearAgentInteractionWorker.KEY_USER_TEXT to userText.take(1000),
                RearAgentInteractionWorker.KEY_INTERACTION_ID to interactionId,
                RearAgentInteractionWorker.KEY_CONVERSATION_ID to conversationId,
                RearAgentInteractionWorker.KEY_MODEL_ID to modelId
            )).build()
        // Persisting the thinking lock before enqueue avoids a fast worker racing the lock,
        // but WorkManager initialization/enqueue can still fail (for example during app startup).
        // Roll the lock and avatar state back in that case; otherwise the UI stays "thinking"
        // until the 15-minute stale-lock recovery even though no worker exists.
        val enqueueFailure = runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }.exceptionOrNull()
        if (enqueueFailure != null) {
            if (thinkingPrefs.getLong("thinking_interaction_id", 0L) == interactionId) {
                thinkingPrefs.edit()
                    .putBoolean("is_thinking", false)
                    .putLong("thinking_interaction_id", 0L)
                    .apply()
            }
            if (dedupePrefs.getLong("active_interaction_id", 0L) == interactionId) {
                val failed = AvatarStateStore.read(context)
                val message = "Agent 任务未能启动，请重新触摸虚拟形象。"
                AvatarStateStore.update(
                    context, failed.avatarName, failed.avatarId, "sad", message,
                    agentPhase = "failed", animationAction = "idle", expression = "sad",
                    speaking = false, taskProgress = 0, interactionSource = "rear", eventId = eventId
                )
                AgentFocusNotificationManager.refreshActivePanel(context)
            }
            android.util.Log.e("HyperCatRearTouch", "Unable to enqueue rear Agent work", enqueueFailure)
            return false
        }
        return true
    }
}
