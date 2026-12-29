package com.codepilot.ai.domain.mcp

import com.codepilot.ai.domain.provider.ProviderJson
import com.codepilot.ai.domain.provider.ProviderUrls
import com.codepilot.ai.domain.provider.SseParser
import com.codepilot.ai.domain.provider.arrayOrEmpty
import com.codepilot.ai.domain.provider.obj
import com.codepilot.ai.domain.provider.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** One configured MCP server (token resolved from the Keystore by the caller). */
data class McpServerConfig(
    val id: String,
    val name: String,
    val url: String,
    val authToken: String? = null
)

data class McpToolInfo(
    val name: String,
    val description: String,
    val inputSchemaJson: String
)

data class McpCallResult(val text: String, val isError: Boolean)

class McpException(message: String, val httpCode: Int? = null, val retryable: Boolean = false) :
    IOException(message)

/**
 * Minimal Model Context Protocol client for the **Streamable HTTP** transport
 * (verified against the official MCP specification's HTTP+SSE exchange):
 * `initialize` → `notifications/initialized` → `tools/list` / `tools/call` /
 * `ping`, with `Mcp-Session-Id` propagation and either JSON or
 * `text/event-stream` responses.
 *
 * The stdio transport is intentionally NOT supported: stock Android cannot
 * spawn local server processes, and pretending otherwise would be dishonest.
 * Run MCP servers on a machine you control and point CodePilot at their
 * HTTPS (or loopback/LAN HTTP) endpoint.
 */
class McpClient(private val httpClient: OkHttpClient) {

    private var nextId = 1
    private var sessionId: String? = null
    private var initialized = false

    /**
     * Perform the initialize handshake. Returns server name/version info text.
     * Safe to call again to re-establish a dropped session.
     */
    suspend fun initialize(server: McpServerConfig): String = withContext(Dispatchers.IO) {
        val url = ProviderUrls.requireSecure(server.url)
        val initializedText = request(url, server, "initialize", initializeParams(), expectResult = true)
            ?.let { stringifyResult(it) }.orEmpty()
        // Notification: no id, no response body expected (202).
        request(url, server, "notifications/initialized", null, expectResult = false, notification = true)
        initialized = true
        initializedText.ifBlank { "Connected" }
    }

    suspend fun listTools(server: McpServerConfig): List<McpToolInfo> = withContext(Dispatchers.IO) {
        ensureInitialized(server)
        val result = request(ProviderUrls.requireSecure(server.url), server, "tools/list", buildJsonObject {}, true)
            ?: throw McpException("tools/list returned no result from ${server.name}")
        McpProtocol.parseToolsList(result)
    }

    suspend fun callTool(server: McpServerConfig, name: String, argumentsJson: String): McpCallResult =
        withContext(Dispatchers.IO) {
            ensureInitialized(server)
            val args = try {
                ProviderJson.lenient.parseToJsonElement(argumentsJson.ifBlank { "{}" }) as? JsonObject
                    ?: throw McpException("Tool arguments must be a JSON object")
            } catch (e: McpException) {
                throw e
            } catch (e: Exception) {
                throw McpException("Tool arguments are not valid JSON: ${e.message}")
            }
            val params = buildJsonObject {
                put("name", name)
                put("arguments", args)
            }
            val result = request(ProviderUrls.requireSecure(server.url), server, "tools/call", params, true)
                ?: throw McpException("tools/call returned no result from ${server.name}")
            val isError = (result["isError"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
            McpCallResult(McpProtocol.extractContentText(result), isError)
        }

    suspend fun ping(server: McpServerConfig): String = withContext(Dispatchers.IO) {
        ensureInitialized(server)
        request(ProviderUrls.requireSecure(server.url), server, "ping", buildJsonObject {}, true)
        "pong"
    }

    val hasSession: Boolean get() = initialized

    private suspend fun ensureInitialized(server: McpServerConfig) {
        if (!initialized) initialize(server)
    }

    private fun initializeParams(): JsonObject = buildJsonObject {
        put("protocolVersion", PROTOCOL_VERSION)
        putJsonObject("capabilities") {}
        putJsonObject("clientInfo") {
            put("name", "CodePilot AI")
            put("version", "1.0.0")
        }
    }

    /**
     * One JSON-RPC round trip. Returns the `result` object (or null for
     * notifications / empty successes). Throws [McpException] on transport,
     * HTTP or JSON-RPC errors — never fabricates a result.
     */
    private fun request(
        url: String,
        server: McpServerConfig,
        method: String,
        params: JsonObject?,
        expectResult: Boolean,
        notification: Boolean = false
    ): JsonObject? {
        val id = if (notification) null else nextId++
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            if (id != null) put("id", id)
            put("method", method)
            if (params != null) put("params", params)
        }
        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
        server.authToken?.takeIf { it.isNotBlank() }?.let { token ->
            builder.header("Authorization", "Bearer $token")
        }
        sessionId?.let { builder.header("Mcp-Session-Id", it) }

        val response = try {
            httpClient.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw McpException("Network error contacting ${server.name}: ${e.message}", retryable = true)
        }
        response.use { resp ->
            resp.header("Mcp-Session-Id")?.let { sessionId = it }
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw McpException(
                    "MCP server ${server.name} returned HTTP ${resp.code}: ${body.take(300)}",
                    httpCode = resp.code,
                    retryable = resp.code == 429 || resp.code >= 500
                )
            }
            if (notification || body.isBlank()) return null
            val jsonText = extractJsonText(body, resp.header("Content-Type"))
                ?: throw McpException("Empty response from ${server.name} for $method")
            val root = try {
                ProviderJson.lenient.parseToJsonElement(jsonText) as? JsonObject
                    ?: throw McpException("Response from ${server.name} is not a JSON object")
            } catch (e: McpException) {
                throw e
            } catch (e: Exception) {
                throw McpException("Unparseable response from ${server.name}: ${e.message}")
            }
            root["error"]?.let { errorElement ->
                val error = errorElement as? JsonObject
                val message = error?.str("message") ?: "Unknown JSON-RPC error"
                val code = error?.str("code") ?: ""
                throw McpException("MCP error ${code}: $message".trim())
            }
            if (!expectResult) return null
            return root["result"] as? JsonObject
                ?: throw McpException("Response from ${server.name} has no result for $method")
        }
    }

