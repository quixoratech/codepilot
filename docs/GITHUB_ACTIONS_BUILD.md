# GitHub Actions Build

CodePilot AI is built and verified on GitHub-hosted runners
(`.github/workflows/android-build.yml`, Ubuntu latest). No local PC is required:
push to `main` or `arena/b04a15b8-codepilot`, or run **Actions → Android Build →
Run workflow** manually. Every run:
checkout → JDK 17 (Temurin) → Android SDK platform 35 + build-tools 35 →
Gradle 8.9 with dependency caching → wrapper check → (optional release signing
prepare) → `:app:testDebugUnitTest` → `:app:assembleDebug` →
`:app:assembleRelease` → APK verification with aapt2/apksigner/unzip →
artifact uploads. Full logs are preserved as the `CodePilotAI-build-logs`
artifact and as check annotations on the run page.

## Downloading the APKs (no PC needed)
**Recommended — direct APK files (no unzip step):** every successful build on
`main`/the dev branch also publishes the APKs as assets on the rolling
prerelease **v1.0.0**:
- Release page: https://github.com/quixoratech/codepilot/releases/tag/v1.0.0
- Debug APK (signed, installable as-is):
  https://github.com/quixoratech/codepilot/releases/download/v1.0.0/CodePilotAI-arm32-debug.apk
- Release APK (unsigned — needs signing, see below):
  https://github.com/quixoratech/codepilot/releases/download/v1.0.0/CodePilotAI-arm32-release.apk

Tap the debug link on your phone → the `.apk` downloads → tap it → allow
"Install unknown apps" for your browser/file manager when prompted → Install.

(Alternative: each run also uploads `CodePilotAI-debug-apk` /
`CodePilotAI-release-apk` ZIP artifacts — kept 30 days — but some phone file
managers report "Data error" extracting GitHub's ZIP64 artifact archives even
when the download is complete; the Release assets above avoid zips entirely.)

## Latest verified results (run 52548421885, commit a8fb0a6)
- **Unit tests: 80/80 passed** (`:app:testDebugUnitTest`).
- **Debug APK: built** — `CodePilotAI-arm32-debug.apk`, 13,686,016 bytes,
  signed with the Android Debug certificate (V2), installable.
- **Release APK: built** — `CodePilotAI-arm32-release.apk`, 3,130,344 bytes
  (R8-minified), **unsigned** (no signing secrets configured on the repo).
- Both APKs (aapt2): package `com.codepilot.ai`, versionCode 1,
  versionName 1.0.0, compileSdk/targetSdk 35, label "CodePilot AI",
  **native-code: 'arm64-v8a' 'armeabi-v7a'**; contained libraries include
  `lib/armeabi-v7a/libandroidx.graphics.path.so` and
  `lib/armeabi-v7a/libdatastore_shared_counter.so` (plus arm64-v8a variants).
  Permissions: INTERNET, ACCESS_NETWORK_STATE (+ AndroidX's auto
  DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION). minSdk 24 per build config.

## Release signing (optional, not configured by default)
The release build is **unsigned** until you add repository secrets
(Settings → Secrets and variables → Actions). No keystore/password is committed
to this repo, and none should ever be. To sign release builds in CI, add:
- `CODEPILOT_KEYSTORE_B64` — your `.keystore` file, base64-encoded
  (`base64 -w0 release.keystore` on any shell; or an online encoder — but note
  the keystore then passes through that service; a trusted local shell is best)
- `CODEPILOT_STORE_PASSWORD` — keystore password
- `CODEPILOT_KEY_ALIAS` — key alias inside the keystore
- `CODEPILOT_KEY_PASSWORD` — key password
Generate a keystore once (any machine with a JDK, or online keytool services):
`keytool -genkeypair -v -keystore release.keystore -alias codepilot -keyalg RSA -keysize 2048 -validity 10000`
When the secrets exist, the workflow decodes the keystore, writes
`keystore.properties`, and the existing signing config produces a signed
`CodePilotAI-arm32-release.apk` (apksigner-verified in the run log).
**Back up the keystore + passwords somewhere safe**: losing them means future
releases cannot update existing installs.

## What CI fixed along the way (runs 52536278055 → 52548421885)
Real bugs found by the first actual compilations (Phases 1–4 were static-only):
1. Version catalog: `desugar_jdk_libs` referenced a non-existent version key.
2. `com.jcraft.jsch:jsch:0.1.55` no longer resolves on Maven Central
   (artifact relocated) → switched to the maintained fork
   `com.github.mwiede:jsch:0.2.26` (same packages/API).
3. AGP 8.7 `androidComponents` output naming unusable from Kotlin DSL here →
   APKs renamed by a finalize task (pinned names preserved).
4. Kotlin compile errors: `Sequence` typing in shell grep, `String(bytes, charset)`,
   `JsonObjectBuilder` receiver in tool-schema builder, `awaitClose` /
   `toMediaType` imports, composed `TextRange(start, end)`, smart-cast captures,
   missing Compose imports (`clickable`, `OutlinedButton`, `Box`, `verticalScroll`).
5. `TofuHostKeyRepository` implemented a fictional port-aware JSch API →
   rewritten to the real `HostKeyRepository` interface.
6. **JUnit 4 `assertTrue` argument order** in tests (message must come first).
7. Tests referencing non-existent members (`ProviderJson.parseToJsonElement`,
   missing `McpProtocol`/`PreviewServer` imports in test files).
8. `EditorLogic`: deleting one half of an empty pair now removes the other half.
9. `GitEngine.diffFile`: JGit `DiffFormatter` cannot format working-tree diffs
   (new-side blob is not in the object store → MissingObjectException);
   contents are now resolved from HEAD/index/worktree and rendered directly.
10. Empty release signing config hard-fails AGP 8.x packaging → the config is
    now attached only when credentials exist (unsigned release otherwise).
11. Workflow bug found+fixed: the test/debug gate initially read `PIPESTATUS`
    after an intervening `echo` pipeline (always 0) — intermediate runs showed
    false-green; fixed by capturing the exit code immediately. The green run
    above is with the corrected gate.

## Honest limits
CI proves compilation, unit tests, APK packaging, ABI contents and signatures.
It does **not** prove on-device runtime behaviour (no emulator/device in the
pipeline): first-launch, JGit-on-Android, JSch connections, WebView behaviour
etc. still need the smoke checklist in BUILD_AND_INSTALL.md on a real device.
