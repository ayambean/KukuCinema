#!/usr/bin/env python3
"""Artifact integrity checks; never claim Windows runtime execution on a Mac."""
from pathlib import Path
import hashlib,json,struct,sys,tempfile,zipfile
ROOT=Path(__file__).resolve().parents[1];sys.path.insert(0,str(ROOT/'desktop'))
from windows_install import verify,install
stage=ROOT/'build/windows-package-1.6.2beta3/KukuCinema';manifest=verify(stage)
assert manifest['nativeValidation']=='pending'
assert (stage/'desktop/WindowsSetup.ps1').read_bytes().startswith(b'\xef\xbb\xbf')
assert 'python314.zip' in (stage/'runtime/python314._pth').read_text()
binary_count=0
for p in (stage/'runtime').rglob('*'):
    if p.suffix.lower() not in ['.exe','.dll','.pyd']:continue
    data=p.read_bytes();assert data[:2]==b'MZ',p.name
    offset=struct.unpack_from('<I',data,0x3c)[0]
    assert data[offset:offset+4]==b'PE\0\0',p.name
    machine=struct.unpack_from('<H',data,offset+4)[0]
    assert machine==0x8664,(p.name,hex(machine));binary_count+=1
with tempfile.TemporaryDirectory(prefix='kuku-win-copy-') as temp:
    target=Path(temp)/'中文 & 空格/Programs/KukuCinema';install(stage,target);assert verify(target)==manifest
private=[];config=ROOT/'.keys/mac-library.json'
if config.exists():
    d=json.loads(config.read_text());private=[str(d[k]).encode() for k in ['secret','access','pairCode'] if d.get(k)]
for name in manifest['files']:
    data=(stage/name).read_bytes()
    assert not any(s in data for s in private),('private credential in payload',name)
    assert b'/Users/example/' not in data,('developer path in payload',name)
with zipfile.ZipFile(stage/'酷酷影院-1.6.2beta3-share.apk') as z:
    assert not any(n.startswith('assets/voice/') for n in z.namelist())
    assert b'com.alibaba.dingtalk.focus' not in z.read('classes.dex')
    assert '1.6.2beta3-share' in z.read('assets/admin.html').decode()
zip_path=ROOT/'dist/酷酷影院-Windows-x64-1.6.2beta3.zip'
with zipfile.ZipFile(zip_path) as z:
    assert z.testzip() is None
    assert len(z.namelist())==len(manifest['files'])+1
    for name,digest in manifest['files'].items():assert hashlib.sha256(z.read('KukuCinema/'+name)).hexdigest()==digest,name
report={'version':manifest['version'],'sha256':hashlib.sha256(zip_path.read_bytes()).hexdigest(),'fileIntegrity':'passed',
    'copyInstallUnicodeAndSpaces':'passed on macOS file system','windowsX64PEFiles':binary_count,'householdCredentialsScan':'passed',
    'powershellSyntax':(ROOT/'build/v162b3-powershell-syntax.log').read_text().strip(),
    'nativeWindowsRuntime':'NOT RUN: Windows host unavailable','notValidated':['WinForms UI','Task Scheduler registration and logon startup','NTFS handle/junction protection','Windows Firewall and mDNS','Windows media extraction'],
    'instructions':'Run Windows自检.cmd, then installation/Windows-specific acceptance checklist in 跨平台安装教程.html'}
audit=ROOT/'audits/2026-12-27-v162b3';audit.mkdir(parents=True,exist_ok=True)
(audit/'windows-package-verification.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(report,ensure_ascii=False,indent=2))
