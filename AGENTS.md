# Trace Engineering Guide

This file is the project-specific, portable guide for Trace, the working name for LifeLab. It is self-contained: do not replace it with upstream instructions or copy another repository's AGENTS file. Keep active engineering documents in English. Preserve historical, localization, and user-authored content.

## Scope and authority

- Tom approved Trace V4.1 only. Do not expand scope or make unauthorized changes.
- Do not publicly publish, modify `main`, add paid services, elevate permissions, or change app identity/signing/package details without Tom's approval. Do not commit credentials, signing keys, real personal/medical data, or private exports.
- Use an independent, verified release branch and tag. Do not replace or disturb prior Java/WebView releases or earlier native previews.
- A model proposal or read-only server inspection is not local applied code. Only locally reviewed, applied, and tested changes count as implementation.
- Use plan → implement → test → review → ship. When Agent Skills are available and permitted, select the applicable skill(s) by description and load only what the current phase requires. Never claim a skill was invoked when it was blocked or not actually loaded. Record selection, load attempt, native instruction body delivered, and acceptance evidence separately; manual workflow context is not native loading. The assigned worker maintains this guide and linked build, test, and release docs when behavior changes. The Trace isolated server runtime has pinned Addy Osmani Agent Skills 0.6.21 (commit `702dac3bb2282d8c88c003acb15070e21331cd08`); native discovery selected a review skill, but loading was denied by configuration policy. Preserve that policy; use reviewed workflow context if needed, and label fallback distinctly. Do not install or execute hooks/scripts without review.

## Product and data constraints

- Trace is local-first: Kotlin, Jetpack Compose, Room schema 5; no INTERNET permission; Android backup disabled.
- Keep `com.unravel.lifelab.test.native`, the preserved debug signer, Android 8.0/API 26+, JDK 17, Gradle 8.13, and Android SDK 36.
- Existing Note/Task data, hidden task dates/status, and earlier releases must be preserved. Updates and restores must not require uninstall or data clearing.
- Native preview.1 is versionCode 2 with the same app identity. The next preview is versionCode 3, versionName `0.4.0-native-preview.2`.
- Collections are real folders/lists in the shared drawer. Move existing clean records only; dirty records must be saved and reopened or continue without moving. Membership-only compare-and-set updates apply; Undo is conditional and in-session; no virtual view is a move destination.
- Files import/export standalone data at 32 MiB per file. Legacy restore is only into an empty native workspace and is not a full native backup.
- Pending work is not shipped: native note-to-file attachments, Finance, Health, Mental, Fitness, My Spaces, Lab native experiments, full native backup/restore/localization parity, and automatic update/heatmap.

## Evidence and documentation

- Report real evidence. Claim tests only after they were run. Separate JVM tests, source-extracted SQLite checks, compiled AndroidTest APK, and device/runtime acceptance.
- Do not call compiled artifacts or synthetic checks "device verified." Final device and upgrade acceptance remain pending.
- Never invent test results, tool invocation, runtime behavior, or release status. Keep docs accurate to the source of truth and update them alongside code.
- Do not hard-code an intermediate development commit as a release. The exact final build report is provided on release with source commit, executed test counts, signing, checksum, and acceptance status.
- Maintain concrete project docs after actual changes. Keep active engineering docs concise and English-only; preserve history and localization.

## Build and verification

```sh
gradle -p native-android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

Use no wrapper scripts. Configure Android SDK paths locally and never commit machine-specific paths, secrets, or private data. Android instrumentation requires an explicitly selected clean test device with synthetic data. Current verified development snapshot (not a release): commit `0873f55522b98cd95b6f83fb54a7e83829b36970` has 171/171 executed JVM tests, 22 passed synthetic SQLite source-extracted checks (not Android runtime), and a compiled AndroidTest APK only.

Release links and assets are verified before publishing; the planned private release is `v0.4.0-native-preview.2`.
