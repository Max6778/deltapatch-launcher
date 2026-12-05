#!/usr/bin/env python3
"""
Edits an apktool-decoded DELTARUNE port so it boots into our launcher.

usage: inject.py <decoded_dir> <new_package>

 1. AndroidManifest.xml
      - expands relative class names (so renaming the package keeps classes working)
      - renames the application package (permissions/authorities follow, class names do NOT,
        because libyoyo.so finds com/hadrian/deltarune/* classes by name)
      - removes LAUNCHER from RunnerActivity, adds our LauncherActivity as LAUNCHER
      - registers SavesActivity, SaveEditorActivity and ModBrowserActivity, adds the INTERNET permission
 2. smali: WADLoader.ExtractAssetExt gets a hook at its start so the game does not
    overwrite a patched chapter package with the original copy.
"""
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ANDROID = "http://schemas.android.com/apk/res/android"
A = "{%s}" % ANDROID
ET.register_namespace("android", ANDROID)
ET.register_namespace("app", "http://schemas.android.com/apk/res-auto")
ET.register_namespace("tools", "http://schemas.android.com/tools")

LAUNCHER_CLASS = "com.deltapatch.launcher.LauncherActivity"
CLASS_TAGS = ("activity", "activity-alias", "service", "receiver", "provider")


def patch_manifest(dec: pathlib.Path, new_pkg: str) -> None:
    mf = dec / "AndroidManifest.xml"
    tree = ET.parse(mf)
    root = tree.getroot()
    old = root.get("package")
    if not old:
        sys.exit("manifest has no package attribute")
    if new_pkg == old:
        sys.exit("new package must differ from the original (%s): refusing, it would replace your installed game" % old)
    app = root.find("application")

    def absolute(n: str) -> str:
        if n.startswith("."):
            return old + n
        if "." not in n:
            return old + "." + n
        return n

    if app.get(A + "name"):
        app.set(A + "name", absolute(app.get(A + "name")))
    for el in app:
        if el.tag in CLASS_TAGS and el.get(A + "name"):
            el.set(A + "name", absolute(el.get(A + "name")))
        if el.get(A + "targetActivity"):
            el.set(A + "targetActivity", absolute(el.get(A + "targetActivity")))

    # permissions / authorities that embed the package must follow the rename
    for el in root.iter():
        if el.tag in ("permission", "uses-permission", "uses-permission-sdk-23"):
            n = el.get(A + "name", "")
            if n.startswith(old + "."):
                el.set(A + "name", new_pkg + n[len(old):])
        for attr in ("authorities", "permission", "readPermission", "writePermission"):
            v = el.get(A + attr)
            if v and old in v:
                el.set(A + attr, v.replace(old, new_pkg))
        if el.tag == "provider" and el.get(A + "authorities") and new_pkg not in el.get(A + "authorities"):
            el.set(A + "authorities", el.get(A + "authorities") + ".dp")

    # RunnerActivity is no longer the launcher entry
    for act in app.findall("activity"):
        if act.get(A + "name", "").endswith(".RunnerActivity"):
            for f in act.findall("intent-filter"):
                for cat in list(f.findall("category")):
                    if cat.get(A + "name") in ("android.intent.category.LAUNCHER",
                                               "android.intent.category.LEANBACK_LAUNCHER"):
                        f.remove(cat)

    cfg = "orientation|screenSize|keyboardHidden|smallestScreenSize|screenLayout"
    theme = "@android:style/Theme.DeviceDefault.NoActionBar"

    def add(name, launcher):
        el = ET.SubElement(app, "activity")
        el.set(A + "name", name)
        el.set(A + "exported", "true" if launcher else "false")
        el.set(A + "theme", theme)
        el.set(A + "configChanges", cfg)
        if launcher:
            f = ET.SubElement(el, "intent-filter")
            ET.SubElement(f, "action").set(A + "name", "android.intent.action.MAIN")
            ET.SubElement(f, "category").set(A + "name", "android.intent.category.LAUNCHER")
            ET.SubElement(f, "category").set(A + "name", "android.intent.category.LEANBACK_LAUNCHER")

    names = {a.get(A + "name") for a in app.findall("activity")}
    if LAUNCHER_CLASS not in names:
        add(LAUNCHER_CLASS, True)
    for extra in ("com.deltapatch.launcher.SavesActivity", "com.deltapatch.launcher.SaveEditorActivity",
                  "com.deltapatch.launcher.ModBrowserActivity", "com.deltapatch.launcher.ModDetailsActivity",
                  "com.deltapatch.launcher.SettingsActivity", "com.deltapatch.launcher.LogsActivity",
                  "com.deltapatch.launcher.DownloadsActivity"):
        if extra not in names:
            add(extra, False)

    receiver_name = "com.deltapatch.launcher.DownloadCompleteReceiver"
    receiver_names = {r.get(A + "name") for r in app.findall("receiver")}
    if receiver_name not in receiver_names:
        receiver = ET.SubElement(app, "receiver")
        receiver.set(A + "name", receiver_name)
        receiver.set(A + "exported", "false")
        intent_filter = ET.SubElement(receiver, "intent-filter")
        ET.SubElement(intent_filter, "action").set(A + "name", "android.intent.action.DOWNLOAD_COMPLETE")

    # the GameBanana browser needs the internet
    have = {el.get(A + "name") for el in root.findall("uses-permission")}
    if "android.permission.INTERNET" not in have:
        ET.SubElement(root, "uses-permission").set(A + "name", "android.permission.INTERNET")

    app.set(A + "largeHeap", "true")
    # distinct name under the icon so it can't be confused with the installed original
    app.set(A + "label", "DELTARUNE Patch")
    for act in app.findall("activity"):
        if A + "label" in act.attrib:
            del act.attrib[A + "label"]
    # the app does not need the microphone: dropping the permission removes the pop-up (and the crash after it)
    for tag in ("uses-permission", "uses-permission-sdk-23"):
        for el in list(root.findall(tag)):
            if el.get(A + "name") == "android.permission.RECORD_AUDIO":
                root.remove(el)
    root.set("package", new_pkg)
    tree.write(mf, encoding="utf-8", xml_declaration=True)
    print("manifest: %s -> %s" % (old, new_pkg))


