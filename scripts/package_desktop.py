#!/usr/bin/env python3
"""Build an allowlisted, household-independent Mac disk image; never install its service."""
from pathlib import Path
import hashlib, importlib.metadata, json, os, plistlib, shutil, subprocess, sys, zipfile
from html.parser import HTMLParser
ROOT=Path(__file__).resolve().parents[1];os.chdir(ROOT)
VERSION='1.6.2beta3';stage=ROOT/'build/share-dmg-1.6.2beta3';app=stage/'酷酷影院部署助手.app';resources=app/'Contents/Resources'
runtime=ROOT/'build/python-official/Python_Framework.pkg/Payload/Versions/3.14'
if not (runtime/'bin/python3.14').is_file():raise SystemExit('Prepare verified official Python 3.14.10 first; see desktop/BUILD.txt')
def run(args,**kwargs):subprocess.run(list(map(str,args)),check=True,**kwargs)
env=dict(os.environ,PYTHONHOME=str(runtime),PYTHONPATH=os.pathsep.join([str(ROOT/'build/installer-tools'),str(ROOT/'.runtime/python'),str(ROOT/'build/share-deps')]),PYINSTALLER_CONFIG_DIR=str(ROOT/'build/pyinstaller-portable-cache-1.6.2beta3'))
run([runtime/'bin/python3.14','-m','PyInstaller','--noconfirm','--clean','--onedir','--name','kuku-service','--distpath','build/desktop-engine-1.6.2beta3','--workpath','build/desktop-pyinstaller-1.6.2beta3','--specpath','build','--paths','mac_library','--paths','.runtime/python','--paths','build/share-deps','--hidden-import','secure_gateway','--hidden-import','catalog','--hidden-import','metadata','--hidden-import','programmes','--hidden-import','media_tools','--hidden-import','discovery','--hidden-import','certifi','--exclude-module','imageio_ffmpeg','--exclude-module','torch','--exclude-module','tkinter','desktop/engine.py'],env=env)
run(['swiftc','-O','-target','arm64-apple-macosx14.0','-module-cache-path','build/desktop-native-cache','desktop/Installer.swift','-o','build/KukuInstaller','-framework','AppKit'])
run([sys.executable,'scripts/build.py','--profile','share'])
if stage.exists():shutil.rmtree(stage)
(app/'Contents/MacOS').mkdir(parents=True);resources.mkdir()
shutil.copy2('build/KukuInstaller',app/'Contents/MacOS/KukuInstaller')
license_file=ROOT/'LICENSE' if (ROOT/'LICENSE').exists() else ROOT/'opensource/LICENSE'
shutil.copy2(license_file,resources/'LICENSE');shutil.copy2(license_file,stage/'LICENSE')
shutil.copytree('build/desktop-engine-1.6.2beta3/kuku-service',resources/'engine',symlinks=True)
shutil.copy2('dist/family-cinema-1.6.2beta3-share.apk',resources/'酷酷影院-1.6.2beta3-share.apk')
for name in ['FFmpeg安装帮助.html','跨平台验收说明.html','代码审计报告.html','跨平台安装教程.html']:
 shutil.copy2(ROOT/'desktop'/name,resources/name);shutil.copy2(ROOT/'desktop'/name,stage/name)
sys.path.insert(0,str(ROOT/'desktop'))
from tv_profiles import BRANDS,SYSTEMS,catalog
(resources/'tv-profiles.json').write_text(json.dumps(catalog(),ensure_ascii=False),encoding='utf-8')
shutil.copy2(ROOT/'app/assets/app-icon.png',resources/'app-icon.png')
# Native icon generated from the already approved bear logo, no new artwork or household screenshots.
icons=ROOT/'build/Kuku.iconset';icons.mkdir(exist_ok=True)
for size in [16,32,128,256,512]:
 for scale in [1,2]:
  name=f'icon_{size}x{size}'+('@2x' if scale==2 else '')+'.png'
  run(['sips','-z',size*scale,size*scale,resources/'app-icon.png','--out',icons/name],stdout=subprocess.DEVNULL)
run(['iconutil','-c','icns',icons,'-o',resources/'Kuku.icns'])
info={'CFBundleName':'酷酷影院部署助手','CFBundleDisplayName':'酷酷影院部署助手','CFBundleIdentifier':'cn.kuku.cinema.deployer','CFBundleExecutable':'KukuInstaller','CFBundlePackageType':'APPL','CFBundleShortVersionString':'1.6.2','CFBundleVersion':'71','CFBundleIconFile':'Kuku','LSMinimumSystemVersion':'14.0','NSHighResolutionCapable':True,'NSLocalNetworkUsageDescription':'连接家庭电视并提供你选择的电影文件夹。','NSDocumentsFolderUsageDescription':'读取你选择的专用电影文件夹，不修改原影片。','NSRemovableVolumesUsageDescription':'从你选择的外置硬盘读取影片，或导出电视安装包。'}
(app/'Contents/Info.plist').write_bytes(plistlib.dumps(info))
notices=resources/'THIRD_PARTY_NOTICES';notices.mkdir()
packages=[]
for location in [ROOT/'.runtime/python',ROOT/'build/share-deps']:
 for d in importlib.metadata.distributions(path=[str(location)]):
  name=d.metadata['Name']
  if name.lower()=='imageio-ffmpeg':continue
  packages.append({'name':name,'version':d.version})
  source=Path(d._path);dest=notices/(name+'-'+d.version);dest.mkdir(exist_ok=True)
  for f in source.rglob('*'):
   if f.is_file() and ('license' in str(f.relative_to(source)).lower() or 'copying' in f.name.lower()):
    target=dest/f.relative_to(source);target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(f,target)
