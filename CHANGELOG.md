# Changelog

## v0.4.0-native-preview.3 — Trace V4.3 (public debug prerelease)

This bounded public debug prerelease is not a stable or production release; the license is unchanged. Release links and assets are verified before publishing. Actual device, instrumentation, and in-place upgrade acceptance remain pending, and the release report records final verified evidence.

### Changed

- Repository is now public. Application ID `com.unravel.lifelab.test.native`, preserved debug signer, Kotlin/Compose/Room schema 5, no INTERNET permission, disabled Android backup, and the Android 8.0/API 26+ baseline remain unchanged.
- This build is versionCode 4, versionName `0.4.0-native-preview.3`; preview.2 (versionCode 3) and preview.1 (versionCode 2) are retained with the same app identity. Upgrade without uninstalling or clearing data; an actual in-place upgrade still requires acceptance.
- Tasks group completed main tasks below a divider with a muted, struck-through title. Done stays separate from child checks. Compact task detail has round, accessible, reversible subtask checks with a count, while add, reorder, and remove remain available.
- Notes show the title, the actual update time, and a live grapheme count of the visible body (whitespace excluded, visible punctuation counted, title excluded), then the folder row and divider before the paper body.
- The note-folder move picker supports recursive note folders with independent expand arrows and selection, visible current ancestry, and disambiguated labels for duplicate names. Stale destinations are guarded; orphaned or cyclic entries are projected safely without mutating the database. New child or root folders are validated transactionally. Existing moves remain membership-only compare-and-set updates with conditional in-session Undo; tasks remain flat lists and no new Room schema was added.

### Verification

- The release test report records exact final source, build, executed JVM and synthetic checks, and artifact verification. AndroidTest compilation does not constitute execution; device and in-place upgrade acceptance remain pending.

### Pending

- Native note-to-file attachments; Finance, Health, Mental, Fitness, My Spaces, and Lab native experiments; full native backup/restore/localization parity; automatic update/heatmap. Earlier Java/WebView releases remain available.
- Trace V4.4 is approved but queued separately after the V4.3 release: Inbox/Archive/Trash, manual Archive, reversible soft delete, batch selection, opt-in retention settings defaulting to Never, and additive Room migrations. These features are not implemented.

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
