# Trace Native Preview 0.4.0-native-preview.2

This independent Android preview uses Kotlin, Jetpack Compose, and Room schema 5. Earlier Java/WebView releases, including v0.3.0, remain available and are not replaced. Trace is the working name for LifeLab; the application ID is unchanged.

## Install and try

- Application ID: `com.unravel.lifelab.test.native`. Android 8.0/API 26 or newer. Working label: Trace.
- Private release: [v0.4.0-native-preview.2](https://github.com/unraveltao/lifelab/releases/tag/v0.4.0-native-preview.2). APK: [Trace-Native-v0.4.0-preview.2.apk](https://github.com/unraveltao/lifelab/releases/download/v0.4.0-native-preview.2/Trace-Native-v0.4.0-preview.2.apk). Release links and assets are verified before publishing.
- Check the published checksum before installing. This is a private debug preview, not a production-signed release. The debug signer is preserved.
- Native preview.1 has the same app identity and versionCode 2. This build is versionCode 3, versionName `0.4.0-native-preview.2`. Install as an update; do not uninstall or clear data.
- Room schema 5 is unchanged. Existing Note/Task data and hidden task dates/status must be preserved. Do not downgrade an updated database or uninstall before backing up.
- No INTERNET permission; Android backup is disabled. Data stays local unless explicitly exported. Use synthetic data for acceptance.

## What to verify on a phone

1. **Navigation and global +** — Check icon-only rounded navigation with distinct touch targets. Switch Light, Dark and optional themes in Settings; verify persistence after restart. The global + contains exactly Quick Note, Quick Task, and Import File. Dismiss it by tapping outside or pressing Back; do not expect a keyboard before choosing an action.
2. **Quick Task Add/IME and cancellation** — Create a title-only task. Verify the guard on empty/valid input, Add behavior with the IME open, and cancellation. Cancellation must not create a task; invalid input must remain editable. Add details and subtasks only when needed.
3. **Notes and tasks** — Check the title-and-body paper-style editor, Note formatting and undo/redo, saving/reopening, four distinct task-state icons, and separate subtask progress. Verify task children, status, and existing data. Hidden task dates/status must survive upgrade.
4. **Collections and move + Undo** — Use the shared drawer for real folders/lists. Move an existing clean note or task and confirm content is preserved. The move is membership-only via compare-and-set; Undo is conditional and available only in the current session. No virtual view is a move destination. For a dirty record, save and reopen or continue without moving.
5. **Files and legacy restore** — Import and export a synthetic standalone file; verify the 32 MiB per-file limit. Cancel without adding records, export an imported synthetic file and compare SHA-256. Legacy restore is supported only into an empty native workspace and is not a full native backup. Menu includes Settings, Files, Legacy Backup and the Lab entry (native experiments pending).
6. **Privacy and migration** — Confirm no INTERNET permission and disabled Android backup. Upgrade from preview.1 without uninstall or clearing. Verify old Note/Task data and hidden task dates/status remain. Final device and upgrade acceptance is still pending and must be recorded from an actual run.

## Known limits

- Pending: native note-to-file attachments, Finance, Health, Mental, Fitness, My Spaces, Lab native experiments, full native backup/restore/localization parity, and automatic update/heatmap.
- Legacy restore is not a complete export of current native data. Do not move irreplaceable personal data into this preview.
- Final build: 171/171 JVM tests passed; 22 source-extracted synthetic SQLite checks passed (not Android runtime). The AndroidTest APK, including the two new Room tests, compiled but was not executed. Device acceptance and in-place upgrade remain pending.

## Build and verify

Use JDK 17, Android SDK 36, and Gradle 8.13. Configure `ANDROID_HOME`/`ANDROID_SDK_ROOT` locally without committing machine-specific paths. Use no wrapper scripts.

```sh
gradle -p native-android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

The debug APK is generated under `native-android/app/build/outputs/apk/debug/`. Android instrumentation requires an explicitly selected clean test device with synthetic data. The release's final build report records the exact source commit, executed test counts, signing, checksum verification, and device/upgrade acceptance. Do not treat the intermediate development commit as a release.
