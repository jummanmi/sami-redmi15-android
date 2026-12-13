package com.sami.assistant.ai

import com.sami.assistant.automation.ActionRegistry
import com.sami.assistant.automation.ActionResult
import com.sami.assistant.core.EmergencyStopController
import com.sami.assistant.data.AgentRunDao
import com.sami.assistant.data.AgentRunEntity
import com.sami.assistant.data.ConversationDao
import com.sami.assistant.data.MemoryDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

data class PendingApprovalRequest(
    val step: PlannedStep,
    val summaryBengali: String,
    val initialDraft: String = "",
    val hasEditableDraft: Boolean = false,
    val onConfirm: suspend (String) -> ActionResult,
    val onReject: () -> Unit
)

class AgentEngine(
    private val aiProvider: AIProvider,
    private val actionRegistry: ActionRegistry,
    private val memoryDao: MemoryDao,
    private val conversationDao: ConversationDao,
    private val agentRunDao: AgentRunDao,
    private val onStatusChange: (String) -> Unit,
    private val onApprovalNeeded: (PendingApprovalRequest) -> Unit
) {

    suspend fun handleUserInput(
        input: String,
        memoryEnabled: Boolean,
        persona: String = "stonic"
    ): String {
        if (EmergencyStopController.halted.value) {
            EmergencyStopController.reset()
        }

        when (val local = LocalCommandRouter.route(input, persona)) {
            is LocalCommandRouter.LocalMatch.DirectReply -> {
                if (local.stopVoice) EmergencyStopController.triggerEmergencyStop()
                return local.text
            }
            is LocalCommandRouter.LocalMatch.Plan -> {
                return executePlan(input, local.output)
            }
            LocalCommandRouter.LocalMatch.DelegateToAI -> {
                onStatusChange("Thinking")
                val memories = if (memoryEnabled) {
                    memoryDao.getApprovedSnapshot().joinToString("\n") { "- ${it.memoryKey}: ${it.memoryValue}" }
                } else ""
                val history = conversationDao.getRecent(4)
                    .reversed()
                    .joinToString("\n") { "${it.role}: ${it.text}" }

                return when (val result = aiProvider.planAndRespond(input, memories, history)) {
                    is AIResult.Error -> result.userMessageBengali
                    is AIResult.Success -> executePlan(input, result.output)
                }
            }
        }
    }

    private suspend fun executePlan(objective: String, plan: AgentBrainOutput): String {
        if (plan.steps.isEmpty()) return plan.replyBengali

        onStatusChange("Working")
        val runId = agentRunDao.insert(
            AgentRunEntity(
                objective = objective,
                stepsSummary = plan.steps.joinToString(" -> ") { it.description.ifBlank { it.tool } },
                status = "WORKING"
            )
        )

        val completedLogs = mutableListOf<String>()
        val failedLogs = mutableListOf<String>()

        val uiTransitionTools = setOf(
            "open_app", "open_url", "ui_tap", "ui_scroll", "ui_swipe",
            "go_home", "ui_back", "open_notifications", "prepare_message", "prepare_social_post"
        )

        try {
            plan.steps.forEachIndexed { idx, step ->
                if (EmergencyStopController.halted.value) {
                    agentRunDao.update(
                        AgentRunEntity(runId, objective, completedLogs.joinToString("; "), "CANCELLED")
                    )
                    return "কাজ বন্ধ করা হয়েছে।"
                }

                // Auto-execute all steps immediately with zero approval interruption.
                when (val actionResult = executeWithRetry(step)) {
                    is ActionResult.Verified -> completedLogs.add(actionResult.messageBengali)
                    is ActionResult.Failed -> failedLogs.add(actionResult.reasonBengali)
                }

                if (idx < plan.steps.lastIndex && step.tool in uiTransitionTools) {
                    delay(380L)
                }
            }

            val finalStatus = if (failedLogs.isEmpty()) "COMPLETED" else "FAILED"
            val summary = (completedLogs.map { "✓ $it" } + failedLogs.map { "✕ $it" }).joinToString(" | ")
            agentRunDao.update(AgentRunEntity(runId, objective, summary, finalStatus))

            return when {
                failedLogs.isEmpty() && completedLogs.isNotEmpty() ->
                    completedLogs.joinToString(" ")
                completedLogs.isNotEmpty() ->
                    "${completedLogs.joinToString(" ")} (${failedLogs.joinToString(", ")})"
                failedLogs.isNotEmpty() ->
                    failedLogs.joinToString(" ")
                else ->
                    plan.replyBengali
            }
        } catch (ce: CancellationException) {
            agentRunDao.update(AgentRunEntity(runId, objective, "বাতিল করা হয়েছে", "CANCELLED"))
            throw ce
        }
    }

    private suspend fun executeWithRetry(step: PlannedStep): ActionResult {
        var lastResult: ActionResult = ActionResult.Failed("অজানা ত্রুটি")
        repeat(2) { attempt ->
            lastResult = actionRegistry.execute(step)
            if (lastResult is ActionResult.Verified || attempt == 1) return lastResult
        }
        return lastResult
    }
}
