# CodePilot AI

An **ARM32-first Android autonomous coding IDE**, inspired by the architecture and
workflows of [AntiGem](https://github.com/antigem/antigem) and reimplemented originally
for devices like the MediaTek Helio G50 (ARMv8 CPU, **32-bit Android userspace**, ~3 GB RAM).

> **Phase 1 status:** the local IDE, agent UI shell, persistence and ARM32 build
> configuration are implemented in source. **No APK has been built yet** — the sandbox
> used for this phase had no JDK/Android SDK and no network to Google/Maven/Gradle
> (see `docs/PHASE_1_REPORT.md` for the exact build/testing evidence). Build it with the
> instructions below; do not treat any feature as device-verified until tested there.

## What works offline in Phase 1 (implemented in code)

- **Projects** — create (Web / Kotlin-notes / Empty templates), list, open, delete;
  stored in app-private files with a `.codepilot.json` metadata file per project.
- **File explorer** — folder/file creation, rename, delete with confirmation,
  expand/collapse, sizes.
- **Editor** — multiple tabs, line numbers, offline syntax highlighting
  (Kotlin/Java/JS/TS/Python/HTML/CSS), undo/redo, save + autosave, dirty indicators,
  cursor line/column, find & replace (case-sensitive toggle), unsaved-changes diff viewer.
- **Preview** — single WebView rendering the project's `index.html` with its local
  CSS/JS, no server needed.
- **ZIP export** — stream-export a project and share it via the system share sheet
  (`.git`/`node_modules`/`build` excluded).
- **Restricted local shell (domain layer)** — whitelisted `ls/cat/grep/find/pwd`
  confined to the project. There is no terminal UI in Phase 1 and it is **not** a Linux
  distribution.
- **Agent UI shell (Phase 1)** — provider profiles for OpenAI-compatible, Claude,
  OpenCode, Codex, DeepSeek, Antigravity-compatible and remote execution kinds; chat
  history and sessions persisted locally; tool-activity visibility; stop control.
  Sending a message honestly reports that live adapters arrive in Phase 2 — **no AI
  requests are made and no fake answers are generated in Phase 1.**
- **Settings** — Deep Cosmic accent colour, reduced motion, autosave and
  delete-confirmation toggles, provider endpoint/model fields (no API keys are
  stored in Phase 1).

## Hard constraints (by design)

- Primary ABI **`armeabi-v7a`** (arm64-v8a secondary); nothing assumes a 64-bit runtime.
- No root, no Termux, no bundled Linux/ARM64 binaries, no external PC needed for editing.
- No mandatory paid API, credit card, or hosting; the app is fully useful offline.
- Local file operations are Kotlin/Java (`java.io`, `java.util.zip`) confined by
  `PathSafety` to the project folder.
- Provider-independent interfaces (`AIProvider`, `AgentBackend`, `AgentSessionHandle`,
  `AgentTool`, `ExecutionProvider`, `WorkspaceProvider`, `GitProvider`, `PluginProvider`)
  with explicit capability flags — streaming/tool-calling are never assumed.

## Tech stack

Kotlin · Jetpack Compose (Material 3) · MVVM (single StateFlow ViewModel) · Room ·
DataStore · Coroutines/Flow · manual DI (`AppContainer`) · one preview WebView ·
JUnit for the pure-Kotlin core. No native runtimes (Go/Rust/Node) in the APK.

## Building (on a machine with the Android toolchain)

Prerequisites: **JDK 17**, **Android SDK platform 35 + build-tools 35**, network access
to Google Maven/Maven Central for the first sync.

```bash
# 1) Generate the Gradle wrapper (only needed once; the JAR is not in git):
gradle wrapper --gradle-version 8.9 --distribution-type bin

# 2) Static checks that need no toolchain:
python3 scripts/verify_static.py

# 3) Unit tests + assemble:
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug        # debug APK (armeabi-v7a + arm64 filters apply)
./gradlew :app:assembleRelease      # release APK (configure signing before distributing)
adb install app/build/outputs/apk/debug/app-debug.apk
```

Then run the ARM32 checklist in `docs/ARM32_COMPATIBILITY.md` on a real 32-bit device
or emulator image.

## Repository layout

```
app/                 Android app (Compose, Room, DataStore)
docs/
  ANTIGEM_RESEARCH.md      Upstream research (repos, architecture, ARM32 findings)
  ARCHITECTURE.md          CodePilot architecture as implemented
  ARM32_COMPATIBILITY.md   ARM32 constraints, budget, device checklist
  LICENSING.md             Original-implementation / MIT stance, GPL notes
  PHASE_1_REPORT.md        Evidence-based Phase 1 completion report
scripts/verify_static.py   Stdlib-only static verification (231 checks)
```

## Roadmap (controlled phases — not started early)

- **Phase 1 (this):** research, foundation, local IDE, editor, preview, database,
  agent shell, ARM32 build configuration. ← *current*
- **Phase 2:** autonomous agent core — unified chat, first tested HTTPS provider
  adapters, tools with approval, planning/diffs/rollback, session history.
- **Phase 3:** Git/GitHub, remote Linux workspace + terminal UI, MCP, plugins,
  mini-apps, browser-agent bridge, Connect-to-PC.
- **Phase 4:** performance/security audit, compatibility testing, fixes, release.

## Licensing

CodePilot AI is an **original implementation** under the **MIT License** (see `LICENSE`).
No AntiGem (GPL-3.0) source code, assets, or branding are included; AntiGem is
acknowledged as design inspiration only. See `docs/LICENSING.md`.
