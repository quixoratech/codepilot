# Changelog

All notable changes to CodePilot AI are documented here.

## [1.0.0] — unreleased — Phase 4 final integration, audit & release prep

### Added

- **Release configuration**: versionName `1.0.0`; guarded release signing
  (`keystore.properties`/env, git-ignored); R8 minification + resource shrinking
  for release with keep rules (Room/serialization/JSch/JGit); stable artifact
  names `CodePilotAI-arm32-release.apk` / `CodePilotAI-arm32-debug.apk`;
  Android 12+ splash-screen theming.
- **Docs**: `PHASE4_FINAL_AUDIT`, `FINAL_ARCHITECTURE`, `FEATURE_STATUS`,
  `ARM32_RELEASE_VERIFICATION`, `PERFORMANCE_REPORT`, `SECURITY_AUDIT`,
  `TEST_REPORT`, `BUILD_AND_INSTALL`, `KNOWN_LIMITATIONS`.

### Fixed / hardened

- `allowBackup=false` (no backup of secret-bearing data); explicit network
  security config (cleartext only on loopback).
- Plugin WebView navigation/interception locked to the plugin's own folder.
- Chat history pagination (latest 200 + load-older); agent completion/failure
  messages list actually-changed files; Git status refresh after agent edits.
- ApiKeyStore in-memory cache; syntax-highlighter 256 KiB cap; diagnostics
  threshold 64 KiB; browser live-WebView cap of 3.

### Status

Source-complete, and now **built end-to-end in GitHub Actions**
(`docs/GITHUB_ACTIONS_BUILD.md`): 80/80 unit tests pass, debug APK signed,
release APK built (unsigned until signing secrets are configured), both
APKs aapt2-verified for armeabi-v7a + arm64-v8a. NOT production-ready until
the on-device smoke pass in `docs/BUILD_AND_INSTALL.md` succeeds.

### CI bring-up fixes (first real compilations)

- Version catalog `desugar_jdk_libs` version-ref mismatch.
- JSch: `com.jcraft.jsch:jsch` relocated on Maven Central → maintained fork
  `com.github.mwiede:jsch:0.2.26`; `TofuHostKeyRepository` rewritten to the
  real `HostKeyRepository` interface.
- APK renaming via finalize task (AGP 8.7 variant API unusable from Kotlin DSL).
- ~15 Kotlin compile fixes (imports, receivers, smart casts, TextRange,
  Sequence typing) and JUnit 4 `assertTrue` argument-order fixes in tests.
- `GitEngine.diffFile` reimplemented without `DiffFormatter` (cannot format
  working-tree diffs in JGit); release signing attached only when credentials
  exist.

## [0.3.0] — unreleased — Phase 3 advanced IDE features

### Added

- **Editor pro features** (`core/EditorLogic.kt`): smart typing (auto-close,
  type-over, Enter indent, pair expansion), bracket-match readout, code folding
  with offset mapping, diagnostics, find next/previous/replace + project-wide
  search UI, font-size + light/dark editor themes, autosave modes, strict
  UTF-8 errors, explorer move. Two latent Phase 1/2 compile errors fixed
  (missing `agentRunDao()` accessor; missing `Button` import).
- **Terminal**: local cwd-aware restricted interpreter (echo/wc/head/tail/mkdir/
  touch/cp/mv/`rm --confirm`, git subcommands via JGit; python/node honestly
  unavailable) and remote SSH mode (JSch, TOFU host-key pinning, streaming,
  Stop, Keystore password, remote-preview forwarding).
- **Git tab** (JGit): init/clone/status/diffs/stage/unstage/commit (pre-commit
  preview + secret-file refusal), branches, history, fetch/pull/push with
  confirmations, conflict guidance. Token encrypted, never logged/displayed.
- **Browser + preview**: tabs, back/forward/reload/home, error page, certificate
  refusal, external-open; loopback Kotlin preview server with start/stop/errors.
- **MCP**: Streamable-HTTP client (initialize/tools-list/tools-call/ping),
  Room-stored server configs, diagnostics, mandatory two-step call confirmation.
  Stdio transport explicitly unsupported (documented).
- **Plugins/mini-apps**: local catalog, manifest validation, permission-gated
  sandboxed WebView bridge; built-in JSON Tool, Regex Tester, Text Tools.
- **Tests**: 34 new unit tests written (editor logic, shell sessions, preview
  server, MCP parsing, plugin manifests/policy, JGit engine incl. secret guard)
  — **written, not run** (no JDK in sandbox). Static verification: 544 PASS.

### Not yet done / not tested

- No APK built, nothing compiled, no live SSH/Git-host/MCP interactions
  (see `docs/PHASE3_TEST_REPORT.md`). JGit-on-Android behaviour is the top
  first-build risk. Phase 4 not started.

## [0.2.0] — unreleased — Phase 2 autonomous agent engine

### Added

- **Agent orchestrator** (`domain/agent/AgentOrchestrator.kt`): bounded loop with hard
  tool-round cap, per-turn timeouts, one pre-output retry, context pruning,
  cancellation, and a visible plan (understand → inspect → plan → execute → review →
  validate → report). Sessions/runs persist in Room v2 (`agent_runs`); runs left
  RUNNING by process death are marked INTERRUPTED on launch with a chat note.
