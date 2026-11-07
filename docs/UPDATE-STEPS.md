# Updating from the 2nd version to the latest (phone only)

1. **Saves**: nothing to do if you build with the SAME signing key (secrets KEYSTORE_B64 / KEYSTORE_PASS): the new APK
   installs over the old one and keeps everything. If the key changed, export your saves first (Saves > Export), uninstall,
   install the new APK, then Saves > Import.
2. **Repo**: extract `deltapatch-launcher.zip` with ZArchiver. On GitHub (private repo) delete the old `src/`, `tools/`,
   `termux/` and `.github/workflows/*` files, then Add file > Upload files and upload the extracted contents
   (keep the folder layout: `.github/workflows/`, `src/com/deltapatch/launcher/`, `tools/`, `scripts/`).
3. **Release `base`** (Releases > edit): it must contain
   - `base.apk`
   - `chapter3.win` (and `chapter1.win` ... `chapter5.win` for the chapters you have)
   - your mods, e.g. `kaizo_knight.xdelta` (only needed for the port workflow; the launcher gets mods from your phone).
4. **Actions** (once): run "Bundle PC data.win into base.apk". It makes `base-bundled.apk`.
5. **Actions**: run "Build DELTARUNE patch-launcher APK". Download `DELTARUNE-patchlauncher.apk` from the run or the release, install it.
6. **In the launcher**: Add mod > chapter > pick the `.xdelta` (> optional `.ogg`), tick it, PLAY.
7. **Touch controls**: for a raw PC mod the launcher draws arrow/Z/X/C buttons itself (untested). For the game's own touch UI,
   run "Port a PC mod to Android" and add the resulting `..._android.xdelta` instead.
8. **Problems**: launcher > Logs > open the newest file > Share.

Any mod: the launcher tries the bundled PC data.win first, then the port's Android game data. A mod fails with a clear
message only if it was made for a different game version than the one bundled (chapter 3: v0.0.105).
