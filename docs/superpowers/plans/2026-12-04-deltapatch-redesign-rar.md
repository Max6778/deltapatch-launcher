# DeltaPatch archive support and launcher redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** Accept supported RAR and 7z mod packages and replace the launcher’s cramped single-screen/dialog flow with a clean, Material-inspired mod library and full-page mod details and settings.

**Architecture:** Keep the existing Java 8, Android Activity, and injected DEX architecture. Add an archive reader layer over ZIP, Junrar, and Apache Commons Compress, package their runtime dependencies in the build workflow, and route local mod details and settings to dedicated Activities. Keep GameBanana results in the browser Activity and render a selected item as a full-page view so the existing download result contract remains intact.

**Tech Stack:** Java 8, Android API 21+, Android SDK 34 / D8, Junrar 8.1.2 + SLF4J API 2.0.17, Apache Commons Compress 1.28.0 + Commons IO 2.20.0 + Commons Codec 1.19.0 + Commons Lang 3.18.0.

**Spec:** `docs/superpowers/specs/2026-12-04-launcher-redesign-design.md`

## Global Constraints

- Stay within the existing Java 8 source and Android API 21 minimum, DEX injection, and Activity navigation architecture.
- Keep existing launcher features and stored preferences.
- Do not rebuild the launcher in a new UI framework or introduce tab navigation.
- Do not add archive creation.
- Reference kazwtto/KristalLauncher for Material 3 clarity, touch targets, and browse hierarchy; do not copy its assets or add favorites/recents.
- RAR and 7z read only selected entries; never extract arbitrary archive paths to disk. Cap RAR dictionaries and 7z LZMA/LZMA2 memory at 128 MiB.
- 7z is available on Android API 26+ only; it supports Copy, LZMA, LZMA2, BZIP2, Deflate, and AES-256/SHA-256. ZIP and RAR remain available on API 21–25.

## Review Focus

- ZIP, RAR4/RAR5/7, and 7z signatures: recognize file type independently of filename case and preserve ZIP behavior.
- Multipart, password-protected, malformed, or unsupported RAR/7z archives: show a recoverable format-specific error and clean temporary downloads.
- 7z compression methods outside Copy/LZMA/LZMA2/BZIP2/Deflate/AES-256: explain the unsupported method and leave the mod list unchanged.
- API 21–25 7z picks: explain the Android 8.0 requirement while leaving ZIP and RAR usable.
- Solid RAR archives with several relevant files: keep archive access sequential and avoid reopening once per entry where practical.
- Long mod names, descriptions, and large mod lists: preserve touch target size and allow scrolling without clipping.
- Back navigation from local and GameBanana mod details: return to the prior list and retain the browser’s search/results state.

## Tasks

### Task 1: Package the RAR and 7z readers in the injected DEX

**Files:**
- Modify: `.github/workflows/build.yml`
- Create: `third_party/README.md` (dependency/version/license note)

**Interfaces:**
- Produces Junrar 8.1.2, `slf4j-api` 2.0.17, Commons Compress 1.28.0, Commons IO 2.20.0, Commons Codec 1.19.0, and Commons Lang 3.18.0 jars under `build/lib/`, available on both `javac` classpath and D8 program inputs.

- [ ] Pin and download the six Maven Central jars before compilation; fail the workflow if any download is missing or empty.
- [ ] Pass all jars to `javac` and D8 while keeping `--release 8` and `--min-api 21`.
- [ ] Record Junrar’s UnRAR terms and restriction, plus Apache Commons Compress and its dependency notices/licenses, in `third_party/README.md`.
- [ ] Compile the existing Java sources and confirm D8 produces the extra DEX with all archive reader and dependency packages.

### Task 2: Read ZIP, RAR, and 7z mod packages through one importer

**Files:**
- Create: `src/com/deltapatch/launcher/ModArchive.java`
- Create: `src/com/deltapatch/launcher/SevenZipReader.java` (loaded only on Android API 26+)
- Delete: `src/com/deltapatch/launcher/ModZip.java` after moving its mod-specific scan/install logic into `ModArchive.java`
- Modify: `src/com/deltapatch/launcher/LauncherActivity.java`
- Modify: `src/com/deltapatch/launcher/ModBrowserActivity.java`

**Interfaces:**
- `ModArchive.scan(File archive): ModArchive.Scan` reads ZIP, RAR4/RAR5, or 7z metadata and entry names.
- `ModArchive.install(Context context, File archive, Scan scan, List<String> notes, Map<String,String> extra): List<Mod>` installs only patch, metadata, icon, and music entries.
- A format probe recognizes ZIP, RAR4/RAR5, and 7z signatures; 7z is dispatched behind an API 26 version guard. Unsupported inputs report their actual extension/type.