shutil.copy2(runtime/'lib/python3.14/LICENSE.txt',notices/'Python-3.14.10-LICENSE.txt')
shutil.copy2(ROOT/'build/python-official/Resources/License.rtf',notices/'Python-installer-License.rtf')
class LicenseText(HTMLParser):
 def __init__(self):super().__init__();self.parts=[];self.skip=False
 def handle_starttag(self,tag,attrs):
  if tag in ['script','style']:self.skip=True
  if tag in ['p','div','pre','section','li','h1','h2','h3']:self.parts.append('\n')
 def handle_endtag(self,tag):
  if tag in ['script','style']:self.skip=False
 def handle_data(self,text):
  if not self.skip:self.parts.append(text)
parser=LicenseText();parser.feed((ROOT/'build/python-official/Python_Documentation.pkg/Payload/license.html').read_text())
(notices/'Python-incorporated-software-licenses.txt').write_text('Source: official Python 3.14.10 package documentation license.html\n'+''.join(parser.parts))

for f in (ROOT/'build/installer-tools').glob('pyinstaller-*.dist-info/licenses/*'):
 if f.is_file():shutil.copy2(f,notices/('PyInstaller-'+f.name))
(notices/'README.txt').write_text('Python 3.14.10: Python Software Foundation license and bundled component notices.\nPyInstaller 6.20.0 bootloader: GPL with distribution exception (included).\nPython packages: licenses in respective folders. Certificate trust data: certifi MPL 2.0.\nNo FFmpeg binaries, macOS synthesized recordings, movies, private HOME compatibility helper, or household data included.\nmacOS system frameworks and Android TTS are supplied by the receiving device.\n')
(resources/'DEPENDENCIES.json').write_text(json.dumps({'python':'3.14.10','packages':packages},ensure_ascii=False,indent=2)+'\n')
shutil.copytree(notices,stage/'THIRD_PARTY_NOTICES')
(stage/'Applications').symlink_to('/Applications')
(stage/'先读我.txt').write_text('酷酷影院 1.6.2beta3-share · Apple 芯片 Mac\n\n1. 将“酷酷影院部署助手”拖到 Applications。\n2. 从应用程序打开，选择电视品牌、IP 与电影文件夹，保存启动。\n3. 导出 APK 到 U 盘，在 Android 电视安装。\n4. 按“跨平台安装教程.html”完成电视家长账户配对和电脑片库配对。\n\n不含电影、家庭凭据或私有启动兼容入口。可选 FFmpeg 需自行安装。\n此测试应用未获得 Apple Developer ID 公证。系统与兼容限制见安装教程。\n分享请仅发送原始 DMG，不发送 Application Support 中的个人数据。\n')
run(['codesign','--force','--deep','--sign','-',app])
run(['codesign','--verify','--deep','--strict',app])
# Explicit payload checks before creating the shareable disk image.
with zipfile.ZipFile(resources/'酷酷影院-1.6.2beta3-share.apk') as z:
 assert not any(n.startswith('assets/voice/') or 'backup-key' in n for n in z.namelist())
 assert b'com.alibaba.dingtalk.focus' not in z.read('classes.dex')
for p in stage.rglob('*'):
 assert not any(part in ['.keys','backups','home_bridge','watch-history.json','family.json','mac-library.json','passkeys.json','ca-key.pem','server-key.pem'] for part in p.relative_to(stage).parts),str(p)
 if p.is_symlink():
  assert p.name=='Applications' or p.resolve().is_relative_to(app.resolve()),str(p)
manifest={str(p.relative_to(stage)):hashlib.sha256(p.read_bytes()).hexdigest() for p in sorted(stage.rglob('*')) if p.is_file() and not p.is_symlink()}
(ROOT/'build/share-file-manifest-1.6.2beta3.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n')
dmg=ROOT/'dist'/f'酷酷影院-Mac-AppleSilicon-{VERSION}.dmg'
run(['hdiutil','create','-ov','-volname','酷酷影院 安装','-srcfolder',stage,'-format','UDZO',dmg])
(ROOT/'dist'/f'酷酷影院-Mac-AppleSilicon-{VERSION}.sha256').write_text(hashlib.sha256(dmg.read_bytes()).hexdigest()+'  '+dmg.name+'\n')
print('Share package:',dmg)
