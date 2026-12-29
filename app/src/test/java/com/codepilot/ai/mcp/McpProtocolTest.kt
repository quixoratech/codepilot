package com.codepilot.ai.mcp

import com.codepilot.ai.domain.mcp.McpClient
import com.codepilot.ai.domain.mcp.McpProtocol
import com.codepilot.ai.domain.provider.ProviderJson
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McpProtocolTest {

    private fun obj(json: String): JsonObject =
        ProviderJson.lenient.parseToJsonElement(json) as JsonObject

    @Test
    fun parseToolsList() {
        val result = obj(
            """{"tools":[
                {"name":"read_file","description":"Read a file","inputSchema":{"type":"object","properties":{"path":{"type":"string"}}}},
                {"name":"ping_tool"}
            ]}"""
        )
        val tools = McpProtocol.parseToolsList(result)
        assertEquals(2, tools.size)
        assertEquals("read_file", tools[0].name)
        assertEquals("Read a file", tools[0].description)
        assertTrue(tools[0].inputSchemaJson.contains("\"path\""))
        assertEquals("{}", tools[1].inputSchemaJson)
    }

    @Test
    fun extractTextContent() {
        val result = obj(
            """{"content":[{"type":"text","text":"hello"},{"type":"text","text":"world"}]}"""
        )
        assertEquals("hello\nworld", McpProtocol.extractContentText(result))
    }

    @Test
    fun extractResourceContent() {
        val result = obj(
            """{"content":[{"type":"resource","resource":{"uri":"file:///x","text":"data"}}]}"""
        )
        assertEquals("data", McpProtocol.extractContentText(result))
    }

    @Test
    fun emptyContentFallsBackToStructured() {
        val result = obj("""{"content":[],"structuredContent":{"a":1}}""")
        assertTrue(McpProtocol.extractContentText(result).contains("\"a\""))
    }

    @Test
    fun sseBodyExtraction() {
        val body = "data: {\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"ok\":true}}\n\n"
        val extracted = McpClient.extractJsonText(body, "text/event-stream")
        assertTrue(extracted!!.contains("\"ok\""))
    }

    @Test
    fun plainJsonPassthrough() {
        val body = """{"jsonrpc":"2.0","result":{}}"""
        assertEquals(body, McpClient.extractJsonText(body, "application/json"))
    }
}
