# LifeLab UI Test v0.3.0 (historical Java/WebView preview)

This release implemented the Engineering Space V0.4 design covering LL-01 through LL-06. The application version is 0.3.0 and the JSON database format is 3. The signed Android test APK is available in the private repository's [v0.3.0 release](https://github.com/unraveltao/lifelab/releases/tag/v0.3.0). This document records the historical preview; it does not describe the current Kotlin native build.

## Installation and rollback

1. Keep existing LifeLab and LifeLab Test installations. Open the signed APK on the vivo X80; **LifeLab UI Test** should appear separately. It uses package `com.unravel.lifelab.test.ui`, an independent attachment URI and Android 8 (API 26) or later.
2. First restore only the included `LifeLab-UI-synthetic-v0.3.json`. The original synthetic v0.1 and v0.2 files can be used separately to test migration. Export a full JSON backup from the old app if needed, and retain the original. The restore preview shows format and record counts; only explicit confirmation replaces this test app's data. Backups and attachments are plaintext.
3. The test APK is signed with a temporary certificate; rebuilding may use a different certificate. Retain the supplied APK. A differently signed APK with the same package cannot upgrade it. To return to the old version, open the original app, whose private data is separate.
4. The new JSON format is 3; older apps support their own backup formats. Use retained older JSON for rollback. Before migration, preserve the original JSON. On confirmed restore, archive the previous state before atomic write. In-app backups remain in the app's private storage; an explicitly exported JSON is retained independently of the app.
5. There is no separate product text-length limit for notes or tasks. The database limit is 48 MiB and an attachment is limited to 8 MiB. On limit failure, retain the saved version and the current editor input and show a retry prompt. Browser localStorage quotas are separate.

## Changes

- Notes and Tasks share a drawer with a narrow strip of the underlying list remaining visible. When closed, each screen uses a compact single-column list and a single create button. The drawer displays actual counts; selecting a collection, Back or a horizontal gesture away from the system edge closes it.
- Tap the note body to edit. Favorites reference the original note ID. The toolbar edits Markdown source; the reader renders formatting and local images. Headings, bold, italic, lists, quotes, undo and redo are supported. Category, attributes, source, tags and moves are organized in the list management UI.
- Custom task lists are independent of All, Starred and Today. Lists can be renamed and reordered; deletion requires confirmation and moves tasks to Inbox. Move and order editing are available in detail. A title alone creates a task. Completed items are collapsed by default; subtask progress does not change the parent state. Planned date/time, deadline, status and favorite are stored independently.
- Four navigation entries, themes, fonts, Chinese and English, Today, self-assessments, experiments and attachments are preserved. Attachments use private Android storage and read-only URI grants; confirm before viewing sensitive files externally. No Android INTERNET permission.

## Reproducible build

On Windows use JDK 17, Android SDK platform 36, Build Tools 36.0.0 and Python. From the root:

```powershell
$sdk = 'C:\path\to\Android\Sdk'
$jdk = 'C:\path\to\jdk-17'
.\build.ps1 -Sdk $sdk -Jdk $jdk -OutputDirectory (Join-Path $PWD 'build/ui-test') -ParallelTest
node --test tests/model.cjs
```

Browser regression uses Edge and Playwright Core in an isolated workspace. Set `PLAYWRIGHT_PATH` and `CHROMIUM_PATH`, then run `node tests/ui.cjs` and `node tests/markdown-ui.cjs`. Point `LIFELAB_ASSETS` at extracted APK assets to test the signed APK's WebView files. Set `LIFELAB_SCREENSHOTS` for screenshots. Run `node tests/capture.cjs` with `LIFELAB_CAPTURE_DIR` and `LIFELAB_BASELINE_ASSETS` for reproducible before/after capture. It records consecutive Chromium mobile-viewport screenshots; FFmpeg can encode them into a silent MP4.

## Historical acceptance evidence

- v0.2.0 source commit `1f33ba4`: the original APK digest and signature were checked and six historical mobile-viewport regressions rerun. Device verification covered installation, note/task persistence, synthetic v0.2 restore and system attachment viewing. Original v0.1 Android restore and complete JSON export lacked independent device evidence.
- v0.3.0 APK was built and verified for v2/v3 signature, permissions and attachment provider. Its WebView files matched source bytes. Nine model tests and eight offline Chromium mobile-viewport regressions passed; Markdown round trips and PNG/PDF attachment bytes were checked. Synthetic fixtures covered backup round trips, migration, failure protection, attachment rejection/allowance, 10k and 50k character text, independent status/progress and gestures.
- v0.3.0 had not been installed or run on the vivo X80 at that checkpoint. The four-panel screenshot/video came from desktop Chromium mobile viewports. Device installation, gestures, system Back, keyboard, background save, system file picker/attachments and cold restart after original v0.1/v0.2 restore remained pending. GPT-to-phone MCP was not connected.

## Historical device checklist

- Install the independent UI Test and import its synthetic JSON. Open both drawers via menu and horizontal gesture; check the narrow underlying strip, vertical scroll and Back.
- Create a note, format it, attach synthetic text/image, background and return, inspect autosave. Edit the original via Favorites; unstar and verify the original collection.
- Create two lists and title-only tasks, favorite and move one, and set an independent deadline. Complete all subtasks while the main state remains Review; test collapse and restart.
- Export synthetic backup, restore an original v0.1/v0.2 fixture, then inspect version, body, original ID relationships, attachments and restart persistence. Check airplane mode, language and theme.
