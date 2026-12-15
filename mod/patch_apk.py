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
# On Android this game does NOT use loose files (file0, undertale.ini...). It keeps them all inside ONE
# JSON file, undertale.sav, shaped like {"file0": "<text>", "undertale.ini": "<text>", ...} (lowercase keys),
# written with a trailing 0 byte. So: use a ready undertale.sav if given, otherwise pack the loose PC files.
import json
names = []
if os.path.isdir(src):
    names = [f for f in sorted(os.listdir(src)) if not f.startswith('.') and f.lower() != 'readme.txt']
count = 0
if names:
    os.makedirs(dst, exist_ok=True)
    if 'undertale.sav' in names:
        shutil.copy(os.path.join(src, 'undertale.sav'), os.path.join(dst, 'undertale.sav'))
        count = 1
    else:
        data = {}
        for f in names:
            raw = open(os.path.join(src, f), 'rb').read()
            try:
                text = raw.decode('utf-8')
            except UnicodeDecodeError:
                text = raw.decode('latin-1')
            data[f.lower()] = text
        with open(os.path.join(dst, 'undertale.sav'), 'wb') as fh:
            fh.write(json.dumps(data, ensure_ascii=False).encode('utf-8') + b'\x00')
        count = len(data)
        print('packed into undertale.sav:', ', '.join(sorted(data)))
print('patched %d call sites, added SaveDir.smali, save entries bundled: %d' % (n, count))
