# Trace Engineering Guide

This file is the project-specific, portable guide for Trace, the working name for LifeLab. It is self-contained: do not replace it with upstream instructions or copy another repository's AGENTS file. Keep active engineering documents in English. Preserve historical, localization, and user-authored content.

## Scope and authority

- Tom approved Trace V4.1 and the bounded Trace V4.3 public debug prerelease. Do not expand scope or make unauthorized changes. Trace V4.4 is approved but queued separately after the V4.3 release; do not implement or advertise it before then.
- This repository is public. Do not publicly publish outside the approved prerelease flow, modify `main`, add paid services, elevate permissions, change the license, or change app identity/signing/package details without Tom's approval. Do not use private links. Do not commit credentials, signing keys, real personal/medical data, or private exports.
- Use an independent, verified release branch and tag. Do not replace or disturb prior Java/WebView releases or earlier native previews, branches, or tags.
- A model proposal or read-only server inspection is not local applied code. Only locally reviewed, applied, and tested changes count as implementation.
- Use plan → implement → test → review → ship. When Agent Skills are available and permitted, select the applicable skill(s) by description and load only what the current phase requires. Never claim that a skill was successfully loaded when its invocation was blocked or its instruction body was not delivered. Record selection, load attempt, native instruction body delivered, and acceptance evidence separately; manual workflow context is not native loading. The assigned worker maintains this guide and linked build, test, and release docs when behavior changes, including bounded source proposals and actual skill proof. The Trace isolated server runtime has pinned Addy Osmani Agent Skills 0.6.21 (commit `702dac3bb2282d8c88c003acb15070e21331cd08`); previous native discovery selected a review skill but invocation was denied. In the current documentation/release review, description-based selection chose `documentation-and-adrs`; the native loader invocation returned a configuration-policy block, no instruction body was delivered, and no workflow marker applies. Report only what the actual tool result shows. Preserve that policy; do not bypass or retry; use reviewed workflow context if needed, and label fallback distinctly. Do not install or execute hooks/scripts without review.

## Product and data constraints

- Trace is local-first: Kotlin, Jetpack Compose, Room schema 5; no INTERNET permission; Android backup disabled. Privacy, existing constraints, and physical data retention are unchanged.
- Keep `com.unravel.lifelab.test.native`, the preserved debug signer, Android 8.0/API 26+, JDK 17, Gradle 8.13, and Android SDK 36.
- Existing Note/Task data, hidden task dates/status, and earlier releases must be preserved. Updates and restores must not require uninstall or data clearing.
- Native preview.1 is versionCode 2 and preview.2 is versionCode 3. The V4.3 public debug prerelease is `v0.4.0-native-preview.3`, versionCode 4, with the same app identity and preserved debug signer. It is not a stable or production release.
- Tasks: completed main tasks are grouped below a divider with a muted, struck-through title; Done remains separate from child checks. Compact task detail retains add, reorder, and remove, with round, accessible, reversible subtask checks and a count. Notes: the header shows the title, the note's actual update time, and a live grapheme count of the visible body (whitespace excluded, visible punctuation counted, title excluded), followed by the folder row and divider before the paper body.
- The recursive note-folder move picker has independent expand arrows and selection, visible current ancestry, and disambiguated labels for duplicate names. Stale destinations are guarded; orphaned or cyclic entries are projected safely without mutating the database. Creating a child or root folder is validated transactionally. Move existing clean records only; dirty records must be saved and reopened or continue without moving. Existing moves remain membership-only compare-and-set updates with conditional in-session Undo; tasks remain flat lists; no new Room schema is introduced.
- Files import/export standalone data at 32 MiB per file. Legacy restore is only into an empty native workspace and is not a full native backup.
- Pending work is not shipped: native note-to-file attachments, Finance, Health, Mental, Fitness, My Spaces, Lab native experiments, full native backup/restore/localization parity, and automatic update/heatmap. V4.4 — Inbox/Archive/Trash, manual Archive, reversible soft delete, batch selection, opt-in retention settings defaulting to Never, and additive Room migrations — is queued after the V4.3 release and is not implemented.

## Evidence and documentation

- Report real evidence. Claim tests only after they were run. Separate JVM tests, source-extracted SQLite checks, compiled AndroidTest APK, and device/runtime acceptance.
- Do not call compiled artifacts or synthetic checks "device verified." Final device, instrumentation, and upgrade acceptance remain pending.
- Never invent test results, tool invocation, runtime behavior, or release status. Keep docs accurate to the source of truth and update them alongside code, with public links only, no license change, and no private links.
- Do not hard-code an intermediate development commit as a release. The exact final build report is provided on release with source commit, executed test counts, signing, checksum, and acceptance status.
- Current evidence: verified development source `a80cc314b484ec275f5d44f8123e9e4da7e426e5` built with Gradle successfully in 1m29s and passed 209/209 JVM tests across 19 suites with zero failures, errors, or skips; the AndroidTest APK was compiled only. The 22 source-extracted SQLite checks were earlier preview.2 evidence. The release test report is authoritative for final verification.
- Maintain concrete project docs after actual changes. Keep active engineering docs concise and English-only; preserve history and localization.

## Build and verification

```sh
gradle -p native-android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

Use no wrapper scripts. Configure Android SDK paths locally and never commit machine-specific paths, secrets, or private data. Android instrumentation requires an explicitly selected clean test device with synthetic data. Refer to the release test report for the actual final source, executed checks, and artifact verification.

Release links and assets are checked during the release gate; the V4.3 public debug prerelease is `v0.4.0-native-preview.3`, not a stable or production release.
