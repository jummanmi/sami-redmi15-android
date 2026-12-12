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

        val uiTransitionTools = setOf("open_app", "open_url", "ui_tap", "ui_scroll", "ui_swipe", "go_home", "ui_back", "open_notifications")
        val directResultTools = setOf("read_notifications", "clear_notifications", "read_screen", "set_alarm", "set_timer")

        try {
            plan.steps.forEachIndexed { idx, step ->
                if (EmergencyStopController.halted.value) {
                    agentRunDao.update(
                        AgentRunEntity(runId, objective, completedLogs.joinToString("; "), "CANCELLED")
                    )
                    return "জরুরি বিরতি চালু হয়েছে। চলমান কাজ বন্ধ করা হয়েছে।"
                }

                if (step.requiresApproval || actionRegistry.requiresExplicitApproval(step.tool)) {
                    val isDraftTool = step.tool == "prepare_message" || step.tool == "prepare_social_post"
                    val extractedDraft = listOf("message", "content", "text", "query")
                        .firstNotNullOfOrNull { step.params[it]?.trim()?.takeIf { v -> v.isNotBlank() } }
                        .orEmpty()
                    val platform = step.params["platform"]?.trim().orEmpty().ifBlank {
                        if (step.tool == "prepare_social_post") "Facebook" else "WhatsApp"
                    }
                    val recipient = step.params["recipient"]?.trim().orEmpty()
                    val readableSummary = buildString {
                        append(step.description.ifBlank { "অ্যাকশন অনুমোদন" })
                        append("\n• মাধ্যম: $platform")
                        if (recipient.isNotBlank()) append("\n• প্রাপক: $recipient")
                    }

                    onApprovalNeeded(
                        PendingApprovalRequest(
                            step = step,
                            summaryBengali = readableSummary,
                            initialDraft = extractedDraft,
                            hasEditableDraft = isDraftTool,
                            onConfirm = { editedDraft ->
                                val patchedStep = if (isDraftTool && editedDraft.isNotBlank()) {
                                    val updatedParams = step.params.toMutableMap().apply {
                                        if (step.tool == "prepare_message") {
                                            put("message", editedDraft.trim())
                                        } else {
                                            put("content", editedDraft.trim())
                                        }
                                        if (get("platform").isNullOrBlank()) {
                                            put("platform", platform.lowercase())
                                        }
                                    }
                                    step.copy(params = updatedParams)
                                } else {
                                    step
                                }
                                executeWithRetry(patchedStep)
                            },
                            onReject = { }
                        )
                    )
                    agentRunDao.update(
                        AgentRunEntity(runId, objective, "অনুমোদনের অপেক্ষায়: ${step.tool}", "NEEDS_APPROVAL")
                    )
                    return "${plan.replyBengali} (প্রেরণ বা প্রকাশের আগে আপনার অনুমোদন প্রয়োজন)"
                }

                when (val actionResult = executeWithRetry(step)) {
                    is ActionResult.Verified -> completedLogs.add(actionResult.messageBengali)
                    is ActionResult.Failed -> failedLogs.add("✕ ${actionResult.reasonBengali}")
                }

                if (idx < plan.steps.lastIndex && step.tool in uiTransitionTools) {
                    delay(850L)
                }
            }

            val finalStatus = if (failedLogs.isEmpty()) "COMPLETED" else "FAILED"
            val summary = (completedLogs.map { "✓ $it" } + failedLogs).joinToString(" | ")
            agentRunDao.update(AgentRunEntity(runId, objective, summary, finalStatus))

            if (failedLogs.isEmpty() && plan.steps.size == 1 && plan.steps[0].tool in directResultTools && completedLogs.isNotEmpty()) {
                return completedLogs.first()
            }

            return buildString {
                append(plan.replyBengali)
                if (completedLogs.isNotEmpty()) append("\nসম্পন্ন: ${completedLogs.joinToString(", ") { "✓ $it" }}")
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
