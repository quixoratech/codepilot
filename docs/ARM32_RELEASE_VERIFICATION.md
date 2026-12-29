# ARM32 Release Verification

Target: Android 14, ARMv8 CPU with **32-bit (armeabi-v7a) userspace**, limited RAM/storage.
**Status of evidence below: configuration-level verification only.** No APK exists
yet (build sandbox has no JDK/Android SDK — see BUILD_AND_INSTALL.md), so binary-level
claims are marked UNVERIFIED and the exact commands to produce evidence are given.

## Configuration evidence (verified in source this phase)
- `app/build.gradle.kts`: `applicationId = com.codepilot.ai`, `minSdk = 24`,
  `targetSdk = 35`, `versionCode = 1`, `versionName = "1.0.0"`,
  `ndk { abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a")) }` — armeabi-v7a
  is the primary (first) ABI filter; arm64-v8a is secondary.
- Release/debug artifact names pinned: `CodePilotAI-arm32-release.apk`,
  `CodePilotAI-arm32-debug.apk` (via `androidComponents` output naming).
- `verify_static.py` check this phase: **zero `.so` files anywhere in the repo**
  (excluding `.git`). The app authors no native code.

## Dependency-by-dependency native assessment
| Dependency | Native code? | Notes |
|---|---|---|
| AndroidX Compose/Material3/Room/DataStore/Lifecycle (BOM 2024.10.01) | No (bytecode; Room KSP-generated) | Pure-Kotlin/Java libraries; run identically on 32-bit userspace. |
| OkHttp 4.12 + Okio 3.6 | **Okio JVM artifact can carry native libraries for some platforms** | With `abiFilters` set to armeabi-v7a+arm64-v8a, Gradle packages ONLY matching-ABI `.so` files if any are present; the arm32 device installs the armeabi-v7a (or no-native) variant, arm64 devices get arm64. Must confirm from the built APK's `lib/` listing (command below). OkHttp's core operation does not depend on these natives (they are an optional fast-path for hashing/zlib in Okio). |
| kotlinx-serialization-json 1.7.3 | No | Pure Kotlin. |
| JSch 0.1.55 (SSH) | No | Pure Java. |
| JGit 6.8 (Git) | No | Pure Java (+slf4j-api). Needs core-library desugaring (enabled). |
| desugar_jdk_libs 2.1.4 | No (runtime JAR of Java APIs) | Dexed into the APK; not a `.so`. |

Conclusion: **no mandatory ARM64-only dependency exists in the build**. The app
must launch on armeabi-v7a userspace; anything heavier (Python/Node/compilers)
is routed to the optional SSH remote mode and is never required for launch or
core IDE function (verified by code structure: no `System.loadLibrary` calls
anywhere in `app/src/main/java` — grep-verified this phase).

## Feature behaviour when unavailable on ARM32 (by construction)
- Local terminal: interpreted Kotlin whitelist; `python`/`node` → honest
  "not available locally — use Remote (SSH)" message (unit-tested strings).
- No feature crashes by ABI: worst case a pure-Java library is slower on the
  32-bit runtime; WebViews/Editor are the heavy components (see PERFORMANCE_REPORT).
- Remote features (SSH, MCP, providers) are all optional; offline core IDE
  needs zero network and zero native code.

## Evidence still REQUIRED from a real build (commands)
```bash
./gradlew :app:assembleRelease :app:assembleDebug
# 1) ABI contents of the artifacts:
unzip -l app/build/outputs/apk/release/CodePilotAI-arm32-release.apk | grep -E "lib/|\.so"
#    Expect: either no lib/ entries, or only lib/armeabi-v7a(±arm64-v8a) entries.
# 2) APK metadata:
aapt2 dump badging app/build/outputs/apk/release/CodePilotAI-arm32-release.apk | head
#    Expect: package com.codepilot.ai, versionName 1.0.0, sdkVersion 24, native-code lines.
# 3) Install + launch on an armeabi-v7a device/emulator:
adb install -r app/build/outputs/apk/release/CodePilotAI-arm32-release.apk
adb shell am start -W -n com.codepilot.ai/.MainActivity
```
Until those run, "ARM32-verified" must not be claimed beyond the configuration
evidence above. In particular the Okio-native question in the table must be
settled by step 1's listing.
