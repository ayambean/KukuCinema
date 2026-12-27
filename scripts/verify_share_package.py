from pathlib import Path
import hashlib,json,os,re,subprocess,zipfile,tempfile,shutil
root=Path(__file__).resolve().parents[1];stage=root/'build/share-dmg-1.6.2beta3';app=stage/'酷酷影院部署助手.app';resources=app/'Contents/Resources'
assert app.is_dir()
subprocess.run(['codesign','--verify','--deep','--strict',str(app)],check=True)
result=subprocess.run([str(resources/'engine/kuku-service'),'self-test'],check=True,capture_output=True,text=True)
assert json.loads(result.stdout)['ok'] is True
with tempfile.TemporaryDirectory(prefix='kuku-relocation-') as directory:
 copy=Path(directory)/'独立测试.app';shutil.copytree(app,copy,symlinks=True)
 environment={k:v for k,v in os.environ.items() if not k.startswith(('PYTHON','DYLD_'))}
 moved=subprocess.run([str(copy/'Contents/Resources/engine/kuku-service'),'self-test'],env=environment,check=True,capture_output=True,text=True)
 assert json.loads(moved.stdout)['ok'] is True

maximum=(0,0);binaries=0
for p in app.rglob('*'):
 if not p.is_file() or p.is_symlink():continue
 with p.open('rb') as f:magic=f.read(4)
 if magic not in [b'\xcf\xfa\xed\xfe',b'\xce\xfa\xed\xfe',b'\xca\xfe\xba\xbe',b'\xbe\xba\xfe\xca']:continue
 binaries+=1;text=subprocess.check_output(['otool','-l',str(p)],text=True)
 for value in re.findall(r'\bminos (\d+\.\d+)',text):maximum=max(maximum,tuple(map(int,value.split('.'))))
 linked=subprocess.check_output(['otool','-L',str(p)],text=True)
 dependencies='\n'.join(line for line in linked.splitlines() if line.startswith('\t'))
 assert '/opt/homebrew/' not in dependencies and '/Users/example/' not in dependencies,(p,dependencies)
assert maximum<=(14,0),maximum
with zipfile.ZipFile(resources/'酷酷影院-1.6.2beta3-share.apk') as z:
 names=z.namelist();assert not any(n.startswith('assets/voice/') for n in names)
 assert b'com.alibaba.dingtalk.focus' not in z.read('classes.dex')
 page=z.read('assets/admin.html').decode();assert 'Flo' not in page and 'Reed' not in page and '婷婷' not in page
 assert '1.6.2beta3-share' in page
for p in stage.rglob('*'):
 if p.is_file() and not p.is_symlink():
  assert not any(part in ['.keys','home_bridge','mac-library.json','family.json','watch-history.json','passkeys.json','ca-key.pem','server-key.pem'] for part in p.relative_to(stage).parts)
# Check private household tokens in files, without printing tokens or copying them into reports.
config=root/'.keys/mac-library.json';private=[]
if config.exists():
 d=json.loads(config.read_text());private=[str(d[k]).encode() for k in ['secret','access','pairCode'] if d.get(k)]
for p in stage.rglob('*'):
 if p.is_file() and not p.is_symlink():
  data=p.read_bytes();assert not any(x in data for x in private),('private value detected',p.name)
dmg=root/'dist/酷酷影院-Mac-AppleSilicon-1.6.2beta3.dmg'
subprocess.run(['hdiutil','verify',str(dmg)],check=True)
report={'version':'1.6.2beta3-share','appSignature':'ad-hoc; verified, not Developer ID notarized','frozenRuntimeSelfTest':json.loads(result.stdout),'relocationTest':'passed without development Python environment','machOBinariesChecked':binaries,'maximumDeclaredMacOS':'.'.join(map(str,maximum)),'testedMacOS':subprocess.check_output(['sw_vers','-productVersion'],text=True).strip(),'dmgSHA256':hashlib.sha256(dmg.read_bytes()).hexdigest(),'payloadHouseholdScan':'passed','voiceRecordingsAndPrivateHomeBridge':'excluded','limits':['Other Mac versions and TV brands not physically tested','HTTP TV/media link retained for trusted LAN','No FFmpeg binary included']}
(root/'audits/2026-12-27-v162b3').mkdir(parents=True,exist_ok=True)
(root/'audits/2026-12-27-v162b3/mac-package-verification.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(report,ensure_ascii=False,indent=2))
