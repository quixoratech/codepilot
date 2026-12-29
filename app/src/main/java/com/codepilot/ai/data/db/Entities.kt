package com.codepilot.ai.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entities. File CONTENTS live on disk under filesDir/projects (the local
 * IDE must work with plain files/ZIP export); Room stores metadata, chat
 * history and editor-tab state so they survive process death.
 * API keys are deliberately NOT stored here (see docs/ARCHITECTURE.md).
 */

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** Directory name under filesDir/projects (also the project id slug). */
    val directoryName: String,
    val description: String = "",
    val createdAt: Long,
    val lastOpenedAt: Long
)

@Entity(
    tableName = "chat_sessions",
    indices = [Index(value = ["projectId"]), Index(value = ["updatedAt"])]
)
data class ChatSessionEntity(
    @PrimaryKey val id: String,
    val projectId: String?,
    val agentProfileId: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "chat_messages",
    indices = [Index(value = ["sessionId", "createdAt"])]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    /** USER | ASSISTANT | SYSTEM | TOOL */
    val role: String,
    val content: String,
    val toolName: String? = null,
    val createdAt: Long
)

@Entity(tableName = "agent_profiles")
data class AgentProfileEntity(
    @PrimaryKey val id: String,
    /** AgentKind name, e.g. OPENAI_COMPATIBLE — see domain/model. */
    val kind: String,
    val displayName: String,
    val baseUrl: String = "",
    val model: String = "",
    val isEnabled: Boolean = false,
    val createdAt: Long
)

@Entity(
    tableName = "editor_tabs",
    indices = [Index(value = ["projectId"])],
    primaryKeys = ["projectId", "relativePath"]
)
data class EditorTabEntity(
    val projectId: String,
    val relativePath: String,
    val isPinned: Boolean = false,
    val lastOpenedAt: Long
)

/**
 * One autonomous agent run (Phase 2). Status is RUNNING | COMPLETED | FAILED |
 * CANCELLED | INTERRUPTED (marked on startup when a previous PROCESS died
 * mid-run, enabling honest interrupted-session recovery messaging).
 */
@Entity(tableName = "agent_runs", indices = [Index(value = ["sessionId"]), Index(value = ["startedAt"])])
data class AgentRunEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val projectId: String?,
    val agentProfileId: String,
    val task: String,
    val status: String,
    val summary: String = "",
    val startedAt: Long,
    val finishedAt: Long = 0L
)

/**
 * One configured MCP server (Phase 3). The auth token (if any) is NOT stored
 * here — it lives in the Keystore-backed ApiKeyStore under `mcp:<id>`.
 */
@Entity(tableName = "mcp_servers", indices = [Index(value = ["createdAt"])])
data class McpServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** Streamable-HTTP endpoint URL, e.g. https://…/mcp or http://127.0.0.1:8080/mcp */
    val url: String,
    val isEnabled: Boolean = true,
    val createdAt: Long,
    val lastConnectedAt: Long = 0L,
    val lastError: String = ""
)
