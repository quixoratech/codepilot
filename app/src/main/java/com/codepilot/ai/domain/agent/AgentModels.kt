package com.codepilot.ai.domain.agent

/** When a tool must pause for explicit user approval before executing. */
enum class ApprovalPolicy {
    /** Read-only tools: never prompt. */
    NONE,

    /** Create/edit/rename/patch: prompt only when the user setting requires it. */
    WRITE,

    /** Always prompt (deletes and other destructive operations). */
    ALWAYS
}

enum class AgentRunStatus(val label: String) {
    IDLE("Idle"),
    RUNNING("Running"),
    WAITING_APPROVAL("Waiting for your approval"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
    INTERRUPTED("Interrupted")
}

enum class PlanStepStatus { PENDING, ACTIVE, DONE, SKIPPED }

data class PlanStep(
    val id: String,
    val label: String,
    val status: PlanStepStatus = PlanStepStatus.PENDING
)

/**
 * The visible pipeline for one task. The orchestrator activates these in order;
 * tool execution happens under “execute”, the post-change validation under
 * “validate”. This is a progress aid, not a model-invented plan.
 */
object AgentPlan {
    val STEP_IDS = listOf("understand", "inspect", "plan", "execute", "review", "validate", "report")
    private val LABELS = mapOf(
        "understand" to "Understand task",
        "inspect" to "Inspect project",
        "plan" to "Plan & select tools",
        "execute" to "Execute tools",
        "review" to "Review changes",
        "validate" to "Run validation",
        "report" to "Report"
    )

    fun initial(): List<PlanStep> = STEP_IDS.map { PlanStep(it, LABELS.getValue(it)) }

    /** Mark [activeId] ACTIVE, everything before it DONE, everything after PENDING. */
    fun activate(steps: List<PlanStep>, activeId: String): List<PlanStep> {
        val activeIndex = STEP_IDS.indexOf(activeId)
        if (activeIndex < 0) return steps
        return steps.mapIndexed { index, step ->
            step.copy(
                status = when {
                    index < activeIndex -> PlanStepStatus.DONE
                    index == activeIndex -> PlanStepStatus.ACTIVE
                    else -> PlanStepStatus.PENDING
                }
            )
        }
    }

    fun completeAll(steps: List<PlanStep>): List<PlanStep> =
        steps.map { it.copy(status = PlanStepStatus.DONE) }

    fun skipFrom(steps: List<PlanStep>, fromId: String): List<PlanStep> {
        val fromIndex = STEP_IDS.indexOf(fromId)
        if (fromIndex < 0) return steps
        return steps.mapIndexed { index, step ->
            if (index >= fromIndex) step.copy(status = PlanStepStatus.SKIPPED) else step
        }
    }
}

/** A mutation waiting for the user's decision, with a human-reviewable preview. */
data class ApprovalRequest(
    val id: String,
    val toolName: String,
    val detail: String,
    val argumentsJson: String,
    val diffPreview: String? = null
)

/** Result of one tool execution. [patchId] links mutating outcomes to rollback. */
data class ToolOutcome(
    val success: Boolean,
    val output: String,
    val changedFiles: List<String> = emptyList(),
    val patchId: String? = null,
    val diffPreview: String? = null
)

/** Events emitted by the orchestrator; the UI renders them 1:1 (timeline/status). */
sealed interface AgentEvent {
    data class StatusChanged(val status: AgentRunStatus) : AgentEvent
    data class Thinking(val text: String) : AgentEvent
    data class TextDelta(val text: String) : AgentEvent
    data class PlanUpdated(val steps: List<PlanStep>) : AgentEvent
    data class ToolStarted(val callId: String, val name: String, val detail: String) : AgentEvent
    data class ToolFinished(
        val callId: String,
        val name: String,
        val success: Boolean,
        val detail: String,
        val patchId: String? = null,
        val changedFiles: List<String> = emptyList()
    ) : AgentEvent
    data class ApprovalRequested(val request: ApprovalRequest) : AgentEvent
    data class DiffProduced(val patchId: String, val files: List<String>, val diff: String) : AgentEvent
    data class Completed(val summary: String, val finalText: String) : AgentEvent
    data class Failed(val message: String) : AgentEvent
    data object Cancelled : AgentEvent
}

/**
 * Hard bounds for one autonomous run. The loop can never exceed
 * [maxToolRounds] provider turns that request tools, and every provider call
 * has a wall-clock timeout — infinite execution is structurally impossible.
 */
data class OrchestratorConfig(
    val maxToolRounds: Int = 16,
    val providerTimeoutMs: Long = 120_000L,
    val maxToolOutputChars: Int = 8_000,
    val requireApprovalForWrites: Boolean = true
) {
    init {
        require(maxToolRounds in 1..64) { "maxToolRounds must be 1..64" }
        require(providerTimeoutMs in 5_000..600_000) { "providerTimeoutMs out of range" }
        require(maxToolOutputChars in 500..64_000) { "maxToolOutputChars out of range" }
    }
}
