package com.hypercat.ai

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class HyperCatAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    fun execute(command: String): Boolean = when (command.trim()) {
        "返回", "后退", "返回上一页" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "主页", "回到桌面", "返回桌面" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "最近任务", "打开最近任务" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "通知栏", "下拉通知栏" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "快速设置", "打开快速设置", "打开快捷设置" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "向上滑动", "上滑" -> swipe(vertical = true, forward = false)
        "向下滑动", "下滑" -> swipe(vertical = true, forward = true)
        "向左滑动" -> swipe(vertical = false, forward = true)
        "向右滑动" -> swipe(vertical = false, forward = false)
        else -> when {
            command.startsWith("点击") -> clickText(command.removePrefix("点击").trim())
            command.startsWith("点按") -> clickText(command.removePrefix("点按").trim())
            command.startsWith("按下") -> clickText(command.removePrefix("按下").trim())
            command.startsWith("tap:", ignoreCase = true) -> clickText(command.substringAfter(":").trim())
            else -> false
        }
    }

    private fun clickText(label: String): Boolean {
        if (label.isBlank()) return false
        val nodes = rootInActiveWindow?.findAccessibilityNodeInfosByText(label) ?: return false
        for (node in nodes) {
            var current: AccessibilityNodeInfo? = node
            while (current != null) {
                if (current.isVisibleToUser && current.isEnabled && current.isClickable &&
                    current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                current = current.parent
            }
        }
        return false
    }

    private fun swipe(vertical: Boolean, forward: Boolean): Boolean {
        val metrics = resources.displayMetrics
        val startX = if (vertical) metrics.widthPixels * 0.5f else if (forward) metrics.widthPixels * 0.78f else metrics.widthPixels * 0.22f
        val endX = if (vertical) startX else if (forward) metrics.widthPixels * 0.22f else metrics.widthPixels * 0.78f
        val startY = if (!vertical) metrics.heightPixels * 0.5f else if (forward) metrics.heightPixels * 0.25f else metrics.heightPixels * 0.78f
        val endY = if (!vertical) startY else if (forward) metrics.heightPixels * 0.78f else metrics.heightPixels * 0.25f
        val path = Path().apply { moveTo(startX, startY); lineTo(endX, endY) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 380)).build()
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile private var instance: HyperCatAccessibilityService? = null
        @Volatile private var lastAcceptedCommand: String? = null
        @Volatile private var lastAcceptedAt: Long = 0L

        fun executeCommand(command: String): Boolean {
            val accepted = instance?.execute(command) ?: false
            if (accepted) {
                lastAcceptedCommand = command.trim()
                lastAcceptedAt = System.currentTimeMillis()
            }
            return accepted
        }

        /** Verifies the accessibility framework accepted this exact command very recently. */
        fun verifyLastAction(command: String): Boolean =
            isEnabled() && lastAcceptedCommand == command.trim() &&
                lastAcceptedAt > 0L && System.currentTimeMillis() - lastAcceptedAt in 0L..15_000L

        fun isEnabled(): Boolean = instance != null
    }
}
