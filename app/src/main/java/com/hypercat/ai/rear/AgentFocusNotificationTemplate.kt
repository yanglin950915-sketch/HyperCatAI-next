package com.hypercat.ai.rear

import org.json.JSONObject

/** Builds only documented Xiaomi param_v2 fields; unsupported templates are deliberately omitted. */
object AgentFocusNotificationTemplate {
    const val ACTION_OPEN = "miui.focus.action_open_agent"
    const val ACTION_DISMISS = "miui.focus.action_dismiss"

    fun create(title: String, content: String, protocolVersion: Int): String {
        val param = JSONObject()
            .put("protocol", 1)
            .put("business", "hypercat_agent")
            .put("updatable", true)
            .put("enableFloat", false)
            .put("ticker", content.take(48))
            .put("baseInfo", JSONObject()
                .put("title", title.take(32))
                .put("content", content.take(96))
                .put("colorTitle", "#7C8CFF")
                .put("type", 2))
            .put("actions", org.json.JSONArray()
                .put(JSONObject().put("action", ACTION_OPEN))
                .put(JSONObject().put("action", ACTION_DISMISS)))
        // Protocol 3 enables the island renderer. Do not invent a big/small island template:
        // those fields must follow a Xiaomi-approved template-library schema.
        if (protocolVersion < 3) param.put("enableFloat", false)
        return JSONObject().put("param_v2", param).toString()
    }
}
