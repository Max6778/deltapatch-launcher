# Port a mod on your phone with Termux

DeltaPatch Launcher can apply raw PC `.xdelta` mods directly. To add the Android touch controls and Android-specific fixes, you can convert a PC mod on the same Android phone using Termux and Ubuntu PRoot. This does not need a computer or a GitHub Actions workflow.

The first setup downloads .NET and UndertaleModTool's public source into Termux, then builds its command-line tool on the phone. It can take a while and needs several GB of free storage. Later conversions reuse that setup.

## One-time setup

1. Install the current Termux app from F-Droid and open it. Run `termux-setup-storage` and grant storage access.
2. Install Ubuntu PRoot in Termux:

   ```sh
   pkg update
   pkg install proot-distro
   proot-distro install ubuntu
   ```

3. Enter Ubuntu with the phone's shared storage mounted:

   ```sh
   proot-distro login ubuntu --bind /storage/emulated/0:/sdcard
   ```

4. In Ubuntu, go to the DeltaPatch project folder. For example:

   ```sh
   cd /sdcard/projects/deltapatch-launcher
   bash legacy/termux/inner-setup.sh
   ```

   If the project is in a different folder, change the `cd` path. The setup installs .NET, Python, xdelta3 and builds UndertaleModCli.

## Convert a mod

Put these files somewhere in the phone's shared storage, such as `Download`:

- The raw PC mod `.xdelta`
- The PC `data.win` version the mod was made for (add more candidate versions with another `--pc-file`)
- The DeltaPatch base APK. If it contains `assets/pc/chapterN.win`, that bundled game file is used automatically. Otherwise, provide it with `--bundled-file`.

In Termux, enter Ubuntu again and run the converter from the project folder. Adjust the paths and chapter number for your files:

```sh
proot-distro login ubuntu --bind /storage/emulated/0:/sdcard
cd /sdcard/projects/deltapatch-launcher
python3 tools/port_mod.py \
  --base-apk /sdcard/Download/base.apk \
  --chapter 3 \
  --mod-patch /sdcard/Download/mod.xdelta \
  --pc-file /sdcard/Download/chapter3.win \
  --pc-file /sdcard/Download/chapter3_v103.win \
  --utmt-cli /opt/utmt/UndertaleModCli.dll \
  --output /sdcard/Download/mod_android.xdelta
```

If the APK doesn't contain the exact PC file bundled in your launcher, add `--bundled-file /sdcard/Download/launcher-chapter3.win` to the command. The script applies the original mod against each candidate, ports the matching result, creates a patch for the launcher, then verifies it by applying it and comparing the output.

Finally, return to DeltaPatch Launcher, tap **Add mod**, and select `mod_android.xdelta`. Keep `android` in the filename so the launcher knows the patch already contains Android controls.

Mods that already work on Android need no conversion. The local converter still needs UndertaleModTool and the PC game version a mod was made for.
