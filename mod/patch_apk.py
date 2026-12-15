#!/usr/bin/env python3
"""Patch the apktool-decoded Undertale APK so saves live in /sdcard/Android/data/<pkg>/files
and bundled save files (assets/savefiles/*) are copied there on first launch.
usage: patch_apk.py <decoded_apk_dir> <mod_dir>"""
import os, re, shutil, sys
root, mod = sys.argv[1], sys.argv[2]
sm = os.path.join(root, 'smali/com/jockeholm/undertale')
p = os.path.join(sm, 'DemoRenderer.smali')
s = open(p, encoding='utf-8').read()
pat = re.compile(r'invoke-virtual(/range)? (\{[^}]*\}), Landroid/content/Context;->getFilesDir\(\)Ljava/io/File;')
s, n = pat.subn(lambda m: 'invoke-static%s %s, Lcom/jockeholm/undertale/SaveDir;->get(Landroid/content/Context;)Ljava/io/File;' % (m.group(1) or '', m.group(2)), s)
if n != 2:
    sys.exit('Expected 2 getFilesDir call sites in DemoRenderer.smali, found %d' % n)
open(p, 'w', encoding='utf-8').write(s)
shutil.copy(os.path.join(mod, 'smali/SaveDir.smali'), os.path.join(sm, 'SaveDir.smali'))
src = os.path.join(mod, 'savefiles')
dst = os.path.join(root, 'assets/savefiles')
files = [f for f in os.listdir(src) if not f.startswith('.') and f.lower() != 'readme.txt'] if os.path.isdir(src) else []
if files:
    os.makedirs(dst, exist_ok=True)
    for f in files:
        shutil.copy(os.path.join(src, f), os.path.join(dst, f))
print('patched %d call sites, added SaveDir.smali, bundled %d save file(s)' % (n, len(files)))
