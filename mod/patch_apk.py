#!/usr/bin/env python3
"""Patch the apktool-decoded Undertale APK so saves live in /sdcard/Android/data/<pkg>/files
and bundled save files (assets/savefiles/*) are copied there on first launch.
usage: patch_apk.py <decoded_apk_dir> <mod_dir>"""
import os, re, shutil, sys
root, mod = sys.argv[1], sys.argv[2]
manifest = os.path.join(root, 'AndroidManifest.xml')
package_match = re.search(r'<manifest\b[^>]*\bpackage="([^"]+)"', open(manifest, encoding='utf-8').read())
if not package_match:
    sys.exit('Could not determine package name from AndroidManifest.xml')
package = package_match.group(1)
package_path = package.replace('.', os.sep)
sm = os.path.join(root, 'smali', package_path)
p = os.path.join(sm, 'DemoRenderer.smali')
if not os.path.isfile(p):
    candidates = []
    for directory, _, files in os.walk(root):
        if 'DemoRenderer.smali' in files:
            candidates.append(os.path.join(directory, 'DemoRenderer.smali'))
    if len(candidates) != 1:
        sys.exit('Could not find a unique DemoRenderer.smali (found %d)' % len(candidates))
    p = candidates[0]
    sm = os.path.dirname(p)
s = open(p, encoding='utf-8').read()
pat = re.compile(r'invoke-virtual(/range)? (\{[^}]*\}), Landroid/content/Context;->getFilesDir\(\)Ljava/io/File;')
s, n = pat.subn(lambda m: 'invoke-static%s %s, L%s/SaveDir;->get(Landroid/content/Context;)Ljava/io/File;' % (
    m.group(1) or '', m.group(2), os.path.relpath(sm, os.path.join(root, 'smali')).replace(os.sep, '/')
), s)
if n != 2:
    sys.exit('Expected 2 getFilesDir call sites in DemoRenderer.smali, found %d' % n)
open(p, 'w', encoding='utf-8').write(s)
save_dir_source = os.path.join(mod, 'smali/SaveDir.smali')
save_dir = open(save_dir_source, encoding='utf-8').read()
save_dir_package = os.path.relpath(sm, os.path.join(root, 'smali')).replace(os.sep, '/')
save_dir = re.sub(r'^\.class public L[^;]+/SaveDir;$', r'.class public L%s/SaveDir;' % save_dir_package, save_dir, count=1)
save_dir = re.sub(r'Lcom/jockeholm/undertale/SaveDir;', 'L%s/SaveDir;' % save_dir_package, save_dir)
open(os.path.join(sm, 'SaveDir.smali'), 'w', encoding='utf-8').write(save_dir)
src = os.path.join(mod, 'savefiles')
dst = os.path.join(root, 'assets/savefiles')
files = [f for f in os.listdir(src) if not f.startswith('.') and f.lower() != 'readme.txt'] if os.path.isdir(src) else []
if files:
    os.makedirs(dst, exist_ok=True)
    for f in files:
        shutil.copy(os.path.join(src, f), os.path.join(dst, f))
print('patched %d call sites, added SaveDir.smali, bundled %d save file(s)' % (n, len(files)))
