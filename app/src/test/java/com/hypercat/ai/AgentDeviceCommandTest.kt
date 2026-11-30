package com.hypercat.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentDeviceCommandTest {
    @Test fun normalizesCommonChineseAndEnglishAliases() {
        assertEquals("返回", AgentDeviceTools.normalizedDeviceCommand("请帮我返回上一页"))
        assertEquals("回到桌面", AgentDeviceTools.normalizedDeviceCommand("回到主屏幕"))
        assertEquals("下拉通知栏", AgentDeviceTools.normalizedDeviceCommand("打开通知中心"))
        assertEquals("打开快速设置", AgentDeviceTools.normalizedDeviceCommand("打开控制中心"))
        assertEquals("向左滑动", AgentDeviceTools.normalizedDeviceCommand("左滑"))
        assertEquals("向右滑动", AgentDeviceTools.normalizedDeviceCommand("swipe_right"))
        assertEquals("打开设置", AgentDeviceTools.normalizedDeviceCommand("open_settings"))
        assertEquals("打开应用:微信", AgentDeviceTools.normalizedDeviceCommand("打开微信"))
        assertEquals("向下滑动", AgentDeviceTools.normalizedDeviceCommand("向下滚动"))
    }

    @Test fun detectsOnlySupportedDeviceActions() {
        assertTrue(AgentDeviceTools.isDeviceActionRequest("请打开系统设置"))
        assertTrue(AgentDeviceTools.isDeviceActionRequest("点按搜索按钮"))
        assertFalse(AgentDeviceTools.isDeviceActionRequest("帮我总结这篇文章"))
    }
}