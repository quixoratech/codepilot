package com.codepilot.ai.domain.provider

import com.codepilot.ai.domain.model.AgentKind
import com.codepilot.ai.domain.model.AgentProfileUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * OpenCode server adapter.
 *
 * OpenCode (the CLI/agent) is a Linux/macOS binary product; CodePilot AI never
 * installs or runs it on an ARM32 phone. Instead this adapter talks HTTP to an
 * `opencode serve` process the user runs themselves (PC, emulator host, or a
 * remote box), creating a session and posting messages. OpenCode then runs
 * *its own* agent loop server-side, so this adapter is text-in/text-out:
 * `supportsToolCalling=false` here means CodePilot's local tools are not
 * delegated — anything OpenCode itself executes happens on the server, under
 * the server's own permissions. Requires a real `opencode serve` reachable
 * over HTTPS (or loopback/private LAN by explicit user configuration).
 */
class OpenCodeAdapter(
    private val profile: AgentProfileUi,
    private val apiKey: String,
    private val http: ProviderHttp
) : AIProvider {

    override val kind: AgentKind = profile.kind

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        supportsStreaming = false,
        supportsToolCalling = false,
        supportsSessionResume = true,
        supportsRemoteExecution = true,
        requiresNetwork = true,
        requiresApiKey = false,
        runsOnArm32Locally = false
    )

    private val base: String
        get() = ProviderUrls.requireSecure(
            ProviderUrls.trimmed(profile.baseUrl.ifBlank { DEFAULT_BASE })
        )

    override fun streamTurn(request: ChatTurnRequest): Flow<AiChunk> = flow {
        val sessionId = ensureSession()
        val prompt = buildPrompt(request)
        val body = buildJsonObject {
            if (profile.model.isNotBlank()) {
                // OpenCode accepts {providerID, modelID}; a bare "provider/model" id is split when present.
                val parts = profile.model.split("/", limit = 2)
                if (parts.size == 2) {
                    put("model", buildJsonObject {
                        put("providerID", kotlinx.serialization.json.JsonPrimitive(parts[0]))
                        put("modelID", kotlinx.serialization.json.JsonPrimitive(parts[1]))
                    })
                }
            }
            put("parts", buildJsonArray {
                add(buildJsonObject {
                    put("type", kotlinx.serialization.json.JsonPrimitive("text"))
                    put("text", kotlinx.serialization.json.JsonPrimitive(prompt))
                })
            })
        }
        val httpRequest = Request.Builder()
            .url("$base/session/$sessionId/message")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .applyAuth()
            .build()
        val responseText = http.executeText(httpRequest)
        val message = ProviderJson.parseOrNull(responseText)?.asObjectOrNull()
            ?: throw ProviderException("OpenCode server returned a non-JSON response", retryable = false)
        val parts = message.arrayOrEmpty("parts")
        if (parts.isEmpty()) {
            throw ProviderException("OpenCode server returned no message parts", retryable = false)
        }
        for (partElement in parts) {
            val part = partElement.asObjectOrNull() ?: continue
            when (part.str("type")) {
                "text" -> part.str("text")?.let { if (it.isNotEmpty()) emit(AiChunk.Text(it)) }
                "tool" -> {
                    val toolName = part.str("tool").orEmpty()
                    val output = part.obj("state").str("output").orEmpty()
                    emit(AiChunk.Thinking("OpenCode tool '$toolName' ran on the server${if (output.isNotBlank()) ": ${output.take(300)}" else ""}"))
                }
                "reasoning" -> part.str("text")?.let { if (it.isNotEmpty()) emit(AiChunk.Thinking(it)) }
            }
        }
        emit(AiChunk.Done)
    }.flowOn(Dispatchers.IO)

    override fun chat(request: ChatRequest): Flow<AiChunk> = flow {
        try {
            streamTurn(ChatTurnRequest("", listOf(UnifiedMessage(UnifiedRole.USER, content = request.message))))
                .collect { emit(it) }
        } catch (e: ProviderException) {
            emit(AiChunk.Error(e.message ?: "Provider error"))
        }
    }

    override suspend fun testConnection(): ConnectionResult {
        val healthRequest = Request.Builder().url("$base/global/health").get().applyAuth().build()
        return runCatching {
            http.executeText(healthRequest)
            ConnectionResult(true, "Connected to OpenCode server at $base", 200)
        }.getOrElse { error ->
            val providerError = error as? ProviderException
            ConnectionResult(
                false,
                "OpenCode health check failed (${providerError?.message ?: error.message}). " +
                    "Is `opencode serve` running and reachable at $base?",
                providerError?.httpCode
            )
        }
    }

    private var sessionId: String? = null

    private suspend fun ensureSession(): String {
        sessionId?.let { return it }
        val body = buildJsonObject { put("title", kotlinx.serialization.json.JsonPrimitive("CodePilot AI")) }
        val request = Request.Builder()
            .url("$base/session")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .applyAuth()
            .build()
        val responseText = http.executeText(request)
        val id = ProviderJson.parseOrNull(responseText)?.asObjectOrNull()?.str("id")
            ?: throw ProviderException("OpenCode server did not return a session id", retryable = false)
        sessionId = id
        return id
    }

    private fun Request.Builder.applyAuth(): Request.Builder {
        if (apiKey.isNotBlank()) {
            // `opencode serve --password` uses HTTP Basic auth with user "opencode".
            header("Authorization", Credentials.basic("opencode", apiKey))
        }
        return this
    }

    companion object {
        const val DEFAULT_BASE = "http://127.0.0.1:4096"

        /** Flatten the unified conversation into one server-side prompt. */
        fun buildPrompt(request: ChatTurnRequest): String = buildString {
            if (request.systemPrompt.isNotBlank()) {
                append(request.systemPrompt).append("\n\n")
            }
            append("Conversation so far:\n")
            for (message in request.messages) {
                when (message.role) {
                    UnifiedRole.SYSTEM -> append("[system] ${message.content}\n")
                    UnifiedRole.USER -> append("[user] ${message.content}\n")
                    UnifiedRole.ASSISTANT -> {
                        append("[assistant] ${message.content}\n")
                        message.toolCalls.forEach { call ->
                            append("[assistant tool call] ${call.name} ${call.argumentsJson}\n")
                        }
                    }
                    UnifiedRole.TOOL -> append("[tool result: ${message.toolName ?: "tool"}] ${message.content}\n")
                }
            }
            append("\nRespond to the latest user/tool messages as the assistant. ")
            append("Note: local CodePilot tools are not available to you in this mode; " +
                "the CodePilot orchestrator will treat your reply as the final answer for this turn.")
        }
    }
}
