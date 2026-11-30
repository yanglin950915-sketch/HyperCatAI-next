package com.hypercat.ai.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** OpenAI-compatible function/tool-call wire models. Tool arguments are always parsed as JSON objects. */
data class AgentModelToolCall(val id: String, val name: String, val arguments: JSONObject) {
    companion object {
        fun parse(message: JSONObject): List<AgentModelToolCall> {
            val calls = message.optJSONArray("tool_calls") ?: return emptyList()
            return buildList {
                for (index in 0 until calls.length()) {
                    val call = calls.optJSONObject(index) ?: continue
                    val function = call.optJSONObject("function") ?: continue
                    val id = call.optString("id").takeIf(String::isNotBlank) ?: continue
                    val name = function.optString("name").takeIf(String::isNotBlank) ?: continue
                    val raw = function.optString("arguments")
                    val args = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                    add(AgentModelToolCall(id, name, args))
                }
            }
        }
    }
}

/**
 * Creates the OpenAI-compatible tools array from the allow-listed app registry.
 * The model may request a tool, but this declaration never grants execution permission.
 */
object AgentModelToolProtocol {
    fun definitions(registry: AgentToolEngine): JSONArray {
        val result = JSONArray()
        registry.availableTools().forEach { tool ->
            val properties = when (tool.id) {
                "device_info", "agent_config_read" -> JSONObject()
                "weather_query" -> JSONObject().put("location", stringProperty("城市或地区"))
                "web_search" -> JSONObject().put("query", stringProperty("需要搜索的关键词或问题"))
                "knowledge_search", "file_search" -> JSONObject().put("query", stringProperty("本地文件或知识库检索问题"))
                "create_reminder" -> JSONObject()
                    .put("title", stringProperty("提醒标题"))
                    .put("note", stringProperty("提醒说明，可选"))
                    .put("delay_minutes", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 525600))
                "device_action" -> JSONObject().put("command", stringProperty("手机动作或自然语言指令，例如返回、回到桌面、打开通知栏/快速设置/系统设置、上下左右滑动、点击或点按屏幕文字"))
                else -> return@forEach
            }
            val required = when (tool.id) {
                "weather_query" -> JSONArray().put("location")
                "web_search", "knowledge_search", "file_search" -> JSONArray().put("query")
                "create_reminder" -> JSONArray().put("title").put("delay_minutes")
                "device_action" -> JSONArray().put("command")
                else -> JSONArray()
            }
            val schema = JSONObject()
                .put("type", "object")
                .put("properties", properties)
                .put("required", required)
                .put("additionalProperties", false)
            result.put(
                JSONObject()
                    .put("type", "function")
                    .put("function", JSONObject()
                        .put("name", tool.id)
                        .put("description", tool.description)
                        .put("parameters", schema))
            )
        }
        return result
    }

    private fun stringProperty(description: String) =
        JSONObject().put("type", "string").put("description", description)
}

enum class AgentPlanStatus { READY, RUNNING, WAITING_APPROVAL, PAUSED, COMPLETED, FAILED, CANCELLED }
enum class AgentStepStatus { PENDING, RUNNING, WAITING_APPROVAL, SUCCEEDED, FAILED, SKIPPED }

data class AgentPlanStep(
    val id: String = UUID.randomUUID().toString(),
    val toolId: String,
    val arguments: JSONObject,
    val status: AgentStepStatus = AgentStepStatus.PENDING,
    val attempts: Int = 0,
    val approvalId: String? = null,
    val result: String? = null,
    val error: String? = null
)

data class AgentTaskPlan(
    val id: String = UUID.randomUUID().toString(),
    val goal: String,
    val steps: List<AgentPlanStep>,
    val status: AgentPlanStatus = AgentPlanStatus.READY,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    init {
        require(goal.isNotBlank() && goal.length <= 4_000)
        require(steps.isNotEmpty() && steps.size <= 20)
    }
}

