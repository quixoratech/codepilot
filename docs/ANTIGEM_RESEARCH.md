# AntiGem Research Document

**Purpose:** Understand the real architecture, workflows, and feature set of
[AntiGem](https://github.com/antigem/antigem) so that **CodePilot AI** can reproduce
equivalent *functionality* for **ARM32 (armeabi‑v7a) Android** devices, adapted to run
without a local Linux/Go bridge.

**Method:** Direct source inspection of the cloned repositories below (commit
`3cf6d104…` era of `main`), plus official docs at <https://antigem.github.io/>.
No facts below are invented; every claim is tied to a real file path inspected in
this session or to the official documentation.

**Repositories inspected (shallow clones, this session):**

| Repo | What it is | Key relevance |
| --- | --- | --- |
| `antigem/antigem` | Main Android app + Gradle multi‑module build | App architecture, agents, editor, terminal, browser, mini‑apps, plugins, settings |
| `antigem/antigem_agent` | Standalone Rust agent core (ACP) | Portable, host‑independent orchestration; explicitly supports "a 32‑bit phone with no Linux environment" |
| `antigem/antigem_plugins` | Plugin/extension examples | MCP tool + skill packaging format |
| `antigem/antigem_mini_apps` | Mini‑app examples | HTML/CSS/JS app sandbox |
| `antigem/antigem_languages` | Community translations | i18n structure |

> Note: `antigem_agent` is a **Rust** project requiring Rust 1.85+ and a native C
> toolchain; the `agy_ide_bridge` in `antigem/antigem` is a **Go** project (Go 1.26.x).
> Neither is ARM32‑native today — see [ARM32 findings](#arm32-compatibility-findings).

---

## 1. Main Android application architecture

- **Language/build:** Kotlin, Jetpack Compose, Gradle Kotlin DSL. `compileSdk = 37`,
  `minSdk = 24`, `targetSdk = 28`, `largeHeap = true`
  (`app/build.gradle.kts`). (targetSdk 28 keeps broad device compatibility; the app
  is intentionally conservative on target SDK.)
- **UI toolkit:** Custom Miuix KMP compose library
  (`top.yukonga.miuix.kmp:miuix-*`), plus standard `androidx.compose.material3`
  (`gradle/libs.versions.toml`). Navigation uses AndroidX **Navigation3**
  (`androidx.navigation3:*`) — a newer nav API.
- **ABI split:** `ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }` for normal
  builds, `"x86_64"` for `-Pabi=x86_64` (`app/build.gradle.kts:94`). **The Kotlin app
  itself is compiled for armeabi‑v7a**, but the Go bridge and most agents are not (see §25).
- **Module layout:** multi‑module Gradle:
  - `app/` — Android application (UI, agents, terminal, browser, mini‑apps, settings).
  - `chat-engine/`, `chat-models/` — chat/agent domain + model classes.
  - `analytics-core/`, `i18n-core/`, `pet-engine/` — shared libraries.
  - `buildSrc/` — custom Gradle plugins (`ReleaseConfig`, `GuideWriter`,
    `generateSettingsIndex`, `CheckVersionJsonTask`).
  - `agy_ide_bridge/` — **Go** bridge (the local server the app talks to).
  - `netcap/` — **Go** network interceptor engine (~7.5 MB, downloaded on demand).
  - `termux-am`, `termux-terminal-emulator` — vendored Termux terminal libraries (submodules).
- **Application class:** `AntiGemApplication` (package `ai.antigem`). Hosts WorkManager
  config, DataStore, the Go bridge lifecycle, and crash handling (`app/.../crash/`).
- **Lifecycle/data:** MVVM‑style with `ViewModel`s and `StateFlow`s. Domain models in
  `chat-models/`, agents in `app/.../data/agent/`.

---

## 2. Kotlin & Jetpack Compose implementation

- Strong MVVM: each agent defines an `AgentChatBackend` interface
  (`app/src/main/java/ai/antigem/data/agent/AgentChatBackend.kt`) exposing
  `conversations: StateFlow<List<Conversation>>`, `messages`, `isStreaming`,
  `runningCommands`, `queueTurn`, plus methods `startNewChat`, `selectConversation`,
  `sendMessage`, `stopStreaming`, `deleteConversation`, `forkConversation`,
  `interruptForQueue`, `retryConnections`, `onAppForegrounded`.
- Compose screens under `app/src/main/java/ai/antigem/ui/` (e.g. `ui/chat`,
  `ui/ide`, `ui/editor`, `ui/browser`, `ui/agents`, `ui/settings`, `ui/files`).
- Settings is generated: a Gradle task `generateSettingsIndex` scans `@SearchableSetting`
  tags and writes `GeneratedSettingsIndex.kt` + a guide (`AGENTS.md` describes this).

---

## 3. AI agent backend architecture

The app does **not** implement agent logic in Kotlin. Instead:

```
AntiGem Android app (Compose)
        │ HTTP / WebSocket  (localhost:1234)
        ▼
agy_ide_bridge  (Go)            Antigravity hub (localhost:1235)
  Git · files · plugins          agy --hub (Google's agy CLI)
  starts & supervises agents ──► JSON-RPC (stdio) to each CLI:
        │                          • Claude Code  (one process per chat)
        │                          • OpenCode     (opencode serve)
        │                          • Codex        (codex app-server)
        └─ stream-json / HTTP+SSE ► DeepSeek Harness (dsh, one shared process)
```

- The Go **bridge** (`agy_ide_bridge/main.go`) is the local control plane: it spawns the
  agent CLIs, proxies their JSON‑RPC/stdio streams, and exposes file, git, plugin and
  command APIs to the app over localhost HTTP/WS.
- `AgentChatBackend.bridgeCommands(...)` (`data/agent/BridgeCommands.kt`) subscribes to
  running commands via an OkHttp SSE/callback flow keyed by `session_id`.
- `AgentKind` enum (`chat-models/.../AgentKind.kt`):
  `AGY, CLAUDE, OPENCODE, CODEX, DSH, LOCAL`. `LOCAL` = on‑device LiteRT‑LM model
  (plain chat, no tools).
- `antigem_agent` (Rust) provides a **portable** core ("ACP") that is host‑independent
  and explicitly targets "an Android chat on a 32‑bit phone with no Linux environment".
  It is built around **OpenAI‑compatible Chat Completions** first, with Rust‑owned SQLite,
  and an approval model (reads allowed in approved roots; edits/commands/external transfers
  ask first). This is the most relevant upstream design for an ARM32‑first CodePilot.

---

## 4–10. Unified chat, agent switching, and the five agent integrations

- **Unified chat:** One conversation list, per‑agent backends selected by `agent` field on
  `Conversation`. Streaming, tool cards with diffs, approvals, plan mode, subagents,
  images, costs, slash commands (`README.md` "Chat and voice").
- **Agent switching & sessions:** `selectConversation(id)`, `startNewChat(draft)`,
  `forkConversation`. Per‑project sessions are supported; `ChatSessionStore.kt`,
  `PinnedChatsStore.kt`, `HiddenChats.kt`.
- **Antigravity (`agy`):** Google's CLI on a Google plan; live quota, security presets,
  cloud agents; hub on `localhost:1235` (`data/agent/agy/AgyChatBackend.kt`).
- **Claude Code (`claude`):** Anthropic CLI; Claude plan or Console, or OpenRouter/Kimi/
  DeepSeek/GLM with own key. One process per chat.
- **OpenCode (`opencode`):** Open‑source agent; 200+ providers, local models (Ollama/LM
  Studio), free models. `opencode serve` shared process.
- **Codex (`codex`):** OpenAI `codex` CLI; ChatGPT account; plan mode, `/review`.
- **DeepSeek Harness (`dsh`):** DeepSeek's `dsh`; 24 built‑in providers or custom
  OpenAI/Anthropic/Gemini endpoint. **README states it is "In the normal (arm64) app for
  now"** — i.e. not ARM32‑ready upstream.

> None of these CLIs run on a plain ARM32 userspace. They need the arm64 Termux
> bootstrap / Go bridge. CodePilot AI therefore reproduces their *capabilities* via
> **provider‑independent HTTPS adapters** (see Part 7 of the master prompt), not by
> bundling the CLIs.

---

## 11. Agent execution & communication bridge

- Go bridge (`agy_ide_bridge`) is the executable that makes agents work locally. It is
  cross‑compiled for `arm64` and `x86_64` only (`netcapArch = if (isX86) "amd64" else "arm64"`).
- The app communicates with it over **localhost HTTP + WebSocket**, with SSE for streaming.
- For ARM32, CodePilot AI replaces this with direct HTTPS to provider endpoints (or an
  optional remote execution backend) — no local bridge binary required.

---

## 12–14. Linux / Termux, terminal, editor

- **Linux env:** "Termux inside, not a Termux fork." Uses Termux terminal libraries +
  bootstrap + packages, rewritten for its own path (no proot). `pkg install`, Python,
  Node, Git, Go. Optional **Ubuntu chroot** for rooted phones (`docs/chroot.md`).
- **Terminal:** Vendored `termux-terminal-emulator` + `termux-am`. Reads
  `~/.termux/font.ttf`, `~/.termux/colors.properties`.
- **Editor:** Touch‑friendly editor with diffs, commit/pull/push, GitHub sign‑in
  (`docs/.../editor-and-git/`). CodeMirror‑style web editor is the upstream approach for
  syntax highlighting inside a WebView. CodePilot AI implements an offline, lightweight
  Compose highlighter for ARM32 performance (see `ARM32_COMPATIBILITY.md`).

---

## 15. Git integration

- Local git via the Termux package; bridge exposes git file ops. GitHub sign‑in
  (`data/github/`), pull‑request viewing, auth management.
- On ARM32 without Termux, CodePilot AI provides a **lightweight Git UI** backed by either
  (a) an optional bundled `git` binary (jniLibs, arm32) or (b) a remote execution backend.
  Phase 1 ships the *Git UI shell* and repository metadata; full clone/commit is wired via
  the `GitProvider` interface (Phase 3).

---

## 16–17. Built‑in browser & browser automation / MCP

- **Browser:** WebView‑based; project preview, URL nav, responsive preview, reload, file
  uploads, link handling (`README` "Browser").
- **Automation / MCP:** Built‑in MCP servers (browser, terminal, phone, notes, themes,
  pets…). Plugins expose MCP tools via `worker.js`; skills are Markdown in `skills/`.
  `extension_docs/mcp.md`, `extension_docs/skills.md`. Playwright/Puppeteer can drive the
  browser. A safe, permission‑controlled interface is required (CodePilot enforces
  explicit permission grants before any automation).

---

## 18–19. Plugin architecture & mini‑apps

- **Plugins:** ZIP or GitHub repo install; `manifest.json` + optional `worker.js` +
  `skills/*.md`. SDK in `extension_docs/README.md`. Plugins add MCP tools and skills.
  **Untrusted plugins are never auto‑executed.**
- **Mini‑apps:** HTML/CSS/JS apps running in a sandbox. SDK = `app/src/main/assets/miniapp-sdk/`
  (`core.js`, `net.js`, `threads.js`, `ui.css`, `idb.js`, `worker-core.js`). Features:
  install/launch/uninstall, isolated `localStorage`, permission management, responsive
  rendering (`mini_app_docs/`).

---

## 20. Pets & customization

- Floating companion ("Gemmy"), light animations, themes (light/dark/custom), accent
  colors, drawn wallpapers, community languages, reduced‑motion option
  (`docs/power-features/pets/`, `pet-engine/`).

---

## 21–22. PC connectivity & project storage

- **Connect to PC:** SPAKE2 pairing over plain HTTP, SSH tunnel with host‑key pinning,
  mDNS discovery (`_antigem-pc._tcp`), pairing port 1250 (`docs/connect-to-pc-protocol.md`).
  Phone uses the PC's bridge agents through the tunnel.
- **Storage/backup:** Project backups (`assets/bin/backup_projects`, `restore_projects`),
  environment backups, data protection against accidental uninstall
  (`docs/power-features/backups/`).

---

## 23–24. Application settings & Android ABI / native requirements

- ~100 settings pages with a generated search index; DataStore‑backed.
- **ABI / native requirements (critical):**
  - App Kotlin: armeabi‑v7a **+** arm64‑v8a + x86_64 (compile‑time).
  - Go bridge: **arm64 + x86_64 only** (no arm32 binary built).
  - `netcap` engine: arm64 + amd64 only.
  - Termux bootstrap: arm64‑based.
  - **DeepSeek Harness: arm64‑only.**
- **Build tools required upstream:** JDK 21, Android SDK API 37, NDK 27.1.12297006,
  Go 1.26.5+, Rust 1.85+.

---

## 25. ARM32 compatibility findings

| Component | ARM32 status upstream | Implication for CodePilot AI |
| --- | --- | --- |
| Kotlin app (Compose UI) | Compiles for armeabi‑v7a | ✅ Reuse the pattern; make ARM32 the **primary** ABI |
| Go `agy_ide_bridge` | arm64/x86_64 only | ❌ Cannot bundle on ARM32 → use HTTPS provider adapters |
| `netcap` engine | arm64/amd64 only | ❌ Drop or make optional remote |
| Termux bootstrap | arm64 | ❌ Do not assume; keep local IDE Kotlin‑native |
| DeepSeek Harness CLI | arm64‑only | ❌ Provide via cloud provider adapter instead |
| Agent CLIs (agy/claude/opencode/codex/dsh) | Need Linux/arm64 | ❌ Reproduce capability via cloud APIs + optional remote exec |
| `antigem_agent` (Rust/ACP) | Portable core, targets 32‑bit phone w/o Linux | ✅ Adopt the *provider‑independent orchestration* design, reimplemented in Kotlin |
| Mini‑app JS SDK | Pure JS | ✅ Reuse concept (HTML/CSS/JS sandbox) |
| Plugins/MCP skills | Markdown + JS | ✅ Reuse concept, permission‑gated |

**Bottom line:** AntiGem's *agent execution* is fundamentally ARM64/Linux‑bound. The app
shell is ARM32‑capable but depends on the arm64 bridge for any real agent work. CodePilot
AI inverts the priority: the **core Android IDE is ARM32‑native and fully functional
offline**; AI agents run through **provider‑independent Kotlin adapters over HTTPS**, with
an **optional remote execution backend** for Linux/terminal needs. This is exactly the
hybrid architecture in Part 7 of the master prompt.

---

## 26. Build & release pipeline

- Gradle Kotlin DSL, multi‑module. `scripts/build_all_apks.sh` builds `arm64`, `x86_64`,
  `chroot` variants. Version gating via `version.json` + `CheckVersionJsonTask`.
- Release assets are APKs; in‑app updater downloads the matching ABI.
- CodePilot AI keeps a single‑module (extendable) Gradle build with explicit armeabi‑v7a
  primary + arm64‑v8a secondary ABI, no NDK bridge, no Rust/Go in the app.

---

## Features that can be reproduced locally (ARM32)

- Project management, file operations, multi‑tab editor with syntax highlighting.
- Search/replace, line numbers, undo/redo, file explorer, project navigation.
- Save/autosave, ZIP export, HTML/CSS/JS preview (WebView).
- Database persistence (Room), settings (DataStore).
- Agent **UI** shell: chat history, session list, agent selector, task progress, tool
  activity, stop button, agent settings.
- Mini‑app framework (HTML/CSS/JS sandbox), plugin/skill registry (UI + permission model).
- Theme/customization, reduced motion, localization scaffolding.
- Unified chat UI bound to provider‑independent `AIProvider` adapters (text completion
  over HTTPS) — real, testable without proprietary CLIs.

## Features requiring remote execution

- Full Linux terminal / shell (unless a tiny bundled arm32 shell is provided).
- Large builds, Android compilation, automated testing of native code.
- Running the proprietary agent CLIs (agy/claude/opencode/codex/dsh) unchanged.
- Network interceptor engine (arm64/amd64 only).

## Features requiring third‑party provider accounts

- Antigravity (Google plan), Claude (Anthropic/OpenRouter/etc.), OpenAI Codex,
  DeepSeek, custom OpenAI‑compatible endpoints. CodePilot stores keys in DataStore
  **never in source**, and works without any key for local IDE use.

## Features that cannot be reproduced without a compatible backend

- Native execution of the upstream Go bridge / Rust agent on ARM32 (binaries not built).
- 1:1 parity with `dsh` on ARM32 (arm64‑only upstream).
- Cloud‑only features (Antigravity cloud agents) without the corresponding account/backend.

---

## Licensing obligations

- AntiGem (`antigem`) is **GPL‑3.0**. `antigem_agent` is **GPL‑3.0‑or‑later**. Both are
  strong copyleft. See `docs/LICENSING.md` for how CodePilot AI complies: CodePilot AI is
  **independently implemented** (clean Kotlin, original UI, CodePilot branding) and does
  **not** copy or modify GPL source. Where we adopt a *design* (provider‑independent
  orchestration, MCP/skill format, mini‑app sandbox), it is reimplemented from specification.

---

## Implementation recommendations (Phase 1 → 4)

1. **Primary ABI `armeabi-v7a`, secondary `arm64-v8a`.** No NDK bridge, no Go/Rust in app.
2. **Provider‑independent orchestration** (`AIProvider`, `AgentBackend`, `AgentSession`,
   `AgentTool`, `ExecutionProvider`, `WorkspaceProvider`, `GitProvider`, `PluginProvider`)
   with explicit capability flags (`supportsStreaming`, `supportsTools`, `supportsRemote`).
3. **Local IDE in pure Kotlin/Compose**; lightweight offline syntax highlighter (no WebView
   for editing) to save RAM on 3 GB devices.
4. **WebView only for preview** (HTML/CSS/JS) with locked‑down settings (JS optional,
   no file access beyond project, safe origin handling).
5. **DataStore for secrets**, Room for projects/files/sessions. Path‑traversal protection
   on every file op. User approval before destructive ops and before any upload.
6. **Optional remote execution** behind an interface; never required for local IDE use.
7. Phased delivery exactly as the master prompt specifies (Phase 1 now; 2/3/4 later).
