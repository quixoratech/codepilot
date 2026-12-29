# Phase 1 Report — CodePilot AI (ARM32-first local IDE)

**Date:** 2026-12-29 · **Phase:** 1 of 4 · **Branch:** `arena/b04a15b8-codepilot`
(base: `main` @ `3cf6d10`)

> **Evidence rule for this report:** “Implemented” means real source code exists in the
> repository. It does **not** mean compiled, run, or device-tested. Anything not actually
> executed is marked **NOT TESTED**. No APK exists — see “Build result”.

---

## 1. Research (Part 1) — complete

Shallow clones were inspected at `/tmp/antigem-main`, `/tmp/antigem_agent`,
`/tmp/antigem_plugins`, `/tmp/antigem_mini_apps`, `/tmp/antigem_languages` (research only;
nothing copied into this repository).

Deliverables:

| Document | Contents |
| --- | --- |
| `docs/ANTIGEM_RESEARCH.md` | Upstream features, source paths, architecture, dependencies, agent integrations (Antigravity/Claude/OpenCode/Codex/DeepSeek), Linux/Termux requirements, ABI findings, what is/isn't reproducible locally, licensing, recommendations |
| `docs/LICENSING.md` | Original-implementation stance, upstream GPL-3.0 obligations, MIT choice, credentials policy |
| `docs/ARCHITECTURE.md` | Architecture **as implemented** (layering, module tree, data model, provider interfaces, decisions) |
| `docs/ARM32_COMPATIBILITY.md` | ARM32 constraints mapped to design choices, memory budget, real-device checklist |

Key finding that shaped the design: AntiGem's Kotlin UI targets `armeabi-v7a`, but its
agents depend on a Go bridge (`agy_ide_bridge`), Termux bootstrap and a DeepSeek harness
built for **arm64/x86_64 only** — so its agents cannot run locally on a 32-bit userspace.
CodePilot AI inverts the priority: ARM32-native offline IDE + HTTPS provider adapters.

## 2. Implemented functionality (source) — runtime NOT TESTED

| Area | What is in the code | Key files |
| --- | --- | --- |
| App foundation | Compose/Material3 app, manual DI, Deep Cosmic dark-first theme + accents, edge-to-edge entry, launcher icon (vector + PNG densities) | `MainActivity.kt`, `CodePilotApplication.kt`, `di/AppContainer.kt`, `ui/theme/Theme.kt`, `res/` |
| Main UI | Dashboard (stats, recent projects, scope status), Projects, Workspace, Agent shell, Settings; bottom nav; snackbar feedback | `ui/CodePilotApp.kt`, `ui/screens/*.kt` |
| Projects/files | Create (Web/Kotlin-notes/Empty templates), list, open, delete; explorer with create/rename/delete (confirmation configurable); files in app-private `filesDir/projects/<id>` + `.codepilot.json` | `domain/service/ProjectFileService.kt`, `core/PathSafety.kt` |
| Editor | Multi-tab, line numbers, span-only syntax highlighting (Kotlin/Java/JS/TS/Python/HTML/CSS), undo/redo, save/autosave (900 ms debounce), dirty dots, Ln/Col, find & replace, diff viewer | `ui/editor/CodeEditor.kt`, `editor/SyntaxHighlighter.kt`, `core/TextTools.kt` |
| Preview | Single WebView for the project's `index.html` + local CSS/JS; no JS bridges; content/universal access off; loads only on explicit toggle/reload | `ui/preview/PreviewWebView.kt`, `ProjectFileService.readPreview` |
| ZIP export | Streaming `ZipOutputStream` export to cache + system share sheet via FileProvider; ignores `.git`/`node_modules`/`build`/metadata | `ProjectFileService.exportZip`, `ui/components/Components.kt` |
| Restricted shell | Whitelisted `pwd/ls/cat/grep/find`, metacharacter rejection, path-confined; exposed behind `ExecutionProvider` (no terminal UI in Phase 1) | `core/RestrictedShell.kt`, `domain/provider/Phase1Providers.kt` |
| Persistence | Room: projects, chat sessions/messages, agent profiles (no keys), editor tabs. DataStore: accent, reduced motion, autosave, confirm-delete, last project | `data/db/*`, `data/preferences/PreferencesRepository.kt` |
| Agent shell | Seeded profiles for 7 kinds, per-project sessions, persisted messages, tool-activity list, stop (job cancel). Backend honestly returns “Phase 2” guidance; **no network calls, no fake output** | `ui/screens/AgentScreen.kt`, `domain/provider/*` |
| Provider interfaces | `AIProvider`, `AgentBackend`, `AgentSessionHandle`, `AgentTool`, `ExecutionProvider`, `WorkspaceProvider`, `GitProvider`, `PluginProvider` + `ProviderCapabilities` | `domain/provider/ProviderInterfaces.kt` |
| Security | `PathSafety` (canonical, traversal-proof), cleartext HTTPS-only manifest, no stored credentials, no `Runtime.exec`, user-confirmed deletes/exports, FileProvider-only sharing | `core/PathSafety.kt`, `AndroidManifest.xml` |
| ARM32 config | `ndk.abiFilters = [armeabi-v7a (primary), arm64-v8a]`, `minSdk 24`, **no native libs/deps**, `largeHeap` | `app/build.gradle.kts` |

