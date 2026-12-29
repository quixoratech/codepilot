package com.codepilot.ai.domain.provider

import com.codepilot.ai.domain.model.AgentKind
import com.codepilot.ai.domain.model.AgentProfileUi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Accumulates streamed tool-call fragments (by provider index or item id). */
internal class ToolAccumulator {
    class Acc(var id: String?, var name: String, val args: StringBuilder = StringBuilder())

    val byKey = linkedMapOf<String, Acc>()

    fun append(key: String, id: String?, name: String?, argsFragment: String?) {
        val acc = byKey.getOrPut(key) { Acc(id, name.orEmpty()) }
        if (!id.isNullOrBlank()) acc.id = id
        if (!name.isNullOrBlank()) acc.name = name
        if (!argsFragment.isNullOrBlank()) acc.args.append(argsFragment)
    }

    fun setComplete(key: String, id: String?, name: String, argumentsJson: String) {
        val acc = byKey.getOrPut(key) { Acc(id, name) }
        acc.id = id ?: acc.id
        acc.name = name
        acc.args.setLength(0)
        acc.args.append(argumentsJson)
    }

    fun build(): List<ToolCallData> =
        byKey.values
            .filter { it.name.isNotBlank() }
            .map { ToolCallData(id = it.id ?: "call-${it.name}-${it.args.length}", name = it.name, argumentsJson = it.args.toString().ifBlank { "{}" }) }
}

/**
 * OpenAI-compatible Chat Completions dialect (OpenAI, DeepSeek, gateways and
 * Antigravity/Codex bridges that expose the same surface).
 *
 * Handles both SSE streaming (`delta` fragments with indexed tool calls) and
 * servers that ignore `stream=true` and return one JSON completion.
 * This is an API adapter only — it never runs any vendor CLI binary locally.
 */
