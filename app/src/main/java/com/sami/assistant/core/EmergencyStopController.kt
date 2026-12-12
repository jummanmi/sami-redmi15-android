package com.sami.assistant.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList

object EmergencyStopController {
    private val _halted = MutableStateFlow(false)
    val halted: StateFlow<Boolean> = _halted.asStateFlow()

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun registerListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun unregisterListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun triggerEmergencyStop() {
        _halted.value = true
        listeners.forEach { runCatching { it() } }
    }

    fun reset() {
        _halted.value = false
    }
}
