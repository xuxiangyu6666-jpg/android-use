package dev.pegoku.androiduse.agent

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class StepBudgetTest {
    @Test fun exactGrantOnLastTurnKeepsLoopRunning() = runBlocking {
        val budget = StepBudget(60)
        repeat(60) { assertTrue(budget.advance()) }
        budget.request(7, "verify") { GuardDecision(true, "ok") }
        assertEquals(67, budget.limit)
        repeat(7) { assertTrue(budget.advance()) }
        assertFalse(budget.advance())
    }

    @Test fun rejectEarlyInvalidAndRepeatedDeniedRequests() = runBlocking {
        val budget = StepBudget(60)
        repeat(52) { budget.advance() }
        budget.request(5, "early") { error("early") }
        budget.advance()
        for (n in listOf(0, -1, 61)) budget.request(n, "invalid") { error("invalid") }
        budget.request(4, "continue") { GuardDecision(false, "loop") }
        budget.request(1, "retry") { error("denied") }
        assertFalse(budget.canRequest)
        assertEquals(60, budget.limit)
    }

    @Test fun totalExtensionsAreBoundedAndToolIsConditional() = runBlocking {
        val budget = StepBudget(5)
        repeat(5) { budget.advance() }
        budget.request(2, "finish") { GuardDecision(true, "ok") }
        budget.request(4, "too much") { error("too much") }
        budget.request(3, "verify") { GuardDecision(true, "ok") }
        assertEquals(10, budget.limit)
        assertFalse(budget.canRequest)
        for (enabled in listOf(true, false)) {
            assertEquals(enabled, Tools.definitions(false, enabled).any { it.jsonObject["name"]!!.jsonPrimitive.content == "request_steps" })
        }
    }
}
