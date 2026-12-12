package com.sami.assistant.ai

import kotlinx.serialization.Serializable

@Serializable
data class PlannedStep(
    val tool: String,
    val params: Map<String, String> = emptyMap(),
    val description: String = "",
    val requiresApproval: Boolean = false
)

@Serializable
data class AgentBrainOutput(
    val replyBengali: String,
    val needsClarification: Boolean = false,
    val steps: List<PlannedStep> = emptyList()
)

sealed class AIResult {
    data class Success(val output: AgentBrainOutput) : AIResult()
    data class Error(val code: String, val userMessageBengali: String) : AIResult()
}

interface AIProvider {
    val providerName: String
    suspend fun planAndRespond(
        userText: String,
        memoriesSummary: String,
        recentHistory: String
    ): AIResult
}
