package com.codepilot.ai.agent

import com.codepilot.ai.domain.agent.AgentEvent
import com.codepilot.ai.domain.agent.AgentOrchestrator
import com.codepilot.ai.domain.agent.FileToolEngine
import com.codepilot.ai.domain.agent.OrchestratorConfig
import com.codepilot.ai.domain.agent.ToolRegistry
import com.codepilot.ai.domain.model.AgentKind
import com.codepilot.ai.domain.provider.AIProvider
import com.codepilot.ai.domain.provider.AiChunk
import com.codepilot.ai.domain.provider.ChatRequest
import com.codepilot.ai.domain.provider.ChatTurnRequest
import com.codepilot.ai.domain.provider.ConnectionResult
import com.codepilot.ai.domain.provider.ProviderCapabilities
import com.codepilot.ai.domain.provider.UnifiedMessage
import com.codepilot.ai.domain.provider.UnifiedRole
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Scripted provider: behaviour is a function of the turn, never the network. */
private class FakeProvider(
    private val script: (ChatTurnRequest) -> List<AiChunk>
) : AIProvider {
    override val kind: AgentKind = AgentKind.OPENAI_COMPATIBLE
    override val capabilities = ProviderCapabilities(supportsStreaming = true, supportsToolCalling = true)

    override fun chat(request: ChatRequest): Flow<AiChunk> =
        streamTurn(ChatTurnRequest("", listOf(UnifiedMessage(UnifiedRole.USER, content = request.message))))

    override fun streamTurn(request: ChatTurnRequest): Flow<AiChunk> = flow {
        script(request).forEach { emit(it) }
    }

    override suspend fun testConnection(): ConnectionResult =
        ConnectionResult(true, "fake provider", 200)
}

class OrchestratorTest {

    private class Fixture {
        val root: File = Files.createTempDirectory("codepilot-orch-test").toFile()
        val backups: File = Files.createTempDirectory("codepilot-orch-backups").toFile()
        val engine = FileToolEngine(root, backups)
        val registry = ToolRegistry(engine)
    }

    private fun history(task: String) = listOf(UnifiedMessage(UnifiedRole.USER, content = task))

    @Test
    fun createFileToolRoundTripsWithApprovalAndDiff() = runBlocking {
        val f = Fixture()
        var approvals = 0
        val provider = FakeProvider { request ->
            if (request.messages.any { it.role == UnifiedRole.TOOL }) {
                listOf(AiChunk.Text("Created the file."), AiChunk.Done)
            } else {
                listOf(
                    AiChunk.ToolCall(
                        "create_file",
                        """{"path":"hello.txt","content":"hi there"}""",
                        "call-1"
                    ),
                    AiChunk.Done
                )
            }
        }
        val orchestrator = AgentOrchestrator(OrchestratorConfig(requireApprovalForWrites = true)) {
            approvals++
            true
        }
        val events = mutableListOf<AgentEvent>()
        withTimeout(10_000) {
            orchestrator.runTask("Create hello.txt saying hi", history("Create hello.txt saying hi"), provider, f.registry)
                .collect { events.add(it) }
        }
        assertEquals("hi there", File(f.root, "hello.txt").readText())
        assertEquals(1, approvals)
        assertTrue(events.any { it is AgentEvent.DiffProduced })
        assertTrue(events.any { it is AgentEvent.Completed })
    }

    @Test
    fun rejectedApprovalWritesNothing() = runBlocking {
        val f = Fixture()
        val provider = FakeProvider { request ->
            if (request.messages.any { it.role == UnifiedRole.TOOL }) {
                listOf(AiChunk.Text("Understood, I will not create it."), AiChunk.Done)
            } else {
                listOf(
                    AiChunk.ToolCall("create_file", """{"path":"nope.txt","content":"x"}""", "call-1"),
                    AiChunk.Done
                )
            }
        }
        val orchestrator = AgentOrchestrator(OrchestratorConfig(requireApprovalForWrites = true)) { false }
        val events = mutableListOf<AgentEvent>()
        withTimeout(10_000) {
            orchestrator.runTask("Create nope.txt", history("Create nope.txt"), provider, f.registry)
                .collect { events.add(it) }
        }
        assertFalse(File(f.root, "nope.txt").exists())
        assertTrue(events.any { it is AgentEvent.ToolFinished && it.detail.contains("Rejected") })
        assertTrue(events.any { it is AgentEvent.Completed })
    }

    @Test
    fun maxToolRoundsStopsLoop() = runBlocking {
        val f = Fixture()
        File(f.root, "a.txt").writeText("content")
        val provider = FakeProvider {
            listOf(AiChunk.ToolCall("read_file", """{"path":"a.txt"}""", "call-loop"), AiChunk.Done)
        }
        val orchestrator = AgentOrchestrator(OrchestratorConfig(maxToolRounds = 3, requireApprovalForWrites = false)) { true }
        val events = mutableListOf<AgentEvent>()
        withTimeout(10_000) {
            orchestrator.runTask("Keep reading a.txt", history("Keep reading a.txt"), provider, f.registry)
                .collect { events.add(it) }
        }
        assertTrue(events.any { it is AgentEvent.Failed })
        assertFalse(events.any { it is AgentEvent.Completed })
    }

    @Test
    fun providerErrorFailsRun() = runBlocking {
        val f = Fixture()
        val provider = FakeProvider { listOf(AiChunk.Error("boom")) }
        val orchestrator = AgentOrchestrator { true }
        val events = mutableListOf<AgentEvent>()
        withTimeout(10_000) {
            orchestrator.runTask("Anything", history("Anything"), provider, f.registry).collect { events.add(it) }
        }
        assertTrue(events.any { it is AgentEvent.Failed && it.message.contains("boom") })
    }

    @Test
    fun cancellationStopsRunPromptly() = runBlocking {
        val f = Fixture()
        val slow = object : AIProvider {
            override val kind: AgentKind = AgentKind.OPENAI_COMPATIBLE
            override val capabilities = ProviderCapabilities()
            override fun chat(request: ChatRequest): Flow<AiChunk> = streamTurn(
                ChatTurnRequest("", listOf(UnifiedMessage(UnifiedRole.USER, content = request.message)))
            )
            override fun streamTurn(request: ChatTurnRequest): Flow<AiChunk> = flow {
                delay(60_000)
                emit(AiChunk.Text("too late"))
            }
            override suspend fun testConnection(): ConnectionResult = ConnectionResult(true, "slow", 200)
        }
        val orchestrator = AgentOrchestrator { true }
        val job = launch {
            orchestrator.runTask("Slow task", history("Slow task"), slow, f.registry).collect { }
        }
        delay(250)
        job.cancel()
        withTimeout(5_000) { job.join() }
        assertTrue(job.isCancelled)
    }
}