HOOK = (
    "    invoke-static {p0, p1}, Lcom/deltapatch/launcher/Hook;->isPatched(Ljava/lang/Object;Ljava/lang/String;)Z\n"
    "\n    move-result v0\n\n    if-eqz v0, :dp_continue\n\n"
    "    const-wide/high16 v0, 0x3ff0000000000000L\n\n    return-wide v0\n\n    :dp_continue\n"
)


def patch_smali(dec: pathlib.Path) -> None:
    files = list(dec.glob("smali*/com/hadrian/deltarune/WADLoader.smali"))
    if not files:
        sys.exit("WADLoader.smali not found - is this the right APK?")
    f = files[0]
    lines = f.read_text(encoding="utf-8").split("\n")
    if any("Lcom/deltapatch/launcher/Hook;" in l for l in lines):
        print("smali: already hooked")
        return
    start = None
    for i, l in enumerate(lines):
        if l.startswith(".method") and "ExtractAssetExt(Ljava/lang/String;)D" in l:
            start = i
            break
    if start is None:
        sys.exit("ExtractAssetExt(String)D not found in WADLoader.smali - the port changed, inspect it first")
    j = start + 1
    # locals / registers directive
    while not re.match(r"\s*\.(locals|registers)\s+\d+", lines[j]):
        j += 1
        if lines[j].startswith(".end method"):
            sys.exit("no .locals in ExtractAssetExt")
    m = re.match(r"\s*\.(locals|registers)\s+(\d+)", lines[j])
    n = int(m.group(2))
    if m.group(1) == "registers":
        n -= 2  # this + one parameter
    if n < 2:
        sys.exit("ExtractAssetExt needs 2 free registers for the hook")
    k = j + 1
    while lines[k].strip() == "" or lines[k].lstrip().startswith("."):
        if lines[k].startswith(".end method"):
            sys.exit("empty method")
        k += 1
    lines[k:k] = HOOK.rstrip("\n").split("\n")
    f.write_text("\n".join(lines), encoding="utf-8")
    print("smali: hooked %s line %d" % (f.name, k))


def patch_runner(dec: pathlib.Path) -> None:
    """RunnerActivity.onCreate: install the crash logger first, attach the touch buttons before every return."""
    files = list(dec.glob("smali*/com/hadrian/deltarune/RunnerActivity.smali"))
    if not files:
        print("WARNING: RunnerActivity.smali not found - crash log hook and touch buttons skipped")
        return
    f = files[0]
    lines = f.read_text(encoding="utf-8").split("\n")
    if any("Lcom/deltapatch/launcher/CrashLog;" in l for l in lines):
        print("smali: RunnerActivity already hooked")
        return
    start = None
    for i, l in enumerate(lines):
        if l.startswith(".method") and " onCreate(Landroid/os/Bundle;)V" in l:
            start = i
            break
    if start is None:
        print("WARNING: RunnerActivity.onCreate not found - hooks skipped")
        return
    end = start
    while not lines[end].startswith(".end method"):
        end += 1
    j = start + 1
    while not re.match(r"\s*\.(locals|registers)\s+\d+", lines[j]):
        j += 1
        if j >= end:
            print("WARNING: no .locals in onCreate - hooks skipped")
            return
    rets = [k for k in range(j, end) if lines[k].strip() == "return-void"]
    for k in reversed(rets):
        lines[k:k] = ["    invoke-static {p0}, Lcom/deltapatch/launcher/Overlay;->attach(Landroid/app/Activity;)V", ""]
    lines[j + 1:j + 1] = ["", "    invoke-static {p0}, Lcom/deltapatch/launcher/CrashLog;->install(Landroid/content/Context;)V", ""]
    f.write_text("\n".join(lines), encoding="utf-8")
    print("smali: RunnerActivity.onCreate hooked (%d return(s))" % len(rets))


