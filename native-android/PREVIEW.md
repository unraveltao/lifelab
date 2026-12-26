# Trace personal spaces · local preview.6

This local debug build uses application ID `com.unravel.lifelab.test.native`, versionCode 7, versionName `0.4.0-native-preview.6`, Android 8.0/API 26 or newer and Room 10. The previous [public Preview.3](https://github.com/unraveltao/lifelab/releases/tag/v0.4.0-native-preview.3) is versionCode 4 and Room 5. This branch has no public Finance download.

## Install without clearing data

Use a clean, explicitly selected test device and synthetic fixtures. Verify the package, signer and APK SHA-256 against the attached local report. Start on Preview.3, add notes, a three-level folder tree, tasks with children, a list and a small test file. Record IDs, visible text, status and file hash. Install the matching Finance APK in place with `adb -s <serial> install -r <apk>`. Never uninstall, clear storage or downgrade the migrated database. Compare the data after relaunch. Existing installations and independent backups must be preserved.

## Durability checks

Preview.4 is on hold. Keep its original signed APK and report for comparison. Use synthetic data in a separate test image. In a disposable test database, check the production write connection inside a transaction on first open and reopen. Confirm synchronous EXTRA is active. Record current lifecycle and journal rows after Archive and Restore. Verify the same rows survive both an application restart and abrupt test-emulator termination, without a manual filesystem sync between acknowledgment and termination. Never power-cycle a real device for this test. Keep the original fixture, hashes and runner output.

Production uses the [AndroidX connection API](https://developer.android.com/reference/kotlin/androidx/sqlite/db/SupportSQLiteDatabase) to apply synchronous mode across the pool. Android releases before API 30 use a single TRUNCATE journal connection. See [SQLite synchronous settings](https://sqlite.org/pragma.html#pragma_synchronous) for the distinction between application crashes and OS power loss. These checks do not guarantee reliability of every physical storage controller.

## Finance acceptance

1. Start with a CNY account opening at 2,000 and a second CNY account at zero. Add 3,200 income and 720 expense in the same month. The month should show 4,480 assets and +2,480 cash flow. Transfer 300 between the accounts. Each side changes in the opposite direction and totals stay fixed.
2. Use separate JPY and CNY groups. Confirm rejection of mixed-currency transfers, same-account transfers, negative posting amounts and unsupported currencies. Record CNY 0.10 and JPY 500, restart, change the display locale and export to JSON. Reopen that file for review. Currency precision and memo contents must remain exact.
3. A sample statement uses explicit direction and a positive amount. Choose matching existing account and category names or IDs. The JSON export uses catalog IDs. It is an exchange file, so importing into a different catalog requires mapping the IDs. Review input is bounded to 2 MiB, 1,000 rows, 48 fields and 8,192 characters per cell. Formulas and macros are unsupported. Use a trusted local provider for imports and exports.

```csv
Date,Type,Amount,Currency,Account,Category,Memo,Source ID
2026-12-01,EXPENSE,0.10,CNY,Cash,Food,"午餐, 路上",meal-1
03/04/26,EXPENSE,"1,234",CNY,Cash,Food,Check formats,meal-2
```

4. The second row requires explicit date and amount decisions. Cancel at confirmation and verify no writes. Import selected valid rows and verify the receipt. Retry the same source. Check that stable IDs cannot be silently replayed and uncertain repeats require explicit approval.
5. Undo a new untouched import. Repeat after an edit or link and confirm that no row is undone on conflict. Verify the original file and note survive unlinking. A legacy restore into a Finance-only workspace must fail without modifying its ledger.

## Record lifecycle acceptance

- Archive, unarchive, trash and restore a mix of completed and open tasks plus notes. Check counts, search, keyboard, accessibility, rotation, batch scope and conditional Undo. Removing an existing child from a saved checklist retains its stored row.
- Confirm nested folder and flat list counts before moving them to Trash. Restore the owner and check that independently trashed records stay in Trash. Check missing-parent fallback and stale selection rejection.
- Retention starts at Never. The 7, 30 and 90 day settings provide review estimates. There is no scheduled purge.

## Health and Mental acceptance

Use synthetic examples. Do not enter clinical data or rely on this test build as the only copy of a record. Local files must come from a trusted provider. The selected file is read only after explicit selection. Review does not save any records.

1. Start with no pins. In Health create a symptom episode and add a change to that same episode. Try a visit without a date, record its actual source, then archive and restore. In Mental add a reflection in a nested note folder and an event with a date. Add two self-reported labels without intensity. Check the original text after restart.
2. Import a symptom with a dependent update and a measurement that lacks a definition. Try the dependent row alone, then cancel the draft. Verify an unchanged database. Confirm the two valid rows and check the receipt. Import a structured Mental draft with a linked event and check-in. Reject any intensity without a scale. A user may explicitly opt in to a 0–10 scale for manual check-ins.
3. Select an active and a completed task with a separate selection control. Confirm, open the original from the related event and return through the inverse link. Verify the original task status, list and subtasks. Unlink one task without deleting its contents. Test notes from two nested folders, stale selections and a denied file. After process restart the file must be hidden until consent is renewed.
4. Define two metrics, record zero and a later nonzero result with a gap. Verify no interpolated values. Check 7, 30 and 90-day windows, reorder pins and unpin all. Change a unit and cancel the confirmation. Confirm a new version separately. Earlier versions must keep their original meaning. Search after archive and verify the history is available after restoration.
5. Test loading and closing on a small display, keyboard visibility, light and dark themes, long labels, restart and an in-place upgrade. Keep any independently stored backup. Never downgrade a migrated database.

## What to verify on a phone

1. **Navigation and global +** — Check icon-only rounded navigation with distinct touch targets. Switch Light, Dark and optional themes in Settings; verify persistence after restart. Outside Finance, the global + offers Quick Note, Quick Task and Import File. Within Finance it provides the transaction entry. Dismiss it by tapping outside or pressing Back; do not expect a keyboard before choosing an action.
2. **Quick Task Add/IME and cancellation** — Create a title-only task. Verify the guard on empty/valid input, Add behavior with the IME open, and cancellation. Cancellation must not create a task; invalid input must remain editable. In compact task detail, confirm add, reorder, and remove for subtasks and a subtask count.
3. **Notes, header, and tasks** — Check the paper-style editor: title, actual update time, and live visible body grapheme count (whitespace excluded, visible punctuation counted, title excluded), then folder row and divider before the paper body. Verify formatting, undo/redo, and saving/reopening. Confirm four distinct task-state icons, round accessible reversible subtask checks, and that Done stays separate from child checks. Completed main tasks must appear grouped below a divider with a muted, struck-through title. Hidden task dates/status must survive upgrade.
4. **Recursive folders and moves** — Open the note move picker, then expand and collapse nested note folders independently of selection, and check visible current ancestry and disambiguated labels for duplicate names. Confirm stale destinations are guarded. Create a child folder and a root folder; check that the new folder becomes selectable. Safe orphan/cycle projection and transactional validation are covered by source-level checks; do not corrupt your own data to test them. Move an existing clean note or task and confirm content is preserved. Moves are membership-only compare-and-set updates; Undo is conditional and available only in the current session. Tasks remain flat lists; no virtual view is a move destination. For a dirty record, save and reopen or continue without moving.
5. **Upgrade from Preview.3** — Install over Preview.3 without uninstall or clearing data, using the same signer and application ID. With synthetic content, verify notes, tasks, hidden task dates/status, and folder membership remain intact. Record actual upgrade acceptance only from a real run.
6. **Files and legacy restore** — Import and export a synthetic standalone file; verify the 32 MiB per-file limit. Cancel without adding records, export an imported synthetic file and compare SHA-256. Legacy restore is supported only into an empty native workspace and is not a full native backup. Menu includes Settings, Files, Legacy Backup and the Lab entry (native experiments pending).
7. **Privacy and migration** — Confirm no INTERNET permission and disabled Android backup. Record acceptance from the matching device and build evidence.

## Known limits

- A transaction export omits full database history, files and account definitions. Legacy backup supports the existing historical import format. Neither replaces a complete native backup.
- Keep real private data out of acceptance runs. Banking sync, network services and currency conversion are excluded. No INTERNET permission is requested. Android backup remains disabled.
- Refer to the artifact report for exactly which checks ran. Compiling the instrumentation APK alone cannot demonstrate runtime behavior.

## Build and verify

Use JDK 17, Android SDK 36, and Gradle 8.13. Configure `ANDROID_HOME`/`ANDROID_SDK_ROOT` locally without committing machine-specific paths. Use no wrapper scripts.

```sh
gradle -p native-android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

The debug APK is generated under `native-android/app/build/outputs/apk/debug/`. Android instrumentation requires an explicitly selected clean test device with synthetic data. The release's final build report records the exact source commit, executed test counts, signing, checksum verification, and device/upgrade acceptance. Do not treat the intermediate development commit as a release.