- **File tools with backups/rollback** (`FileToolEngine`, `ToolRegistry`,
  `UnifiedDiff`): list/read/search/create/edit/delete/rename/mkdir/inspect/diff/
  apply-patch/rollback/validate — path-confined, size-capped, multi-file patches
  verified before writing, every mutation backed up with a manifest for rollback.
- **Provider adapters**: Chat Completions + SSE (OpenAI/DeepSeek/bridges), Responses
  (Codex-compatible), Anthropic Messages, OpenCode-server HTTP; unified
  `ChatTurnRequest`/`AiChunk` model; real `testConnection()` probes. No vendor CLI
  is ever executed on-device.
- **Approval safety flow**: writes/deletes pause with a diff preview
  (approve/reject), execution timeline + tool activity, streaming drafts,
  thinking output, Stop/Resume.
- **Credentials**: API keys encrypted via Android Keystore AES-GCM
  (`data/security/ApiKeyStore.kt`); never in Room/DataStore/logs/UI.
- **Settings**: approval toggle, max-tool-rounds bound (8/16/24), per-profile
  API-key save/clear + connection test.
- **Tests**: UnifiedDiff, FileToolEngine (incl. rollback), provider parsing/URL
  policy, and orchestrator tests with a scripted fake provider — **written, not run**
  (no JDK in the sandbox). Static verification now 381 checks passing.

### Not yet done / not tested

- No APK built, no live provider called, no device run (see
  `docs/PHASE_2_REPORT.md`). Git/GitHub, remote terminal/Linux, MCP/plugins,
  mini-apps and Connect-to-PC remain Phase 3.

## [0.1.0] — 2026-12-29 — Phase 1 foundation + local IDE

### Added

- **Research & design docs**: `docs/ANTIGEM_RESEARCH.md` (upstream AntiGem, Agent,
  Plugins, Mini Apps, Languages), `docs/LICENSING.md` (original implementation, MIT),
  `docs/ARCHITECTURE.md`, `docs/ARM32_COMPATIBILITY.md`, `docs/PHASE_1_REPORT.md`.
- **Android app foundation**: Gradle/Kotlin/Compose (Material 3) project, manual DI
  (`AppContainer`), Deep Cosmic dark-first theme with accent choices, launcher icon,
  bottom-navigation shell (Home/Projects/Agent/Settings + Workspace).
- **Local IDE** (fully offline, Kotlin/Java only):
  - Project create/list/open/delete with Web/Kotlin-notes/Empty templates; projects in
    app-private storage with `.codepilot.json` metadata.
  - File explorer: create file/folder, rename, delete with confirmation, expand/collapse.
  - Multi-tab editor: line numbers, span-only offline syntax highlighting
    (Kotlin/Java/JS/TS/Python/HTML/CSS), undo/redo, save + autosave, dirty state,
    line/column readout, find & replace, unsaved-changes diff (LCS with size guard).
  - HTML/CSS/JS preview via a single restricted WebView (no JS bridges).
  - Streaming ZIP export + system share sheet; ignored folders excluded.
  - Restricted local command interpreter (`ls/cat/grep/find/pwd`, path-confined) as a
    domain service behind `ExecutionProvider` (no terminal UI in Phase 1).
- **Persistence**: Room (`projects`, `chat_sessions`, `chat_messages`, `agent_profiles`,
  `editor_tabs`) + DataStore settings. No API keys are stored in Phase 1.
- **Agent UI shell**: provider profiles (OpenAI-compatible, Claude, OpenCode, Codex,
  DeepSeek, Antigravity-compatible, remote execution), per-project chat sessions,
  persisted messages, tool-activity panel, stop control. Sending a message returns an
  honest “adapter in Phase 2” status — no fake AI output, no network calls.
- **Provider interfaces**: `AIProvider`, `AgentBackend`, `AgentSessionHandle`,
  `AgentTool`, `ExecutionProvider`, `WorkspaceProvider`, `GitProvider`, `PluginProvider`
  with explicit `ProviderCapabilities`.
- **ARM32 build configuration**: `armeabi-v7a` primary ABI filter (+ `arm64-v8a`
  secondary), `minSdk 24`, no native libraries, no Termux/root/Linux requirement.
- **Tests & verification**: JUnit unit tests for `PathSafety`, `TextSearch`/`TextDiff`,
  `RestrictedShell` (written, **not yet run** — no JDK in the Phase 1 sandbox);
  `scripts/verify_static.py` stdlib static verification (**231 checks, passing**).

### Known limitations (Phase 1)

- **No APK has been built yet** (no JDK/Android SDK/Gradle or dependency network in the
  build sandbox; Gradle wrapper JAR must be generated on a dev machine). Compilation
  and on-device behaviour are **NOT TESTED** — see `docs/PHASE_1_REPORT.md`.
- Live AI adapters, Git/GitHub operations, remote terminal/Linux, MCP/plugins,
  mini-apps, browser automation and Connect-to-PC are Phase 2/3 work.
- Switching projects discards tabs with unsaved, not-yet-autosaved changes (save first);
  re-opening the same project preserves its tabs.
- Editor files are capped at 1 MiB; binary files cannot be opened as text.
