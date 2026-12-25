# LifeLab Native Preview 0.4.0-native-preview.1

This independent Android preview uses Kotlin, Jetpack Compose, and Room. The previous Java/WebView UI Test remains available at [v0.3.0](https://github.com/unraveltao/lifelab/releases/tag/v0.3.0); this branch does not replace it.

## Install and try

- APK application ID: com.unravel.lifelab.test.native; launcher: LifeLab Native; Android 8.0/API 26 or newer.
- Download the signed debug preview APK and SHA256SUMS from the private repository's [Releases](https://github.com/unraveltao/lifelab/releases). Check the checksum before installing. This is a test build, not a production signing release.
- The previous UI Test uses a different package. Do not uninstall old apps or clear their data. Existing native preview installations signed with the same key can upgrade with the additive Room migration. Do not downgrade an updated native database or uninstall before backing up.
- No INTERNET permission; application backup by Android is disabled. Preview data stays in the local app database unless explicitly exported by the user. Use synthetic files and notes for the first acceptance run.

## What to verify on a phone

1. Overview, Notes, Tasks and Menu: icon-only rounded navigation, with four distinct touch targets. Switch Light, Dark and optional themes in Settings; check persistence after reopening.
2. Global +: Quick Note, Quick Task, Import File. Touch outside the menu or press Back to dismiss; no keyboard before action selection.
3. Notes: tap the title or body in the reader, edit, undo/redo, choose a folder, save, reopen. Verify that cancel/discard and delete confirmations protect existing data.
4. Tasks: create, change all four states, add/reorder subtasks and check independent progress. Back should save valid changes, and invalid input must remain editable. Explicit Cancel allows discarding.
5. Files: import a synthetic local file through Android's document picker (32 MiB per file). Cancel without adding records. Check the file name and size, then use explicit Export and compare SHA256 with the original. File data is stored once per imported record in bounded private database chunks; no source path or URI is retained.
6. Menu: Settings, Files, Legacy Backup and Lab entry. Legacy Backup restores supported legacy JSON into an empty native workspace only and preserves the original archive; it is not a complete export of current native data.

## Known limits

- This is a visual and functional preview, not the complete Personal Spaces release. Finance, Health, Mental, Fitness, My Spaces, and native Lab/Experiments are not implemented yet.
- Note-to-file attachments, all legacy feature parity, and a complete current-native backup/restore are still pending. Do not move irreplaceable personal data into the preview.
- The actual device acceptance is pending. A successful JVM test suite and compiled Android instrumentation APK are not proof that the phone UI or Room migrations have run on a device.

## Build and verify

Use JDK 17, Android SDK 36 and Gradle 8.13. Configure ANDROID_HOME/ANDROID_SDK_ROOT locally without committing machine-specific paths.

    gradle -p native-android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest

The standalone native debug APK is generated in native-android/app/build/outputs/apk/debug/. Android instrumentation requires an explicitly selected clean test device and synthetic data. The release's test report records the exact source commit, actual test counts, signing and checksum verification.
