package com.codepilot.ai.provider

import com.codepilot.ai.domain.model.AgentKind
import com.codepilot.ai.domain.model.AgentProfileUi
import com.codepilot.ai.domain.provider.AnthropicAdapter
import com.codepilot.ai.domain.provider.ChatCompletionsAdapter
import com.codepilot.ai.domain.provider.ChatTurnRequest
import com.codepilot.ai.domain.provider.ProviderUrls
import com.codepilot.ai.domain.provider.ResponsesAdapter
import com.codepilot.ai.domain.provider.SseParser
import com.codepilot.ai.domain.provider.ToolCallData
import com.codepilot.ai.domain.provider.ToolSpec
import com.codepilot.ai.domain.provider.UnifiedMessage
import com.codepilot.ai.domain.provider.UnifiedRole
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderParsingTest {

    @Test
    fun sseParserHandlesEventsCommentsAndMultilineData() {
        val lines = listOf(
            ": keep-alive",
            "event: message",
            "data: {\"a\":1}",
            "",
            "data: [DONE]",
            ""
        ).asSequence()
        val events = SseParser.parse(lines)
        assertEquals(2, events.size)
        assertEquals("message", events[0].name)
        assertEquals("{\"a\":1}", events[0].data)
        assertEquals("[DONE]", events[1].data)
    }

    @Test
    fun sseIncrementalFlushesTrailingBlock() {
        val parser = SseParser.Incremental()
        assertEquals(null, parser.feed("data: hello"))
        assertEquals("hello", parser.feed("")?.data)
        assertEquals(null, parser.feed("data: tail"))
        assertEquals("tail", parser.finish()?.data)
    }

    @Test
    fun urlNormalisation() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ProviderUrls.chatCompletionsUrl("https://api.openai.com/v1", "")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ProviderUrls.chatCompletionsUrl("https://api.openai.com", "")
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ProviderUrls.messagesUrl("https://api.anthropic.com", "")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            ProviderUrls.chatCompletionsUrl("", "https://api.deepseek.com")
        )
    }

    @Test
    fun insecurePublicUrlsAreRejectedButLanIsAllowed() {
        assertThrows(IllegalArgumentException::class.java) {
            ProviderUrls.requireSecure("http://api.example.com/v1")
        }
        assertEquals("https://api.example.com/v1", ProviderUrls.requireSecure("https://api.example.com/v1"))
        assertEquals("http://192.168.1.20:4096/session", ProviderUrls.requireSecure("http://192.168.1.20:4096/session"))
        assertEquals("http://127.0.0.1:4096/session", ProviderUrls.requireSecure("http://127.0.0.1:4096/session"))
    }

    private fun profile(kind: AgentKind) = AgentProfileUi(
        id = "p1", kind = kind, displayName = kind.label,
        baseUrl = "https://example.invalid/v1", model = "test-model", isEnabled = true
    )

    private val readTool = ToolSpec(
        "read_file", "Read a file",
        """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""
    )

    @Test
    fun openAiToolPairingSerialises() {
        val request = ChatTurnRequest(
            systemPrompt = "sys",
            messages = listOf(
                UnifiedMessage(UnifiedRole.USER, "read it"),
                UnifiedMessage(
                    UnifiedRole.ASSISTANT, "",
                    toolCalls = listOf(ToolCallData("call-1", "read_file", """{"path":"a.txt"}"""))
                ),
                UnifiedMessage(UnifiedRole.TOOL, "content", toolCallId = "call-1", toolName = "read_file")
            ),
            tools = listOf(readTool)
        )
        val messages = ChatCompletionsAdapter.toOpenAiMessages(request)
        assertEquals(4, messages.size) // system + user + assistant + tool
        val toolMessage = messages[3].jsonObject
        assertEquals("tool", toolMessage["role"]!!.jsonPrimitive.content)
        assertEquals("call-1", toolMessage["tool_call_id"]!!.jsonPrimitive.content)
        val tools = ChatCompletionsAdapter.toOpenAiTools(listOf(readTool))
        assertEquals("function", tools[0].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun anthropicGroupsToolResultsAndKeepsSystemSeparate() {
        val request = ChatTurnRequest(
            systemPrompt = "sys prompt",
            messages = listOf(
                UnifiedMessage(UnifiedRole.USER, "read it"),
                UnifiedMessage(
                    UnifiedRole.ASSISTANT, "",
                    toolCalls = listOf(ToolCallData("toolu-1", "read_file", """{"path":"a.txt"}"""))
                ),
                UnifiedMessage(UnifiedRole.TOOL, "file content", toolCallId = "toolu-1", toolName = "read_file")
            ),
            tools = listOf(readTool)
        )
        val body = AnthropicAdapter.buildRequestBody(request, "test-model")
        assertEquals("sys prompt", body["system"]!!.jsonPrimitive.content)
        val messages = body["messages"]!!.jsonArray
        assertEquals(3, messages.size)
        val toolTurn = messages[2].jsonObject
        assertEquals("user", toolTurn["role"]!!.jsonPrimitive.content)
        val block = toolTurn["content"]!!.jsonArray[0].jsonObject
        assertEquals("tool_result", block["type"]!!.jsonPrimitive.content)
        assertEquals("toolu-1", block["tool_use_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun responsesInputUsesFunctionCallOutput() {
        val request = ChatTurnRequest(
            systemPrompt = "",
            messages = listOf(
                UnifiedMessage(UnifiedRole.USER, "hi"),
                UnifiedMessage(
                    UnifiedRole.ASSISTANT, "",
                    toolCalls = listOf(ToolCallData("fc-1", "read_file", """{"path":"a.txt"}"""))
                ),
                UnifiedMessage(UnifiedRole.TOOL, "content", toolCallId = "fc-1", toolName = "read_file")
            )
        )
        val input = ResponsesAdapter.toResponsesInput(request)
        assertTrue(input.toString().contains("function_call_output"))
        assertTrue(input.toString().contains("fc-1"))
    }
}
