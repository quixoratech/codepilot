# Final Architecture (Phase 4)

CodePilot AI — single-module Android app (`:app`), package `com.codepilot.ai`,
manual DI, filesystem-as-truth for project contents, Room for metadata.

## Layer map
```
ui/                  Compose screens + CodePilotViewModel (one UiState)
  screens/           Workspace, Settings, Terminal, Git, Browser, Mcp,
                     Plugins(+host), MiniApps, ToolsScreen(hub), AgentScreen
  editor/            CodeEditor (gutter, folds, diagnostics, smart typing)
  preview/           PreviewWebView (loopback server + SSH-forward URLs)
  theme/             Deep Cosmic (+Light), typography
viewmodel/           Single owner of Phase 1–3 + Phase 4 state/functions
domain/agent/        AgentOrchestrator (bounded loop), FileToolEngine (approval,
                     diff, backups, rollback), ToolRegistry, UnifiedDiff,
                     AgentModels, AgentPrompts
domain/provider/     4 adapters (ChatCompletions, Responses, Anthropic Messages,
                     OpenCode) behind ProviderAdapter/UserProviderApi;
                     SseParser, ProviderHttp (8 MB caps), ProviderUrls (HTTPS policy)
domain/git/          GitEngine — JGit operations, secret guards
domain/terminal/     SshRemoteEngine — JSch SSH + TOFU pins + port forwarding
domain/preview/      PreviewServer — 127.0.0.1-only static file server
domain/mcp/          McpClient — Streamable HTTP JSON-RPC
domain/plugin/       PluginManager — manifest validation, built-ins, bridge policy
domain/service/      ProjectFileService — strict UTF-8 I/O, search, move, ZIP
data/db/             Room v3: projects, chats(+windowed pagination), profiles,
                     editor tabs, agent runs, mcp_servers
data/preferences/    DataStore-backed settings/autosave/editor/Git/SSH/plugin prefs
data/security/       ApiKeyStore — AES-GCM + AndroidKeystore, memory-cached map
core/                PathSafety, TextTools(diff), RestrictedShell, EditorLogic
di/                  AppContainer — one-time manual wiring in Application
```

## Data & state flow (integrated view, Phase 4 verified)
- **Navigation**: Bottom bar Home·Projects·Agent·Tools; Workspace screen hosts
  project files + editor; Tools hub → Terminal/Git/Browser/MCP/Plugins/MiniApps/
  Settings. Browser deep-link from Workspace preview ("Open in Browser") selects
  the Browser section with the preview URL in a new tab. All state lives in the
  single ViewModel `UiState`, so section switches never lose drafts/history
  (editor tabs, terminal transcript, browser tabs, chat all persist in state).
- **Agent loop**: Orchestrator ⇄ ProviderAdapter (SSE) ⇄ ToolRegistry →
  FileToolEngine (PathSafety, backups, `UnifiedDiff`) → approvals via deferred
  → ViewModel timeline → persisted chat + run record. Phase 4: completion and
  failure messages always append the run's changed-files list; agent edits
  refresh the file tree, open editor tabs, and an open Git status.
- **Persistence**: files on disk are truth; Room holds projects/chats/profiles/
  tabs/runs/MCP servers; DataStore holds preferences; ApiKeyStore (separate,
  encrypted) holds provider keys, Git token, MCP tokens, SSH passwords.
  Editor tabs rehydrate on launch; interrupted agent runs are recovered at init.
- **Remote**: SSH engine (TOFU) for terminal + preview forwarding; MCP client
  for tool servers; providers over HTTPS. Local terminal is a stateless Kotlin
  interpreter (cwd-aware sessions) — python/node honestly reported unavailable.

## Key decisions (unchanged since Phase 1 definitions, extended)
Manual DI (no framework) keeps the graph inspectable; capability flags on
provider interfaces prevent false capability claims; every engine is a pure
Kotlin/Java library (JSch/JGit) — zero native code authored, zero mandatory
ARM64 dependency; preview server binds loopback only; destructive migration
still present pre-release (documented risk, see SECURITY_AUDIT).
