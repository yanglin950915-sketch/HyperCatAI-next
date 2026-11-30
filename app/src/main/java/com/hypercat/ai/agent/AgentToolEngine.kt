package com.hypercat.ai.agent

import android.content.Context
import java.util.UUID

enum class AgentToolRisk { READ_ONLY, REVERSIBLE, SENSITIVE, DESTRUCTIVE }

enum class AgentApprovalStatus { PENDING, APPROVED, REJECTED, CONSUMED, EXPIRED }

data class AgentToolSpec(
    val id: String,
    val title: String,
    val description: String,
    val risk: AgentToolRisk,
    val requiresSystemPermission: Boolean = false,
    val enabledByDefault: Boolean = false
)

data class AgentToolApproval(
    val id: String,
    val toolId: String,
    val payload: String,
    val risk: AgentToolRisk,
    val status: AgentApprovalStatus,
    val createdAt: Long,
    val expiresAt: Long
)

sealed interface AgentToolGate {
    data class Allowed(val tool: AgentToolSpec) : AgentToolGate
    data class NeedsConfirmation(val approval: AgentToolApproval) : AgentToolGate
    data class Blocked(val reason: String) : AgentToolGate
}

/**
 * Registry and approval gate only. It intentionally does not execute Android actions itself:
 * concrete executors must be registered by the app and re-check platform permissions at use time.
 */
class AgentToolEngine(context: Context) {
    private val store = AgentLocalDataStore(context)
    private val registry = linkedMapOf<String, AgentToolSpec>()

    init {
        register(AgentToolSpec("device_info", "设备信息", "读取应用可访问的设备基础信息", AgentToolRisk.READ_ONLY, enabledByDefault = true))
        register(AgentToolSpec("weather_query", "天气查询", "查询天气服务提供的实时或预报数据", AgentToolRisk.READ_ONLY, enabledByDefault = true))
        register(AgentToolSpec("web_search", "网页搜索", "检索公开网页并保留来源", AgentToolRisk.READ_ONLY, enabledByDefault = true))
        register(AgentToolSpec("knowledge_search", "知识库检索", "检索用户本地知识资料", AgentToolRisk.READ_ONLY, enabledByDefault = true))
        register(AgentToolSpec("agent_config_read", "读取 Agent 配置", "只读查看模型、搜索源、功能开关、技能与插件概况，自动隐藏密钥和敏感地址", AgentToolRisk.READ_ONLY, enabledByDefault = true))
        register(AgentToolSpec("file_search", "本地文件检索", "检索用户主动导入的本地文件", AgentToolRisk.READ_ONLY, enabledByDefault = true))
        register(AgentToolSpec("create_reminder", "创建提醒", "创建系统提醒或日历事件", AgentToolRisk.REVERSIBLE, enabledByDefault = true))
        register(AgentToolSpec("open_app", "打开应用", "启动用户指定的应用", AgentToolRisk.REVERSIBLE))
        register(AgentToolSpec("send_message", "发送消息", "向其他人发送消息或内容", AgentToolRisk.SENSITIVE))
        register(AgentToolSpec("delete_file", "删除文件", "删除用户文件或资料", AgentToolRisk.DESTRUCTIVE))
        register(AgentToolSpec("change_system_setting", "修改系统设置", "修改设备系统设置", AgentToolRisk.SENSITIVE, requiresSystemPermission = true))
        register(AgentToolSpec("device_action", "手机无障碍操作", "通过无障碍服务执行返回、主页、通知栏、快捷设置、上下左右滑动和按文字点击；也可打开系统设置页面", AgentToolRisk.SENSITIVE, requiresSystemPermission = true, enabledByDefault = true))
    }

    fun register(spec: AgentToolSpec) {
        require(spec.id.matches(Regex("[a-z][a-z0-9_]{1,63}"))) { "Invalid tool id" }
        registry[spec.id] = spec
    }

    fun availableTools(): List<AgentToolSpec> = registry.values.filter { it.enabledByDefault }

    fun inspect(toolId: String): AgentToolSpec? = registry[toolId]

    /** READ_ONLY may proceed under app policy; all mutations require per-action confirmation. */
    fun requestExecution(toolId: String, payload: String): AgentToolGate {
        val tool = registry[toolId] ?: return AgentToolGate.Blocked("未知工具：$toolId")
        if (payload.length > 20_000) return AgentToolGate.Blocked("工具参数过长")
        if (tool.risk == AgentToolRisk.READ_ONLY) return AgentToolGate.Allowed(tool)
        val now = System.currentTimeMillis()
        val approval = AgentToolApproval(
            UUID.randomUUID().toString(), tool.id, payload, tool.risk,
            AgentApprovalStatus.PENDING, now, now + APPROVAL_TTL_MS
        )
        store.putApproval(
            AgentLocalDataStore.StoredApproval(
                approval.id, approval.toolId, AgentLocalVault.encrypt(payload),
                approval.risk.name, approval.status.name, approval.createdAt, approval.expiresAt
            )
        )
        return AgentToolGate.NeedsConfirmation(approval)
    }

    /** Approval is one-shot, expires quickly, and is bound to the exact tool + payload digest in storage. */
    fun consumeApproved(approvalId: String, expectedToolId: String): Result<String> = runCatching {
        val stored = store.consumeApproval(approvalId, expectedToolId, System.currentTimeMillis())
            ?: error("授权不存在、已过期、工具不匹配或已经使用")
        AgentLocalVault.decrypt(stored.encryptedPayload)
    }

    fun approve(approvalId: String): Boolean = updatePending(approvalId, AgentApprovalStatus.APPROVED)
    fun reject(approvalId: String): Boolean = updatePending(approvalId, AgentApprovalStatus.REJECTED)

    fun pendingApprovals(): List<AgentToolApproval> {
        val now = System.currentTimeMillis()
        return store.pendingApprovals(now).mapNotNull { item ->
            val payload = runCatching { AgentLocalVault.decrypt(item.encryptedPayload) }.getOrNull()
                ?: return@mapNotNull null
            AgentToolApproval(
                item.id, item.toolId, payload,
                AgentToolRisk.entries.firstOrNull { it.name == item.risk } ?: AgentToolRisk.SENSITIVE,
                AgentApprovalStatus.PENDING, item.createdAt, item.expiresAt
            )
        }
    }

    private fun updatePending(id: String, next: AgentApprovalStatus): Boolean {
        val item = store.approval(id) ?: return false
        if (item.status != AgentApprovalStatus.PENDING.name || item.expiresAt < System.currentTimeMillis()) {
            if (item.expiresAt < System.currentTimeMillis()) store.updateApprovalStatus(id, AgentApprovalStatus.EXPIRED.name)
            return false
        }
        return store.updateApprovalStatus(id, next.name)
    }

    companion object {
        private const val APPROVAL_TTL_MS = 5 * 60 * 1000L
    }
}
