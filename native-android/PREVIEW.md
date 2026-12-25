# Trace Native Preview 0.4.0-native-preview.3

This independent Android preview uses Kotlin, Jetpack Compose, and Room schema 5. Earlier Java/WebView releases, including v0.3.0, remain available and are not replaced. Trace is the working name for LifeLab; the application ID is unchanged. This is a public debug prerelease, not a stable or production release.

## Install and try

- Application ID: `com.unravel.lifelab.test.native`. Android 8.0/API 26 or newer. Working label: Trace.
- Public prerelease: [v0.4.0-native-preview.3](https://github.com/unraveltao/lifelab/releases/tag/v0.4.0-native-preview.3). APK: [Trace-Native-v0.4.0-preview.3.apk](https://github.com/unraveltao/lifelab/releases/download/v0.4.0-native-preview.3/Trace-Native-v0.4.0-preview.3.apk). The release test report and checksum document the verified artifact.
- Check the published checksum before installing. This is a public debug preview, not a production-signed release, and no license change applies. The debug signer is preserved.
- Native preview.1 has versionCode 2 and preview.2 has versionCode 3, both with the same app identity. This build is versionCode 4, versionName `0.4.0-native-preview.3`. Install as an update; do not uninstall or clear data.
- Room schema 5 is unchanged. Existing Note/Task data and hidden task dates/status must be preserved. Do not downgrade an updated database or uninstall before backing up.
- No INTERNET permission; Android backup is disabled. Data stays local unless explicitly exported. Use synthetic data for acceptance, never real personal records.

## What to verify on a phone

1. **Navigation and global +** — Check icon-only rounded navigation with distinct touch targets. Switch Light, Dark and optional themes in Settings; verify persistence after restart. The global + contains exactly Quick Note, Quick Task, and Import File. Dismiss it by tapping outside or pressing Back; do not expect a keyboard before choosing an action.
2. **Quick Task Add/IME and cancellation** — Create a title-only task. Verify the guard on empty/valid input, Add behavior with the IME open, and cancellation. Cancellation must not create a task; invalid input must remain editable. In compact task detail, confirm add, reorder, and remove for subtasks and a subtask count.
3. **Notes, header, and tasks** — Check the paper-style editor: title, actual update time, and live visible body grapheme count (whitespace excluded, visible punctuation counted, title excluded), then folder row and divider before the paper body. Verify formatting, undo/redo, and saving/reopening. Confirm four distinct task-state icons, round accessible reversible subtask checks, and that Done stays separate from child checks. Completed main tasks must appear grouped below a divider with a muted, struck-through title. Hidden task dates/status must survive upgrade.
4. **Recursive folders and moves** — Open the note move picker, then expand and collapse nested note folders independently of selection, and check visible current ancestry and disambiguated labels for duplicate names. Confirm stale destinations are guarded. Create a child folder and a root folder; check that the new folder becomes selectable. Safe orphan/cycle projection and transactional validation are covered by source-level checks; do not corrupt your own data to test them. Move an existing clean note or task and confirm content is preserved. Moves are membership-only compare-and-set updates; Undo is conditional and available only in the current session. Tasks remain flat lists; no virtual view is a move destination. For a dirty record, save and reopen or continue without moving.
5. **Upgrade from preview.2** — Install over preview.2 without uninstall or clearing data, using the same signer and application ID. With synthetic content, verify notes, tasks, hidden task dates/status, and folder membership remain intact. Record actual upgrade acceptance only from a real run.
6. **Files and legacy restore** — Import and export a synthetic standalone file; verify the 32 MiB per-file limit. Cancel without adding records, export an imported synthetic file and compare SHA-256. Legacy restore is supported only into an empty native workspace and is not a full native backup. Menu includes Settings, Files, Legacy Backup and the Lab entry (native experiments pending).
7. **Privacy and migration** — Confirm no INTERNET permission and disabled Android backup. Final device, instrumentation, and upgrade acceptance are still pending and must be recorded from actual runs.

## Known limits

- Pending: native note-to-file attachments, Finance, Health, Mental, Fitness, My Spaces, Lab native experiments, full native backup/restore/localization parity, and automatic update/heatmap. V4.4 — Inbox/Archive/Trash, manual Archive, reversible soft delete, batch selection, opt-in retention settings defaulting to Never, and additive Room migrations — is queued separately after the V4.3 release and is not implemented.
- Legacy restore is not a complete export of current native data. Do not move irreplaceable personal data into this preview.
- Evidence: see the release test report for the exact final source, build, executed JVM and synthetic checks. AndroidTest compilation does not constitute execution; device and in-place upgrade acceptance remain pending.

## Build and verify

Use JDK 17, Android SDK 36, and Gradle 8.13. Configure `ANDROID_HOME`/`ANDROID_SDK_ROOT` locally without committing machine-specific paths. Use no wrapper scripts.

```sh
gradle -p native-android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

The debug APK is generated under `native-android/app/build/outputs/apk/debug/`. Android instrumentation requires an explicitly selected clean test device with synthetic data. The release's final build report records the exact source commit, executed test counts, signing, checksum verification, and device/upgrade acceptance. Do not treat the intermediate development commit as a release.
