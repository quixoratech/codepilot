package com.codepilot.ai.domain.model

import java.io.File

/** A project on disk: [rootPath] is always filesDir/projects/<directoryName>. */
data class ProjectInfo(
    val id: String,
    val name: String,
    val directoryName: String,
    val rootPath: String,
    val description: String = "",
    val createdAt: Long,
    val lastOpenedAt: Long,
    val fileCount: Int = 0
) {
    fun rootFile(): File = File(rootPath)
}

data class FileEntry(
    val name: String,
    /** Path relative to the project root, '/'-separated; "" only for the root itself. */
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val children: List<FileEntry> = emptyList()
)

enum class ProjectTemplate(val label: String, val description: String) {
    WEB("Web app", "index.html + style.css + script.js — preview works offline"),
    EMPTY("Empty", "A clean folder to fill yourself"),
    NOTES("Kotlin notes", "README.md + Main.kt starter notes (not compiled on-device)")
}

enum class AgentKind(val label: String, val summary: String) {
    OPENAI_COMPATIBLE("OpenAI-compatible", "Any /v1/chat/completions style endpoint. First Phase 2 adapter."),
    CLAUDE_COMPATIBLE("Claude-compatible", "Anthropic-style API adapter (Phase 2)."),
    OPENCODE("OpenCode", "OpenCode server adapter (Phase 2/3, remote-capable)."),
    CODEX_COMPATIBLE("Codex-compatible", "Codex-style adapter (Phase 2)."),
    DEEPSEEK_COMPATIBLE("DeepSeek-compatible", "DeepSeek API adapter (Phase 2)."),
    ANTIGRAVITY_COMPATIBLE("Antigravity-compatible", "Antigravity-style backend; ARM64/Linux runtimes stay remote (Phase 3)."),
    REMOTE_EXECUTION("Remote execution", "SSH/HTTPS remote Linux workspace (Phase 3).")
}

data class AgentProfileUi(
    val id: String,
    val kind: AgentKind,
    val displayName: String,
    val baseUrl: String = "",
    val model: String = "",
    val isEnabled: Boolean = false,
    val createdAt: Long = 0L
) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && model.isNotBlank()
}

enum class MessageRole { USER, ASSISTANT, SYSTEM, TOOL }

data class ChatMessageUi(
    val id: String,
    val role: MessageRole,
    val content: String,
    val toolName: String? = null,
    val createdAt: Long
)

data class ChatSessionUi(
    val id: String,
    val projectId: String?,
    val agentProfileId: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long
)

data class ToolActivityUi(
    val name: String,
    val status: String,
    val detail: String,
    val at: Long
)
