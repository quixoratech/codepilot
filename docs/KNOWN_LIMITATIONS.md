# Known Limitations

## Build & runtime (until first device pass)
- Nothing compiled/run yet: expect small first-build fixes (JGit-on-Android and
  JSch APIs are the top risks; then Compose tweaks; then R8 keep rules).
- Gradle wrapper JAR absent: generate once locally (`gradle wrapper`), JDK 17 + SDK 35 required.
- Room uses destructive migration (pre-release): upgrades wipe metadata (files/secrets survive). Must be replaced before public updates.
- Release APK is unsigned until keystore credentials are supplied (keystore.properties/env).

## Platform / ARM32
- Local terminal is a restricted Kotlin interpreter — no python/node/compilers
  locally (honest errors; use SSH Remote). No Termux, no root, no local Linux.
- Okio may ship optional native libs; ABI filters pin armeabi-v7a(+arm64) —
  confirm `lib/` contents from the first APK (ARM32_RELEASE_VERIFICATION.md).
- Low-end devices: browser renderers capped at 3; >256 KiB files render plain;
  undo snapshots are full-text (vendor a delta undo if profiling demands).

## Features
- SSH: password auth only; JSch 0.1.55 algorithm set (some modern servers will
  reject); TOFU pinning (first-connect trust) with change warnings.
- Git: no force-push, no credential helper/SSH-key transport (HTTPS token only),
  no interactive rebase/conflict-resolution UI (conflicts surface as status text),
  clone/pull have no progress streaming.
- MCP: Streamable HTTP only (stdio servers unsupported — by design); servers on
  LAN need HTTPS or SSH tunnel (cleartext restricted to loopback).
- Providers: 4 adapters; OpenAI-compatible is the most-tested upstream shape;
  no OAuth/subscription flows by design; LAN HTTP endpoints may require HTTPS.
- Plugins: web-only (no native plugin code); bridge permissions are the trust
  boundary; `project.write` is never granted.
- Browser: single profile (cookies shared across tabs), no downloads/bookmarks
  management, no separate incognito mode.
- Agent: single-provider per run; no background/queued runs; approval UX is
  in-chat only.

## Privacy/ops notes
- `allowBackup=false`: uninstall loses app data — export project ZIPs first.
- All secret material stays on-device (Keystore); nothing phones home; the only
  outbound traffic is what you configure (providers, git remotes, SSH, MCP).
