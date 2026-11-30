package com.hypercat.ai.rear

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Routes rear touch and recognized speech into the configured Agent model. */
class RearAgentInteractionWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        var retainThinkingLockForRetry = false
        var releasedThinkingLock = false
        val result = withContext(Dispatchers.IO) {
        val action = inputData.getString(KEY_ACTION).orEmpty()
        val userText = inputData.getString(KEY_USER_TEXT).orEmpty().trim()
        val interactionId = inputData.getLong(KEY_INTERACTION_ID, 0L)
        fun isLatestInteraction(): Boolean =
            applicationContext.getSharedPreferences("hypercat_avatar", Context.MODE_PRIVATE)
                .getLong("active_interaction_id", 0L) == interactionId
        // Unique KEEP work plus the persisted thinking lock prevents overlapping turns.
        // Drop stale turns before reading configuration or opening a network connection.
        if (!isLatestInteraction()) return@withContext Result.success()
        val eventPrompt = eventPrompt(action, userText) ?: return@withContext Result.failure()
        val prefs = applicationContext.getSharedPreferences("hypercat_agent_config", Context.MODE_PRIVATE)
        val endpoint = prefs.getString("endpoint", "").orEmpty().trim()
        val model = prefs.getString("model", "").orEmpty().trim()
        val apiKey = prefs.getString("api_key", "").orEmpty()
        val requestedModel = inputData.getString(KEY_MODEL_ID).orEmpty()
        if (requestedModel.isNotBlank() && model.isNotBlank() && requestedModel != model) {
            if (isLatestInteraction()) {
                val current = AvatarStateStore.read(applicationContext)
                val message = "模型配置已更改，请重新唤起背屏交互面板。"
                AvatarStateStore.update(applicationContext, current.avatarName, current.avatarId, "curious", message,
                    agentPhase = "configuration_changed", expression = "curious", interactionSource = "rear",
                    eventId = "rear-$interactionId")
                AgentFocusNotificationManager.postAgentUpdate(applicationContext, current.avatarName, message,
                    inputData.getString(KEY_CONVERSATION_ID))
            }
            return@withContext Result.success()
        }
        if (endpoint.isBlank() || model.isBlank()) {
            if (isLatestInteraction()) {
                val current = AvatarStateStore.read(applicationContext)
                val message = "请先在主屏配置 Agent 模型，我就能回答你啦。"
                AvatarStateStore.update(
                    applicationContext, current.avatarName, current.avatarId, "sad",
                    message, userText = eventPrompt.orEmpty(),
                    agentPhase = "configuration_required", animationAction = "idle",
                    expression = "sad", interactionSource = "rear", eventId = "rear-$interactionId"
                )
                AgentFocusNotificationManager.postAgentUpdate(applicationContext, current.avatarName, message,
                    inputData.getString(KEY_CONVERSATION_ID))
            }
            return@withContext Result.success()
        }
        try {
            val requestedSession = inputData.getString(KEY_CONVERSATION_ID).orEmpty().trim()
            val activeSession = prefs.getString("current_session_title", "").orEmpty().trim().takeIf { it.isNotBlank() }
            val recent = prefs.getString("recent_chat_titles", "").orEmpty().split("||").firstOrNull { it.isNotBlank() }
            val title = requestedSession.ifBlank { activeSession ?: recent ?: "背屏互动" }
            val sessionKey = "chat_session_$title"
            val history = runCatching { JSONArray(prefs.getString(sessionKey, "[]") ?: "[]") }.getOrElse { JSONArray() }
            // Route through the shared AgentOrchestrator, local memory/knowledge adapters,
            // Skill matcher and encrypted turn journal instead of issuing a parallel raw HTTP chat.
            val reply = RearAgentRuntime.submit(applicationContext, title, eventPrompt, sessionKey)
            val finalReply = if (action == "avatar_voice") reply else stripInteractionStageDirections(reply)
            // A worker may already be inside a blocking model request when REPLACE cancels it; stale turns must not mutate chat history.
            if (!isLatestInteraction()) return@withContext Result.success()
            history.put(JSONObject().put("text", if (action == "avatar_voice") userText else eventPrompt).put("fromUser", true).put("attachments", JSONArray()))
            history.put(JSONObject().put("text", finalReply).put("fromUser", false).put("attachments", JSONArray()))
            prefs.edit()
                .putString(sessionKey, history.toString())
                .putString("recent_chat_titles", (listOf(title) + prefs.getString("recent_chat_titles", "").orEmpty().split("||").filter { it.isNotBlank() && it != title }).take(12).joinToString("||"))
                .apply()
            val mood = when {
                listOf("开心", "高兴", "喜欢", "舒服", "嘿嘿", "好耶").any { finalReply.contains(it) } -> "happy"
                listOf("休息", "晚安", "睡觉").any { reply.contains(it) } -> "sleepy"
                listOf("惊讶", "哇", "竟然").any { reply.contains(it) } -> "surprised"
                else -> "normal"
            }
            if (!isLatestInteraction()) return@withContext Result.success()
            val current = AvatarStateStore.read(applicationContext)
            AvatarStateStore.update(
                applicationContext, current.avatarName, current.avatarId, mood, finalReply,
                userText = if (action == "avatar_voice") userText else eventPrompt,
                agentPhase = "completed", animationAction = "reply", expression = mood,
                speaking = false, taskProgress = 100, interactionSource = "rear",
                eventId = "rear-$interactionId"
            )
            AgentFocusNotificationManager.postAgentUpdate(applicationContext, current.avatarName, finalReply, title)
            Result.success()
        } catch (error: Exception) {
            if (runAttemptCount < 2) {
                retainThinkingLockForRetry = true
                return@withContext Result.retry()
            }
            if (!isLatestInteraction()) return@withContext Result.success()
            val current = AvatarStateStore.read(applicationContext)
            AvatarStateStore.update(
                applicationContext, current.avatarName, current.avatarId, "sad",
                "刚才没能连接到 Agent，请稍后再试。", userText = eventPrompt,
                agentPhase = "failed", animationAction = "idle", expression = "sad",
                speaking = false, taskProgress = 0, interactionSource = "rear",
                eventId = "rear-$interactionId"
            )
            AgentFocusNotificationManager.postAgentUpdate(applicationContext, current.avatarName,
                "刚才没能连接到 Agent，请稍后再试。", inputData.getString(KEY_CONVERSATION_ID))
            Result.success()
        }
        }
        if (!retainThinkingLockForRetry) {
            val lockPrefs = applicationContext.getSharedPreferences("hypercat_rear_interaction", Context.MODE_PRIVATE)
            if (lockPrefs.getLong("thinking_interaction_id", 0L) == inputData.getLong(KEY_INTERACTION_ID, 0L)) {
                lockPrefs.edit().putBoolean("is_thinking", false).putLong("thinking_interaction_id", 0L).apply()
                releasedThinkingLock = true
            }
        }
        // Re-render the open panel after the thinking lock is released so its action is enabled again.
        if (releasedThinkingLock && !retainThinkingLockForRetry) {
            AgentFocusNotificationManager.refreshActivePanel(applicationContext)
        }
        return result
    }

    /** Remove parenthetical stage directions only for avatar touch interactions. */
    private fun stripInteractionStageDirections(source: String): String {
        var result = source
        val stageDirection = Regex("（[^）]*）|\\([^)]*\\)")
        repeat(4) { result = stageDirection.replace(result, " ") }
        return result.replace(Regex("[ \\t]{2,}"), " ").replace(Regex(" +([，。！？；：])"), "$1").trim()
            .ifBlank { "我收到你的互动啦！再和我说说话吧。" }
    }

    private fun eventPrompt(action: String, text: String): String? {
        val source = if (text.startsWith("[互动]")) "互动" else "背屏互动"
        val location = if (source == "互动") "应用内" else "背屏"
        return when (action) {
            "avatar_touch", "avatar_happy" -> "[$source：用户在${location}摸了摸虚拟形象，请自然回应。]"
            "avatar_long_press" -> "[$source：用户在${location}长按虚拟形象，想开始聊天，请主动邀请用户交流。]"
            "avatar_drag" -> "[$source：用户在${location}拖动了虚拟形象，请用轻松可爱的语气回应这次互动。]"
            "avatar_thinking" -> "[$source：用户在${location}点击思考，请给出一句简短回应。]"
            "avatar_rest" -> "[$source：用户在${location}让你休息，请温柔回应。]"
            "avatar_voice" -> text.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    companion object {
        const val KEY_ACTION = "rear_interaction_action"
        const val KEY_USER_TEXT = "rear_interaction_user_text"
        const val KEY_INTERACTION_ID = "rear_interaction_id"
        const val KEY_CONVERSATION_ID = "rear_conversation_id"
        const val KEY_MODEL_ID = "rear_model_id"
    }
}
