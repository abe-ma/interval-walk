package com.masaki.intervalwalk

import org.junit.Assert.assertEquals
import org.junit.Test

class PhaseCalculatorTest {

    private val normal = 3 * 60 * 1000L // 3 minutes
    private val fast = 3 * 60 * 1000L // 3 minutes

    @Test
    fun `starts in normal phase at t=0`() {
        val state = PhaseCalculator.computeState(0, normal, fast)
        assertEquals(WalkPhase.NORMAL, state.phase)
        assertEquals(normal, state.remainingMillisInPhase)
    }

    @Test
    fun `remains normal just before the boundary`() {
        val state = PhaseCalculator.computeState(normal - 1, normal, fast)
        assertEquals(WalkPhase.NORMAL, state.phase)
        assertEquals(1L, state.remainingMillisInPhase)
    }

    @Test
    fun `switches to fast exactly at the normal duration boundary`() {
        val state = PhaseCalculator.computeState(normal, normal, fast)
        assertEquals(WalkPhase.FAST, state.phase)
        assertEquals(fast, state.remainingMillisInPhase)
    }

    @Test
    fun `switches back to normal after a full cycle`() {
        val state = PhaseCalculator.computeState(normal + fast, normal, fast)
        assertEquals(WalkPhase.NORMAL, state.phase)
        assertEquals(normal, state.remainingMillisInPhase)
    }

    @Test
    fun `handles many cycles and asymmetric durations`() {
        val n = 90_000L // 1.5 min
        val f = 45_000L // 45 sec
        val cycle = n + f
        val elapsed = cycle * 5 + n + 10_000L
        val state = PhaseCalculator.computeState(elapsed, n, f)
        assertEquals(WalkPhase.FAST, state.phase)
        assertEquals(f - 10_000L, state.remainingMillisInPhase)
    }

    @Test
    fun `phaseIndex increments exactly on each transition`() {
        val idx0 = PhaseCalculator.phaseIndex(0, normal, fast)
        val idxBeforeBoundary = PhaseCalculator.phaseIndex(normal - 1, normal, fast)
        val idxAtBoundary = PhaseCalculator.phaseIndex(normal, normal, fast)
        val idxNextCycle = PhaseCalculator.phaseIndex(normal + fast, normal, fast)

        assertEquals(idx0, idxBeforeBoundary)
        assertEquals(idx0 + 1, idxAtBoundary)
        assertEquals(idx0 + 2, idxNextCycle)
    }
}
