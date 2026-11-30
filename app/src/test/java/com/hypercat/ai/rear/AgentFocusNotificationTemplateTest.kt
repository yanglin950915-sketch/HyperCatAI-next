package com.hypercat.ai.rear

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentFocusNotificationTemplateTest {
    @Test
    fun createsDocumentedFocusNotificationPayload() {
        val root = JSONObject(AgentFocusNotificationTemplate.create("小橘", "我已经完成任务。", 3))
        val param = root.getJSONObject("param_v2")

        assertEquals(1, param.getInt("protocol"))
        assertEquals("hypercat_agent", param.getString("business"))
        assertTrue(param.getBoolean("updatable"))
        assertEquals("小橘", param.getJSONObject("baseInfo").getString("title"))
        assertEquals("我已经完成任务。", param.getJSONObject("baseInfo").getString("content"))
        val actions = param.getJSONArray("actions")
        assertEquals(2, actions.length())
        assertEquals(AgentFocusNotificationTemplate.ACTION_OPEN, actions.getJSONObject(0).getString("action"))
        assertEquals(AgentFocusNotificationTemplate.ACTION_DISMISS, actions.getJSONObject(1).getString("action"))
    }

    @Test
    fun boundsNotificationTextAndDoesNotForceExpandedIsland() {
        val param = JSONObject(AgentFocusNotificationTemplate.create("标题".repeat(20), "内容".repeat(100), 2))
            .getJSONObject("param_v2")
        assertTrue(param.getJSONObject("baseInfo").getString("title").length <= 32)
        assertTrue(param.getJSONObject("baseInfo").getString("content").length <= 96)
        assertFalse(param.getBoolean("enableFloat"))
    }
}
