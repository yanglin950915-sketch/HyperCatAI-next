package com.hypercat.ai.agent

/**
 * Extracts possible durable facts from a user-authored message.
 * Suggestions are deliberately inert: callers must show the candidate and receive explicit
 * user confirmation before calling AgentMemoryEngine.remember().
 */
object AgentMemorySuggestionEngine {
    private val rules = listOf(
        Regex("(?:请记住|记一下|以后请|以后都|我通常|我习惯|我的偏好是|我更喜欢|我不喜欢|我希望你)[:：，,]?(.{4,180})"),
        Regex("(?:这个项目|当前项目|项目名称|开发分支|目标功能)(?:是|为|叫做|叫)?(.{4,160})")
    )

    fun suggest(userText: String): List<AgentMemoryDraft> {
        val text = userText.trim()
        if (text.isBlank() || text.length > 2_000) return emptyList()
        val candidates = rules.mapNotNull { rule ->
            rule.find(text)?.groupValues?.getOrNull(1)?.trim()
                ?.trimEnd('。', '！', '!', '.', '？', '?')
                ?.takeIf { it.length in 4..180 }
        }.distinct()
        return candidates.take(3).map { candidate ->
            val preference = text.contains("喜欢") || text.contains("习惯") ||
                text.contains("偏好") || text.contains("希望") || text.contains("不喜欢")
            AgentMemoryDraft(
                type = if (preference) AgentMemoryType.USER_PREFERENCE else AgentMemoryType.PROJECT,
                content = candidate,
                source = "pending_user_confirmation",
                confidence = 0.75f,
                pinned = false
            )
        }
    }
}
