<div align="center">

<img src="docs/images/logo.png" width="124" alt="Trace — white life-trajectory mark">

# Trace

**Record. Reflect. Evolve.**

A local-first personal workspace for Android. Capture notes, organize tasks, and keep files close without turning everyday life into a form.

[**Android preview APK**](https://github.com/unraveltao/lifelab/releases/download/v0.4.0-native-preview.2/Trace-Native-v0.4.0-preview.2.apk) · [**Release v0.4.0-native-preview.2**](https://github.com/unraveltao/lifelab/releases/tag/v0.4.0-native-preview.2) · [**Preview guide**](native-android/PREVIEW.md)

<img src="docs/images/ui-preview.png" width="800" alt="Trace paper-style note and task editor with four-state task menu">
<br>
<sub>Approved V4.1 design preview · synthetic examples, not an Android device screenshot.</sub>

</div>

> [!IMPORTANT]
> Trace is the working name of the app formerly called LifeLab. This repository and the Android build are private debug previews. Keep existing installations and backups; do not use a preview build as the only copy of important personal data.

## What you can do

- **Notes** — Write in a title-and-body paper-style editor, use optional formatting and favorites, then reopen saved notes in the local workspace.
- **Tasks** — Capture a title quickly with a guard, add a body and subtasks, and use four distinct task-state icons with separate subtask progress.
- **Collections** — Use the shared drawer for real folders and lists. Move existing clean records; dirty records must be saved and reopened or continue without moving. Moves are membership-only compare-and-set updates; Undo is conditional and session-only, and no virtual view is a move destination.
- **Files** — Import or export standalone files up to 32 MiB per file. Legacy restore is available only into an empty native workspace.
- **Navigation** — Icon-only rounded navigation and a global + with exactly Quick Note, Quick Task, and Import File.
- **Local-first** — Kotlin, Jetpack Compose, and Room; no INTERNET permission, Android backup disabled. Preview data stays local unless you explicitly export it.

<p align="center">
  <img src="docs/images/collections.png" width="800" alt="Trace collection and move design">
  <br>
  <sub>Approved collection and move design · synthetic UI preview, not an Android device screenshot.</sub>
</p>

## Get started

1. Open the private [release v0.4.0-native-preview.2](https://github.com/unraveltao/lifelab/releases/tag/v0.4.0-native-preview.2) with repository access. Release links and assets are verified before publishing.
2. Download the signed [preview APK](https://github.com/unraveltao/lifelab/releases/download/v0.4.0-native-preview.2/Trace-Native-v0.4.0-preview.2.apk) and verify its published checksum. Requires Android 8.0/API 26 or newer. Install without uninstalling an earlier app or clearing data.
3. The preview retains the application ID `com.unravel.lifelab.test.native` and preserved debug signer. This build is versionCode `3`, versionName `0.4.0-native-preview.2`; earlier native preview.1 used the same app identity with versionCode `2`. Room schema 5 is unchanged. Data preservation is covered by synthetic checks; an in-place phone upgrade still requires acceptance.
4. Tap the global **+** for exactly **Quick Note**, **Quick Task**, or **Import File**. Use the shared drawer for collections.
5. Follow the [preview guide](native-android/PREVIEW.md) for phone acceptance, migration, privacy, and known limits.

## Development

The active native implementation is in `native-android/`. Earlier Java/WebView releases remain available; see the [historical UI test guide](UI-V04.md).

<details>
<summary>Build and test the Android preview</summary>

Use JDK 17, Android SDK 36, and Gradle 8.13. Configure SDK locations locally; do not commit machine-specific paths or secrets.

```sh
gradle -p native-android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

The debug APK is generated under `native-android/app/build/outputs/apk/debug/`. Android instrumentation must be run explicitly on a clean test device with synthetic data. The release report records the exact final source commit, executed test counts, signing, and checksum verification. The final build passed 171/171 JVM tests and 22 source-extracted synthetic SQLite checks. Android instrumentation compiled but has not run. Device and in-place upgrade acceptance remain pending.

</details>

## Pending

Native note-to-file attachments; Finance, Health, Mental, Fitness, My Spaces, and Lab native experiments; full native backup/restore/localization parity; automatic update/heatmap. Legacy restore is not a full native backup.

[Engineering guidance](AGENTS.md) · [Preview guide](native-android/PREVIEW.md) · [Private releases](https://github.com/unraveltao/lifelab/releases)
