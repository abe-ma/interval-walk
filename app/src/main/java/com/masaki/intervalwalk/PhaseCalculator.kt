package com.masaki.intervalwalk

/** A phase of interval walking. Normal comes first each cycle, then fast. */
enum class WalkPhase { NORMAL, FAST }

data class PhaseState(
    val phase: WalkPhase,
    val remainingMillisInPhase: Long,
)

/**
 * Pure functions mapping "time elapsed since the workout started" to the current
 * walk phase. Kept free of Android APIs so it can run in a plain JVM unit test.
 */
object PhaseCalculator {

    fun computeState(
        elapsedMillisTotal: Long,
        normalDurationMillis: Long,
        fastDurationMillis: Long,
    ): PhaseState {
        require(normalDurationMillis > 0) { "normalDurationMillis must be positive" }
        require(fastDurationMillis > 0) { "fastDurationMillis must be positive" }
        require(elapsedMillisTotal >= 0) { "elapsedMillisTotal must not be negative" }

        val cycleMillis = normalDurationMillis + fastDurationMillis
        val posInCycle = elapsedMillisTotal % cycleMillis
        return if (posInCycle < normalDurationMillis) {
            PhaseState(WalkPhase.NORMAL, normalDurationMillis - posInCycle)
        } else {
            PhaseState(WalkPhase.FAST, cycleMillis - posInCycle)
        }
    }

    /**
     * Monotonically increasing index that changes exactly when the phase changes.
     * Callers can compare successive values to detect a transition (and thus know
     * when to fire a cue) without re-deriving it from remaining-time rounding.
     */
    fun phaseIndex(
        elapsedMillisTotal: Long,
        normalDurationMillis: Long,
        fastDurationMillis: Long,
    ): Long {
        val cycleMillis = normalDurationMillis + fastDurationMillis
        val fullCycles = elapsedMillisTotal / cycleMillis
        val posInCycle = elapsedMillisTotal % cycleMillis
        val withinCycleIndex = if (posInCycle < normalDurationMillis) 0L else 1L
        return fullCycles * 2 + withinCycleIndex
    }
}
