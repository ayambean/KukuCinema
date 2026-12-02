"""Allowlisted per-user copy install. No network, elevation, or household state."""
import hashlib, json, os, shutil, sys, tempfile
from pathlib import Path

def verify(base):
    manifest=json.loads((base/'PACKAGE.json').read_text(encoding='utf-8'))
    for name,digest in manifest['files'].items():
        p=base/name
        if Path(name).is_absolute() or '..' in Path(name).parts or not p.resolve().is_relative_to(base.resolve()):
            raise ValueError('安装清单路径无效')
        if p.is_symlink() or hashlib.sha256(p.read_bytes()).hexdigest()!=digest:raise ValueError('安装文件校验失败：'+name)
    return manifest

def install(source,destination):
    manifest=verify(source)
    if source.resolve()==destination.resolve():return destination
    if destination.exists():
        old=verify(destination)
        if old==manifest:return destination
        raise ValueError('已有不同版本。请先在旧助手中移除自动启动，退出助手，再将旧程序文件夹改名备份；电影和数据目录不要删除。')
    destination.parent.mkdir(parents=True,exist_ok=True)
    stage=Path(tempfile.mkdtemp(prefix='KukuCinema-install-',dir=destination.parent))
    try:
        for name in [*manifest['files'],'PACKAGE.json']:
            target=stage/name;target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(source/name,target)
        verify(stage);stage.rename(destination)
    finally:
        if stage.exists():shutil.rmtree(stage)
    return destination

if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    try:
        if os.name!='nt':raise ValueError('此安装器仅用于 Windows')
        path=install(Path(__file__).resolve().parents[1],Path(os.environ['LOCALAPPDATA'])/'Programs/KukuCinema')
        print(json.dumps({'ok':True,'path':str(path)},ensure_ascii=False))
    except Exception as e:print(json.dumps({'ok':False,'error':str(e)},ensure_ascii=False));sys.exit(1)
