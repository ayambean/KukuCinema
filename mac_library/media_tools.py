"""Local media processing with descriptors scoped to the configured library."""
import media_fs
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

def ffprobe_path():
    base=ffmpeg_path()
    companion=str(Path(base).with_name('ffprobe.exe' if os.name=='nt' else 'ffprobe')) if base else ''
    return next((p for p in [companion,'/opt/homebrew/bin/ffprobe','/usr/local/bin/ffprobe',shutil.which('ffprobe')]
                 if p and Path(p).is_file() and os.access(p,os.X_OK)),None)

def _metadata_chapters(raw):
    # Some installations ship only the ffmpeg binary. Its ffmetadata muxer
    # exposes the same chapter map without transcoding or writing the movie.
    maps=[]
    current=None
    for line in raw.decode('utf-8','replace').replace('\\\r\n',' ').replace('\\\n',' ').splitlines():
        if line.startswith('['):
            current=None
            if line=='[CHAPTER]':
                current={}
                maps.append(current)
                if len(maps)>200:raise ValueError('内嵌章节多于 200 个，请手动分集')
        elif current is not None:
            name,_,value=line.partition('=')
            if name.lower() in ('title','timebase','start'):
                current[name.lower()]=value
    chapters=[]
    for item in maps:
        try:
            num,den=map(int,item.get('timebase','1/1000000000').split('/'))
            if num<1 or den<1:raise ValueError()
            start=int(item['start'])*num/den
        except (ValueError,KeyError,OverflowError):
            raise ValueError('章节时间无效') from None
        title=re.sub(r'\\([\\=;#])',r'\1',item.get('title',''))
        chapters.append({'start_time':start,'tags':{'title':title}})
    return chapters

def chapter_marks(library,relative):
    """Read only existing, timed chapters from the approved local descriptor."""
    import json, math
    probe=ffprobe_path()
    exe=probe or ffmpeg_path()
    if not exe:raise ValueError('电脑未配置 FFmpeg，可按时长或手动分集')
    fd=library.open_path(relative)
    try:
        if not _slots.acquire(timeout=1):raise ValueError('电脑正在处理影片，请稍后再试')
        try:
            source,args=media_fs.media_input(fd)
            options=(['-show_entries','chapter=start_time:chapter_tags=title','-of','json',source] if probe
                     else ['-nostdin','-i',source,'-map_chapters','0','-f','ffmetadata','pipe:1'])
            r=subprocess.run([exe,'-v','error','-protocol_whitelist','file,pipe',*options],
                             **args,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,timeout=6)
            if r.returncode or len(r.stdout)>524288:raise ValueError('未能读取内嵌章节')
            chapters=json.loads(r.stdout).get('chapters',[]) if probe else _metadata_chapters(r.stdout)
            if not 2<=len(chapters)<=200:raise ValueError('未找到 2–200 个内嵌章节，可手动分集')
            cuts=[]
            for ch in chapters:
                t=float(ch.get('start_time',-1))
                if not math.isfinite(t) or not 0<=t<=604800:raise ValueError('章节时间无效')
                title=' '.join(str(ch.get('tags',{}).get('title','')).split())[:100]
                cuts.append({'startMs':round(t*1000),'title':title})
            return {'cuts':cuts}
        except (subprocess.TimeoutExpired,OSError):raise ValueError('电脑暂时无法读取章节')
        finally:_slots.release()
    finally:media_fs.close(fd)

def thumbnail(library,relative,offset_ms=None):
    if offset_ms is not None and (type(offset_ms) is not int or not 0<=offset_ms<=2147483647):
        raise ValueError('无效的截图位置')
    fd=library.open_path(relative)
    try:
        st=os.fstat(fd);key=hashlib.sha256(('thumbnail-v3|'+str(offset_ms)+'|'+str(library.root)+'|'+relative+'|'+str(st.st_mtime_ns)+'|'+str(st.st_size)).encode()).hexdigest()
        cache=library.config_path.parent/'thumbnail-cache';cache.mkdir(exist_ok=True,mode=0o700);target=cache/(key+'.jpg')
        if target.exists():target.touch();return target.read_bytes()
        if not _slots.acquire(timeout=1):raise ValueError('正在生成截图，请稍后重试')
        try:
            if offset_ms is None:
                duration=duration_fd(fd)
                offset=max(0,duration/2000 if duration else 5)
            else:
                offset=offset_ms/1000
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
