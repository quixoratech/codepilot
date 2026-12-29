# Build and Install

## Current status (updated: CI build working)
**APKs are built by GitHub Actions** — see `docs/GITHUB_ACTIONS_BUILD.md` for
download instructions (no PC needed) and the verified results of run
52548421885 (80/80 unit tests pass; debug APK signed; release APK built
unsigned). The local-build instructions below remain valid for anyone with a
JDK 17 + Android SDK 35 machine. Nothing here fabricates a build result:
device runtime behaviour is still unverified until the smoke checklist below
is run on a real phone.

## Prerequisites
- JDK 17, Android SDK platform 35 + build-tools 35 (Android Studio Ladybug+ or CLI sdk-tools).
- Gradle wrapper JAR: run once with a local Gradle 8.9 (or open in Android Studio,
  which generates it): `gradle wrapper --gradle-version 8.9`.

## Build
```bash
./gradlew :app:assembleDebug      # -> app/build/outputs/apk/debug/CodePilotAI-arm32-debug.apk
./gradlew :app:assembleRelease    # -> app/build/outputs/apk/release/CodePilotAI-arm32-release.apk
./gradlew testDebugUnitTest       # 80 unit tests (see TEST_REPORT.md)
python3 scripts/verify_static.py  # static source checks (no JDK needed)
```

## Signing (release)
Release signing is wired but **inactive until credentials exist** (by design — an
unsigned `CodePilotAI-arm32-release.apk` is produced; installable only after signing).
Create `keystore.properties` in the repo root (git-ignored, never commit):
```
storeFile=/absolute/path/to/release.keystore
storePassword=...
keyAlias=codepilot
keyPassword=...
```
or export `CODEPILOT_KEYSTORE`, `CODEPILOT_KEYSTORE_PASSWORD`, `CODEPILOT_KEY_ALIAS`,
`CODEPILOT_KEY_PASSWORD`. Generate a keystore once with:
```bash
keytool -genkeypair -v -keystore release.keystore -alias codepilot -keyalg RSA -keysize 2048 -validity 10000
```
Verify a signed build: `jarsigner -verify app/build/outputs/apk/release/CodePilotAI-arm32-release.apk`
or `apksigner verify --print-certs <apk>`.

## Install
```bash
adb install -r app/build/outputs/apk/debug/CodePilotAI-arm32-debug.apk
adb install -r app/build/outputs/apk/release/CodePilotAI-arm32-release.apk
```
Or copy the APK to the device and open it (allow "install unknown apps" for your file manager).

## First-build smoke checklist (release R8 especially)
1. App launches; projects list loads; create a project, a file; type code (pairs/fold/diagnostics).
2. Chat: add a provider profile with a test key (Settings → Test) — streaming reply; stop mid-stream.
3. Agent: one harmless task with approvals on; confirm diff → apply; changed-files line in reply; Git tab status updates.
4. Terminal local: `pwd`, `ls`, `echo hi`; Remote: connect your SSH server; restart app — pin persisted.
5. Git: init a repo, stage, commit; confirm `.env` refusal works.
6. Browser: two tabs + preview from Workspace (start server); open 4 tabs — oldest renderer should recycle.
7. MCP: add a local Streamable-HTTP server (HTTPS or via SSH tunnel), ping, call a tool (confirmation shows args).
8. Plugins: open a built-in; import zipped plugin folder; bridge permission prompt appears.
9. Rotate/kill mid-session: drafts, tabs, history survive; long chat shows "Load older messages".
If R8 broke anything (typical: serialization/Room reflection), set `isMinifyEnabled = false`
temporarily, rebuild, and add keep rules — the rules file already covers the known surfaces.

## ARM32 verification commands
See ARM32_RELEASE_VERIFICATION.md (unzip/lib listing + badging + device launch).
