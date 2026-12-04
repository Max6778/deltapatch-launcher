## Launcher refresh
- The launcher uses a clearer dark mod library with spaced cards, visible game-file status, and prominent Play actions.
- Installed mod details, Settings, and GameBanana mod pages now open as full screens.
- Mod packages can be imported from ZIP and RAR files, plus supported 7z files on Android 8.0 or newer.
- Multi-chapter mod downloads stay grouped under the mod title; the launcher checks supported archives before installing.
- Long-running installs, imports, patch checks, restore, and downloads show progress and prevent overlapping launcher actions.
- The touch pad sends keys through the game runner and adds a short startup loading card.

## Launcher reliability
- Restore now locks the launcher while backing up saves and removing patched files, and reports backup or restore errors.
- Long-running patch, install, import, and fit-check operations disable other launcher controls to avoid overlapping file changes.
- Removing an imported game file reruns fit checks so the displayed compatibility status stays current.

## GameBanana browsing and mod pack organization
- Browser cards now show GameBanana preview images; opening a card shows a screenshot gallery, description, install choices, and a direct page link.
- Added full-size preview viewing and enabled direct `.xdelta` downloads as well as `.zip` files.
- Installed mod folders use the mod title. Single patches go directly in that folder; multi-patch downloads use the title folder with a `Chapter N` subfolder per patch. GameBanana downloads pass the submission title through so filenames do not become the mod folder name.
- Updated browser colors, spacing, and cards to follow Kristal Launcher's cleaner layout.

## Built-in pad input, startup screen, and launcher layout
- The launcher pad now dispatches keys through `RunnerActivity`, which is how the native GameMaker runner receives keyboard input.
- `PLAY` passes the patched chapter name to the overlay hook; previously the hook required this extra and silently omitted the pad.
- A short loading card covers the native runner's initial black frames for patched chapters.
- The launcher screen now uses a dark palette, spaced mod cards, and clearer status text.
- Chapter 3 Android's `scr_controls_default` confirms the input codes are Z=90, X=88, C=67, matching the pad's built-in keys.

# Changes in this version

## Random crash "DoAdd :1: undefined value" (pop-up, "not responding", SIGSEGV)
- Cause: the runner asks for the microphone at start-up. Android's answer is sent to the game as an async System Event
  whose map has no `event_type`; `obj_gamecontroller_Other_75` does `"..." + async_load[? "event_type"]` and errors.
  It only fails when the answer arrives while that object exists, hence "sometimes".
- Fix: `tools/inject.py` (`patch_permission_event`) adds `event_type` to that event in `RunnerActivity.onRequestPermissionsResult`.
  Works for every chapter and every mod, no GML patch or Port run needed. Just rebuild the APK.

## Screen no longer turns on its own
- `Overlay.attach` locks the orientation and re-applies it every 2 s. Settings > Screen: landscape / reverse landscape / follow sensor.

## New touch controls (Kristal Launcher look)
- `PadView.java`, `PadLayout.java`, pictures in `extra_assets/ctl2/` (copied to the APK by build.yml).
- Floating joystick (left), Z / X / C staggered (right), gear (top-left). Size 2.5, opacity 0.7 like Kristal.
- Gear menu: edit layout (drag, Key, -/+, Add, Delete), add a button with any key, joystick floating/fixed,
  hide controls, use layout for all mods, reset.
- One saved layout per mod: `DeltaPatch/controls/<mod id>.json`; `default.json` is used by mods without their own.
- Untested on a device. Custom letter keys may be ignored by the runner (Z/X/C also send Enter/Shift/Ctrl).

## Fixes
- **Crash "DoAdd :1: undefined value" (obj_gamecontroller, Async System Event)**
  The APK's own game file (assets/game.droid, the chapter select) had the unpatched handler.
  `scripts/FixShell.csx` fixes it and `build.yml` runs it after decoding the APK.
- **Mod music** (`PatchEngine.java`, `Hook.java`)
  - Mod .ogg files are also written into the rebuilt chapter package as `assets/mus/<name>`.
  - They are also copied next to the game's working folder (`../mus`), where Kaizo Knight looks for its song.
  - The game no longer restores a base song that a mod replaces (same file name).
  - Untick / delete / edit removes the songs again (list kept in `built/music.list`).
  - A "music:" line in Logs shows where each song was copied.
- **Crash on repeat launches**: the built chapter is copied into the game's cache on every PLAY, so a stale copy is never reused.
- **Kaizo song check on Android** (`scripts/AndroidPort.csx`): `kaizo_set_music` also looks in `temp_directory/mus`.
  Run the Port workflow again to get a new `*_android.xdelta` with this fix.

