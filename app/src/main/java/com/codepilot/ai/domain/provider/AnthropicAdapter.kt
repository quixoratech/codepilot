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
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Anthropic Messages dialect (API version 2023-06-01).
 *
 * System prompt is sent separately, tool calls are `tool_use` content blocks,
 * tool results are grouped `tool_result` blocks in a user turn, and streaming
 * assembles `text_delta` / `input_json_delta` fragments per content block.
 * This talks to the Messages API only — Claude Code the CLI is a separate
 * (remote) integration and is never invoked on-device.
 */
class AnthropicAdapter(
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
        val model = profile.model.ifBlank { DEFAULT_MODEL }
        val endpoint = ProviderUrls.requireSecure(
            ProviderUrls.messagesUrl(profile.baseUrl, DEFAULT_BASE)
        )
        val body = buildRequestBody(request, model)
        val httpRequest = Request.Builder()
            .url(endpoint)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "text/event-stream, application/json")
            .header("anthropic-version", API_VERSION)
            .apply { if (apiKey.isNotBlank()) header("x-api-key", apiKey) }
            .build()

        val accumulator = ToolAccumulator()
        val parser = SseParser.Incremental()

        suspend fun handleEvent(event: SseParser.Event) {
            val data = event.data.trim()
            if (data.isEmpty() || data == "[DONE]") return
            val obj = ProviderJson.parseOrNull(data)?.asObjectOrNull() ?: return
            when (obj.str("type") ?: event.name) {
                "content_block_start" -> {
                    val block = obj.obj("content_block")
                    if (block.str("type") == "tool_use") {
                        val index = obj.int("index")?.toString() ?: "0"
                        accumulator.append(index, block.str("id"), block.str("name"), null)
                    } else {
                        block.str("text")?.let { if (it.isNotEmpty()) emit(AiChunk.Text(it)) }
                    }
                }
                "content_block_delta" -> {
                    val delta = obj.obj("delta")
                    when (delta.str("type")) {
                        "text_delta" -> delta.str("text")?.let { if (it.isNotEmpty()) emit(AiChunk.Text(it)) }
                        "thinking_delta" -> delta.str("thinking")?.let { if (it.isNotEmpty()) emit(AiChunk.Thinking(it)) }
                        "input_json_delta" -> {
                            val index = obj.int("index")?.toString() ?: "0"
                            accumulator.append(index, null, null, delta.str("partial_json"))
                        }
                    }
                }
                "error" -> {
                    val message = obj.obj("error").str("message") ?: "Anthropic stream error"
                    throw ProviderException(message, retryable = false)
                }
                null -> {
                    // Non-streaming Messages JSON: content blocks carry the result.
                    obj.arrayOrEmpty("content").forEach { element ->
                        val block = element.asObjectOrNull() ?: return@forEach
                        when (block.str("type")) {
                            "text" -> block.str("text")?.let { if (it.isNotEmpty()) emit(AiChunk.Text(it)) }
                            "thinking" -> block.str("thinking")?.let { if (it.isNotEmpty()) emit(AiChunk.Thinking(it)) }
                            "tool_use" -> {
                                val input = block["input"]?.toString() ?: "{}"
                                accumulator.setComplete(
                                    key = block.str("id") ?: "anthropic-tool",
                                    id = block.str("id"),
                                    name = block.str("name").orEmpty(),
                                    argumentsJson = input
                                )
                            }
                        }
                    }
                }
                else -> Unit
            }
        }

        http.streamLines(httpRequest).collect { line ->
            parser.feed(line)?.let { handleEvent(it) }
        }
        parser.finish()?.let { handleEvent(it) }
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
        val url = ProviderUrls.requireSecure(ProviderUrls.modelsUrl(profile.baseUrl, DEFAULT_BASE))
        val request = Request.Builder().url(url).get()
            .header("anthropic-version", API_VERSION)
            .apply { if (apiKey.isNotBlank()) header("x-api-key", apiKey) }
            .build()
        return runCatching {
            val body = http.executeText(request)
            val count = ProviderJson.parseOrNull(body)?.asObjectOrNull()?.arrayOrEmpty("data")?.size
            ConnectionResult(true, "Connected to Anthropic endpoint" + if (count != null) " ($count model(s) listed)" else "", 200)
        }.getOrElse { error ->
            val providerError = error as? ProviderException
            ConnectionResult(false, providerError?.message ?: error.message ?: "Connection failed", providerError?.httpCode)
        }
    }

    companion object {
        const val DEFAULT_BASE = "https://api.anthropic.com"
        const val DEFAULT_MODEL = "claude-sonnet-4-5"
        const val API_VERSION = "2023-06-01"

        /**
         * Build an Anthropic Messages request body. Consecutive TOOL messages
         * are grouped into a single user turn of `tool_result` blocks, as the
         * API requires strict user/assistant alternation.
         */
        fun buildRequestBody(request: ChatTurnRequest, model: String): JsonObject {
            val systemParts = mutableListOf<String>()
            if (request.systemPrompt.isNotBlank()) systemParts.add(request.systemPrompt)
            val messages = buildJsonArray {
                val pendingToolResults = mutableListOf<JsonObject>()

                fun flushToolResults() {
                    if (pendingToolResults.isEmpty()) return
                    add(buildJsonObject {
                        put("role", JsonPrimitive("user"))
                        put("content", buildJsonArray { pendingToolResults.forEach { add(it) } })
                    })
                    pendingToolResults.clear()
                }

                for (message in request.messages) {
                    when (message.role) {
                        UnifiedRole.SYSTEM -> if (message.content.isNotBlank()) systemParts.add(message.content)
                        UnifiedRole.TOOL -> pendingToolResults.add(buildJsonObject {
                            put("type", JsonPrimitive("tool_result"))
                            put("tool_use_id", JsonPrimitive(message.toolCallId ?: ""))
                            put("content", JsonPrimitive(message.content))
                        })
                        UnifiedRole.USER -> {
                            flushToolResults()
                            if (message.content.isBlank()) continue
                            add(buildJsonObject {
                                put("role", JsonPrimitive("user"))
                                put("content", buildJsonArray {
                                    add(buildJsonObject {
                                        put("type", JsonPrimitive("text"))
                                        put("text", JsonPrimitive(message.content))
                                    })
                                })
                            })
                        }
                        UnifiedRole.ASSISTANT -> {
                            flushToolResults()
                            val blocks = buildJsonArray {
                                if (message.content.isNotBlank()) {
                                    add(buildJsonObject {
                                        put("type", JsonPrimitive("text"))
                                        put("text", JsonPrimitive(message.content))
                                    })
                                }
                                message.toolCalls.forEach { call ->
                                    val input: JsonElement =
                                        ProviderJson.parseOrNull(call.argumentsJson) ?: JsonObject(emptyMap())
                                    add(buildJsonObject {
                                        put("type", JsonPrimitive("tool_use"))
                                        put("id", JsonPrimitive(call.id))
                                        put("name", JsonPrimitive(call.name))
                                        put("input", input)
                                    })
                                }
                            }
                            if (blocks.isNotEmpty()) {
                                add(buildJsonObject {
                                    put("role", JsonPrimitive("assistant"))
                                    put("content", blocks)
                                })
                            }
                        }
                    }
                }
                flushToolResults()
            }
            return buildJsonObject {
                put("model", JsonPrimitive(model))
                put("max_tokens", JsonPrimitive(4096))
                if (systemParts.isNotEmpty()) put("system", JsonPrimitive(systemParts.joinToString("\n\n")))
                put("messages", messages)
                if (request.tools.isNotEmpty()) {
                    put("tools", buildJsonArray {
                        request.tools.forEach { tool ->
                            val schema: JsonElement =
                                ProviderJson.parseOrNull(tool.parametersJson) ?: buildJsonObject { put("type", JsonPrimitive("object")) }
                            add(buildJsonObject {
                                put("type", JsonPrimitive("tool"))
                                put("name", JsonPrimitive(tool.name))
                                put("description", JsonPrimitive(tool.description))
                                put("input_schema", schema)
                            })
                        }
                    })
                }
                put("stream", JsonPrimitive(true))
            }
        }
    }
}
