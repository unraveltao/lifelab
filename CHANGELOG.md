# Changelog

## v0.4.0-native-preview.2 — Trace V4.1 (private preview)

The signed debug preview has passed the build gate; actual device and in-place upgrade acceptance remain pending. The release test report records evidence.

### Changed

- Working product label is Trace, formerly LifeLab. Application ID `com.unravel.lifelab.test.native`, debug signer, Kotlin/Compose/Room schema 5, and the Android 8.0/API 26+ baseline remain unchanged.
- Native preview.1 was versionCode 2 with the same app identity; this build is versionCode 3, versionName `0.4.0-native-preview.2`. Upgrade without uninstalling or clearing data; synthetic checks cover preservation of Note/Task data and hidden task dates/status; an actual upgrade still requires acceptance.
- Notes and tasks use the title-and-body paper-style editor. Tasks expose four distinct state icons and separate subtask progress, with title-only quick capture guarded.
- Navigation is icon-only and rounded. The global + contains exactly Quick Note, Quick Task, and Import File.
- The shared collection drawer uses real folders/lists. Existing clean records can move between collections; dirty records must be saved and reopened or continue without moving. Moves are membership-only compare-and-set updates with conditional in-session Undo; no virtual view is a move destination.
- Files support standalone import/export up to 32 MiB per file. Legacy restore is limited to an empty native workspace.
- Privacy remains local-first: no INTERNET permission and Android backup disabled.

### Verification

- Final build: 171/171 JVM tests passed; 22 source-extracted synthetic SQLite checks passed (not Android runtime). Two additional Room instrumentation tests compiled; the instrumentation APK was not executed. Final device and upgrade acceptance remain pending.

### Pending

- Native note-to-file attachments; Finance, Health, Mental, Fitness, My Spaces, and Lab native experiments; full native backup/restore/localization parity; automatic update/heatmap. Earlier Java/WebView releases remain available.
