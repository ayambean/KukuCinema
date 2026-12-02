import media_fs
"""Project-local Mac media helpers; opened descriptors retain the source sandbox."""
from pathlib import Path
import hashlib, os, re, shutil, subprocess, threading, tempfile

_slots=threading.BoundedSemaphore(2)

def ffmpeg_path():
    local=Path(__file__).resolve().parents[1]/'.runtime/bin/ffmpeg'
    for p in [os.environ.get('KUKU_FFMPEG',''),str(local),'/opt/homebrew/bin/ffmpeg','/usr/local/bin/ffmpeg',shutil.which('ffmpeg') or '']:
        if p and Path(p).is_file() and os.access(p,os.X_OK):return p
    return ''

def duration_fd(fd):
    exe=ffmpeg_path()
    if not exe:return 0
    try:
        os.lseek(fd,0,os.SEEK_SET)
        r=subprocess.run([exe,'-hide_banner','-protocol_whitelist','file,pipe','-i',media_fs.media_input(fd)[0]],**media_fs.media_input(fd)[1],stdout=subprocess.DEVNULL,stderr=subprocess.PIPE,timeout=6)
        m=re.search(rb'Duration: (\d+):(\d+):([\d.]+)',r.stderr[:65536])
        if m:return int((int(m[1])*3600+int(m[2])*60+float(m[3]))*1000)
    except (OSError,subprocess.TimeoutExpired):pass
    return 0

def thumbnail(library,relative):
    fd=library.open_path(relative)
    try:
        st=os.fstat(fd);key=hashlib.sha256(('thumbnail-v2|'+str(library.root)+'|'+relative+'|'+str(st.st_mtime_ns)+'|'+str(st.st_size)).encode()).hexdigest()
        cache=library.config_path.parent/'thumbnail-cache';cache.mkdir(exist_ok=True,mode=0o700);target=cache/(key+'.jpg')
        if target.exists():target.touch();return target.read_bytes()
        if not _slots.acquire(timeout=1):raise ValueError('正在生成截图，请稍后重试')
        try:
            duration=duration_fd(fd);offset=max(0,(duration/2000 if duration else 5))
            os.lseek(fd,0,os.SEEK_SET)
            r=subprocess.run([ffmpeg_path(),'-hide_banner','-loglevel','error','-threads','1','-ss',str(offset),'-protocol_whitelist','file,pipe','-i',media_fs.media_input(fd)[0],'-frames:v','1','-vf','scale=480:270:force_original_aspect_ratio=increase,crop=480:270','-q:v','5','-f','image2pipe','-vcodec','mjpeg','pipe:1'],**media_fs.media_input(fd)[1],stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,timeout=12)
            data=r.stdout
            if not data.startswith(b'\xff\xd8') or len(data)>128000:raise ValueError('该视频暂不能生成截图')
            # Bound the cache even for a 10,000-item library. Cache misses regenerate on demand.
            for old in sorted(cache.glob('*.jpg'),key=lambda p:p.stat().st_mtime)[:-255]:old.unlink(missing_ok=True)
            with tempfile.NamedTemporaryFile(dir=cache,suffix='.tmp',delete=False) as f:
                temporary=Path(f.name);f.write(data)
            try:temporary.replace(target)
            finally:temporary.unlink(missing_ok=True)
            return data
        except subprocess.TimeoutExpired:raise ValueError('截图生成超时，请稍后重试')
        finally:_slots.release()
    finally:media_fs.close(fd)

_preview_slot=threading.BoundedSemaphore(1)
def preview_clip(library,relative):
    """Small, silent H.264 clip. Never return the full source as a fallback."""
    fd=library.open_path(relative)
    try:
        st=os.fstat(fd)
        key=hashlib.sha256(('preview-v1|'+str(library.root)+'|'+relative+'|'+str(st.st_mtime_ns)+'|'+str(st.st_size)).encode()).hexdigest()
        cache=library.config_path.parent/'preview-cache';cache.mkdir(exist_ok=True,mode=0o700);target=cache/(key+'.mp4')
        if not _preview_slot.acquire(timeout=1):raise ValueError('正在准备预览，请稍后重试')
        temporary=None
        try:
            if target.exists():target.touch();return target.read_bytes()
            duration=duration_fd(fd)
            offset=max(0,duration/2000-4) if duration else 0
            with tempfile.NamedTemporaryFile(dir=cache,suffix='.mp4',delete=False) as f:temporary=Path(f.name)
            os.lseek(fd,0,os.SEEK_SET)
            subprocess.run([ffmpeg_path(),'-hide_banner','-loglevel','error','-y','-ss',str(offset),'-protocol_whitelist','file,pipe','-i',media_fs.media_input(fd)[0],'-t','8','-an','-sn','-dn','-map','0:v:0','-vf','scale=480:270:force_original_aspect_ratio=increase,crop=480:270,setsar=1','-r','24','-c:v','libx264','-threads','1','-preset','veryfast','-profile:v','baseline','-pix_fmt','yuv420p','-b:v','360k','-maxrate','480k','-bufsize','480k','-movflags','+faststart',str(temporary)],**media_fs.media_input(fd)[1],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,timeout=24,check=True)
            data=temporary.read_bytes()
            if len(data)<32 or len(data)>700000 or data[4:8]!=b'ftyp':raise ValueError('该视频暂不能生成预览')
            # At most 128 clips (~85 MB worst case), regenerated on demand.
            for old in sorted(cache.glob('*.mp4'),key=lambda p:p.stat().st_mtime)[:-127]:
                if old!=temporary:old.unlink(missing_ok=True)
            temporary.replace(target);return data
        except (subprocess.TimeoutExpired,subprocess.CalledProcessError):raise ValueError('预览生成失败')
        finally:
            if temporary:temporary.unlink(missing_ok=True)
            _preview_slot.release()
    finally:media_fs.close(fd)
