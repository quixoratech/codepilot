# ARM32 (armeabi‑v7a) Compatibility

## Reference device

- **SoC:** MediaTek Helio G50‑class (ARMv8‑capable CPU, but running a **32‑bit Android
  userspace**).
- **RAM:** ~3 GB.
- **Storage / network:** limited; mobile‑network friendly.

## Hard constraints (override every other decision)

1. Build an actual **armeabi‑v7a** APK.
2. Do **not** assume `arm64‑v8a` runtime support.
3. Do **not** depend on 64‑bit Linux binaries.
4. Do **not** bundle ARM64‑only native libraries.
5. Do **not** require an ARM64 Termux root filesystem.
6. Do **not** assume a full Ubuntu environment runs locally.
7. Keep the core Android app independent of Linux.
8. Keep local file operations in Kotlin/Java.
9. Keep local coding tools lightweight.
10. Make cloud/remote execution optional.

## How CodePilot AI satisfies each constraint

| # | Constraint | CodePilot AI approach |
| --- | --- | --- |
| 1 | armeabi‑v7a APK | `ndk.abiFilters = ["armeabi-v7a"]` primary; `arm64-v8a` added as secondary in the same build (`app/build.gradle.kts`) |
| 2 | no arm64 assumption | App launches and is fully usable on ARM32; nothing requires the 64‑bit runtime |
| 3 | no 64‑bit Linux binaries | No bundled Linux binaries at all; agents will call cloud/remote over HTTPS (Phase 2) — Phase 1 makes no network calls |
| 4 | no ARM64‑only native libs | `minSdk 24`, no `jniLibs` requiring arm64; pure Kotlin/Compose + WebView |
| 5 | no ARM64 Termux | No Termux dependency; local IDE is Kotlin‑native |
| 6 | no local Ubuntu | Remote Linux workspace is **optional** and never required for local editing |
| 7 | app independent of Linux | Editor/projects/files run without any Linux layer (Git UI is Phase 3) |
| 8 | local file ops in Kotlin/Java | `java.io` and `java.util.zip` in app-private storage (Storage Access Framework is an allowed future addition) |
| 9 | lightweight local tools | Offline Compose highlighter (no WebView for editing); lazy loading; capped caches |
| 10 | cloud/remote optional | App functions offline; `AIProvider`/`ExecutionProvider` are opt‑in |

## Why upstream AntiGem is not ARM32‑first (and what we change)

AntiGem compiles its Kotlin UI for armeabi‑v7a, but its **agents** run through a **Go bridge**
(`agy_ide_bridge`) and **Termux bootstrap** that are built for **arm64 + x86_64 only**, and
the **DeepSeek Harness** is explicitly arm64‑only. On a 32‑bit userspace, AntiGem therefore
cannot run its agents locally. CodePilot AI inverts the priority:

- **Core IDE = ARM32‑native, fully offline.**
- **Agents = provider‑independent Kotlin adapters over HTTPS** (works on any ABI).
- **Optional remote execution** for terminal/large builds (Phase 3), never required.

## Memory & performance budget (3 GB RAM)

- `largeHeap = true` in the manifest.
- One WebView instance max for preview; editor never uses WebView.
- Room flows are observed for local-scale lists (projects/sessions/messages); pagination can
  be added if histories grow large. File trees are built from disk on demand.
- Syntax highlighting is span-only regex highlighting of the open file (editor refuses files > 1 MiB).
- Background work on `Dispatchers.IO`; UI state via StateFlow on the main dispatcher.
- Reduced‑motion option; lightweight animations.

## Build verification status

- **Gradle/APK build NOT executed in this environment.** The sandbox has no JDK, no Android
  SDK, and no network to Maven/Gradle/Google hosts, so an actual `assembleRelease` could not
  be run. The Gradle wrapper JAR/script are likewise absent because no Gradle installation
  exists here to generate them (`gradle/wrapper/gradle-wrapper.properties` pins Gradle 8.9;
  generate the wrapper with `gradle wrapper` or Android Studio on a dev machine). See `docs/PHASE_1_REPORT.md` / `docs/PHASE_2_REPORT.md` → "Build result" for the exact missing toolchain and
  what *was* verified (source structure, manifest, ABI config, Kotlin correctness review).
- The build files are configured for a real armeabi‑v7a + arm64‑v8a build on a standard
  Android Studio / CI machine with JDK 17+ and the Android SDK. No ARM64‑only or 64‑bit
  requirement is present in CodePilot AI's own modules.

## Verification checklist for a real ARM32 device

- [ ] APK installs on an armeabi‑v7a‑only image (e.g. via `adb install`).
- [ ] `unzip -l app-release.apk | grep lib/` shows **no** `arm64-v8a/` entry required to run;
      `lib/armeabi-v7a/` may be absent only if there are zero native libs (CodePilot AI has
      none, so no `lib/` folder is expected at all).
- [ ] App opens, creates a project, edits and previews a file, exports a ZIP, all offline.
- [ ] With no provider configured, the agent screen shows the shell with a clear "add a
      provider" state (no crash).
