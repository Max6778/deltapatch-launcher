#!/usr/bin/env python3
"""Port a PC DELTARUNE mod locally, including on Android through Termux/Ubuntu PRoot.

Requires Python 3, xdelta3, .NET, UndertaleModCli.dll, the launcher base APK,
the bundled PC chapter file, and one or more candidate PC files the mod may fit.
"""

import argparse
import filecmp
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def run(command, *, env=None, check=True):
    result = subprocess.run([str(x) for x in command], env=env, check=False)
    if check and result.returncode:
        raise RuntimeError(f"Command failed ({result.returncode}): {command[0]}")
    return result.returncode == 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-apk", required=True, type=Path,
                        help="Android base APK containing assets/chapterN.wad")
    parser.add_argument("--chapter", required=True, type=int, choices=range(1, 6))
    parser.add_argument("--mod-patch", required=True, type=Path, help="Raw PC mod .xdelta")
    parser.add_argument("--pc-file", required=True, action="append", type=Path,
                        help="PC data.win that the mod may fit; repeat for several versions")
    parser.add_argument("--bundled-file", type=Path,
                        help="PC data.win bundled in this launcher build (defaults to assets/pc/chapterN.win in the APK)")
    parser.add_argument("--utmt-cli", required=True, type=Path,
                        help="Path to UndertaleModCli.dll")
    parser.add_argument("--output", required=True, type=Path, help="Android-ready .xdelta to create")
    parser.add_argument("--xdelta", default="xdelta3", help="xdelta3 executable (default: xdelta3)")
    parser.add_argument("--port-script", type=Path, default=ROOT / "scripts" / "AndroidPort.csx",
                        help="AndroidPort.csx script (defaults to the copy beside this tool)")
    args = parser.parse_args()

    for label, path in (("base APK", args.base_apk), ("mod patch", args.mod_patch),
                        ("UndertaleModCli.dll", args.utmt_cli), ("port script", args.port_script)):
        if not path.is_file():
            parser.error(f"{label} not found: {path}")
    if args.bundled_file and not args.bundled_file.is_file():
        parser.error(f"bundled chapter file not found: {args.bundled_file}")
    for path in args.pc_file:
        if not path.is_file():
            parser.error(f"PC candidate not found: {path}")
    if not shutil.which(args.xdelta):
        parser.error(f"xdelta3 executable not found: {args.xdelta}")
    if not shutil.which("dotnet"):
        parser.error("dotnet not found; install .NET and put dotnet on PATH")

    out = args.output.resolve()
    out.parent.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix="deltapatch-port-") as tmp_name:
        tmp = Path(tmp_name)
        android_file = tmp / "android.droid"
        target_file = tmp / "modded.win"
        ported_file = tmp / "ported.droid"
        verify_file = tmp / "verify.droid"

        if args.bundled_file:
            bundled_file = args.bundled_file
        else:
            bundled_file = tmp / f"chapter{args.chapter}.win"
            try:
                with zipfile.ZipFile(args.base_apk) as apk:
                    bundled_file.write_bytes(apk.read(f"assets/pc/chapter{args.chapter}.win"))
            except (KeyError, zipfile.BadZipFile) as exc:
                raise RuntimeError(f"No bundled PC chapter found in {args.base_apk}; pass --bundled-file: {exc}")

        chapter_wad = f"assets/chapter{args.chapter}.wad"
        try:
            with zipfile.ZipFile(args.base_apk) as apk:
                apk.extract(chapter_wad, tmp)
            with zipfile.ZipFile(tmp / chapter_wad) as wad:
                android_file.write_bytes(wad.read("assets/game.droid"))
        except (KeyError, zipfile.BadZipFile) as exc:
            raise RuntimeError(f"Could not read {chapter_wad}/assets/game.droid from {args.base_apk}: {exc}")

        matched = None
        for candidate in args.pc_file:
            print(f"Trying mod against {candidate} ...", flush=True)
            target_file.unlink(missing_ok=True)
            ok = run([args.xdelta, "-d", "-f", "-B", "134217728", "-s", candidate,
                      args.mod_patch, target_file], check=False)
            if ok and target_file.is_file() and target_file.stat().st_size:
                matched = candidate
                break
        if matched is None:
            raise RuntimeError("The mod did not fit any --pc-file candidate. Add the PC game version used by the mod.")
        print(f"Mod fits: {matched}")

        env = os.environ.copy()
        env["UTMT_ANDROID"] = str(android_file.resolve())
        run(["dotnet", args.utmt_cli, "load", target_file, "-s", args.port_script,
             "-o", ported_file, "-f"], env=env)
        if not ported_file.is_file() or not ported_file.stat().st_size:
            raise RuntimeError("UndertaleModCli did not produce a ported game file")

        run([args.xdelta, "-e", "-f", "-9", "-S", "none", "-B", "268435456",
             "-s", bundled_file, ported_file, out])
        run([args.xdelta, "-d", "-f", "-B", "268435456", "-s", bundled_file, out, verify_file])
        if not filecmp.cmp(ported_file, verify_file, shallow=False):
            raise RuntimeError("Verification failed: applying the output patch did not reproduce the ported file")

    print(f"Created and verified launcher patch: {out}")
    print("Import this .xdelta in DeltaPatch Launcher. Include 'android' in its filename.")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, subprocess.CalledProcessError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)
