#!/usr/bin/env python3
"""Patch the apktool-decoded Undertale APK so saves live in /sdcard/Android/data/<pkg>/files
and bundled save files (assets/savefiles/*) are copied there on first launch.
usage: patch_apk.py <decoded_apk_dir> <mod_dir>"""
import os, re, shutil, sys
root, mod = sys.argv[1], sys.argv[2]
# --- locate the renderer class (works for any smali folder / package name) ---
pat = re.compile(r'invoke-virtual(/range)? (\{[^}]*\}), Landroid/content/Context;->getFilesDir\(\)Ljava/io/File;')
cands = []
for dp, dn, fn in os.walk(root):
    rel = os.path.relpath(dp, root)
    if not rel.split(os.sep)[0].startswith('smali'):
        continue
    for f in fn:
        if not f.endswith('.smali'):
            continue
        fp = os.path.join(dp, f)
        try:
            t = open(fp, encoding='utf-8', errors='replace').read()
        except OSError:
            continue
        if 'saveFilesDir' in t and 'getFilesDir()Ljava/io/File;' in t:
            cands.append((fp, t))
if not cands:
    print('Top-level folders:', sorted(os.listdir(root)))
    for d in sorted(os.listdir(root)):
        if d.startswith('smali'):
            print(d, '->', sorted(os.listdir(os.path.join(root, d)))[:20])
    sys.exit('Could not find the renderer smali (a file with m_saveFilesDir + getFilesDir). Is this the right APK?')
# prefer a file called DemoRenderer
cands.sort(key=lambda c: (0 if os.path.basename(c[0]) == 'DemoRenderer.smali' else 1, c[0]))
fp, t = cands[0]
smali_dir = os.path.dirname(fp)
smali_root = os.path.join(root, os.path.relpath(fp, root).split(os.sep)[0])
pkg = os.path.relpath(smali_dir, smali_root).replace(os.sep, '/')
print('renderer:', os.path.relpath(fp, root), '| package path:', pkg)
t2, n = pat.subn(lambda m: 'invoke-static%s %s, L%s/SaveDir;->get(Landroid/content/Context;)Ljava/io/File;' % (m.group(1) or '', m.group(2), pkg), t)
if n < 1:
    sys.exit('No getFilesDir() call sites matched in ' + fp)
open(fp, 'w', encoding='utf-8').write(t2)
helper = open(os.path.join(mod, 'smali/SaveDir.smali'), encoding='utf-8').read().replace('com/jockeholm/undertale', pkg)
open(os.path.join(smali_dir, 'SaveDir.smali'), 'w', encoding='utf-8').write(helper)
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
print('patched %d call site(s), added SaveDir.smali, save entries bundled: %d' % (n, count))