    private fun stringifyResult(result: JsonObject): String {
        val serverInfo = result["serverInfo"] as? JsonObject
        val name = serverInfo?.str("name")
        val version = serverInfo?.str("version")
        val protocol = result.str("protocolVersion")
        return listOfNotNull(
            name?.let { if (version != null) "$it $version" else it },
            protocol?.let { "protocol $it" }
        ).joinToString(", ").ifBlank { ProviderJson.lenient.encodeToString(JsonElement.serializer(), result).take(200) }
    }

    companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
        private val JSON_MEDIA = "application/json".toMediaType()

        /** For tests/diagnostics: pull the JSON payload out of a JSON or SSE body. */
        fun extractJsonText(body: String, contentType: String?): String? {
            if (contentType?.contains("text/event-stream") == true || body.trimStart().startsWith("data:")) {
                val events = SseParser.parse(body.lineSequence())
                // Prefer the last event that parses as a JSON-RPC response.
                return events.map { it.data }
                    .lastOrNull { it.trimStart().startsWith("{") }
            }
            return body.ifBlank { null }
        }
    }
}

/** Pure parsing helpers (directly unit-testable without a network). */
object McpProtocol {

    fun parseToolsList(result: JsonObject): List<McpToolInfo> =
        result.arrayOrEmpty("tools").mapNotNull { element ->
            val tool = element as? JsonObject ?: return@mapNotNull null
            val name = tool.str("name") ?: return@mapNotNull null
            McpToolInfo(
                name = name,
                description = tool.str("description").orEmpty(),
                inputSchemaJson = tool["inputSchema"]?.let {
                    ProviderJson.lenient.encodeToString(JsonElement.serializer(), it)
                } ?: "{}"
            )
        }

    /** Concatenate textual content blocks from a tools/call result. */
    fun extractContentText(result: JsonObject): String {
        val parts = mutableListOf<String>()
        for (element in result.arrayOrEmpty("content")) {
            val block = element as? JsonObject ?: continue
            when (block.str("type")) {
                "text" -> block.str("text")?.let { parts.add(it) }
                "resource" -> {
                    val resource = block.obj("resource")
                    resource.str("text")?.let { parts.add(it) }
                        ?: resource.str("uri")?.let { parts.add("[resource: $it]") }
                }
                else -> parts.add("[${block.str("type") ?: "content"} block]")
            }
        }
        if (parts.isEmpty()) {
            // Fall back to structuredContent if the server sends only that.
            result["structuredContent"]?.let {
                parts.add(ProviderJson.lenient.encodeToString(JsonElement.serializer(), it))
            }
        }
        return parts.joinToString("\n").ifBlank { "(empty result)" }
    }
}
