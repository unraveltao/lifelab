# Trace Engineering Guide

This file is the project-specific, portable guide for Trace, the working name for LifeLab. It is self-contained: do not replace it with upstream instructions or copy another repository's AGENTS file. Keep active engineering documents in English. Preserve historical, localization, and user-authored content.

## Current integration

The local personal spaces preview uses versionCode 7 and versionName `0.4.0-native-preview.6`. Preview.4 is on hold after an abrupt virtual-device shutdown lost a recently acknowledged archive change. Tom authorized local signed APKs only. Keep the source and evidence isolated. Preserve main, earlier releases, CI settings, user data and the existing signer. Public Preview.3 is the incremental upgrade baseline.

- Apply every Room migration in order through version 10. The 5→6 step adds lifecycle fields. The 6→7 step adds write revisions and a lifecycle journal. The 7→8 step retains removed checklist rows and adds Finance, record links and versioned metrics. The 8 to 9 step adds personal record history and optional paired clock anchors for retention reminders. The 9 to 10 step adds display-only icon and overview choices with safe defaults. Never use destructive fallback.
- Pass the displayed lifecycle and write revisions to mutations. Submit the confirmed subtree preview unchanged. Restore a member with its owning root. Require explicit fallback confirmation for an unavailable original location. Retention defaults to Never and only advises when to review Trash.
- Put ledger writes inside `FinanceRepository`. Recheck the whole selected batch, balances, source identities and live links in one transaction. Preserve old revisions. A transfer has one event and two effects. Project each currency separately using the fixed scale in `FinanceLedger`. Keep accounts with archived balances in historical totals.
- Use the canonical typed pair in `record_edges` and recheck access in both directions. Unlink retires the edge ID. The original note, task or file retains its owner. A display change must never reinterpret an old metric reading.
- Run unit tests, schema checks and the app and instrumentation builds. Report real Android results separately. Use only synthetic data on an explicitly selected test target. Verify the signed APK, manifest, version, upgrade behavior and hashes against the published baseline.

## Scope and authority

- The V4.3 public debug prerelease is complete. Keep lifecycle and Finance P0 ahead of the subsequent personal spaces.
- This repository is public. Do not publicly publish outside the approved prerelease flow, modify `main`, add paid services, elevate permissions, change the license, or change app identity/signing/package details without Tom's approval. Do not use private links. Do not commit credentials, signing keys, real personal/medical data, or private exports.
- Use an independent, verified release branch and tag. Do not replace or disturb prior Java/WebView releases or earlier native previews, branches, or tags.
- A model proposal or read-only server inspection is not local applied code. Only locally reviewed, applied, and tested changes count as implementation.
- Use plan → implement → test → review → ship. When Agent Skills are available and permitted, select the applicable skill(s) by description and load only what the current phase requires. Never claim that a skill was successfully loaded when its invocation was blocked or its instruction body was not delivered. Record selection, load attempt, native instruction body delivered, and acceptance evidence separately; manual workflow context is not native loading. The assigned worker maintains this guide and linked build, test, and release docs when behavior changes, including bounded source proposals and actual skill proof. The Trace isolated server runtime has pinned Addy Osmani Agent Skills 0.6.21 (commit `702dac3bb2282d8c88c003acb15070e21331cd08`); previous native discovery selected a review skill but invocation was denied. In the current documentation/release review, description-based selection chose `documentation-and-adrs`; the native loader invocation returned a configuration-policy block, no instruction body was delivered, and no workflow marker applies. Report only what the actual tool result shows. Preserve that policy; do not bypass or retry; use reviewed workflow context if needed, and label fallback distinctly. Do not install or execute hooks/scripts without review.

## Product and data constraints

- Trace is local-first: Kotlin, Jetpack Compose, Room schema 9, no INTERNET permission and Android backup disabled. Privacy, existing constraints, and physical data retention are unchanged.
- Keep `com.unravel.lifelab.test.native`, the preserved debug signer, Android 8.0/API 26+, JDK 17, Gradle 8.13, and Android SDK 36.
- Existing Note/Task data, hidden task dates/status, and earlier releases must be preserved. Updates and restores must not require uninstall or data clearing.
- Native preview.1 is versionCode 2 and preview.2 is versionCode 3. The V4.3 public debug prerelease is `v0.4.0-native-preview.3`, versionCode 4, with the same app identity and preserved debug signer. It is not a stable or production release.
- Tasks: completed main tasks are grouped below a divider with a muted, struck-through title; Done remains separate from child checks. Compact task detail retains add, reorder, and remove, with round, accessible, reversible subtask checks and a count. Notes: the header shows the title, the note's actual update time, and a live grapheme count of the visible body (whitespace excluded, visible punctuation counted, title excluded), followed by the folder row and divider before the paper body.
- The recursive note-folder move picker has independent expand arrows and selection, visible current ancestry, and disambiguated labels for duplicate names. Stale destinations are guarded; orphaned or cyclic entries are projected safely without mutating the database. Creating a child or root folder is validated transactionally. Move existing clean records only; dirty records must be saved and reopened or continue without moving. Existing moves remain membership-only compare-and-set updates with conditional in-session Undo; tasks remain flat lists.
- Files import/export standalone data at 32 MiB per file. Legacy restore is only into an empty native workspace and is not a full native backup.
- Keep Health and Mental facts in PersonalRepository. Preserve typed IDs, source wording, date precision, optional intensity and the original interpretation of observations. Require a fresh file grant in a new session. Separate follow-ups include analytics, budgets, Calendar, Settings and localization. Preserve all user-authored text exactly. Web services, automatic imports and permanent purge are outside the authorized scope.

## Evidence and documentation

- Report real evidence. Claim tests only after they were run. Separate JVM tests, source-extracted SQLite checks, compiled AndroidTest APK, and device/runtime acceptance.
- Do not call compiled artifacts or synthetic checks "device verified." Final device, instrumentation, and upgrade acceptance remain pending.
- Never invent test results, tool invocation, runtime behavior, or release status. Keep docs accurate to the source of truth and update them alongside code, with public links only, no license change, and no private links.
- Do not hard-code an intermediate development commit as a release. The exact final build report is provided on release with source commit, executed test counts, signing, checksum, and acceptance status.
- Maintain concrete project docs after actual changes. Keep active engineering docs concise and English-only; preserve history and localization.

## Build and verification

```sh
gradle -p native-android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

Use no wrapper scripts. Configure Android SDK paths locally and never commit machine-specific paths, secrets, or private data. Android instrumentation requires an explicitly selected clean test device with synthetic data. Refer to the release test report for the actual final source, executed checks, and artifact verification.

Release links and assets are checked during the release gate; the V4.3 public debug prerelease is `v0.4.0-native-preview.3`, not a stable or production release.
