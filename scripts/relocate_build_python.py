from pathlib import Path
import os,subprocess
root=Path(__file__).resolve().parents[1]
base=(root/'build/python-official/Python_Framework.pkg/Payload/Versions/3.14').resolve()
prefix='/Library/Frameworks/Python.framework/Versions/3.14/'
if not base.is_dir():raise SystemExit('Expand and verify official Python package first')
for p in base.rglob('*'):
 if not p.is_file() or p.is_symlink():continue
 with p.open('rb') as f:magic=f.read(4)
 if magic not in [b'\xcf\xfa\xed\xfe',b'\xce\xfa\xed\xfe',b'\xca\xfe\xba\xbe',b'\xbe\xba\xfe\xca']:continue
 text=subprocess.check_output(['otool','-L',str(p)],text=True)
 dependencies=set(line.strip().split(' (')[0] for line in text.splitlines() if line.strip().startswith(prefix))
 if not dependencies:continue
 args=['install_name_tool']
 for old in dependencies:args+=['-change',old,'@loader_path/'+os.path.relpath(base/old[len(prefix):],p.parent)]
 subprocess.run(args+[str(p)],check=True)
 subprocess.run(['codesign','--force','--sign','-',str(p)],check=True)
