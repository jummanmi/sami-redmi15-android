package com.sami.assistant.ai

import com.sami.assistant.automation.ActionRegistry
import com.sami.assistant.automation.ActionResult
import com.sami.assistant.core.EmergencyStopController
import com.sami.assistant.data.AgentRunDao
import com.sami.assistant.data.AgentRunEntity
import com.sami.assistant.data.ConversationDao
import com.sami.assistant.data.MemoryDao
import kotlinx.coroutines.CancellationException

data class PendingApprovalRequest(
    val step: PlannedStep,
    val summaryBengali: String,
    val onConfirm: suspend () -> ActionResult,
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
                val history = conversationDao.getRecent(8)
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

        try {
            for (step in plan.steps) {
                if (EmergencyStopController.halted.value) {
                    agentRunDao.update(
                        AgentRunEntity(runId, objective, completedLogs.joinToString("; "), "CANCELLED")
                    )
                    return "জরুরি বিরতি চালু হয়েছে। চলমান কাজ বন্ধ করা হয়েছে।"
                }

                if (step.requiresApproval || actionRegistry.requiresExplicitApproval(step.tool)) {
                    onApprovalNeeded(
                        PendingApprovalRequest(
                            step = step,
                            summaryBengali = "${step.description.ifBlank { step.tool }}\nতথ্য: ${step.params}",
                            onConfirm = { executeWithRetry(step) },
                            onReject = { }
                        )
                    )
                    agentRunDao.update(
                        AgentRunEntity(runId, objective, "অনুমোদনের অপেক্ষায়: ${step.tool}", "NEEDS_APPROVAL")
                    )
                    return "${plan.replyBengali} (প্রেরণ বা প্রকাশের আগে আপনার অনুমোদন প্রয়োজন)"
                }

                when (val actionResult = executeWithRetry(step)) {
                    is ActionResult.Verified -> completedLogs.add("✓ ${actionResult.messageBengali}")
                    is ActionResult.Failed -> failedLogs.add("✕ ${actionResult.reasonBengali}")
                }
            }

            val finalStatus = if (failedLogs.isEmpty()) "COMPLETED" else "FAILED"
            val summary = (completedLogs + failedLogs).joinToString(" | ")
            agentRunDao.update(AgentRunEntity(runId, objective, summary, finalStatus))

            return buildString {
                append(plan.replyBengali)
                if (completedLogs.isNotEmpty()) append("\nসম্পন্ন: ${completedLogs.joinToString(", ")}")
                if (failedLogs.isNotEmpty()) append("\nব্যর্থ: ${failedLogs.joinToString(", ")}")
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