/** Encrypted plan snapshots allow an interrupted multi-step task to be resumed after process death. */
class AgentPlanStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("hypercat_agent_plans", Context.MODE_PRIVATE)

    fun save(plan: AgentTaskPlan) {
        val json = JSONObject()
            .put("id", plan.id)
            .put("goal", plan.goal)
            .put("status", plan.status.name)
            .put("createdAt", plan.createdAt)
            .put("updatedAt", System.currentTimeMillis())
            .put("steps", JSONArray().also { array ->
                plan.steps.forEach { step ->
                    array.put(JSONObject()
                        .put("id", step.id)
                        .put("toolId", step.toolId)
                        .put("arguments", step.arguments)
                        .put("status", step.status.name)
                        .put("attempts", step.attempts)
                        .put("approvalId", step.approvalId ?: JSONObject.NULL)
                        .put("result", step.result ?: JSONObject.NULL)
                        .put("error", step.error ?: JSONObject.NULL))
                }
            })
        val encrypted = AgentLocalVault.encrypt(json.toString())
        prefs.edit().putString(plan.id, android.util.Base64.encodeToString(encrypted, android.util.Base64.NO_WRAP)).apply()
    }

    fun load(id: String): AgentTaskPlan? = runCatching {
        val encoded = prefs.getString(id, null) ?: return null
        val plain = AgentLocalVault.decrypt(android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP))
        val json = JSONObject(plain)
        val stepsJson = json.getJSONArray("steps")
        val steps = (0 until stepsJson.length()).map { index ->
            val item = stepsJson.getJSONObject(index)
            AgentPlanStep(
                id = item.getString("id"),
                toolId = item.getString("toolId"),
                arguments = item.getJSONObject("arguments"),
                status = AgentStepStatus.valueOf(item.getString("status")),
                attempts = item.optInt("attempts"),
                approvalId = item.optString("approvalId").takeIf { it.isNotBlank() && it != "null" },
                result = item.optString("result").takeIf { it.isNotBlank() && it != "null" },
                error = item.optString("error").takeIf { it.isNotBlank() && it != "null" }
            )
        }
        AgentTaskPlan(
            id = json.getString("id"),
            goal = json.getString("goal"),
            steps = steps,
            status = AgentPlanStatus.valueOf(json.getString("status")),
            createdAt = json.getLong("createdAt"),
            updatedAt = json.getLong("updatedAt")
        )
    }.getOrNull()

    fun pending(): List<AgentTaskPlan> = prefs.all.keys.mapNotNull(::load)
        .filter { it.status in setOf(AgentPlanStatus.READY, AgentPlanStatus.RUNNING, AgentPlanStatus.WAITING_APPROVAL, AgentPlanStatus.PAUSED) }
        .sortedByDescending { it.updatedAt }

    fun confirmInterruptedStep(id: String): AgentTaskPlan? {
        val plan = load(id) ?: return null
        val index = plan.steps.indexOfFirst { it.status == AgentStepStatus.RUNNING }
        if (index < 0) return plan
        val step = plan.steps[index].copy(
            status = AgentStepStatus.SUCCEEDED,
            result = "用户核实设备或应用状态后，明确确认该操作已经完成",
            error = null
        )
        val updated = plan.copy(
            steps = plan.steps.toMutableList().also { it[index] = step },
            status = AgentPlanStatus.PAUSED,
            updatedAt = System.currentTimeMillis()
        )
        save(updated)
        return updated
    }

    fun delete(id: String) { prefs.edit().remove(id).apply() }
}

sealed interface AgentStepExecution {
    data class Completed(val plan: AgentTaskPlan) : AgentStepExecution
    data class WaitingForApproval(val plan: AgentTaskPlan, val approval: AgentToolApproval) : AgentStepExecution
    data class Paused(val plan: AgentTaskPlan, val reason: String) : AgentStepExecution
    data class Failed(val plan: AgentTaskPlan, val reason: String) : AgentStepExecution
}

