package com.hypercat.ai.agent

import android.content.Context
import org.json.JSONObject
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** Lifecycle states for every user turn; all transitions pass through AgentTurnStateMachine. */
enum class AgentTurnStatus {
    RECEIVED, CONTEXT_LOADING, PLANNING, WAITING_APPROVAL, EXECUTING,
    VERIFYING, RECOVERABLE, COMPLETED, FAILED, CANCELLED
}

data class AgentTurn(
    val id: String = UUID.randomUUID().toString(),
    val conversationId: String,
    val userText: String,
    val status: AgentTurnStatus = AgentTurnStatus.RECEIVED,
    val planId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val failure: String? = null
)

object AgentTurnStateMachine {
    private val transitions = mapOf(
        AgentTurnStatus.RECEIVED to setOf(AgentTurnStatus.CONTEXT_LOADING, AgentTurnStatus.CANCELLED, AgentTurnStatus.FAILED),
        AgentTurnStatus.CONTEXT_LOADING to setOf(AgentTurnStatus.PLANNING, AgentTurnStatus.CANCELLED, AgentTurnStatus.FAILED),
        AgentTurnStatus.PLANNING to setOf(AgentTurnStatus.WAITING_APPROVAL, AgentTurnStatus.EXECUTING, AgentTurnStatus.COMPLETED, AgentTurnStatus.CANCELLED, AgentTurnStatus.FAILED),
        AgentTurnStatus.WAITING_APPROVAL to setOf(AgentTurnStatus.EXECUTING, AgentTurnStatus.RECOVERABLE, AgentTurnStatus.CANCELLED, AgentTurnStatus.FAILED),
        AgentTurnStatus.EXECUTING to setOf(AgentTurnStatus.VERIFYING, AgentTurnStatus.WAITING_APPROVAL, AgentTurnStatus.RECOVERABLE, AgentTurnStatus.COMPLETED, AgentTurnStatus.CANCELLED, AgentTurnStatus.FAILED),
        AgentTurnStatus.VERIFYING to setOf(AgentTurnStatus.EXECUTING, AgentTurnStatus.COMPLETED, AgentTurnStatus.RECOVERABLE, AgentTurnStatus.FAILED),
        AgentTurnStatus.RECOVERABLE to setOf(AgentTurnStatus.EXECUTING, AgentTurnStatus.WAITING_APPROVAL, AgentTurnStatus.CANCELLED, AgentTurnStatus.FAILED),
        AgentTurnStatus.COMPLETED to emptySet(),
        AgentTurnStatus.FAILED to emptySet(),
        AgentTurnStatus.CANCELLED to emptySet()
    )

    fun move(turn: AgentTurn, next: AgentTurnStatus, failure: String? = null): AgentTurn {
        if (next == turn.status) return turn.copy(updatedAt = System.currentTimeMillis(), failure = failure)
        require(next in (transitions[turn.status] ?: emptySet())) {
            "非法 Agent 状态迁移：${turn.status} -> $next"
        }
        return turn.copy(status = next, updatedAt = System.currentTimeMillis(), failure = failure)
    }

    fun canMove(from: AgentTurnStatus, to: AgentTurnStatus): Boolean = to in (transitions[from] ?: emptySet())
}

/** Only explicitly enabled context is allowed to cross the model boundary. */
data class AgentContextPolicy(
    val allowMemory: Boolean = true,
    val allowKnowledge: Boolean = true,
    val maxMemories: Int = 5,
    val maxKnowledgeHits: Int = 5
)

data class AgentConversationContext(
    val conversationId: String,
    val policy: AgentContextPolicy = AgentContextPolicy(),
    val modelContext: String = ""
)

data class AgentMemoryCandidate(val draft: AgentMemoryDraft, val reason: String)
data class AgentMemoryConflict(val existing: AgentMemory, val candidate: AgentMemoryDraft)

/** Memory writes are deliberately split into propose/confirm/update/delete operations. */
interface AgentMemoryPort {
    fun retrieve(query: String, limit: Int): List<AgentMemory>
    fun propose(userText: String): List<AgentMemoryCandidate>
    fun conflicts(candidate: AgentMemoryDraft): List<AgentMemoryConflict>
    fun confirm(candidate: AgentMemoryDraft): AgentMemory
    fun update(id: String, replacement: AgentMemoryDraft): AgentMemory
    fun resolveConflict(candidate: AgentMemoryDraft, existingId: String, replaceExisting: Boolean): AgentMemory
    fun delete(id: String): Boolean
}

