package com.masaki.intervalwalk

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RunningState(
    val phase: WalkPhase,
    val remainingMillisInPhase: Long,
    val elapsedMillisTotal: Long,
    /** Configured total workout duration, or null if running until manually stopped. */
    val totalDurationMillis: Long?,
)

/**
 * In-process bridge between [IntervalWalkForegroundService] (the source of truth for
 * the timer) and the UI, which only observes it. Service and activity share a process,
 * so a shared StateFlow is simpler than binding to the service.
 */
object IntervalWalkState {
    private val _running = MutableStateFlow<RunningState?>(null)
    val running: StateFlow<RunningState?> = _running.asStateFlow()

    fun update(state: RunningState?) {
        _running.value = state
    }
}
