"""Discover an explicitly selected or conventionally installed computer-side FFmpeg."""
import os,shutil,subprocess
from pathlib import Path

def candidates(selected='',saved=''):
    values=[selected,saved,os.environ.get('KUKU_FFMPEG',''),shutil.which('ffmpeg') or '',
            '/opt/homebrew/bin/ffmpeg','/usr/local/bin/ffmpeg',
            str(Path(__file__).resolve().parents[1]/'.runtime/bin/ffmpeg')]
    if os.name=='nt':
        local=Path(os.environ.get('LOCALAPPDATA',str(Path.home()/'AppData/Local')))
        values += [str(local/'Microsoft/WinGet/Links/ffmpeg.exe'),str(local/'Programs/FFmpeg/bin/ffmpeg.exe'),
                   str(Path(os.environ.get('ProgramFiles','C:/Program Files'))/'FFmpeg/bin/ffmpeg.exe')]
    seen=set()
    for value in values:
        if not value:continue
        p=Path(value).expanduser()
        if not p.is_absolute() or not p.is_file():continue
        identity=str(p.resolve())
        if identity not in seen:seen.add(identity);yield p

def probe(path):
    options={'creationflags':subprocess.CREATE_NO_WINDOW} if os.name=='nt' else {}
    result=subprocess.run([str(path),'-version'],stdin=subprocess.DEVNULL,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=8,**options)
    first=result.stdout.decode('utf-8',errors='replace').splitlines()
    if result.returncode or not first or not first[0].startswith('ffmpeg version '):raise ValueError('这个程序不是可正常运行的 FFmpeg')
    return first[0][:240]

def detect(selected='',saved=''):
    # An explicit user selection must not silently fall back to another binary.
    if selected:
        chosen=Path(selected).expanduser()
        paths=[chosen] if chosen.is_absolute() and chosen.is_file() else []
        if not paths:raise ValueError('找不到所选 FFmpeg。请先解压，选择电脑上的 ffmpeg 或 ffmpeg.exe 文件。')
    else:paths=list(candidates(saved=saved))
    failures=0
    for path in paths:
        try:
            version=probe(path)
            return {'ffmpegPath':str(path),'message':'已找到电脑上的 FFmpeg：'+version+'\n路径已填写。点击“保存并启动片库”后生效；不需要在电视安装。'}
        except (ValueError,OSError,subprocess.TimeoutExpired):
            failures+=1
            if selected:raise ValueError('所选 FFmpeg 无法运行。请核对电脑架构、安装权限及是否完成解压，再检测。')
    return {'ffmpegPath':'','message':('检测到程序但无法运行。' if failures else '暂未发现 FFmpeg。')+'点击“下载与安装说明”，在这台电脑安装后再检测；也可以手动选择解压后的程序。未安装仍可选片和播放，自动时长、截图和预览不可用。'}
