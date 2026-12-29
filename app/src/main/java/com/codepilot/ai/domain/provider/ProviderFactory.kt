package com.codepilot.ai.domain.provider

import com.codepilot.ai.domain.model.AgentKind
import com.codepilot.ai.domain.model.AgentProfileUi

/**
 * Maps a saved profile (+ its KeyStore-held API key, if any) to a concrete
 * adapter. The dialect is chosen by the profile kind:
 *
 *  - OPENAI_COMPATIBLE / DEEPSEEK_COMPATIBLE → Chat Completions (SSE)
 *  - CLAUDE_COMPATIBLE                       → Anthropic Messages
 *  - CODEX_COMPATIBLE                        → OpenAI Responses
 *  - OPENCODE                                → OpenCode server (remote process)
 *  - ANTIGRAVITY_COMPATIBLE / REMOTE_EXECUTION → Chat-Completions bridge endpoint
 *    supplied by the user (e.g. a Connect-to-PC bridge); never a local binary.
 *
 * API access never implies CLI compatibility: no adapter here runs a vendor
 * CLI on-device. Where a vendor tool is a Linux binary (Claude Code, Codex
 * CLI, OpenCode CLI, Antigravity), it remains a remote/Phase 3 concern.
 */
object ProviderFactory {

    fun create(profile: AgentProfileUi, apiKey: String, http: ProviderHttp): AIProvider =
        when (profile.kind) {
            AgentKind.OPENAI_COMPATIBLE,
            AgentKind.DEEPSEEK_COMPATIBLE,
            AgentKind.ANTIGRAVITY_COMPATIBLE,
            AgentKind.REMOTE_EXECUTION -> ChatCompletionsAdapter(profile, apiKey, http)

            AgentKind.CLAUDE_COMPATIBLE -> AnthropicAdapter(profile, apiKey, http)

            AgentKind.CODEX_COMPATIBLE -> ResponsesAdapter(profile, apiKey, http)

            AgentKind.OPENCODE -> OpenCodeAdapter(profile, apiKey, http)
        }

    fun defaultBaseUrl(kind: AgentKind): String = when (kind) {
        AgentKind.OPENAI_COMPATIBLE -> ChatCompletionsAdapter.defaultBaseFor(kind)
        AgentKind.DEEPSEEK_COMPATIBLE -> ChatCompletionsAdapter.defaultBaseFor(kind)
        AgentKind.CLAUDE_COMPATIBLE -> AnthropicAdapter.DEFAULT_BASE
        AgentKind.CODEX_COMPATIBLE -> "https://api.openai.com/v1"
        AgentKind.OPENCODE -> OpenCodeAdapter.DEFAULT_BASE
        AgentKind.ANTIGRAVITY_COMPATIBLE -> ""
        AgentKind.REMOTE_EXECUTION -> ""
    }

    fun defaultModel(kind: AgentKind): String = when (kind) {
        AgentKind.OPENAI_COMPATIBLE -> ChatCompletionsAdapter.defaultModelFor(kind)
        AgentKind.DEEPSEEK_COMPATIBLE -> ChatCompletionsAdapter.defaultModelFor(kind)
        AgentKind.CLAUDE_COMPATIBLE -> AnthropicAdapter.DEFAULT_MODEL
        else -> ""
    }

    /** One-line, UI-safe capability summary. Never overclaims untested surfaces. */
    fun capabilitySummary(kind: AgentKind): String = when (kind) {
        AgentKind.OPENAI_COMPATIBLE, AgentKind.DEEPSEEK_COMPATIBLE ->
            "Streaming + function/tool calling via Chat Completions. Requires a configured endpoint (and key unless loopback)."
        AgentKind.CLAUDE_COMPATIBLE ->
            "Streaming + tool use via Anthropic Messages API. The Claude Code CLI is not run on-device."
        AgentKind.CODEX_COMPATIBLE ->
            "Streaming + function calling via the Responses API. The Codex CLI is not run on-device."
        AgentKind.OPENCODE ->
            "Talks HTTP to your own `opencode serve` process. OpenCode tools run server-side; CodePilot tools are not delegated."
        AgentKind.ANTIGRAVITY_COMPATIBLE ->
            "Expects a user-run bridge exposing Chat Completions. Antigravity binaries are never installed on-device."
        AgentKind.REMOTE_EXECUTION ->
            "Expects a user-run remote bridge exposing Chat Completions for sandboxed execution."
    }
}
