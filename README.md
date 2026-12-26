<div align="center">

<img src="docs/images/logo.png" width="124" alt="Trace — white life-trajectory mark">

# Trace

**Record. Reflect. Evolve.**

A local-first personal workspace for Android. Capture notes, organize tasks, and keep files close without turning everyday life into a form.

[**Earlier Preview.3 APK**](https://github.com/unraveltao/lifelab/releases/download/v0.4.0-native-preview.3/Trace-Native-v0.4.0-preview.3.apk) · [**Release v0.4.0-native-preview.3**](https://github.com/unraveltao/lifelab/releases/tag/v0.4.0-native-preview.3) · [**Preview guide**](native-android/PREVIEW.md)

<img src="docs/images/ui-preview.png" width="800" alt="Trace paper-style note and task editor with four-state task menu">
<br>
<sub>Historical V4.1 design preview · synthetic examples, not an Android device screenshot.</sub>

</div>

> [!IMPORTANT]
> Trace is the working name of the app formerly called LifeLab. The latest public build is Preview.3. The Finance, Health and Mental preview is local only. Keep existing installations and backups; do not use a prerelease build as the only copy of important personal data.

## Try the local personal spaces preview

Use the same-signer versionCode 7 APK with synthetic data. Keep Preview.4 on hold after a hard-stop test lost the last lifecycle change. Upgrade in place without clearing storage. Use [the acceptance guide](native-android/PREVIEW.md) before testing an upgrade. The public link above points to the previous version.

1. In **Menu → Finance**, add a currency account, its signed opening balance and opening date. Create expense and income categories. Use the contextual plus to add a transaction.
2. Check the overview and transaction list. Opening balances contribute to assets only. A transfer between different accounts in the same currency moves money between them. Income and expenses stay unchanged.
3. Open a transaction to review its memo, account, source and related records. Undo requires the exact original revision and no dependent links. A void preserves prior versions.
4. Import a local CSV, literal-value XLSX, flat JSON array or structured draft. Map fields, correct invalid rows, review possible repeats and confirm only the selected rows. Posted transactions can be exported as JSON.
5. In Notes or Tasks, long-press to select records. Archive keeps them out of active lists. Trash is reversible. Restore a folder tree or task list through its owner. Review reminders are opt-in and never erase items.

## Health and Mental

Open **Menu → Health** to record symptoms, updates to an existing episode, visits, documented conditions or medication history. Open **Menu → Mental** for an event, an optional check-in or a reflection. Observations keep the precision you enter. A date without a time stays date-only and an absent date stays unknown. There is no automated diagnosis or score.

- Quick Note and Reflection use the original Notes editor. Choose existing notes and tasks by their actual folders and lists. Confirming a link preserves the originals. Reopening a linked file requires explicit approval for this session.
- Use **Manage metrics** to define a value type, icon, unit or scale. Pin any number, including zero. Changing the type, unit or scale requires confirmation of a new version. Older readings keep their previous meaning.
- Review local CSV, XLSX, JSON or structured drafts. Select the parent when an imported update depends on it. Check the receipt before leaving. Undo requires unchanged records and no new dependencies. No file is sent to an AI service.

## Existing features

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

## Install the previous public preview

1. Open the public [release v0.4.0-native-preview.3](https://github.com/unraveltao/lifelab/releases/tag/v0.4.0-native-preview.3). Use the release assets and their published checksum and test report to verify the build.
2. Download the signed [preview APK](https://github.com/unraveltao/lifelab/releases/download/v0.4.0-native-preview.3/Trace-Native-v0.4.0-preview.3.apk) and verify its published checksum. Requires Android 8.0/API 26 or newer. Install without uninstalling an earlier app or clearing data.
3. This preview retains the application ID `com.unravel.lifelab.test.native` and the preserved debug signer. That published build is versionCode `4`, versionName `0.4.0-native-preview.3`; earlier preview.2 used versionCode `3` and preview.1 used versionCode `2` with the same app identity. Room schema 5 is unchanged. This is a public debug prerelease, not a stable or production release, and the license is unchanged. Synthetic checks cover data preservation; an in-place phone upgrade still requires acceptance.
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

## Limits

The Finance candidate separates CNY, USD, EUR, JPY and KWD. There is no conversion, banking sync, budget automation or remote AI service. Legacy restore requires an empty workspace. Neither a statement export nor the historical WebView backup captures the full native database. Use synthetic records for preview testing. Health, Mental, Calendar, Settings and other personal spaces follow separately.

[Engineering guidance](AGENTS.md) · [Preview guide](native-android/PREVIEW.md) · [Public releases](https://github.com/unraveltao/lifelab/releases)
