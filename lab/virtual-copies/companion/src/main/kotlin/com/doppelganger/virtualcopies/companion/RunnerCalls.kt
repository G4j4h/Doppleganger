package com.doppelganger.virtualcopies.companion

import com.doppelganger.virtualcopies.runtime.RunnerContract.Slot
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** A timed-out Binder call still owns its slot until the underlying call returns. */
internal class RunnerCalls(private val timeoutMs: Long = 1_500) {
    private val executor = Executors.newFixedThreadPool(Slot.entries.size) { task ->
        Thread(task, "VirtualCopiesRunnerCall").apply { isDaemon = true }
    }
    private val inFlight = mutableMapOf<Slot, Future<*>>()

    @Synchronized
    private fun <T> start(slot: Slot, work: () -> T): Future<T>? {
        if (inFlight[slot]?.isDone == false) return null
        return executor.submit<T> { work() }.also { inFlight[slot] = it }
    }

    fun <T> call(slot: Slot, work: () -> T): T =
        await(start(slot, work) ?: throw TimeoutException("Runner ${slot.name} is busy"), deadline())

    fun readAll(read: (Slot) -> RunnerCheck): Map<Slot, RunnerCheck> {
        val deadline = deadline()
        val reads = Slot.entries.associateWith { slot -> start(slot) { read(slot) } }
        return reads.mapValues { (_, future) ->
            try {
                if (future == null) unavailable else await(future, deadline)
            } catch (_: TimeoutException) {
                unavailable
            }
        }
    }

    private fun deadline() = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)

    private fun <T> await(future: Future<T>, deadline: Long): T = try {
        future.get((deadline - System.nanoTime()).coerceAtLeast(0), TimeUnit.NANOSECONDS)
    } catch (exception: ExecutionException) {
        throw exception.cause ?: exception
    }

    private companion object {
        val unavailable = RunnerCheck.Problem(CopyStatus.UNAVAILABLE)
    }
}

internal class RefreshBudget {
    private var used = 0
    fun nextDelayMs(): Long? = DELAYS.getOrNull(used)?.also { used++ }
    fun reset() { used = 0 }

    private companion object {
        val DELAYS = longArrayOf(1_000, 2_000, 4_000, 8_000)
    }
}