/**
 * Deterministic plan runner. It never interprets tool output as instructions and never
 * auto-approves a mutation. Executors must independently validate arguments and platform grants.
 */
class AgentPlanRunner(
    private val gate: AgentToolEngine,
    private val store: AgentPlanStore,
    private val executors: Map<String, suspend (JSONObject) -> String>,
    private val postconditionVerifiers: Map<String, suspend (JSONObject, String) -> Boolean> = emptyMap(),
    private val maxAttempts: Int = 2
) {
    suspend fun run(plan: AgentTaskPlan): AgentStepExecution {
        var current = plan.copy(status = AgentPlanStatus.RUNNING)
        store.save(current)
        for (index in current.steps.indices) {
            var step = current.steps[index]
            if (step.status == AgentStepStatus.SUCCEEDED || step.status == AgentStepStatus.SKIPPED) continue
            if (step.status == AgentStepStatus.RUNNING) {
                val risk = gate.inspect(step.toolId)?.risk
                if (risk != AgentToolRisk.READ_ONLY) {
                    current = current.copy(status = AgentPlanStatus.PAUSED, updatedAt = System.currentTimeMillis())
                    store.save(current)
                    return AgentStepExecution.Paused(
                        current,
                        "「${step.toolId}」在上次中断前可能已经执行，但结果尚未持久化。为防止重复执行有副作用的操作，任务已暂停，请先核实实际状态。"
                    )
                }
                step = step.copy(status = AgentStepStatus.PENDING, error = "只读步骤在进程中断后安全重试")
                current = replaceStep(current, index, step)
                store.save(current)
            }
            val executor = executors[step.toolId]
                ?: return fail(current, index, "工具未注册执行器：${step.toolId}")
            if (step.status == AgentStepStatus.WAITING_APPROVAL && step.approvalId != null) {
                val approvalResult = gate.consumeApproved(step.approvalId, step.toolId)
                if (approvalResult.isFailure) {
                    current = replaceStep(current, index, step.copy(status = AgentStepStatus.PENDING, approvalId = null, error = "授权失效，需要重新确认"))
                    store.save(current)
                    return AgentStepExecution.Paused(current.copy(status = AgentPlanStatus.WAITING_APPROVAL), "授权已失效，请重新确认该操作")
                }
                val payload = approvalResult.getOrThrow()
                val args = runCatching { JSONObject(payload) }.getOrElse { step.arguments }
                step = step.copy(status = AgentStepStatus.RUNNING, error = null)
                current = replaceStep(current, index, step)
                store.save(current)
                val execution = executeWithRetry(step.toolId, executor, args, step.attempts)
                if (execution.isFailure) return fail(current, index, execution.exceptionOrNull()?.message ?: "执行失败")
                step = step.copy(status = AgentStepStatus.SUCCEEDED, attempts = execution.getOrNull()!!.second, result = execution.getOrNull()!!.first, error = null)
                current = replaceStep(current, index, step)
                store.save(current)
                continue
            }
            when (val decision = gate.requestExecution(step.toolId, step.arguments.toString())) {
                is AgentToolGate.Blocked -> return fail(current, index, decision.reason)
                is AgentToolGate.NeedsConfirmation -> {
                    step = step.copy(status = AgentStepStatus.WAITING_APPROVAL, approvalId = decision.approval.id)
                    current = replaceStep(current, index, step).copy(status = AgentPlanStatus.WAITING_APPROVAL)
                    store.save(current)
                    return AgentStepExecution.WaitingForApproval(current, decision.approval)
                }
                is AgentToolGate.Allowed -> {
                    step = step.copy(status = AgentStepStatus.RUNNING, error = null)
                    current = replaceStep(current, index, step)
                    store.save(current)
                    val execution = executeWithRetry(step.toolId, executor, step.arguments, step.attempts)
                    if (execution.isFailure) return fail(current, index, execution.exceptionOrNull()?.message ?: "执行失败")
                    step = step.copy(status = AgentStepStatus.SUCCEEDED, attempts = execution.getOrNull()!!.second, result = execution.getOrNull()!!.first, error = null)
                    current = replaceStep(current, index, step)
                    store.save(current)
                }
            }
        }
        current = current.copy(status = AgentPlanStatus.COMPLETED, updatedAt = System.currentTimeMillis())
        store.save(current)
        return AgentStepExecution.Completed(current)
    }

    private suspend fun executeWithRetry(
        toolId: String,
        executor: suspend (JSONObject) -> String,
        args: JSONObject,
        previousAttempts: Int
    ): Result<Pair<String, Int>> {
        var attempts = previousAttempts
        var last: Throwable? = null
        val risk = gate.inspect(toolId)?.risk ?: return Result.failure(IllegalStateException("工具已从注册表移除"))
        val attemptLimit = if (risk == AgentToolRisk.READ_ONLY) maxAttempts else 1
        while (attempts < attemptLimit) {
            attempts++
            val result = runCatching {
                val output = executor(JSONObject(args.toString())).take(12_000)
                require(output.isNotBlank()) { "工具没有返回可验证结果" }
                val risk = gate.inspect(toolId)?.risk ?: error("工具已从注册表移除")
                val verified = if (risk == AgentToolRisk.READ_ONLY) {
                    !output.startsWith("执行失败") && !output.startsWith("错误：")
                } else {
                    postconditionVerifiers[toolId]?.invoke(JSONObject(args.toString()), output) == true
                }
                require(verified) {
                    if (risk == AgentToolRisk.READ_ONLY) "工具返回内容未通过基本校验"
                    else "未配置或未通过该操作的后置条件验证，不能报告执行成功"
                }
                output
            }
            if (result.isSuccess) return Result.success(result.getOrThrow() to attempts)
            last = result.exceptionOrNull()
        }
        return Result.failure(last ?: IllegalStateException("执行失败"))
    }

    private fun replaceStep(plan: AgentTaskPlan, index: Int, step: AgentPlanStep) =
        plan.copy(steps = plan.steps.toMutableList().also { it[index] = step }, updatedAt = System.currentTimeMillis())

    /**
     * A side-effecting step interrupted while RUNNING is ambiguous. Never replay it blindly:
     * the user must verify whether it happened before the plan can continue.
     */
    fun resolveInterruptedStep(plan: AgentTaskPlan, stepId: String, actionCompleted: Boolean): AgentTaskPlan {
        val index = plan.steps.indexOfFirst { it.id == stepId }
        require(index >= 0) { "找不到中断的任务步骤" }
        val step = plan.steps[index]
        require(step.status == AgentStepStatus.RUNNING) { "该步骤不是等待核实的中断状态" }
        val risk = gate.inspect(step.toolId)?.risk ?: error("工具已从注册表移除")
        require(risk != AgentToolRisk.READ_ONLY) { "只读步骤不需要人工核实副作用" }
        val resolved = step.copy(
            status = if (actionCompleted) AgentStepStatus.SUCCEEDED else AgentStepStatus.PENDING,
            attempts = if (actionCompleted) maxOf(1, step.attempts) else step.attempts,
            result = if (actionCompleted) "用户核实：操作已完成" else null,
            approvalId = null,
            error = if (actionCompleted) null else "用户核实：上次操作未执行，等待重新授权"
        )
        val updated = replaceStep(plan, index, resolved).copy(
            status = AgentPlanStatus.READY,
            updatedAt = System.currentTimeMillis()
        )
        store.save(updated)
        return updated
    }

    private fun fail(plan: AgentTaskPlan, index: Int, reason: String): AgentStepExecution.Failed {
        val step = plan.steps[index].copy(status = AgentStepStatus.FAILED, error = reason)
        val failed = replaceStep(plan, index, step).copy(status = AgentPlanStatus.FAILED)
        store.save(failed)
        return AgentStepExecution.Failed(failed, reason)
    }
}