## 3. Files changed

Initial commit contained only `README.md`. Phase 1 **modified** `README.md` and **added**:

- Gradle: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`,
  `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`
  (**wrapper JAR/script absent** — see Build result), `app/build.gradle.kts`,
  `app/proguard-rules.pro`
- App: `app/src/main/AndroidManifest.xml`, `res/` (strings, themes, file_paths,
  launcher drawables + 5 density PNGs + adaptive icon), **26 Kotlin files** under
  `app/src/main/java/com/codepilot/ai/`
- Tests: 3 JUnit files (**15 tests**) under `app/src/test/.../core/`
- Docs/meta: `docs/ANTIGEM_RESEARCH.md`, `docs/LICENSING.md`, `docs/ARCHITECTURE.md`,
  `docs/ARM32_COMPATIBILITY.md`, this report, `CHANGELOG.md`, `LICENSE` (MIT),
  `scripts/verify_static.py`

## 4. Build result — **NOT BUILT (no artifact exists)**

`find . -name "*.apk" -o -name "*.aab"` → **no results**. Nothing about the APK is claimed.

Why the build “rejects” in this sandbox (all verified 2026-12-29):

1. **No Java toolchain**: `java`, `javac`, `gradle`, `kotlinc` all absent from PATH;
   `/usr/lib/jvm` does not exist; `ANDROID_HOME` unset; no Android SDK anywhere.
2. **No network to build hosts**: `dl.google.com`, `repo.maven.apache.org`,
   `services.gradle.org` all return HTTP `000`; GitHub *release assets*
   (`objects.githubusercontent.com`) fail TLS (`curl 35 SSL_ERROR_SYSCALL`), so even
   downloading a JDK or the Kotlin compiler from GitHub releases failed.
   (GitHub *git* clone worked — that is how the research clones were obtained.)
3. **No Gradle wrapper JAR**: generating one requires a local Gradle install, which
   does not exist here. `gradle-wrapper.properties` pins Gradle **8.9**; run
   `gradle wrapper --gradle-version 8.9` or open the project in Android Studio first.

Required on a dev machine: JDK 17, Android SDK platform/build-tools 35, Gradle 8.9+
(AGP 8.7.3, Kotlin 2.0.21, KSP 2.0.21-1.0.28, Compose BOM 2024.10.01), network to
Google Maven/Maven Central for first sync. Release signing is not configured.

## 5. Test results

| Test | Result | Evidence / notes |
| --- | --- | --- |
| Static verification | **PASS — 231 checks, exit 0** | `python3 scripts/verify_static.py` — XML well-formedness, resource/@-reference resolution, Gradle catalog refs, package↔path alignment, delimiter balance (string/comment-aware), internal import resolution, core-icon usage, ABI filter presence. This proves structure/consistency only — **not** compilation. |
| Kotlin compilation (`testDebugUnitTest` / `assembleDebug`) | **NOT TESTED** | No JDK/Kotlin compiler available (see §4). First compile on a dev machine may surface Compose/Room API errors; expect to iterate. Highest-risk areas: editor scroll-sync (`CodeEditor`), `BasicTextField` visual transformation, Room KSP generation. |
| Unit tests (15: PathSafety ×4, TextTools ×5, RestrictedShell ×6) | **WRITTEN, NOT RUN** | Pure-JVM JUnit tests in `app/src/test/.../core/`; need `./gradlew :app:testDebugUnitTest` on a JDK machine. |
| Navigation, project/file creation, editing, save/reopen, preview, ZIP export, DB persistence | **NOT TESTED (runtime)** | Implemented in code (§2); no emulator/device run was possible. The static checks + code review are the only evidence. |
| ARM32 APK install/launch on a 32-bit device | **NOT TESTED** | ABI config verified statically; device checklist in `docs/ARM32_COMPATIBILITY.md` is entirely unchecked. |
| Python mirror checks of pure logic | Not used as evidence | No Kotlin runtime exists here; logic was verified by review + the (unrun) JUnit tests rather than by re-implementing it in Python. |

Review fixes applied during static analysis (found by reading, not by a compiler):
Room NULL-safe session query, tab-rename selected-ID bug, create-project state race,
tab-scoped autosave project resolution, same-project reselect preserving tabs,
diff LCS memory guard, root-level path joining, ignored-tree pruning in walk/ZIP/grep,
dark-only theme for editor contrast, BOM-aligned icon version, removed unused
network dependencies from the Phase 1 APK.

## 6. Known issues & limitations

1. **Uncompiled code**: until a first successful build, treat every UI behaviour as
   unverified (see risk areas in §5).
2. **Wrapper JAR missing** (§4.3) — first step on any dev machine.
3. **Project switching** discards tabs holding unsaved, not-yet-autosaved changes
   (autosave fires ~900 ms after typing; use **Save all** before switching).
   Re-opening the *same* project preserves its tabs.
4. **Preview file-access settings** (`allowFileAccessFromFileURLs`) need on-device
   verification that local CSS/JS load while network/universal access stays blocked.
5. **Editor highlighting** is whole-file regex highlighting recomputed on change —
   fine for typical files, capped by the 1 MiB editor limit; very large files near the
   cap may jank on a Helio G50-class CPU.
6. **No terminal UI, Git, plugins, mini-apps, pets/companion, or Connect-to-PC** —
   all Phase 3 by plan. `RestrictedShell` exists only as a domain service + tests.
7. **No API-key entry/storage yet** — Phase 2 with Keystore-backed storage; only
   endpoint/model settings persist today.
8. **Release signing** not configured; `assembleRelease` produces an unsigned APK.

## 7. Remaining work (by phase — not started)

- **Before/at Phase 2 start**: produce the first real build, run the 15 unit tests,
  fix first-compile errors, run the ARM32 device checklist.
- **Phase 2**: autonomous agent core — first *tested* HTTPS adapters
  (OpenAI-compatible first), streaming, tool calling with user approval,
  planning/diffs/rollback, encrypted credential storage.
- **Phase 3**: Git/GitHub, remote Linux workspace + terminal UI, MCP/plugins,
  mini-apps, browser-agent bridge, Connect-to-PC pairing/sync.
- **Phase 4**: performance/security audit, compatibility matrix, release hardening.

## 8. Checkpoint

Phase 1 is committed on branch `arena/b04a15b8-codepilot` (see `git log`).
**Stopping here**, per instructions — Phase 2 starts only on the next prompt.