PERM_EVENT_LINES = [
    "",
    '    const-string v1, "event_type"',
    "",
    "    invoke-static {v0, v1, v2}, Lcom/yoyogames/runner/RunnerJNILib;->DsMapAddString(ILjava/lang/String;Ljava/lang/String;)V",
]


def patch_permission_event(dec: pathlib.Path) -> None:
    """Fix for the random "DoAdd :1: undefined value" crash (pop-up, "not responding", SIGSEGV).

    When Android answers a permission request (the runner asks for the microphone at start-up) the runner sends an
    async System Event whose map only has the key "type". The game's obj_gamecontroller_Other_75 then does
    "***** Event = " + async_load[? "event_type"], which is undefined, so GameMaker shows its error box. The box
    blocks the game thread, the window loses its surface and the render thread dies, or Android shows "not
    responding". It only happens when the answer arrives while that object exists, hence "sometimes".

    Fix at the source, for every chapter and every mod (no GML patch needed): the event map also gets
    event_type = "permission_request_result", the key every other system event already has.
    """
    files = list(dec.glob("smali*/com/hadrian/deltarune/RunnerActivity.smali"))
    if not files:
        print("WARNING: RunnerActivity.smali not found - permission event fix skipped")
        return
    f = files[0]
    lines = f.read_text(encoding="utf-8").split("\n")
    start = None
    for i, l in enumerate(lines):
        if l.startswith(".method") and " onRequestPermissionsResult(I[Ljava/lang/String;[I)V" in l:
            start = i
            break
    if start is None:
        print("WARNING: onRequestPermissionsResult not found - permission event fix skipped")
        return
    end = start
    while not lines[end].startswith(".end method"):
        end += 1
    if any(l.strip() == 'const-string v1, "event_type"' for l in lines[start:end]):
        print("smali: permission event already fixed")
        return
    key = None
    for k in range(start, end):
        if lines[k].strip() == 'const-string v2, "permission_request_result"':
            key = k
            break
    if key is None:
        print("WARNING: permission_request_result not found - permission event fix skipped")
        return
    call = key + 1
    while "DsMapAddString" not in lines[call]:
        call += 1
        if call >= end:
            print("WARNING: DsMapAddString call not found - permission event fix skipped")
            return
    lines[call + 1:call + 1] = PERM_EVENT_LINES
    f.write_text("\n".join(lines), encoding="utf-8")
    print("smali: permission result event now carries event_type (%s line %d)" % (f.name, call + 1))


def patch_package_literal(dec: pathlib.Path, old_pkg: str, new_pkg: str) -> None:
    """DemoRenderer.onSurfaceCreated calls getApplicationInfo("com.hadrian.deltarune") to find the APK that holds
    the game assets. After the package rename that lookup fails ("Unable to locate assets"). Only EXACT string
    literals are rewritten, so class-name strings like "com.hadrian.deltarune.WADLoader" stay untouched."""
    needle = 'const-string'
    n = 0
    for f in dec.glob("smali*/**/*.smali"):
        txt = f.read_text(encoding="utf-8")
        if '"%s"' % old_pkg not in txt:
            continue
        out = []
        for line in txt.split("\n"):
            if line.lstrip().startswith(needle) and line.rstrip().endswith('"%s"' % old_pkg):
                line = line.replace('"%s"' % old_pkg, '"%s"' % new_pkg)
                n += 1
            out.append(line)
        f.write_text("\n".join(out), encoding="utf-8")
    print("smali: rewrote %d package literal(s) %s -> %s" % (n, old_pkg, new_pkg))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    d = pathlib.Path(sys.argv[1])
    old = ET.parse(d / "AndroidManifest.xml").getroot().get("package")
    patch_manifest(d, sys.argv[2])
    patch_smali(d)
    patch_runner(d)
    patch_permission_event(d)
    patch_package_literal(d, old, sys.argv[2])