## New workflows
- `decompile-game.yml`: decompile a game file, optionally with a mod patch applied, with a search box.
- `decompile-apk.yml`: decompile assets/game.droid (or a bundled chapter) from an APK.
  Both attach the result to the release, so a full Actions artifact quota does not block them.

## How to test
1. Run Port for the mod, replace its xdelta in the launcher, run Build, reinstall.
2. Play the mod several times in a row, switching to the original in between.
3. Fight the Roaring Knight: the Kaizo song should play. Untick the mod: the base song returns.
4. If something is off, open Logs and look for the "music:" and "game asks for" lines.

## Added later
- **Compressed patches open directly** (`Lzma2.java`, `Vcdiff.java`): xdelta patches saved with LZMA secondary compression
  (the "Secondary compression not supported" error) are now read by the launcher itself. Tested here on the real
  Hard Flowery v1.03 patch: all 25 windows decode and parse cleanly. Other secondary types (djw/fgk) still need `-S none`.
- **Port workflow, specific PC versions** (`port-android.yml`):
  - `pc_file` accepts several files, comma separated; the first one the mod patch fits is used.
  - `bundled_file` is the PC file inside your launcher (empty = `chapterN.win`). The result is made against that file,
    so it works even when the mod needed another PC version.
  - The release upload now runs before the optional artifact upload.
- A PC mod can also be added directly (no Port step): the launcher's on-screen buttons (`Overlay.java`) give the controls.
  It does not get the Android music/crash fixes, so Port is still better when the mod needs them.

## Controller crash, second pass
- The controller handler (`obj_gamecontroller` Other_75 / Step_1) also joins text with `gamepad_get_description(...)`,
  which can be undefined on some Android devices. `FixShell.csx` (chapter select) and `AndroidPort.csx` (chapters)
  now guard that value and wrap the joined values in `string(...)`.
  Run Port again for each mod and rebuild the APK to get both parts.

## Launcher buttons now look and work like the port's
- `Overlay.java` was rewritten from the port's own GML (`obj_mobilecontroller`): same pictures, same 640x480 layout
  (Z, X, C staggered on the right, joystick on the left), joystick follows the finger up to 20.6 units, 8 directions,
  directions start after a small dead zone, pressed pictures when held, opacity 0.5. Several fingers at once work.
- The pictures are in `extra_assets/ctl/` and are copied into the APK by `build.yml`. They come from the port's game
  file. If they are missing the old round buttons are used.
- The size and opacity settings still apply (small / normal / big = 2.4 / 3 / 3.6, the port uses 3).
- The side-bar position is my reading of the port's numbers (the right buttons go past 640 on wide screens), so check
  the placement on your phone.

## Mod zips, version checks, game files and a GameBanana browser
- **Add mod takes a whole mod zip** (or a bare .xdelta). The launcher looks inside (`ModZip.java`):
  - finds every .xdelta/.vcdiff, also in sub folders (several patches per mod are fine),
  - works out the chapter of each one from `modding.xml` (its `to=` path), then from the file and folder names
    (chapter3, Chapter 3, ch3, ch_3, c3, chapter select/menu), and asks you only when it cannot tell,
  - reads `_deltamodInfo.json` (name, version, author, description, page link) and `icon.png`,
  - adds the music (.ogg) files that are in the zip to the right mod.
  If the zip only carries a whole data.win and no patch, it says so.
- **Version check** (`Sources.java`): right after adding, each patch is tested against every game file the launcher has
  (your imported files first, then every bundled PC version, then the Android game data). Only the first windows are
  applied, so it takes seconds. The mod list shows a tick or a cross for it.
- **Own data.win**: if nothing fits, the launcher offers to import your data.win of the right version from Steam
  (Game files button, or from the dialog). Imported files are used in place and tried first when you press PLAY.
- **GameBanana browser** (`ModBrowserActivity.java`): browse (default / new / updated), search the loaded mods, see the
  description and files, download a zip. The zip then goes through the same steps as above. Needs the INTERNET
  permission, which `tools/inject.py` now adds.
- Small things: mod list shows chapter / version / author / music / fit; details dialog with actions (check fit, add
  music, open mod page, import data.win, remove); mod icons; clear build cache in Settings; a failed PLAY offers
  "Play original".
- Not tested here: the GameBanana API (the sandbox has no internet). The launcher finds the DELTARUNE game id by
  looking up a known DELTARUNE mod. If that fails it asks for the id (the number in gamebanana.com/games/NUMBER).
