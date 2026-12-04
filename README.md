# DELTARUNE patch launcher (Hadrian's Android port)

Personal-use tool. It bundles your own PC `data.win` files, applies `.xdelta` mods in the launcher, keeps your
saves backed up and writes a log when something crashes. Do not share an APK that contains game files.

## Using it
(Update steps from an older version: `docs/UPDATE-STEPS.md`.)
* **Add mod** > pick a ZIP, RAR, or 7z mod archive, or a raw `.xdelta` patch. Choose a chapter if asked and optionally add
  `.ogg` music. Tick the mods you want.
* **PLAY** builds the patched chapter from the bundled PC `data.win` (first time takes a minute, then it is cached)
  and starts the game. **Play original** starts the unmodified game.
* **Mod packages**: add ZIP, RAR, or 7z archives from storage or GameBanana. 7z needs Android 8.0 or newer; ZIP and RAR
  work on Android 5.0 and newer. Password-protected and multipart archives are not supported.
* **Restore** switches all mods off and removes the patched files. The originals live inside the APK and are never
  modified. Saves are backed up automatically before every play, restore and edit (`Saves` also imports/exports/edits).
* **Settings**: choose the touch controls (Auto / launcher buttons / the game's own Hadrian controls), button size and
  opacity, and open **Logs** (crash reports and the launcher log).
  "Logs" details: The first entry saves the game's own system log (needed for GML error
  screens like "DoAdd"): open Logs right after the game shows an error and tap it. Tap a file to read it, Share to send.
* Everything the launcher manages is in `Android/data/<package>/files/DeltaPatch` (mods, backups, logs, built files),
  reachable with ZArchiver or a Shizuku-enabled file manager. The game's working copy is in the app's private cache.

## Build (GitHub Actions, private repo)
0. (Once) Run "Bundle PC data.win into base.apk": it adds your `chapterN.win` files to a copy of `base.apk` and uploads
   `base-bundled.apk`; later builds use it and don't download the .win files again.
1. Release `base`: attach `base.apk` and your PC files named `chapter1.win` ... `chapter5.win` (any subset).
2. Actions > "Build DELTARUNE patch-launcher APK" > Run. The workflow bundles `chapterN.win` into `assets/pc/`.
3. Keep the repository private. Secrets `KEYSTORE_B64`, `KEYSTORE_PASS` (alias `key`) keep the signature stable.

## What changed in this version
* Fixes the start-up crash "Unable to locate assets": the port looked up the APK by the hard-coded original package
  name; the injector now rewrites that one literal to the new package.
* No microphone permission/pop-up. The redesigned mod library keeps Play in reach, with full-page mod details and Settings.
* Touch buttons (arrows, Z, X, C) are drawn over chapters built from a PC file, because the PC game has no touch UI.

