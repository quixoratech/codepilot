# Licensing & Original Implementation

## Status of CodePilot AI

**CodePilot AI is an independent, original implementation.** It does **not** copy, modify,
or redistribute any source code from AntiGem or its companion repositories. All Kotlin,
Gradle, XML, and documentation in this repository were written for CodePilot AI from a
specification derived by *researching* AntiGem's public architecture (see
`docs/ANTIGEM_RESEARCH.md`).

| Item | Origin | Notes |
| --- | --- | --- |
| Application code (Kotlin/Compose) | **Original** | Written for CodePilot AI; no upstream file copied |
| Build configuration (Gradle) | **Original** | Independent build setup targeting ARM32 |
| UI / theme ("Deep Cosmic") | **Original** | CodePilot AI branding, not AntiGem assets |
| Documentation | **Original** | Research notes + implementation docs |
| Provider/agent interface design | **Inspired by** upstream *design* | Reimplemented from specification; not derived from source |
| MCP / skill / mini‑app *format* | **Inspired by** upstream *format* | Reimplemented from documentation, not from source |

## Upstream licenses (for reference)

- `antigem/antigem` → **GPL‑3.0** (see `LICENSE` in that repo).
- `antigem/antigem_agent` → **GPL‑3.0‑or‑later** (see `LICENSE` in that repo).

These are strong copyleft licenses. We are **not** linking against, importing, or modifying
any GPL‑covered file, so no GPL obligation attaches to CodePilot AI's source. CodePilot AI
is distributed under the **MIT License** (see repository `LICENSE`), which is compatible with
our independent implementation and lets downstream users embed it freely.

## If GPL‑covered code were ever reused

Should a future contributor decide to reuse or modify GPL‑covered upstream source, the
following obligations would apply and **must** be honored:

1. Preserve all copyright notices and license headers.
2. Keep the GPL‑3.0 license text and applicable notices intact.
3. Follow GPL‑3.0 redistribution requirements (convey corresponding source).
4. Maintain a clear record of upstream modifications (e.g. a `NOTICE` / `MODIFICATIONS`
   file and `git` history).
5. Not impose additional restrictions on recipients.

No such reuse has occurred in Phase 1.

## Assets & branding

- **No proprietary assets** (logos, icons, sound, fonts) from AntiGem are bundled.
- CodePilot AI uses its own vector launcher icon and original color system.
- We do **not** impersonate the AntiGem brand; UI text, package name, and store listing use
  "CodePilot AI" / `com.codepilot.ai`.

## Credentials

- No private credentials, API keys, or signing keys are embedded in source.
- Phase 1 stored no API keys. Phase 2 stores them AES-GCM-encrypted under an Android
  Keystore key in app-private storage (`ApiKeyStore`); plaintext exists only in memory
  and in the Authorization header to the user's own configured endpoint. No credential
  is embedded in source, the APK, or commits, and keys are never shown back in the UI.

## Attribution

Where CodePilot AI adopts a *publicly documented* capability model (provider‑independent
orchestration, MCP/skill packaging, mini‑app sandbox), we acknowledge AntiGem as the
inspiration in `docs/ANTIGEM_RESEARCH.md` and this file, without claiming derivation of code.
