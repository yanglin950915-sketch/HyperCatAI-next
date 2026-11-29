package com.hypercat.ai.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTurnStateMachineTest {
    private fun turn(status: AgentTurnStatus = AgentTurnStatus.RECEIVED) = AgentTurn(
        conversationId = "test-conversation",
        userText = "测试任务",
        status = status
    )

    @Test
    fun acceptsNormalTurnLifecycle() {
        var current = turn()
        current = AgentTurnStateMachine.move(current, AgentTurnStatus.CONTEXT_LOADING)
        current = AgentTurnStateMachine.move(current, AgentTurnStatus.PLANNING)
        current = AgentTurnStateMachine.move(current, AgentTurnStatus.EXECUTING)
        current = AgentTurnStateMachine.move(current, AgentTurnStatus.VERIFYING)
        current = AgentTurnStateMachine.move(current, AgentTurnStatus.COMPLETED)
        assertEquals(AgentTurnStatus.COMPLETED, current.status)
    }

    @Test
    fun approvalCanResumeExecution() {
        val waiting = turn(AgentTurnStatus.WAITING_APPROVAL)
        val running = AgentTurnStateMachine.move(waiting, AgentTurnStatus.EXECUTING)
        assertEquals(AgentTurnStatus.EXECUTING, running.status)
    }

    @Test
    fun rejectsIllegalTransitionFromTerminalState() {
        assertFalse(AgentTurnStateMachine.canMove(AgentTurnStatus.COMPLETED, AgentTurnStatus.EXECUTING))
    }

    @Test(expected = IllegalArgumentException::class)
    fun throwsForIllegalTransition() {
        AgentTurnStateMachine.move(turn(AgentTurnStatus.COMPLETED), AgentTurnStatus.EXECUTING)
    }

    @Test
    fun repeatedStateUpdateIsIdempotent() {
        val current = turn(AgentTurnStatus.EXECUTING)
        val updated = AgentTurnStateMachine.move(current, AgentTurnStatus.EXECUTING)
        assertEquals(current.id, updated.id)
        assertEquals(current.status, updated.status)
        assertTrue(updated.updatedAt >= current.updatedAt)
    }
}
