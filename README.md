# CodePilot AI

An **ARM32-first Android autonomous coding IDE**, inspired by the architecture and
workflows of [AntiGem](https://github.com/antigem/antigem) and reimplemented originally
for devices like the MediaTek Helio G50 (ARMv8 CPU, **32-bit Android userspace**, ~3 GB RAM).

> **Phase 4 (final) status:** integration/performance/security audit complete.
> **GitHub Actions now builds the app end-to-end** (`.github/workflows/android-build.yml`):
> 80/80 unit tests pass; `CodePilotAI-arm32-debug.apk` (signed) and
> `CodePilotAI-arm32-release.apk` (unsigned until signing secrets are added) are
> built and downloadable as run artifacts — no PC needed
> (see `docs/GITHUB_ACTIONS_BUILD.md`). Both APKs are verified armeabi-v7a +
> arm64-v8a (aapt2). On-device runtime behaviour remains **unverified** until
> the smoke checklist in `docs/BUILD_AND_INSTALL.md` is run on a real phone.
>
> **Phase 2 status:** the autonomous agent engine (orchestrator, provider adapters for
> Chat Completions / Responses / Anthropic Messages / OpenCode-server, approval-gated
> backed-up file tools with rollback), unified streaming chat, encrypted API-key
> storage and session recovery are implemented in source. **No APK has been built and
> no live provider has been called yet** — the sandbox has no JDK/Android SDK and no
> dependency network (see `docs/PHASE_1_REPORT.md` / `docs/PHASE_2_REPORT.md`).
> Build and test with the instructions below; do not treat any feature as
> device- or provider-verified until tested there.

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
- **Autonomous agent (Phase 2)** — bounded orchestrator (inspect → plan → tools →
  review diff → validate → report, hard step/timeout bounds, one retry on transient
  failures), streaming unified chat across OpenAI-compatible / DeepSeek / Claude /
  Codex-compatible (Responses) / OpenCode-server / bridge profiles, project-scoped
  file tools with backups + rollback, approval prompts with diffs for writes/deletes,
  task plan + execution timeline, API keys encrypted in the Android Keystore, a real
  "Test connection" probe, and interrupted-run recovery marking. Vendor CLIs are
  **never** run on-device; OpenCode/Antigravity go through user-run servers/bridges.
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

- **Phase 1:** research, foundation, local IDE, editor, preview, database,
  agent shell, ARM32 build configuration. ✔
- **Phase 2:** autonomous agent core — unified chat, HTTPS provider adapters,
  tools with approval, planning/diffs/rollback, session history. ✔ (unbuilt)
- **Phase 3:** editor pro features, terminal (local + SSH remote), Git,
  browser + preview server, MCP, plugins/mini-apps. ✔ (unbuilt)
- **Phase 4 (final):** full audit, integration fixes, performance/security
  hardening, ARM32 release verification (config-level), release prep, final
  docs. ✔ ← *current; source-complete 1.0.0, pending first real build*

## Licensing

CodePilot AI is an **original implementation** under the **MIT License** (see `LICENSE`).
No AntiGem (GPL-3.0) source code, assets, or branding are included; AntiGem is
acknowledged as design inspiration only. See `docs/LICENSING.md`.
