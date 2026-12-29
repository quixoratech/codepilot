package com.codepilot.ai.domain.provider

import com.codepilot.ai.core.RestrictedShell
import com.codepilot.ai.domain.model.AgentKind
import com.codepilot.ai.domain.model.AgentProfileUi
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Phase 1 agent backend: a real interface implementation that honestly reports
 * "no provider executes code yet". It never invents AI output. Phase 2 replaces
 * [NotYetConnectedAgentBackend] with tested HTTPS adapters behind the same
 * [AgentBackend] interface.
 */
class NotYetConnectedAgentBackend(
    override val kind: AgentKind = AgentKind.OPENAI_COMPATIBLE
) : AgentBackend {

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        supportsStreaming = false,
        supportsToolCalling = false,
        supportsSessionResume = true,
        supportsRemoteExecution = false,
        requiresNetwork = false,
        requiresApiKey = false,
        runsOnArm32Locally = true
    )

    override suspend fun startSession(
        profile: AgentProfileUi,
        sessionId: String,
        projectId: String?
    ): AgentSessionHandle {
        val backendKind = kind
        return object : AgentSessionHandle {
            override val id: String = sessionId

            override fun send(message: String): Flow<AiChunk> = flow {
                coroutineContext.ensureActive()
                val guidance = when {
                    profile.baseUrl.isBlank() || profile.model.isBlank() ->
                        "No endpoint/model is configured for “${profile.displayName}”. " +
                            "Add a base URL and model in Settings → Agent provider. " +
                            "API-key entry and live calls arrive with the Phase 2 adapters; " +
                            "nothing is sent anywhere in Phase 1."
                    else ->
                        "“${profile.displayName}” (${backendKind.label}, ${profile.model}) is saved, " +
                            "but the live adapter is Phase 2 work. Phase 1 intentionally executes " +
                            "no AI requests and produces no fake code — use the local editor, preview and ZIP export."
                }
                emit(AiChunk.ToolCall("provider.check", """{"kind":"${backendKind.name}","configured":${profile.isConfigured}}"""))
                emit(AiChunk.Error(guidance))
                emit(AiChunk.Done)
            }

            override suspend fun stop() {
                // Cancellation is structured: the ViewModel cancels the collecting job,
                // which cancels this flow. No local process exists to kill in Phase 1.
            }
        }
    }
}

/** Local execution = the restricted, whitelisted project interpreter only. */
class RestrictedLocalExecutionProvider : ExecutionProvider {
    override val id: String = "local-restricted"
    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        supportsStreaming = false,
        supportsToolCalling = false,
        supportsSessionResume = false,
        supportsRemoteExecution = false,
        requiresNetwork = false,
        requiresApiKey = false,
        runsOnArm32Locally = true
    )

    override suspend fun run(command: String, workingDirectory: File, timeoutSeconds: Int): ExecutionResult {
        // The interpreter is synchronous, file-size-capped and whitelisted;
        // timeoutSeconds is honoured by Phase 3 remote providers.
        val output = RestrictedShell.execute(workingDirectory, command)
        val failed = output.startsWith("Error:") || output.startsWith("Rejected:") || output.startsWith("Unsupported")
        return ExecutionResult(exitCode = if (failed) 1 else 0, output = output)
    }
}

class UnavailableWorkspaceProvider(
    override val id: String = "remote-workspace"
) : WorkspaceProvider {
    override val capabilities: ProviderCapabilities = ProviderCapabilities(requiresNetwork = true)

    override suspend fun isReachable(): Boolean = false

    override suspend fun sync(projectRoot: File): Result<String> =
        Result.failure(UnsupportedOperationException(ProviderUnavailable("Remote workspace sync", "Phase 3").message()))
}

class UnavailableGitProvider : GitProvider {
    override val id: String = "git"
    override val capabilities: ProviderCapabilities = ProviderCapabilities(runsOnArm32Locally = true)

    override suspend fun isRepository(projectRoot: File): Boolean = File(projectRoot, ".git").exists()

    override suspend fun status(projectRoot: File): String =
        if (isRepository(projectRoot)) {
            ProviderUnavailable("Git status/commit/push/pull", "Phase 3").message() +
                " (A .git folder exists in this project; CodePilot AI does not modify it in Phase 1.)"
        } else {
            ProviderUnavailable("Git", "Phase 3").message() + " (This project has no .git folder.)"
        }

    override suspend fun diff(projectRoot: File): String = status(projectRoot)
}

class UnavailablePluginProvider : PluginProvider {
    override val id: String = "plugins"
    override val capabilities: ProviderCapabilities = ProviderCapabilities(runsOnArm32Locally = true)

    override suspend fun listAvailable(): List<String> = emptyList()

    override suspend fun install(pluginId: String): Result<String> =
        Result.failure(UnsupportedOperationException(ProviderUnavailable("Plugin installation ($pluginId)", "Phase 3").message()))
}
