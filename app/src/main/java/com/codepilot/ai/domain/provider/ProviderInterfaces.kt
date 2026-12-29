package com.codepilot.ai.domain.provider

import com.codepilot.ai.domain.model.AgentKind
import com.codepilot.ai.domain.model.AgentProfileUi
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Provider-independent orchestration interfaces (Part 7).
 *
 * Every provider declares explicit [ProviderCapabilities]; the UI must never
 * assume streaming, tool calling or remote execution exist. Adapters are
 * implemented in Phase 2 (chat) and Phase 3 (execution/git/plugins) — Phase 1
 * ships the interfaces plus honest "not yet available" implementations.
 */

data class ProviderCapabilities(
    val supportsStreaming: Boolean = false,
    val supportsToolCalling: Boolean = false,
    val supportsSessionResume: Boolean = false,
    val supportsRemoteExecution: Boolean = false,
    val requiresNetwork: Boolean = false,
    val requiresApiKey: Boolean = false,
    /** True only when the provider can run as a 32-bit Android process (no Linux/ARM64 binary). */
    val runsOnArm32Locally: Boolean = false
)

data class ChatRequest(
    val profile: AgentProfileUi,
    val sessionId: String,
    val message: String,
    val projectId: String?
)

sealed interface AiChunk {
    data class Text(val text: String) : AiChunk
    data class ToolCall(val name: String, val argumentsJson: String) : AiChunk
    data object Done : AiChunk
    data class Error(val message: String) : AiChunk
}

interface AIProvider {
    val kind: AgentKind
    val capabilities: ProviderCapabilities
    fun chat(request: ChatRequest): Flow<AiChunk>
}

interface AgentSessionHandle {
    val id: String
    fun send(message: String): Flow<AiChunk>
    suspend fun stop()
}

interface AgentBackend {
    val kind: AgentKind
    val capabilities: ProviderCapabilities
    suspend fun startSession(profile: AgentProfileUi, sessionId: String, projectId: String?): AgentSessionHandle
}

interface AgentTool {
    val name: String
    val description: String
    /** Destructive tools must be approved by the user before execution (Part 8). */
    val requiresApproval: Boolean
    suspend fun execute(argumentsJson: String): String
}

data class ExecutionResult(val exitCode: Int, val output: String)

interface ExecutionProvider {
    val id: String
    val capabilities: ProviderCapabilities
    suspend fun run(command: String, workingDirectory: File, timeoutSeconds: Int): ExecutionResult
}

interface WorkspaceProvider {
    val id: String
    val capabilities: ProviderCapabilities
    suspend fun isReachable(): Boolean
    suspend fun sync(projectRoot: File): Result<String>
}

interface GitProvider {
    val id: String
    val capabilities: ProviderCapabilities
    suspend fun isRepository(projectRoot: File): Boolean
    suspend fun status(projectRoot: File): String
    suspend fun diff(projectRoot: File): String
}

interface PluginProvider {
    val id: String
    val capabilities: ProviderCapabilities
    suspend fun listAvailable(): List<String>
    suspend fun install(pluginId: String): Result<String>
}

/** Honest Phase 1 result used by every not-yet-implemented provider. */
data class ProviderUnavailable(val feature: String, val phase: String) {
    fun message(): String =
        "$feature is not available in Phase 1 yet (planned for $phase). " +
            "The local IDE works fully offline in the meantime; no fake output is shown."
}