class ChatCompletionsAdapter(
    private val profile: AgentProfileUi,
    private val apiKey: String,
    private val http: ProviderHttp
) : AIProvider {

    override val kind: AgentKind = profile.kind

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        supportsStreaming = true,
        supportsToolCalling = true,
        supportsSessionResume = true,
        supportsRemoteExecution = false,
        requiresNetwork = true,
        requiresApiKey = !isLoopbackBase(profile.baseUrl),
        runsOnArm32Locally = true
    )

    private val endpoint: String
        get() = ProviderUrls.requireSecure(
            ProviderUrls.chatCompletionsUrl(profile.baseUrl, defaultBaseFor(kind))
        )

    private val model: String
        get() = profile.model.ifBlank { defaultModelFor(kind) }

    override fun streamTurn(request: ChatTurnRequest): Flow<AiChunk> = flow {
        if (profile.baseUrl.isBlank() && defaultBaseFor(kind).isBlank()) {
            throw ProviderException(
                "No endpoint configured for ${profile.displayName}. " +
                    "Set the bridge base URL in Settings (this adapter never installs a local agent binary).",
                retryable = false
            )
        }
        if (model.isBlank()) throw ProviderException("No model configured for ${profile.displayName}. Set a model in Settings.")
        val body = buildJsonObject {
            put("model", JsonPrimitive(model))
            put("messages", toOpenAiMessages(request))
            if (request.tools.isNotEmpty()) {
                put("tools", toOpenAiTools(request.tools))
                put("tool_choice", JsonPrimitive("auto"))
            }
            put("stream", JsonPrimitive(true))
        }
        val httpRequest = Request.Builder()
            .url(endpoint)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "text/event-stream, application/json")
            .applyAuth()
            .build()

        val accumulator = ToolAccumulator()
        val parser = SseParser.Incremental()
        suspend fun handlePayload(data: String) {
            val trimmed = data.trim()
            if (trimmed.isEmpty() || trimmed == "[DONE]") return
            val obj = ProviderJson.parseOrNull(trimmed)?.asObjectOrNull() ?: return
            obj["error"]?.let { errorElement ->
                val message = (errorElement as? JsonObject)?.str("message") ?: "Provider returned an error"
                throw ProviderException(message, retryable = false)
            }
            val choice = obj.arrayOrEmpty("choices").firstOrNull()?.asObjectOrNull() ?: return
            val delta = choice.obj("delta").takeIf { it.isNotEmpty() } ?: choice.obj("message")
            delta.str("reasoning_content")?.let { if (it.isNotEmpty()) emit(AiChunk.Thinking(it)) }
            delta.str("reasoning")?.let { if (it.isNotEmpty()) emit(AiChunk.Thinking(it)) }
            delta.str("content")?.let { if (it.isNotEmpty()) emit(AiChunk.Text(it)) }
            delta.arrayOrEmpty("tool_calls").forEachIndexed { index, element ->
                val call = element.asObjectOrNull() ?: return@forEachIndexed
                val fn = call.obj("function")
                accumulator.append(
                    key = call.int("index")?.toString() ?: index.toString(),
                    id = call.str("id"),
                    name = fn.str("name") ?: call.str("name"),
                    argsFragment = fn.str("arguments") ?: call.str("arguments")
                )
            }
        }

        http.streamLines(httpRequest).collect { line ->
            parser.feed(line)?.let { handlePayload(it.data) }
        }
        parser.finish()?.let { handlePayload(it.data) }
        accumulator.build().forEach { call -> emit(AiChunk.ToolCall(call.name, call.argumentsJson, call.id)) }
        emit(AiChunk.Done)
    }

    override fun chat(request: ChatRequest): Flow<AiChunk> = flow {
        try {
            streamTurn(
                ChatTurnRequest(
                    systemPrompt = "",
                    messages = listOf(UnifiedMessage(UnifiedRole.USER, content = request.message))
                )
            ).collect { emit(it) }
        } catch (e: ProviderException) {
            emit(AiChunk.Error(e.message ?: "Provider error"))
        }
    }

    override suspend fun testConnection(): ConnectionResult {
        val url = ProviderUrls.requireSecure(ProviderUrls.modelsUrl(profile.baseUrl, defaultBaseFor(kind)))
        val request = Request.Builder().url(url).get().applyAuth().build()
        return runCatching {
            val body = http.executeText(request)
            val count = ProviderJson.parseOrNull(body)?.asObjectOrNull()?.arrayOrEmpty("data")?.size
            ConnectionResult(true, "Connected to ${profile.kind.label} endpoint" + if (count != null) " ($count model(s) listed)" else "", 200)
        }.getOrElse { error ->
            val providerError = error as? ProviderException
            ConnectionResult(false, providerError?.message ?: error.message ?: "Connection failed", providerError?.httpCode)
        }
    }

    private fun Request.Builder.applyAuth(): Request.Builder {
        if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey")
        return this
    }

    companion object {
        fun defaultBaseFor(kind: AgentKind): String = when (kind) {
            AgentKind.DEEPSEEK_COMPATIBLE -> "https://api.deepseek.com"
            AgentKind.OPENAI_COMPATIBLE -> "https://api.openai.com/v1"
            else -> ""
        }

        fun defaultModelFor(kind: AgentKind): String = when (kind) {
            AgentKind.DEEPSEEK_COMPATIBLE -> "deepseek-chat"
            AgentKind.OPENAI_COMPATIBLE -> "gpt-4o-mini"
            else -> ""
        }

        fun isLoopbackBase(baseUrl: String): Boolean {
            val base = baseUrl.lowercase()
            return base.contains("127.0.0.1") || base.contains("localhost") || base.contains("[::1]")
        }

        fun toOpenAiMessages(request: ChatTurnRequest): JsonArray = buildJsonArray {
            if (request.systemPrompt.isNotBlank()) {
                add(buildJsonObject {
                    put("role", JsonPrimitive("system"))
                    put("content", JsonPrimitive(request.systemPrompt))
                })
            }
            for (message in request.messages) {
                when (message.role) {
                    UnifiedRole.SYSTEM -> add(buildJsonObject {
                        put("role", JsonPrimitive("system"))
                        put("content", JsonPrimitive(message.content))
                    })
                    UnifiedRole.USER -> add(buildJsonObject {
                        put("role", JsonPrimitive("user"))
                        put("content", JsonPrimitive(message.content))
                    })
                    UnifiedRole.ASSISTANT -> add(buildJsonObject {
                        put("role", JsonPrimitive("assistant"))
                        put("content", JsonPrimitive(message.content))
                        if (message.toolCalls.isNotEmpty()) {
                            put("tool_calls", buildJsonArray {
                                message.toolCalls.forEach { call ->
                                    add(buildJsonObject {
                                        put("id", JsonPrimitive(call.id))
                                        put("type", JsonPrimitive("function"))
                                        putJsonObject("function") {
                                            put("name", JsonPrimitive(call.name))
                                            put("arguments", JsonPrimitive(call.argumentsJson.ifBlank { "{}" }))
                                        }
                                    })
                                }
                            })
                        }
                    })
                    UnifiedRole.TOOL -> add(buildJsonObject {
                        put("role", JsonPrimitive("tool"))
                        put("tool_call_id", JsonPrimitive(message.toolCallId ?: ""))
                        put("content", JsonPrimitive(message.content))
                    })
                }
            }
        }

        fun toOpenAiTools(tools: List<ToolSpec>): JsonArray = buildJsonArray {
            tools.forEach { tool ->
                val parameters: JsonElement =
                    ProviderJson.parseOrNull(tool.parametersJson) ?: buildJsonObject { put("type", JsonPrimitive("object")) }
                add(buildJsonObject {
                    put("type", JsonPrimitive("function"))
                    putJsonObject("function") {
                        put("name", JsonPrimitive(tool.name))
                        put("description", JsonPrimitive(tool.description))
                        put("parameters", parameters)
                    }
                })
            }
        }
    }
}

