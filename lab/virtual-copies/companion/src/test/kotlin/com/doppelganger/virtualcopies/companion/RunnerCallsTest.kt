package com.doppelganger.virtualcopies.companion

import com.doppelganger.virtualcopies.runtime.RunnerContract.Slot
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RunnerCallsTest {
    @Test
    fun hungSlotDoesNotBlockOtherSlotsOrQueueMoreCallsForItself() {
        val calls = RunnerCalls(timeoutMs = 300)
        val release = CountDownLatch(1)
        val numberOfCallsToB = AtomicInteger()
        val available = RunnerCheck.Problem(CopyStatus.NEEDS_VERIFICATION)
        try {
            val result = calls.readAll { slot ->
                if (slot == Slot.B) {
                    numberOfCallsToB.incrementAndGet()
                    release.await()
                }
                available
            }
            assertEquals(available, result[Slot.A])
            assertEquals(RunnerCheck.Problem(CopyStatus.UNAVAILABLE), result[Slot.B])
            assertEquals(available, result[Slot.C])
            assertEquals("A works", calls.call(Slot.A) { "A works" })
            assertEquals("C works", calls.call(Slot.C) { "C works" })
            assertThrows(TimeoutException::class.java) {
                calls.call(Slot.B) { numberOfCallsToB.incrementAndGet() }
            }
            assertEquals(1, numberOfCallsToB.get())
        } finally {
            release.countDown()
        }
    }

    @Test
    fun refreshBudgetStopsAndCanBeRestartedExplicitly() {
        val budget = RefreshBudget()
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L), List(4) { budget.nextDelayMs() })
        assertNull(budget.nextDelayMs())
        assertNull(budget.nextDelayMs())
        budget.reset()
        assertEquals(1_000L, budget.nextDelayMs())
    }
}