- [ ] Implement ZIP, RAR, and 7z reader adapters that expose normalized entry names, directory state, and input streams. Keep one archive instance sequential during install.
- [ ] Isolate SevenZFile references in `SevenZipReader` and check API 26 before loading it; configure a bounded LZMA/LZMA2 memory allowance and never enable Commons Compress broken-archive recovery.
- [ ] Reuse the existing VCDIFF source-size validation, icon-size cap, mod metadata, and music association.
- [ ] Update local file-picker input to recognize ZIP, RAR, and 7z signatures and preserve raw `.xdelta` handling.
- [ ] Update GameBanana’s file filtering, download validation, status copy, and result extra so `.zip`, `.rar`, and `.7z` all enter the same importer.
- [ ] Ensure malformed/unsupported archives remove their temporary download and leave no partial mod installed. Report password-required/multipart cases clearly.
- [ ] Compile the Java sources against the pinned jars.

### Task 3: Build shared launcher styling and the mod-library home page

**Files:**
- Create: `src/com/deltapatch/launcher/LauncherUi.java`
- Modify: `src/com/deltapatch/launcher/LauncherActivity.java`

**Interfaces:**
- `LauncherUi` provides the shared palette, spacing, typography, surfaces, buttons, and page header helpers to launcher Activities.

- [ ] Replace default unstyled vertical controls with a dark, readable home layout: game-file readiness, crash notice, mod-library heading/count, and clear mod rows.
- [ ] Keep enable/disable directly available on each mod row and expose chapter, fit status, and icon/name without requiring a dialog.
- [ ] Keep Play and Play original as the primary bottom actions; arrange Add mod, GameBanana, Saves, Game files, Restore, Settings, and Logs as secondary actions.
- [ ] Add explicit empty, loading, error, and disabled/busy states without changing patching behavior.
- [ ] Compile Java sources and inspect the main screen’s layout code for touch targets, overflow, and scroll ownership.

### Task 4: Make local mod details and Settings full-page Activities

**Files:**
- Create: `src/com/deltapatch/launcher/ModDetailsActivity.java`
- Create: `src/com/deltapatch/launcher/SettingsActivity.java`
- Modify: `src/com/deltapatch/launcher/Mod.java`
- Modify: `src/com/deltapatch/launcher/LauncherActivity.java`
- Modify: `tools/inject.py`

**Interfaces:**
- `ModDetailsActivity` receives a mod id extra, resolves it from `Mod.list(Context)`, and renders metadata, fit status, description, and the current actions.
- `SettingsActivity` reads/writes existing `ctlmode`, `ctlsize`, `ctlalpha`, and `orient` preference keys.

- [ ] Add a safe `Mod.byId(Context,String)` lookup and launch `ModDetailsActivity` from a mod row.
- [ ] Render details in a scrollable page; keep removal confirmation and file/chapter choices as short dialogs.
- [ ] Move settings controls out of `LauncherActivity.settings()` into a full-page list of current value rows. Preserve preference values and reset/cache/log behaviors.
- [ ] Register both Activities in `tools/inject.py`.
- [ ] Compile Java sources and run the manifest injection against a temporary decoded manifest fixture if one is available; confirm the Activity names are added once.

### Task 5: Make GameBanana mod details a full page and finish the browse surface

**Files:**
- Modify: `src/com/deltapatch/launcher/ModBrowserActivity.java`
- Modify: `src/com/deltapatch/launcher/LauncherUi.java`

**Interfaces:**
- Selecting a GameBanana row swaps the browser’s list content for a full-page detail view within the same Activity. System back restores the existing list and search/results state.
- Download result continues returning the local archive path and original filename to `LauncherActivity`.

- [ ] Restyle search, sort/reload, results, download progress, and empty/error states with the shared helper.
- [ ] Replace `showMod()`’s details AlertDialog with a full-page view containing metadata, description, available files, Choose file, and Open page actions.
- [ ] Keep file choice and large-download confirmation as brief dialogs. Include `.rar`, `.zip`, and `.7z` format hints.
- [ ] Verify the browser result extra still reaches the unified importer and compile Java sources plus D8.

### Task 6: Document supported archive formats and limits

**Files:**
- Modify: `README.md`
- Modify: `third_party/README.md`

- [ ] Document ZIP, RAR, and 7z import support, RAR/7z limitations, and the Android 8.0 requirement for 7z.
- [ ] Record all bundled dependency versions and license notices.

## Verification limits

No automated tests are added or run under the current instruction. Use Java/D8 compilation and targeted source/manifest inspection only; do not launch the publishing GitHub Actions workflow.