/**
 * OpenAI Responses dialect (used by Codex-compatible services).
 * Streaming events follow the Responses lifecycle: output_text deltas and
 * function_call item/argument deltas are assembled into unified chunks.
 */
class ResponsesAdapter(
    private val profile: AgentProfileUi,
    private val apiKey: String,
    private val http: ProviderHttp
) : AIProvider {

    override val kind: AgentKind = profile.kind

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        supportsStreaming = true,
        supportsToolCalling = true,
        supportsSessionResume = true,
        supportsRemoteExecution = false,
        requiresNetwork = true,
        requiresApiKey = true,
        runsOnArm32Locally = true
    )

    override fun streamTurn(request: ChatTurnRequest): Flow<AiChunk> = flow {
        if (profile.model.isBlank()) {
            throw ProviderException("No model configured for ${profile.displayName}. Set a Codex-compatible model in Settings.")
        }
        val body = buildJsonObject {
            put("model", JsonPrimitive(profile.model))
            put("input", toResponsesInput(request))
            if (request.tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    request.tools.forEach { tool ->
                        val parameters: JsonElement =
                            ProviderJson.parseOrNull(tool.parametersJson) ?: buildJsonObject { put("type", JsonPrimitive("object")) }
                        add(buildJsonObject {
                            put("type", JsonPrimitive("function"))
                            put("name", JsonPrimitive(tool.name))
                            put("description", JsonPrimitive(tool.description))
                            put("parameters", parameters)
                        })
                    }
                })
            }
            put("stream", JsonPrimitive(true))
        }
        val endpoint = ProviderUrls.requireSecure(
            ProviderUrls.responsesUrl(profile.baseUrl, "https://api.openai.com/v1")
        )
        val httpRequest = Request.Builder()
            .url(endpoint)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "text/event-stream, application/json")
            .apply { if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey") }
            .build()

        val accumulator = ToolAccumulator()
        val parser = SseParser.Incremental()

        suspend fun handlePayload(data: String) {
            val trimmed = data.trim()
            if (trimmed.isEmpty() || trimmed == "[DONE]") return
            val obj = ProviderJson.parseOrNull(trimmed)?.asObjectOrNull() ?: return
            when (obj.str("type")) {
                "response.output_text.delta" -> obj.str("delta")?.let { if (it.isNotEmpty()) emit(AiChunk.Text(it)) }
                "response.reasoning_summary_text.delta", "response.reasoning_text.delta" ->
                    obj.str("delta")?.let { if (it.isNotEmpty()) emit(AiChunk.Thinking(it)) }
                "response.function_call_arguments.delta" -> {
                    val itemId = obj.str("item_id") ?: "response-fn"
                    accumulator.append(itemId, null, null, obj.str("delta"))
                }
                "response.output_item.done" -> {
                    val item = obj.obj("item")
                    if (item.str("type") == "function_call") {
                        val callId = item.str("call_id") ?: item.str("id") ?: "response-fn"
                        accumulator.setComplete(
                            key = item.str("id") ?: callId,
                            id = callId,
                            name = item.str("name").orEmpty(),
                            argumentsJson = item.str("arguments").orEmpty().ifBlank { "{}" }
                        )
                    }
                }
                "response.failed", "error" -> {
                    val message = obj.obj("response").obj("error").str("message")
                        ?: obj.str("message")
                        ?: "Responses stream failed"
                    throw ProviderException(message, retryable = false)
                }
                null -> {
                    // Non-streaming JSON: output items carry the full result.
                    obj.arrayOrEmpty("output").forEach { element ->
                        val item = element.asObjectOrNull() ?: return@forEach
                        when (item.str("type")) {
                            "function_call" -> {
                                val callId = item.str("call_id") ?: item.str("id") ?: "response-fn"
                                accumulator.setComplete(
                                    key = item.str("id") ?: callId,
                                    id = callId,
                                    name = item.str("name").orEmpty(),
                                    argumentsJson = item.str("arguments").orEmpty().ifBlank { "{}" }
                                )
                            }
                            "message" -> item.arrayOrEmpty("content").forEach { contentElement ->
                                val content = contentElement.asObjectOrNull() ?: return@forEach
                                if (content.str("type") == "output_text") {
                                    content.str("text")?.let { if (it.isNotEmpty()) emit(AiChunk.Text(it)) }
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }
        }

        http.streamLines(httpRequest).collect { line ->
            parser.feed(line)?.let { handlePayload(it.data) }
        }
        parser.finish()?.let { handlePayload(it.data) }
        accumulator.build().forEach { call -> emit(AiChunk.ToolCall(call.name, call.argumentsJson, call.id)) }
        emit(AiChunk.Done)
    }

    override fun chat(request: ChatRequest): Flow<AiChunk> = flow {
        try {
            streamTurn(ChatTurnRequest("", listOf(UnifiedMessage(UnifiedRole.USER, content = request.message))))
                .collect { emit(it) }
        } catch (e: ProviderException) {
            emit(AiChunk.Error(e.message ?: "Provider error"))
        }
    }

    override suspend fun testConnection(): ConnectionResult {
        val url = ProviderUrls.requireSecure(ProviderUrls.modelsUrl(profile.baseUrl, "https://api.openai.com/v1"))
        val request = Request.Builder().url(url).get()
            .apply { if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey") }
            .build()
        return runCatching {
            http.executeText(request)
            ConnectionResult(true, "Connected to ${profile.kind.label} endpoint", 200)
        }.getOrElse { error ->
            val providerError = error as? ProviderException
            ConnectionResult(false, providerError?.message ?: error.message ?: "Connection failed", providerError?.httpCode)
        }
    }

    companion object {
        fun toResponsesInput(request: ChatTurnRequest): JsonArray = buildJsonArray {
            if (request.systemPrompt.isNotBlank()) {
                add(buildJsonObject {
                    put("role", JsonPrimitive("system"))
                    put("content", buildJsonArray {
                        add(buildJsonObject {
                            put("type", JsonPrimitive("input_text"))
                            put("text", JsonPrimitive(request.systemPrompt))
                        })
                    })
                })
            }
            for (message in request.messages) {
                when (message.role) {
                    UnifiedRole.SYSTEM, UnifiedRole.USER -> {
                        if (message.content.isBlank()) continue
                        add(buildJsonObject {
                            put("role", JsonPrimitive(message.role.name.lowercase()))
                            put("content", buildJsonArray {
                                add(buildJsonObject {
                                    put("type", JsonPrimitive("input_text"))
                                    put("text", JsonPrimitive(message.content))
                                })
                            })
                        })
                    }
                    UnifiedRole.ASSISTANT -> {
                        if (message.content.isNotBlank()) {
                            add(buildJsonObject {
                                put("role", JsonPrimitive("assistant"))
                                put("content", buildJsonArray {
                                    add(buildJsonObject {
                                        put("type", JsonPrimitive("output_text"))
                                        put("text", JsonPrimitive(message.content))
                                    })
                                })
                            })
                        }
                        message.toolCalls.forEach { call ->
                            add(buildJsonObject {
                                put("type", JsonPrimitive("function_call"))
                                put("call_id", JsonPrimitive(call.id))
                                put("name", JsonPrimitive(call.name))
                                put("arguments", JsonPrimitive(call.argumentsJson.ifBlank { "{}" }))
                            })
                        }
                    }
                    UnifiedRole.TOOL -> add(buildJsonObject {
                        put("type", JsonPrimitive("function_call_output"))
                        put("call_id", JsonPrimitive(message.toolCallId ?: ""))
                        put("output", JsonPrimitive(message.content))
                    })
                }
            }
        }
    }
}
