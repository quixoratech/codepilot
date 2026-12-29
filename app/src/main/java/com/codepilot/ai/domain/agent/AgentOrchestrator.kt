package com.codepilot.ai.domain.agent

import com.codepilot.ai.domain.provider.AiChunk
import com.codepilot.ai.domain.provider.AIProvider
import com.codepilot.ai.domain.provider.ProviderException
import com.codepilot.ai.domain.provider.UnifiedMessage
import com.codepilot.ai.domain.provider.UnifiedRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Bounded autonomous coding loop:
 * understand → inspect → plan → execute tools → review (diffs emitted for
 * every mutation) → validate → report.
 *
 * Hard guarantees:
 *  - at most [OrchestratorConfig.maxToolRounds] tool-requesting turns;
 *  - every provider turn has a wall-clock timeout;
 *  - a transient provider failure is retried once, only if the user has not
 *    yet seen any output from that turn (so retries never duplicate text/tools);
 *  - destructive (and optionally write) tools pause for [approvalHandler];
 *  - cancellation is cooperative and immediate between steps.
 */
class AgentOrchestrator(
    private val config: OrchestratorConfig = OrchestratorConfig(),
    private val approvalHandler: suspend (ApprovalRequest) -> Boolean
) {

    fun runTask(
        task: String,
        history: List<UnifiedMessage>,
        provider: AIProvider,
        registry: ToolRegistry
    ): Flow<AgentEvent> = flow {
        var steps = AgentPlan.initial()
        val changedFiles = linkedSetOf<String>()
        var validated = false
        var toolRounds = 0

        emit(AgentEvent.StatusChanged(AgentRunStatus.RUNNING))
        steps = AgentPlan.activate(steps, "understand")
        emit(AgentEvent.PlanUpdated(steps))

        val messages = history.toMutableList()
        if (messages.isEmpty() || messages.last().content != task) {
            messages.add(UnifiedMessage(UnifiedRole.USER, content = task))
        }
        val toolSpecs = registry.specs()

        try {
            steps = AgentPlan.activate(steps, "inspect")
            emit(AgentEvent.PlanUpdated(steps))

            while (true) {
                currentCoroutineContext().ensureActive()
                if (toolRounds > config.maxToolRounds) {
                    steps = AgentPlan.skipFrom(steps, "report")
                    emit(AgentEvent.PlanUpdated(steps))
                    emit(AgentEvent.StatusChanged(AgentRunStatus.FAILED))
                    emit(
                        AgentEvent.Failed(
                            "Stopped: reached the maximum of ${config.maxToolRounds} tool rounds. " +
                                "No further tools were executed. Ask me to continue if you want another bounded run."
                        )
                    )
                    return@flow
                }

                val requestMessages = pruneContext(messages)
                val textBuffer = StringBuilder()
                val thinkingBuffer = StringBuilder()
                val toolCalls = mutableListOf<com.codepilot.ai.domain.provider.ToolCallData>()

                // ---- one provider turn (retry once on transient failure before any output) ----
                var attempt = 0
                while (true) {
                    attempt++
                    textBuffer.setLength(0)
                    thinkingBuffer.setLength(0)
                    toolCalls.clear()
                    var emittedToUser = false
                    var finished = false
                    try {
                        withTimeoutOrNull(config.providerTimeoutMs) {
                            provider.streamTurn(
                                com.codepilot.ai.domain.provider.ChatTurnRequest(
                                    systemPrompt = SYSTEM_PROMPT,
                                    messages = requestMessages,
                                    tools = toolSpecs
                                )
                            ).collect { chunk ->
                                when (chunk) {
                                    is AiChunk.Text -> {
                                        emittedToUser = true
                                        textBuffer.append(chunk.text)
                                        emit(AgentEvent.TextDelta(chunk.text))
                                    }
                                    is AiChunk.Thinking -> {
                                        emittedToUser = true
                                        thinkingBuffer.append(chunk.text)
                                        emit(AgentEvent.Thinking(chunk.text))
                                    }
                                    is AiChunk.ToolCall -> {
                                        val data = com.codepilot.ai.domain.provider.ToolCallData(
                                            id = chunk.id ?: "call-${toolCalls.size}",
                                            name = chunk.name,
                                            argumentsJson = chunk.argumentsJson
                                        )
                                        toolCalls.add(data)
                                    }
                                    is AiChunk.Error -> throw ProviderException(chunk.message, retryable = false)
                                    AiChunk.Done -> Unit
                                }
                            }
                            finished = true
                        }
                        if (!finished) {
                            throw ProviderException(
                                "Provider did not respond within ${config.providerTimeoutMs / 1000}s",
                                retryable = false
                            )
                        }
                        break
                    } catch (e: ProviderException) {
                        if (e.retryable && attempt == 1 && !emittedToUser) {
                            emit(AgentEvent.Thinking("Connection failed (${e.message}). Retrying once…"))
                            delay(800)
                            continue
                        }
                        throw e
                    }
                }

                // ---- no tools requested: finish (validating first if files changed) ----
                if (toolCalls.isEmpty()) {
                    if (changedFiles.isNotEmpty() && !validated) {
                        steps = AgentPlan.activate(steps, "validate")
                        emit(AgentEvent.PlanUpdated(steps))
                        val callId = "auto-validate"
                        messages.add(
                            UnifiedMessage(
                                UnifiedRole.ASSISTANT,
                                content = textBuffer.toString(),
                                toolCalls = listOf(
                                    com.codepilot.ai.domain.provider.ToolCallData(callId, "validate_project", "{}")
                                )
                            )
                        )
                        emit(AgentEvent.ToolStarted(callId, "validate_project", "validate_project"))
                        val outcome = registry.execute("validate_project", "{}")
                        validated = true
                        messages.add(
                            UnifiedMessage(
                                UnifiedRole.TOOL,
                                content = truncate(outcome.output, config.maxToolOutputChars),
                                toolCallId = callId,
                                toolName = "validate_project"
                            )
                        )
                        emit(
                            AgentEvent.ToolFinished(
                                callId, "validate_project", outcome.success,
                                outcome.output.lineSequence().firstOrNull().orEmpty().take(200)
                            )
                        )
                        continue
                    }
                    val fallbackSummary = buildString {
                        append("Completed.")
                        if (changedFiles.isNotEmpty()) append(" Changed: ${changedFiles.joinToString(", ")}.")
                        append(if (validated) " Validation ran (see tool log)." else " No validation was needed.")
                    }
                    val finalText = textBuffer.toString().ifBlank { fallbackSummary }
                    steps = AgentPlan.completeAll(steps)
                    emit(AgentEvent.PlanUpdated(steps))
                    emit(AgentEvent.StatusChanged(AgentRunStatus.COMPLETED))
                    emit(AgentEvent.Completed(summary = finalText.lineSequence().firstOrNull().orEmpty().take(240).ifBlank { fallbackSummary }, finalText = finalText))
                    return@flow
                }

                // ---- execute the requested tools (bounded) ----
                toolRounds++
                if (toolRounds > config.maxToolRounds) {
                    continue // loop head emits the bounded-stop failure
                }
                steps = AgentPlan.activate(steps, "execute")
                emit(AgentEvent.PlanUpdated(steps))
                messages.add(
                    UnifiedMessage(
                        UnifiedRole.ASSISTANT,
                        content = textBuffer.toString(),
                        toolCalls = toolCalls.toList()
                    )
                )

                for (call in toolCalls) {
                    currentCoroutineContext().ensureActive()
                    val tool = registry.find(call.name)
                    val argsObject = runCatching {
                        Json.parseToJsonElement(call.argumentsJson.ifBlank { "{}" }) as? JsonObject
                    }.getOrNull() ?: JsonObject(emptyMap())
                    val detail = tool?.let { registry.describe(call.name, argsObject) } ?: call.name
                    emit(AgentEvent.ToolStarted(call.id, call.name, detail))

                    if (tool == null) {
                        val errorText = "Unknown tool '${call.name}'. Use only the advertised tools."
                        messages.add(UnifiedMessage(UnifiedRole.TOOL, content = errorText, toolCallId = call.id, toolName = call.name))
                        emit(AgentEvent.ToolFinished(call.id, call.name, false, errorText))
                        continue
                    }

                    if (registry.requiresApproval(tool, config.requireApprovalForWrites)) {
                        val request = ApprovalRequest(
                            id = "approval-${call.id}",
                            toolName = call.name,
                            detail = detail,
                            argumentsJson = call.argumentsJson,
                            diffPreview = registry.diffPreview(call.name, argsObject)
                        )
                        emit(AgentEvent.ApprovalRequested(request))
                        emit(AgentEvent.StatusChanged(AgentRunStatus.WAITING_APPROVAL))
                        val approved = try {
                            approvalHandler(request)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            false
                        }
                        emit(AgentEvent.StatusChanged(AgentRunStatus.RUNNING))
                        if (!approved) {
                            val rejectedText = "Rejected by the user. Do not retry this exact operation; choose a safer alternative or explain what you need."
                            messages.add(UnifiedMessage(UnifiedRole.TOOL, content = rejectedText, toolCallId = call.id, toolName = call.name))
                            emit(AgentEvent.ToolFinished(call.id, call.name, false, "Rejected by user"))
                            continue
                        }
                    }

                    val outcome = registry.execute(call.name, call.argumentsJson)
                    if (call.name == "validate_project") validated = true
                    if (outcome.changedFiles.isNotEmpty() && outcome.success) {
                        changedFiles.addAll(outcome.changedFiles)
                        steps = AgentPlan.activate(steps, "review")
                        emit(AgentEvent.PlanUpdated(steps))
                        steps = AgentPlan.activate(steps, "execute")
                        emit(AgentEvent.PlanUpdated(steps))
                        val diff = outcome.diffPreview
                        if (diff != null && outcome.patchId != null) {
                            emit(AgentEvent.DiffProduced(outcome.patchId, outcome.changedFiles, diff))
                        }
                    }
                    messages.add(
                        UnifiedMessage(
                            UnifiedRole.TOOL,
                            content = truncate(outcome.output, config.maxToolOutputChars),
                            toolCallId = call.id,
                            toolName = call.name
                        )
                    )
                    emit(
                        AgentEvent.ToolFinished(
                            callId = call.id,
                            name = call.name,
                            success = outcome.success,
                            detail = outcome.output.lineSequence().firstOrNull().orEmpty().take(220),
                            patchId = outcome.patchId,
                            changedFiles = outcome.changedFiles
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            runCatching { emit(AgentEvent.StatusChanged(AgentRunStatus.CANCELLED)) }
            runCatching { emit(AgentEvent.Cancelled) }
            throw e
        } catch (e: ProviderException) {
            steps = AgentPlan.skipFrom(steps, "report")
            emit(AgentEvent.PlanUpdated(steps))
            emit(AgentEvent.StatusChanged(AgentRunStatus.FAILED))
            emit(AgentEvent.Failed("Provider error: ${e.message}"))
        } catch (e: Exception) {
            steps = AgentPlan.skipFrom(steps, "report")
            emit(AgentEvent.PlanUpdated(steps))
            emit(AgentEvent.StatusChanged(AgentRunStatus.FAILED))
            emit(AgentEvent.Failed("Agent run failed: ${e.message ?: e.javaClass.simpleName}"))
        }
    }

    /**
     * Context management: never drop messages (tool-call pairing must survive),
     * but shrink older tool outputs so long runs stay within provider limits
     * and device memory. The latest tool result stays at full cap.
     */
    private fun pruneContext(messages: List<UnifiedMessage>): List<UnifiedMessage> {
        if (messages.size <= 2) return messages
        val lastToolIndex = messages.indexOfLast { it.role == UnifiedRole.TOOL }
        return messages.mapIndexed { index, message ->
            if (message.role == UnifiedRole.TOOL && index != lastToolIndex && message.content.length > 3_000) {
                message.copy(content = message.content.take(3_000) + "\n… (older tool output truncated)")
            } else {
                message
            }
        }
    }

    private fun truncate(text: String, maxChars: Int): String =
        if (text.length <= maxChars) text else text.take(maxChars) + "\n… (tool output truncated)"

    companion object {
        val SYSTEM_PROMPT = """
            You are CodePilot AI, an autonomous coding agent working inside ONE Android project directory.
            You can only act through the provided tools. Rules:
            - Inspect the project (inspect_project / list_files / read_file / search_files) before editing.
            - Make the smallest change that solves the task. Prefer edit_file with an exact unique old_text.
            - create_file only for new files; edit_file to modify existing ones; apply_patch for multi-file changes.
            - After any edit, call validate_project and fix reported issues with further small edits.
            - Deletes and rollbacks need explicit user approval, so propose them only when truly necessary.
            - Never claim a command ran unless a tool result shows it. There is no shell/background access.
            - When the task is finished, reply with a concise summary of what changed. Do not request tools in that final reply.
            - If a tool result is an error, read it carefully, adjust your approach, and do not repeat the identical failing call.
        """.trimIndent()
    }
}
