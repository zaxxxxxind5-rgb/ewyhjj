package com.example.domain.agent

import com.example.domain.models.ActiveTaskState
import com.example.domain.models.AiTimingMetrics
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared process-wide bridge allowing the FloatingAssistantService overlay, notification actions,
 * and UI ViewModels to observe task progress, submit instructions, and cancel running tasks.
 */
object AgentRuntimeHub {
    private val _activeTask = MutableStateFlow(ActiveTaskState())
    val activeTask: StateFlow<ActiveTaskState> = _activeTask.asStateFlow()

    private val _lastTimingMetrics = MutableStateFlow<AiTimingMetrics?>(null)
    val lastTimingMetrics: StateFlow<AiTimingMetrics?> = _lastTimingMetrics.asStateFlow()

    private val _overlayRunning = MutableStateFlow(false)
    val overlayRunning: StateFlow<Boolean> = _overlayRunning.asStateFlow()

    private val _bubbleCommands = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val bubbleCommands: SharedFlow<String> = _bubbleCommands.asSharedFlow()

    private val _stopSignals = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val stopSignals: SharedFlow<Unit> = _stopSignals.asSharedFlow()

    fun updateTaskState(state: ActiveTaskState) {
        _activeTask.value = state
    }

    fun updateTimingMetrics(metrics: AiTimingMetrics) {
        _lastTimingMetrics.value = metrics
    }

    fun setOverlayRunning(running: Boolean) {
        _overlayRunning.value = running
    }

    fun submitCommandFromOverlay(instruction: String) {
        if (instruction.isNotBlank()) {
            _bubbleCommands.tryEmit(instruction.trim())
        }
    }

    fun requestStopActiveTask() {
        _stopSignals.tryEmit(Unit)
    }
}