data class AgentKnowledgeCitation(
    val documentId: String,
    val title: String,
    val source: String,
    val sourceType: String,
    val excerpt: String,
    val relevance: Float
)

interface AgentKnowledgePort {
    fun retrieve(query: String, limit: Int): List<AgentKnowledgeCitation>
}

data class AgentSkill(
    val id: String,
    val name: String,
    val description: String,
    val triggers: Set<String>,
    val requiredTools: Set<String> = emptySet(),
    val instructions: String = "",
    val priority: Int = 0,
    val enabled: Boolean = true
)

data class AgentSkillMatch(val skill: AgentSkill, val score: Float)
interface AgentSkillPort {
    fun match(userText: String, availableTools: Set<String>, limit: Int = 5): List<AgentSkillMatch>
}

data class AgentPlanningInput(
    val turn: AgentTurn,
    val conversation: AgentConversationContext,
    val memories: List<AgentMemory>,
    val knowledge: List<AgentKnowledgeCitation>,
    val skills: List<AgentSkillMatch>,
    val availableTools: List<AgentToolSpec>
)

sealed interface AgentPlanningResult {
    data class DirectAnswer(val text: String) : AgentPlanningResult
    data class Plan(val value: AgentTaskPlan) : AgentPlanningResult
}

interface AgentPlannerPort {
    suspend fun plan(input: AgentPlanningInput): AgentPlanningResult
}

interface AgentTurnStore {
    fun save(turn: AgentTurn)
    fun load(id: String): AgentTurn?
    fun recoverable(): List<AgentTurn>
}

/** Encrypted journal for turn metadata; user text is not copied into plaintext preferences. */
class EncryptedAgentTurnStore(context: Context) : AgentTurnStore {
    private val prefs = context.applicationContext.getSharedPreferences("hypercat_agent_turns_v1", Context.MODE_PRIVATE)

    override fun save(turn: AgentTurn) {
        val json = JSONObject()
            .put("id", turn.id)
            .put("conversationId", turn.conversationId)
            .put("userText", turn.userText)
            .put("status", turn.status.name)
            .put("planId", turn.planId ?: JSONObject.NULL)
            .put("createdAt", turn.createdAt)
            .put("updatedAt", turn.updatedAt)
            .put("failure", turn.failure ?: JSONObject.NULL)
        val encrypted = AgentLocalVault.encrypt(json.toString())
        prefs.edit().putString(turn.id, android.util.Base64.encodeToString(encrypted, android.util.Base64.NO_WRAP)).apply()
    }

    override fun load(id: String): AgentTurn? = runCatching {
        val raw = prefs.getString(id, null) ?: return null
        val json = JSONObject(AgentLocalVault.decrypt(android.util.Base64.decode(raw, android.util.Base64.NO_WRAP)))
        AgentTurn(
            id = json.getString("id"),
            conversationId = json.getString("conversationId"),
            userText = json.getString("userText"),
            status = AgentTurnStatus.valueOf(json.getString("status")),
            planId = json.optString("planId").takeIf { it.isNotBlank() && it != "null" },
            createdAt = json.getLong("createdAt"),
            updatedAt = json.getLong("updatedAt"),
            failure = json.optString("failure").takeIf { it.isNotBlank() && it != "null" }
        )
    }.getOrNull()

    override fun recoverable(): List<AgentTurn> = prefs.all.keys.mapNotNull(::load)
        .filter {
            it.status in setOf(AgentTurnStatus.WAITING_APPROVAL, AgentTurnStatus.RECOVERABLE, AgentTurnStatus.EXECUTING) ||
                (it.status == AgentTurnStatus.PLANNING && it.planId != null)
        }
        .sortedBy { it.updatedAt }

    fun cancelPlan(planId: String): Boolean {
        val turn = prefs.all.keys.mapNotNull(::load).firstOrNull { it.planId == planId } ?: return false
        if (turn.status in setOf(AgentTurnStatus.COMPLETED, AgentTurnStatus.FAILED, AgentTurnStatus.CANCELLED)) return false
        save(AgentTurnStateMachine.move(turn, AgentTurnStatus.CANCELLED))
        return true
    }
}

