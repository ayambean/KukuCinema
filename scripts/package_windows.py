#!/usr/bin/env python3
"""Assemble official Windows embed runtime + audited wheel payload on any host."""
import hashlib,json,shutil,sys,zipfile
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'desktop'))
from tv_profiles import BRANDS,SYSTEMS,catalog
VERSION='1.6.2beta3'
RUNTIME_SHA='90905e64a840557d8c1bc4f5b74db3d7ee85e3ffb217611cac1c7813acea4159'
archive=ROOT/'build/python-3.14.10-embed-amd64.zip'
assert hashlib.sha256(archive.read_bytes()).hexdigest()==RUNTIME_SHA,'Official runtime SHA-256 mismatch'
stage=ROOT/'build/windows-package-1.6.2beta3/KukuCinema'
if stage.exists():shutil.rmtree(stage)
stage.mkdir(parents=True)
shutil.copy2(ROOT/'LICENSE' if (ROOT/'LICENSE').exists() else ROOT/'opensource/LICENSE',stage/'LICENSE')
runtime=stage/'runtime';runtime.mkdir()
with zipfile.ZipFile(archive) as z:z.extractall(runtime)
(runtime/'python314._pth').write_text('python314.zip\n.\nLib/site-packages\n../desktop\n../mac_library\n../tests\nimport site\n',encoding='ascii')
packages=runtime/'Lib/site-packages';packages.mkdir(parents=True)
wheels=[]
for wheel in sorted((ROOT/'build/windows-wheels').glob('*.whl')):
    assert wheel.name.endswith(('win_amd64.whl','none-any.whl')),wheel
    with zipfile.ZipFile(wheel) as z:
        for info in z.infolist():
            assert '..' not in Path(info.filename).parts and not info.filename.startswith('/')
        z.extractall(packages)
    wheels.append({'file':wheel.name,'sha256':hashlib.sha256(wheel.read_bytes()).hexdigest()})
assert len(wheels)==11,'Unexpected Windows dependency set'
for folder,names in {
    'desktop':['engine.py','ffmpeg_setup.py','tv_profiles.py','windows_service.py','windows_bridge.py','windows_install.py','WindowsSetup.ps1'],
    'mac_library':['server.py','secure_gateway.py','catalog.py','metadata.py','programmes.py','media_tools.py','media_fs.py','discovery.py','windows_mdns.py'],
    'tests':['test_cross_platform.py']}.items():
    target=stage/folder;target.mkdir()
    for name in names:shutil.copy2(ROOT/folder/name,target/name)
for name in ['FFmpeg安装帮助.html','跨平台安装教程.html','代码审计报告.html','跨平台验收说明.html']:
    shutil.copy2(ROOT/'desktop'/name,stage/name)
shutil.copy2(ROOT/'dist'/f'family-cinema-{VERSION}-share.apk',stage/f'酷酷影院-{VERSION}-share.apk')
(stage/'tv-profiles.json').write_text(json.dumps(catalog(),ensure_ascii=False),encoding='utf-8')
(stage/'安装.cmd').write_bytes(b'@echo off\r\ncd /d "%~dp0"\r\npowershell.exe -NoProfile -STA -ExecutionPolicy Bypass -File "%~dp0desktop\\WindowsSetup.ps1"\r\nif errorlevel 1 pause\r\n')
(stage/'Windows自检.cmd').write_bytes(b'@echo off\r\ncd /d "%~dp0"\r\n"%~dp0runtime\\python.exe" "%~dp0desktop\\engine.py" self-test\r\nif errorlevel 1 goto failed\r\n"%~dp0runtime\\python.exe" -m unittest discover -s "%~dp0tests" -p test_cross_platform.py -v\r\nif errorlevel 1 goto failed\r\necho Checks passed. Task Scheduler and UI still need manual verification.\r\npause\r\nexit /b 0\r\n:failed\r\necho Checks failed. Please retain the output for troubleshooting.\r\npause\r\nexit /b 1\r\n')
(stage/'先读我.txt').write_text('酷酷影院 Windows x64 '+VERSION+'-share\n\n完整解压后双击 安装.cmd，程序复制到当前用户 Programs 目录。无需另外安装 Python。\n详见 跨平台安装教程.html。Windows 实机验收待完成，先运行 Windows自检.cmd。\n此包不含电影、家庭配置、证书私钥或私有默认首页桥接。未获 Authenticode 发行签名。\n需要允许专用网络防火墙访问，不要关闭防火墙或开放公网。\nMac 版本单独使用 DMG。\n',encoding='utf-8-sig')
(stage/'DEPENDENCIES.json').write_text(json.dumps({'python':'3.14.10','pythonSHA256':RUNTIME_SHA,'wheels':wheels},indent=2),encoding='utf-8')
notices=stage/'THIRD_PARTY_NOTICES';notices.mkdir()
shutil.copy2(runtime/'LICENSE.txt',notices/'Python-LICENSE.txt')
extra=ROOT/'build/share-dmg-1.6.2beta3/酷酷影院部署助手.app/Contents/Resources/THIRD_PARTY_NOTICES/Python-incorporated-software-licenses.txt'
if extra.exists():shutil.copy2(extra,notices/extra.name)
for dist in packages.glob('*.dist-info'):
    for p in dist.rglob('*'):
        if p.is_file() and ('license' in str(p.relative_to(dist)).lower() or 'copying' in p.name.lower()):
            dest=notices/dist.name/p.relative_to(dist);dest.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(p,dest)
(notices/'README.txt').write_text('Python: PSF and incorporated component licenses. Runtime dependencies: licenses in respective folders.\nNo FFmpeg executable, movies, private HOME helper, macOS TTS recordings or household data included.\n',encoding='utf-8')
for p in stage.rglob('*'):
    assert not p.is_symlink()
    assert not any(part in ['.keys','home_bridge','backups','mac-library.json','family.json','ca-key.pem','server-key.pem','passkeys.json','__pycache__'] for part in p.relative_to(stage).parts)
manifest={'version':VERSION+'-share','platform':'Windows x64','nativeValidation':'pending','files':{
    str(p.relative_to(stage)).replace('\\','/'):hashlib.sha256(p.read_bytes()).hexdigest() for p in sorted(stage.rglob('*')) if p.is_file()}}
(stage/'PACKAGE.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2),encoding='utf-8')
output=ROOT/'dist'/f'酷酷影院-Windows-x64-{VERSION}.zip'
with zipfile.ZipFile(output,'w',zipfile.ZIP_DEFLATED) as z:
    for p in sorted(stage.rglob('*')):
        if p.is_file():z.write(p,'KukuCinema/'+str(p.relative_to(stage)))
output.with_suffix('.sha256').write_text(hashlib.sha256(output.read_bytes()).hexdigest()+'  '+output.name+'\n',encoding='utf-8')
print(output)
