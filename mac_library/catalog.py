import media_fs
"""Bounded asynchronous media inventory; durations are read locally, never uploaded."""
import json
import hashlib
import math
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import threading
import time

MAX_DIRECTORIES = 20000

SEASON = re.compile(r'(?i)(?:season[ ._-]*|\bS)(\d{1,3})|第\s*([零〇一二两三四五六七八九十百\d]{1,5})\s*季')
SUFFIX = re.compile(r'(?i)[ ._-]*(?:season[ ._-]*\d{1,3}|S\d{1,3}|第\s*[零〇一二两三四五六七八九十百\d]{1,5}\s*季)(?:[ ._ -]*|【[^】]*】|\[[^]]*\]|[（(][^）)]*[）)])*$')


def season_number(value):
    if value.isdigit():return int(value)
    digits={c:i for i,c in enumerate('零一二三四五六七八九')};digits.update({'〇':0,'两':2})
    total=current=0
    for c in value:
        if c in '十百':total+=(current or 1)*({'十':10,'百':100}[c]);current=0
        else:current=digits.get(c,0)
    return total+current or 1


def natural(value):
    return [(1,int(p)) if p.isdigit() else (0,p.casefold()) for p in re.split(r'(\d+)',value)]


def identity(relative):
    parent=str(PurePosixPath(relative).parent)
    if parent=='.':parent=''
    match=SEASON.search(relative)
    season=season_number(next(g for g in match.groups() if g is not None)) if match else 1
    leaf=PurePosixPath(parent).name
    clean=SUFFIX.sub('',leaf).strip()
    if clean!=leaf:
        if not clean:
            parent=str(PurePosixPath(parent).parent)
            if parent=='.':parent=''
        else:
            # Season-folder numbering and word separators are not part of the show title.
            clean=re.sub(r'^\d{1,3}[ ._、-]+','',clean)
            clean=re.sub(r'[ ._]+','.',clean).strip('.')
            parent=(parent[:-len(leaf)] if leaf else '')+clean
    return parent,season


def page_entries(entries, offset):
    """Keep every LAN response below the TV's 1 MiB parser limit, even for long Unicode paths."""
    start=max(0,min(10000,int(offset)));page=[];size=0;end=start
    for entry in entries[start:min(len(entries),start+100,10000)]:
        length=len(json.dumps(entry,ensure_ascii=False).encode('utf-8'))+2
        if page and size+length>512000:break
        page.append(entry);size+=length;end+=1
    return page, end if end<min(len(entries),10000) else None


class Catalog:
    def __init__(self, library):
        self.library=library
        self.lock=threading.Lock()
        self.running=False
        self.updated=0
        self.result={'entries':[], 'scanning':False, 'scanned':0, 'truncated':False}
        self.cache_path=library.config_path.parent/('durations-'+hashlib.sha256(str(library.root).encode()).hexdigest()[:16]+'.json')
        try:self.cache=json.loads(self.cache_path.read_text())
        except (OSError,ValueError):self.cache={}
        self.executable=next((p for p in ['/opt/homebrew/bin/ffprobe','/usr/local/bin/ffprobe',shutil.which('ffprobe') or ''] if p and Path(p).is_file()),'')

    def snapshot(self,refresh=False,offset=None):
        with self.lock:
            if not self.running and (refresh or time.time()-self.updated>300):
                self.running=True
                self.result={**self.result,'scanning':True,'scanned':0,'error':''}
                threading.Thread(target=self.scan,daemon=True).start()
            entries=self.result['entries'];page,next_offset=(entries,None) if offset is None else page_entries(entries,offset)
            return {**self.result,'entries':page, 'total':len(entries),'nextOffset':next_offset,'label':self.library.root.name,'rootPath':str(self.library.root)}

    def duration(self,relative):
        fd=self.library.open_path(relative)
        try:
            info=os.fstat(fd);stamp=[info.st_mtime_ns,info.st_size]
            old=self.cache.get(relative,{})
            if old.get('stamp')==stamp and (old.get('durationMs') is not None or time.time()-old.get('checked',0)<300):
                return old.get('durationMs')
            ms=None
            if self.executable:
                try:
                    r=subprocess.run([self.executable,'-v','error','-protocol_whitelist','file,pipe','-show_entries','format=duration','-of','json',media_fs.media_input(fd)[0]],**media_fs.media_input(fd)[1],capture_output=True,timeout=8)
                    value=float(json.loads(r.stdout).get('format',{}).get('duration',0))
                    if math.isfinite(value) and 0<value<=604800:ms=round(value*1000)
                except (OSError,ValueError,subprocess.TimeoutExpired):pass
            if ms is None:
                from media_tools import duration_fd
                fallback=duration_fd(fd)
                if 0<fallback<=604800000:ms=fallback
            self.cache[relative]={'stamp':stamp,'durationMs':ms,'checked':time.time()}
            return ms
        finally:media_fs.close(fd)

    def scan(self):
        entries=[];truncated=False;visited=0
        try:
            pending=['']
            while pending:
                folder=pending.pop();visited+=1
                if visited>MAX_DIRECTORIES:truncated=True;break
                listing=self.library.listing(folder)
                truncated=truncated or listing['truncated']
                for entry in listing['entries']:
                    if entry['directory']:
                        if entry['path'].count('/')<20 and visited+len(pending)<MAX_DIRECTORIES:pending.append(entry['path'])
                        else:truncated=True
                        continue
                    if len(entries)>=10000:truncated=True;pending=[];break
                    ms=self.cache.get(entry['path'],{}).get('durationMs')
                    group,season=identity(entry['path'])
                    from metadata import clean_title
                    title=clean_title(PurePosixPath(group).name) if group else '未分类视频'
                    entries.append({**entry,'groupTitle':title,'durationMs':ms,'groupPath':group,'season':season})
                    with self.lock:self.result={**self.result,'scanned':len(entries)}
            entries.sort(key=lambda e:(natural(e['groupPath']),e['season'],natural(e['name'])))
            # Publish paths immediately; slow/unreadable video metadata never blocks selection.
            generation=time.time_ns()
            with self.lock:self.result={'entries':entries,'scanning':False,'probing':True,'scanned':len(entries),'truncated':truncated,'generation':generation,'error':''}
            measured=[]
            for entry in entries:
                try:ms=self.duration(entry['path'])
                except (OSError,ValueError):ms=None
                measured.append({**entry,'durationMs':ms})
            entries=measured
            # Atomic cache replacement; retain only files in the current inventory.
            from server import save_private
            save_private(self.cache_path,{e['path']:self.cache[e['path']] for e in entries if e['path'] in self.cache})
            with self.lock:
                self.updated=time.time()
                self.result={'entries':entries,'scanning':False,'scanned':len(entries),'truncated':truncated,'updatedAt':int(self.updated*1000),'generation':time.time_ns(),'probing':False,'error':''}
        except Exception:
            with self.lock:self.result={**self.result,'scanning':False,'error':'扫描未完成，请检查 电脑文件夹读取权限后重试'}
        finally:
            with self.lock:self.running=False