## Porting a PC mod to Android (touch controls included)
Release `base` (private repo) holds: `base.apk`, `chapterN.win`, and the raw PC mod patch (e.g. `kaizo_knight.xdelta`).
Run Actions > **"Port a PC mod to Android"** (chapter, mod patch name, output name), or use the local script below without Actions. It applies the mod to the PC file,
runs `scripts/AndroidPort.csx` with UndertaleModCli (copies the 13 touch sprites, 3 objects and 18 scripts from the
port's own file, calls `scr_init_touch_controls()`, guards the async-event crash and points music at the Android folder), then makes a small
`<name>_android.xdelta` against the bundled PC file and checks it. In the launcher: **Add mod**, pick that file
(keep "android" in its name so the Java overlay stays off). Not copied: `load_wad` (in-game chapter switching).

## Port a mod on your phone

The launcher applies raw PC `.xdelta` mods directly. For Android touch controls and fixes, run [`tools/port_mod.py`](tools/port_mod.py) in Termux on the phone. It creates and verifies an Android-ready patch for **Add mod**. See [the phone porting guide](docs/LOCAL-MOD-PORT.md). This uses local Termux processing instead of GitHub Actions; the one-time tool setup downloads UndertaleModTool source.

## Touch controls
Tap the gear (top-left) in the game to edit the buttons, add keys (e.g. an M button) and save the layout for the current mod. Settings > Screen locks the orientation.

## Touch controls switch
Settings > Touch controls: Auto (launcher buttons unless the mod already has the game's own controls), Launcher buttons
(also writes touchconfig.ini so Hadrian's controls are off), Game's own controls (launcher buttons off, Hadrian's on).
Hadrian's controls only exist in an `_android` patch made with the port workflow; the touchconfig.ini write is untested.

## Several game versions
Mods are made for a specific Steam build of a chapter. Put each build in the `base` release as `chapter3.win`,
`chapter3_v103.win`, ... (any `chapterN_<tag>.win`); the bundle/build workflows include all of them. The launcher tries
every bundled version of the chapter, then the Android game data, and uses the first one the mod's checksums accept.
If none fits, the error shows how big a game file the patch needs and the sizes it tried.
Known sizes: Kaizo Knight needs a chapter 3 file of 126,284,402 bytes; DR-InfiKnight v1.1 needs one of about 126,247,666 bytes.

## Patch format
The launcher reads xdelta/VCDIFF patches with no secondary compression (what Delta Patcher makes; with xdelta3 use `-S none`).
The port workflow already does this.

## Mod archive formats
ZIP, RAR, and 7z packages can contain the same `.xdelta` patches, metadata, icons, and optional `.ogg` music. RAR
support uses Junrar; 7z support uses Apache Commons Compress and is available on Android 8.0 (API 26) or newer. The 7z
reader has a 128 MiB LZMA/LZMA2 memory limit, RAR dictionaries are limited to 128 MiB, and extracted entries are capped at 512 MiB each. Password-protected, multipart, malformed archives, and unsupported 7z
compression methods are reported as import errors. Dependency versions and license notes are in `third_party/README.md`.

## What was learned from testing
* A raw PC mod patch boots on this runner (save-file screen reached). It crashes now and then with
  "DoAdd :1: undefined value" in obj_gamecontroller_Other_75; restarting fixes it. The port script guards that line.
* The Android texture-prefetch edit made the ported game stay black (only the touch controls drew), so it was removed.
* The Java overlay now sends Enter / Shift / Ctrl together with Z / X / C (the game accepts both), because the runner
  ignored the letter keys.

## Known limits (honest)
* Touch UI research: see `docs/touch-controls-research.md`.
* A raw PC mod patch yields a PC-format game file without touch controls; use the port workflow above for those.
  `AndroidPort.csx` was written against the UndertaleModTool source but has never been run: expect a fix-up round.
* In-game chapter switching of a PC-format chapter is not handled; go back and pick the chapter from the menu.
* The touch buttons send keyboard events; whether the runner accepts them is untested.
* Optional cloud tools (`cloud-patch.yml`, `decompile-diff.yml`, `port-android.yml`) and the old Termux/GitHub wizard
  (folder `legacy/`) are kept for advanced use but are not part of the app any more.

## Workflows

| Workflow | What it does |
|---|---|
| Build | Builds the launcher APK (also fixes the chapter-select crash) |
| Port (port-android) | Turns a PC mod xdelta into an Android-ready one |
| Cloud patch | Applies xdelta patches in the cloud |
| Decompile game | Decompiles a game file (+ optional mod) to readable code |
| Decompile APK | Decompiles assets/game.droid or a chapter from an APK |

See `CHANGES.md` for what changed in this version.

## In the launcher

- Add mod: pick a ZIP, RAR, or 7z mod archive, or an .xdelta. Several patches and the chapter of each are found automatically.
- Browse GameBanana: find and download DELTARUNE mods.
- Game files: import your own data.win (from Steam) when a mod needs another game version.