sealed interface AgentTurnResult {
    data class Answer(
        val turn: AgentTurn,
        val text: String,
        val citations: List<AgentKnowledgeCitation>,
        val memoryCandidates: List<AgentMemoryCandidate> = emptyList()
    ) : AgentTurnResult
    data class AwaitingApproval(
        val turn: AgentTurn, val plan: AgentTaskPlan, val approval: AgentToolApproval,
        val memoryCandidates: List<AgentMemoryCandidate> = emptyList()
    ) : AgentTurnResult
    data class Paused(
        val turn: AgentTurn, val plan: AgentTaskPlan?, val reason: String,
        val memoryCandidates: List<AgentMemoryCandidate> = emptyList()
    ) : AgentTurnResult
    data class Failed(val turn: AgentTurn, val reason: String) : AgentTurnResult
}

/**
 * Single entry point for Agent turns. Adapters keep existing encrypted memory/knowledge,
 * approval gate and plan runner as the authoritative implementations.
 */
class AgentOrchestrator(
    private val contextProvider: (String) -> AgentConversationContext,
    private val memories: AgentMemoryPort,
    private val knowledge: AgentKnowledgePort,
    private val skills: AgentSkillPort,
    private val planner: AgentPlannerPort,
    private val toolEngine: AgentToolEngine,
    private val planRunner: AgentPlanRunner,
    private val planStore: AgentPlanStore,
    private val turnStore: AgentTurnStore
) {
    suspend fun submit(conversationId: String, userText: String): AgentTurnResult {
        require(conversationId.isNotBlank())
        require(userText.isNotBlank() && userText.length <= 20_000)
        var turn = AgentTurn(conversationId = conversationId, userText = userText)
        turnStore.save(turn)
        return try {
            turn = transition(turn, AgentTurnStatus.CONTEXT_LOADING)
            val conversation = contextProvider(conversationId)
            val memoryContext = if (conversation.policy.allowMemory)
                memories.retrieve(userText, conversation.policy.maxMemories.coerceIn(0, 12)) else emptyList()
            val knowledgeContext = if (conversation.policy.allowKnowledge)
                knowledge.retrieve(userText, conversation.policy.maxKnowledgeHits.coerceIn(0, 12)) else emptyList()
            val memoryCandidates = if (conversation.policy.allowMemory) memories.propose(userText) else emptyList()
            val toolSpecs = toolEngine.availableTools()
            val skillMatches = skills.match(userText, toolSpecs.map { it.id }.toSet())
            turn = transition(turn, AgentTurnStatus.PLANNING)
            when (val decision = planner.plan(
                AgentPlanningInput(turn, conversation, memoryContext, knowledgeContext, skillMatches, toolSpecs)
            )) {
                is AgentPlanningResult.DirectAnswer -> {
                    turn = transition(turn, AgentTurnStatus.COMPLETED)
                    turnStore.save(turn)
                    AgentTurnResult.Answer(turn, decision.text, knowledgeContext, memoryCandidates)
                }
                is AgentPlanningResult.Plan -> {
                    require(decision.value.steps.all { step -> toolEngine.inspect(step.toolId) != null }) {
                        "计划包含未注册工具，已拒绝执行"
                    }
                    planStore.save(decision.value)
                    turn = turn.copy(planId = decision.value.id, updatedAt = System.currentTimeMillis())
                    turnStore.save(turn)
                    turn = transition(turn, AgentTurnStatus.EXECUTING)
                    when (val execution = planRunner.run(decision.value)) {
                        is AgentStepExecution.Completed -> {
                            turn = transition(turn, AgentTurnStatus.VERIFYING)
                            turn = transition(turn, AgentTurnStatus.COMPLETED)
                            turnStore.save(turn)
                            AgentTurnResult.Answer(turn, execution.plan.steps.mapNotNull { it.result }.joinToString("\n"), knowledgeContext, memoryCandidates)
                        }
                        is AgentStepExecution.WaitingForApproval -> {
                            turn = transition(turn, AgentTurnStatus.WAITING_APPROVAL)
                            turnStore.save(turn)
                            AgentTurnResult.AwaitingApproval(turn, execution.plan, execution.approval, memoryCandidates)
                        }
                        is AgentStepExecution.Paused -> {
                            turn = transition(turn, AgentTurnStatus.RECOVERABLE)
                            turnStore.save(turn)
                            AgentTurnResult.Paused(turn, execution.plan, execution.reason, memoryCandidates)
                        }
                        is AgentStepExecution.Failed -> {
                            turn = AgentTurnStateMachine.move(turn, AgentTurnStatus.FAILED, execution.reason)
                            turnStore.save(turn)
                            AgentTurnResult.Failed(turn, execution.reason)
                        }
                    }
                }
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            val reason = error.message ?: "Agent 调度失败"
            if (turn.status !in setOf(AgentTurnStatus.COMPLETED, AgentTurnStatus.FAILED, AgentTurnStatus.CANCELLED)) {
                turn = runCatching { AgentTurnStateMachine.move(turn, AgentTurnStatus.FAILED, reason) }
                    .getOrElse { turn.copy(status = AgentTurnStatus.FAILED, failure = reason, updatedAt = System.currentTimeMillis()) }
                turnStore.save(turn)
            }
            AgentTurnResult.Failed(turn, reason)
        }
    }

    /** Resume a persisted plan only after its pending approval has been explicitly granted. */
    suspend fun resume(turnId: String): AgentTurnResult {
        var turn = turnStore.load(turnId) ?: return AgentTurnResult.Failed(
            AgentTurn(id = turnId, conversationId = "unknown", userText = "", status = AgentTurnStatus.FAILED),
            "找不到待恢复的 Agent 任务"
        )
        val planId = turn.planId ?: return AgentTurnResult.Failed(turn, "该对话没有可恢复的任务计划")
        val plan = planStore.load(planId) ?: return AgentTurnResult.Failed(turn, "任务计划不存在或已损坏")
        if (turn.status !in setOf(AgentTurnStatus.PLANNING, AgentTurnStatus.WAITING_APPROVAL, AgentTurnStatus.RECOVERABLE, AgentTurnStatus.EXECUTING)) {
            return AgentTurnResult.Failed(turn, "当前任务状态不允许恢复：${turn.status}")
        }
        return try {
            turn = AgentTurnStateMachine.move(turn, AgentTurnStatus.EXECUTING)
            turnStore.save(turn)
            when (val execution = planRunner.run(plan)) {
                is AgentStepExecution.Completed -> {
                    turn = AgentTurnStateMachine.move(turn, AgentTurnStatus.VERIFYING)
                    turn = AgentTurnStateMachine.move(turn, AgentTurnStatus.COMPLETED)
                    turnStore.save(turn)
                    val conversation = contextProvider(turn.conversationId)
                    val citations = if (conversation.policy.allowKnowledge)
                        knowledge.retrieve(turn.userText, conversation.policy.maxKnowledgeHits.coerceIn(0, 12)) else emptyList()
                    AgentTurnResult.Answer(
                        turn,
                        execution.plan.steps.mapNotNull { it.result }.joinToString("\n"),
                        citations,
                        memories.propose(turn.userText)
                    )
                }
                is AgentStepExecution.WaitingForApproval -> {
                    turn = AgentTurnStateMachine.move(turn, AgentTurnStatus.WAITING_APPROVAL)
                    turnStore.save(turn)
                    AgentTurnResult.AwaitingApproval(turn, execution.plan, execution.approval)
                }
                is AgentStepExecution.Paused -> {
                    turn = AgentTurnStateMachine.move(turn, AgentTurnStatus.RECOVERABLE, execution.reason)
                    turnStore.save(turn)
                    AgentTurnResult.Paused(turn, execution.plan, execution.reason)
                }
                is AgentStepExecution.Failed -> {
                    turn = AgentTurnStateMachine.move(turn, AgentTurnStatus.FAILED, execution.reason)
                    turnStore.save(turn)
                    AgentTurnResult.Failed(turn, execution.reason)
                }
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            val reason = error.message ?: "恢复任务失败"
            turn = turn.copy(status = AgentTurnStatus.RECOVERABLE, failure = reason, updatedAt = System.currentTimeMillis())
            turnStore.save(turn)
            AgentTurnResult.Paused(turn, plan, reason)
        }
    }

    /** Mark a pending turn terminal so it cannot be resumed after the user rejects/cancels it. */
    fun cancel(turnId: String): AgentTurn? {
        val current = turnStore.load(turnId) ?: return null
        if (current.status in setOf(AgentTurnStatus.COMPLETED, AgentTurnStatus.FAILED, AgentTurnStatus.CANCELLED)) return current
        return AgentTurnStateMachine.move(current, AgentTurnStatus.CANCELLED).also(turnStore::save)
    }

    fun pendingTurns(): List<AgentTurn> = turnStore.recoverable()

    private fun transition(turn: AgentTurn, next: AgentTurnStatus): AgentTurn =
        AgentTurnStateMachine.move(turn, next).also(turnStore::save)
}

/** Adapter for the existing local knowledge engine; citations remain attached to every hit. */
class LocalAgentKnowledgeAdapter(private val engine: AgentKnowledgeEngine) : AgentKnowledgePort {
    override fun retrieve(query: String, limit: Int): List<AgentKnowledgeCitation> =
        engine.search(query, limit).map {
            AgentKnowledgeCitation(
                it.documentId, it.title, it.source, it.sourceType.key, it.excerpt, it.relevance
            )
        }
}

/** Simple deterministic Skill matcher; Skills are suggestions, never permission grants. */
class RuleBasedAgentSkillRegistry(initial: List<AgentSkill> = emptyList()) : AgentSkillPort {
    private val entries = linkedMapOf<String, AgentSkill>()

    init { initial.forEach(::register) }

    fun register(skill: AgentSkill) {
        require(skill.id.matches(Regex("[a-z][a-z0-9_-]{1,63}")))
        entries[skill.id] = skill
    }

    override fun match(userText: String, availableTools: Set<String>, limit: Int): List<AgentSkillMatch> {
        val normalized = userText.lowercase()
        return entries.values.asSequence().filter { it.enabled }
            .filter { skill -> skill.requiredTools.all { it in availableTools } }
            .mapNotNull { skill ->
                val hits = skill.triggers.count { trigger ->
                    trigger.isNotBlank() && normalized.contains(trigger.lowercase())
                }
                if (hits == 0) null else AgentSkillMatch(skill, (hits.toFloat() / skill.triggers.size.coerceAtLeast(1)).coerceIn(0f, 1f))
            }
            .sortedWith(compareByDescending<AgentSkillMatch> { it.score }.thenByDescending { it.skill.priority })
            .take(limit.coerceIn(1, 10)).toList()
    }
}


/** Adapter exposing explicit confirmation, conflict review, edit and deletion for local memories. */
class LocalAgentMemoryAdapter(private val engine: AgentMemoryEngine) : AgentMemoryPort {
    override fun retrieve(query: String, limit: Int): List<AgentMemory> = engine.recall(query, limit)

    override fun propose(userText: String): List<AgentMemoryCandidate> =
        AgentMemorySuggestionEngine.suggest(userText).map {
            AgentMemoryCandidate(it, "从用户明确表达中提取；保存前必须由用户确认")
        }

    override fun conflicts(candidate: AgentMemoryDraft): List<AgentMemoryConflict> {
        val candidateTokens = tokens(candidate.content)
        if (candidateTokens.isEmpty()) return emptyList()
        return engine.recent(300).asSequence()
            .filter { it.type == candidate.type }
            .mapNotNull { existing ->
                val existingTokens = tokens(existing.content)
                val union = candidateTokens union existingTokens
                val overlap = if (union.isEmpty()) 0f else
                    (candidateTokens intersect existingTokens).size.toFloat() / union.size
                if (overlap >= 0.45f && existing.content.trim() != candidate.content.trim())
                    AgentMemoryConflict(existing, candidate) else null
            }.toList()
    }

    override fun confirm(candidate: AgentMemoryDraft): AgentMemory {
        val conflicts = conflicts(candidate)
        require(conflicts.isEmpty()) {
            "发现可能冲突的长期记忆，请先选择修改原记忆或明确保留两条：${conflicts.joinToString { it.existing.id }}"
        }
        return engine.remember(candidate.copy(source = candidate.source.ifBlank { "user_confirmed" }))
    }

    override fun update(id: String, replacement: AgentMemoryDraft): AgentMemory =
        engine.update(id, replacement.copy(source = replacement.source.ifBlank { "user_edited" }))

    override fun resolveConflict(
        candidate: AgentMemoryDraft,
        existingId: String,
        replaceExisting: Boolean
    ): AgentMemory {
        return if (replaceExisting) {
            engine.update(existingId, candidate.copy(source = "user_resolved_conflict"))
        } else {
            // Explicitly retaining both is a user decision; do not run the heuristic gate again.
            engine.remember(candidate.copy(source = "user_confirmed_both"))
        }
    }

    override fun delete(id: String): Boolean = engine.forget(id)

    private fun tokens(value: String): Set<String> {
        val normalized = value.lowercase().replace(Regex("\\s+"), "")
        val result = linkedSetOf<String>()
        Regex("[a-z0-9_]{2,}").findAll(normalized).forEach { result += it.value }
        Regex("[\\u4e00-\\u9fff]+").findAll(normalized).forEach { match ->
            val text = match.value
            if (text.length <= 8) result += text
            for (index in 0 until text.length - 1) result += text.substring(index, index + 2)
        }
        return result
    }
}
