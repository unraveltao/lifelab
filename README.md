<div align="center">

<img src="docs/images/logo.png" width="124" alt="Trace — white life-trajectory mark">

# Trace

**Record. Reflect. Evolve.**

A local-first personal workspace for Android. Capture notes, organize tasks, and keep files close without turning everyday life into a form.

[**Android preview APK**](https://github.com/unraveltao/lifelab/releases/download/v0.4.0-native-preview.3/Trace-Native-v0.4.0-preview.3.apk) · [**Release v0.4.0-native-preview.3**](https://github.com/unraveltao/lifelab/releases/tag/v0.4.0-native-preview.3) · [**Preview guide**](native-android/PREVIEW.md)

<img src="docs/images/ui-preview.png" width="800" alt="Trace paper-style note and task editor with four-state task menu">
<br>
<sub>Historical V4.1 design preview · synthetic examples, not an Android device screenshot.</sub>

</div>

> [!IMPORTANT]
> Trace is the working name of the app formerly called LifeLab. This repository and its Android builds are public debug prereleases. Keep existing installations and backups; do not use a prerelease build as the only copy of important personal data.

## What you can do

- **Notes** — Write in a paper-style editor with a title, the note's actual update time, and a live grapheme count of the visible body (whitespace excluded, visible punctuation counted, title excluded). A folder row and divider separate the header from the paper body. Optional formatting and favorites remain available.
- **Tasks** — Capture a title quickly with a guard. Compact task detail keeps add, reorder, and remove for subtasks, with round, accessible, reversible subtask checks and a count. Four distinct task-state icons remain, and Done stays separate from child checks. Completed main tasks are grouped below a divider with a muted, struck-through title.
- **Folders** — Use the recursive note-folder move picker with independent expand arrows and selection, visible current ancestry, and disambiguated labels for duplicate names. Stale destinations are guarded; orphaned or cyclic entries are projected safely without mutating the database. Creating a child or root folder is validated transactionally. Existing clean records can be moved; dirty records must be saved and reopened or continue without moving. Moves are membership-only compare-and-set updates with conditional in-session Undo; tasks remain flat lists and no virtual view is a move destination.
- **Files** — Import or export standalone files up to 32 MiB per file. Legacy restore is available only into an empty native workspace.
- **Navigation** — Icon-only rounded navigation and a global + with exactly Quick Note, Quick Task, and Import File.
- **Local-first** — Kotlin, Jetpack Compose, and Room; no INTERNET permission, Android backup disabled. Preview data stays local unless you explicitly export it.

<p align="center">
  <img src="docs/images/collections.png" width="800" alt="Trace collection and move design">
  <br>
  <sub>Historical collection and move design · synthetic UI preview, not an Android device screenshot.</sub>
</p>

## Get started

1. Open the public [release v0.4.0-native-preview.3](https://github.com/unraveltao/lifelab/releases/tag/v0.4.0-native-preview.3). Use the release assets and their published checksum and test report to verify the build.
2. Download the signed [preview APK](https://github.com/unraveltao/lifelab/releases/download/v0.4.0-native-preview.3/Trace-Native-v0.4.0-preview.3.apk) and verify its published checksum. Requires Android 8.0/API 26 or newer. Install without uninstalling an earlier app or clearing data.
3. This preview retains the application ID `com.unravel.lifelab.test.native` and the preserved debug signer. This build is versionCode `4`, versionName `0.4.0-native-preview.3`; earlier preview.2 used versionCode `3` and preview.1 used versionCode `2` with the same app identity. Room schema 5 is unchanged. This is a public debug prerelease, not a stable or production release, and the license is unchanged. Synthetic checks cover data preservation; an in-place phone upgrade still requires acceptance.
4. Tap the global **+** for exactly **Quick Note**, **Quick Task**, or **Import File**. Use the shared drawer for folders and lists; use the note move picker to navigate and create nested folders.
5. Follow the [preview guide](native-android/PREVIEW.md) for phone acceptance, migration, privacy, and known limits.

## Development

The active native implementation is in `native-android/`. Earlier Java/WebView releases remain available; see the [historical UI test guide](UI-V04.md).

<details>
<summary>Build and test the Android preview</summary>

Use JDK 17, Android SDK 36, and Gradle 8.13. Configure SDK locations locally; do not commit machine-specific paths or secrets.

```sh
gradle -p native-android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

The debug APK is generated under `native-android/app/build/outputs/apk/debug/`. Android instrumentation must be run explicitly on a clean test device with synthetic data. The release report records the exact final source commit, executed test counts, signing, and checksum verification.

See the release test report for the verified final build results, including JVM and synthetic checks. The AndroidTest APK is not evidence of executed instrumentation. Device, instrumentation, and in-place upgrade acceptance remain pending.

</details>

## Pending

Native note-to-file attachments; Finance, Health, Mental, Fitness, My Spaces, and Lab native experiments; full native backup/restore/localization parity; automatic update/heatmap. Legacy restore is not a full native backup. Trace V4.4 is approved but queued separately after the V4.3 release: Inbox/Archive/Trash, manual Archive, reversible soft delete, batch selection, and opt-in retention settings defaulting to Never, with additive Room migrations. Those V4.4 features are not implemented.

[Engineering guidance](AGENTS.md) · [Preview guide](native-android/PREVIEW.md) · [Public releases](https://github.com/unraveltao/lifelab/releases)
