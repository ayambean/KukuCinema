#!/usr/bin/env python3
"""Small reproducible native Android build, no Gradle or third-party runtime dependencies."""
import os
import pathlib
import subprocess
import zipfile
import sys
import shutil
import argparse
import re
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
TOOLS = pathlib.Path(os.environ.get('TV_TOOLCHAIN', '/tmp/tcl-tv-tools'))
JDK = pathlib.Path(os.environ['JAVA_HOME']) if os.environ.get('JAVA_HOME') else next((ROOT / '.runtime/jdk').glob('*/Contents/Home'))
BT = pathlib.Path(os.environ['ANDROID_BUILD_TOOLS']) if os.environ.get('ANDROID_BUILD_TOOLS') else next(iter([*sorted((ROOT / 'build/android-build-tools').glob('android-*')),*(TOOLS / 'build-tools').glob('android-*')]))
ANDROID = pathlib.Path(os.environ['ANDROID_JAR']) if os.environ.get('ANDROID_JAR') else next(iter([*(ROOT / '.runtime/platform').glob('*/android.jar'),*(TOOLS / 'platform').glob('*/android.jar')]))
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--home-bridge',action='store_true',help='Private TCL compatibility helper; never distribute')
parser.add_argument('--profile',choices=['local','share','store'],default='share')
args=parser.parse_args()
if args.profile=='store':
    raise SystemExit('Store distribution blocked: complete audits/2026-11-21-beta1 findings (TLS, SDK, ownership, privacy and rights) before enabling a release build.')
if args.home_bridge:raise SystemExit('Private compatibility helper is not part of this source release')
BRIDGE = False
if BRIDGE and args.profile=='share':raise SystemExit('Private HOME compatibility helper is excluded from share builds')
APP = ROOT / ('home_bridge' if BRIDGE else 'app')
if not BRIDGE:
    declared=ET.parse(APP/'AndroidManifest.xml').getroot().get('{http://schemas.android.com/apk/res/android}versionName')
    found=re.search(r'const APP_VERSION="([^"]+)"', (APP/'assets/admin.html').read_text())
    if not found or found.group(1)!=declared:
        raise SystemExit('Parent web version must match Android manifest version.')

if args.profile=='share':
    from share_sources import prepare
    APP=prepare(ROOT,ROOT/'build/share-app')
BUILD = ROOT / 'build' / ('home_bridge' if BRIDGE else 'share-android' if args.profile=='share' else '')
BUILD.mkdir(parents=True, exist_ok=True)
for d in ['classes', 'dex', 'res']:
    target=BUILD/d
    if target.exists():shutil.rmtree(target)
    target.mkdir()
env = dict(os.environ, JAVA_HOME=str(JDK), PATH=str(JDK / 'bin') + ':' + os.environ['PATH'])

def run(args, **kwargs):
    subprocess.run([str(v) for v in args], cwd=ROOT, env=env, check=True, **kwargs)

for name in ['aapt2', 'zipalign', 'd8', 'apksigner']:
    (BT / name).chmod(0o755)
run([BT/'aapt2', 'compile', '--dir', APP/'res', '-o', BUILD/'res'])
assets = ['-A', APP/'assets'] if (APP/'assets').exists() else []
run([BT/'aapt2', 'link', '-o', BUILD/'resources.apk', '--manifest', APP/'AndroidManifest.xml',
     '-I', ANDROID, *assets, *sorted((BUILD/'res').glob('*.flat'))])
run([JDK/'bin/javac', '-encoding', 'UTF-8', '-source', '8', '-target', '8', '-Xlint:-options',
     '-classpath', ANDROID, '-d', BUILD/'classes', *sorted((APP/'src').rglob('*.java'))])
run([JDK/'bin/jar', 'cf', BUILD/'classes.jar', '-C', BUILD/'classes', '.'])
run([BT/'d8', '--lib', ANDROID, '--min-api', '26', '--output', BUILD/'dex', BUILD/'classes.jar'])
with zipfile.ZipFile(BUILD/'resources.apk') as src, zipfile.ZipFile(BUILD/'unsigned.apk', 'w') as out:
    for item in src.infolist():
        out.writestr(item, src.read(item.filename))
    for dex in (BUILD/'dex').glob('*.dex'):
        out.write(dex, dex.name, compress_type=zipfile.ZIP_DEFLATED)
run([BT/'zipalign', '-f', '4', BUILD/'unsigned.apk', BUILD/'aligned.apk'])
keys = ROOT/'.keys'
keys.mkdir(exist_ok=True, mode=0o700)
keystore = pathlib.Path(os.environ.get('KUKU_KEYSTORE',str(keys/'release.p12')))
if not os.environ.get('KUKU_KEYSTORE_PASSWORD'):
    raise SystemExit('Set KUKU_KEYSTORE_PASSWORD in the environment; do not put secrets in command arguments.')
if not keystore.exists():
    raise SystemExit('Create your own release keystore first; see BUILDING.md. Never replace an installed app with a different signing identity.')
(ROOT/'dist').mkdir(exist_ok=True)
dest=ROOT/'dist'/('family-home.apk' if BRIDGE else f'family-cinema-{declared.removesuffix("-share")}-share.apk' if args.profile=='share' else 'family-cinema.apk')
run([BT/'apksigner', 'sign', '--ks', keystore, '--ks-pass', 'env:KUKU_KEYSTORE_PASSWORD',
     '--out', dest, BUILD/'aligned.apk'])
run([BT/'apksigner', 'verify', '--verbose', dest])
print(dest)
