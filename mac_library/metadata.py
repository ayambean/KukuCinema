import media_fs
"""Conservative TVmaze matching with local poster/frame fallbacks; never guesses a series match."""
import base64
import hashlib
import html
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import threading
import time
from urllib.parse import quote, urlsplit
from urllib.request import Request, build_opener, HTTPRedirectHandler

_lock = threading.Lock()


def clean_title(folder):
    title = re.sub(r'【[^】]*】|\[[^]]*\]|[（(][^）)]*[）)]', '', folder)
    title = re.sub(r'(?i)[._ ]*season[._ ]*\d+.*$', '', title)
    title = re.sub(r'(?i)[._ ]+S\d{1,3}$', '', title)
    title = re.sub(r'幼儿英语启蒙.*$|\s*\d+集(?:全)?$', '', title)
    return re.sub(r'[._]+', ' ', title).strip() or folder


def normalized(title):
    return ''.join(c for c in title.casefold() if c.isalnum())


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError('Metadata redirects are not permitted')


def remote_open(url, host):
    parsed=urlsplit(url)
    if parsed.scheme!='https' or parsed.hostname!=host or parsed.username or parsed.password or parsed.port not in (None,443):
        raise ValueError('Unapproved metadata host')
    return build_opener(NoRedirect).open(Request(url,headers={'User-Agent':'KukuCinema/0.14 (opt-in metadata)'}),timeout=7)


def request_json(url):
    with remote_open(url,'api.tvmaze.com') as r:
        return json.loads(r.read(2000000))


def remote_image(url):
    parsed = urlsplit(url)
    if parsed.scheme != 'https' or parsed.hostname != 'static.tvmaze.com':
        return b''
    with remote_open(url,'static.tvmaze.com') as r:
        data = r.read(384001)
    return data if len(data) <= 384000 and (data.startswith(b'\xff\xd8') or data.startswith(b'\x89PNG')) else b''


def local_poster(library, parent):
    for name in ['poster.jpg', 'poster.png', 'folder.jpg', 'folder.png', 'cover.jpg', 'cover.png']:
        relative = '/'.join(filter(None, [parent, name]))
        try:
            fd = library.open_path(relative, extensions={'.jpg', '.png'})
            with media_fs.file_object(fd) as f: data = f.read(384001)
            if len(data) <= 384000 and (data.startswith(b'\xff\xd8') or data.startswith(b'\x89PNG')):
                return data
        except (OSError, ValueError):
            pass
    return b''


def frame(library, relative):
    from media_tools import ffmpeg_path
    executable = ffmpeg_path()
    if not Path(executable).is_file(): return b''
    fd = library.open_path(relative)
    try:
        result = subprocess.run([executable, '-hide_banner', '-loglevel', 'error', '-threads', '1', '-ss', '5',
                                 '-protocol_whitelist', 'file,pipe', '-i', media_fs.media_input(fd)[0], '-frames:v', '1', '-vf', 'scale=480:-2', '-q:v', '4',
                                 '-f', 'image2pipe', '-vcodec', 'mjpeg', 'pipe:1'],
                                **media_fs.media_input(fd)[1], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=15)
        return result.stdout if len(result.stdout) <= 384000 and result.stdout.startswith(b'\xff\xd8') else b''
    except (OSError, subprocess.TimeoutExpired):
        return b''
    finally:
        media_fs.close(fd)


def enrich(library, relative, refresh=False, online=False):
    fd=library.open_path(relative)
    info=os.fstat(fd);media_fs.close(fd)
    parent=str(PurePosixPath(relative).parent)
    if parent=='.':parent=''
    from catalog import identity
    series_folder,_=identity(relative)
    folder=PurePosixPath(series_folder).name or PurePosixPath(relative).stem
    title=clean_title(folder)
    cache=library.config_path.parent/'metadata';cache.mkdir(exist_ok=True,mode=0o700)
    key=hashlib.sha256((str(library.root)+':'+str(online)+':'+parent+':'+str(info.st_mtime_ns)+':'+str(info.st_size)).encode()).hexdigest()
    target=cache/(key+'.json')
    with _lock:
        if target.exists() and not refresh:
            try:return json.loads(target.read_text())
            except (OSError,ValueError):pass
        result={'title':title,'summary':'','source':'文件夹与文件名','sourceUrl':'','artSource':'','matched':False}
        art=local_poster(library,parent)
        if art:result['artSource']='同文件夹封面'
        if online:
            try:
                candidates=request_json('https://api.tvmaze.com/search/shows?q='+quote(title))
                exact=[entry['show'] for entry in candidates if normalized(entry['show'].get('name',''))==normalized(title)]
                if len(exact)==1:
                    show=exact[0]
                    result.update({'title':show['name'],'summary':html.unescape(re.sub('<[^>]+>','',show.get('summary') or ''))[:500],
                                   'source':'TVmaze · CC BY-SA','sourceUrl':show.get('url',''),'matched':True,'tvmazeId':show['id']})
                    if not art and show.get('image'):
                        art=remote_image(show['image'].get('medium',''))
                        if art:result['artSource']='TVmaze 海报'
            except (OSError,ValueError,KeyError,TypeError):
                result['lookupUnavailable']=True
        if not art:
            art=frame(library,relative)
            if art:result['artSource']='本地视频画面'
        result['posterBase64']=base64.b64encode(art).decode() if art else ''
        result['updatedAt']=int(time.time()*1000)
        from server import save_private
        save_private(target,result)
        for old in sorted(cache.glob('*.json'),key=lambda p:p.stat().st_mtime)[:-256]:old.unlink(missing_ok=True)
        return result


# Expanded lookup is a separate opt-in and cache namespace. The original TVmaze
# contract remains valid for earlier clients and for households using local mode.
_lookup_slots = threading.BoundedSemaphore(2)


def expanded(library, relative='', query='', refresh=False):
    from catalog import identity
    from programmes import lookup_programme, title_query
    if not isinstance(relative, str) or not isinstance(query, str) or len(query) > 260:
        raise ValueError('Invalid programme name')
    local, stamp = b'', ''
    if relative:
        fd = library.open_path(relative)
        try:
            st = os.fstat(fd)
            stamp = str(st.st_mtime_ns) + ':' + str(st.st_size)
        finally:
            media_fs.close(fd)
        parent = PurePosixPath(relative).parent
        series_folder, _ = identity(relative)
        # Several unrelated shows can share the unclassified root. Never derive
        # an internet query from an arbitrary episode filename in that group.
        if not query and series_folder:
            # Preserve dates after a season suffix. Only walk up for a pure season subdirectory.
            query = parent.parent.name if PurePosixPath(series_folder) == parent.parent else parent.name
        if parent != PurePosixPath('.'):
            local = local_poster(library, str(parent))
            if not local and series_folder and PurePosixPath(series_folder) == parent.parent:
                local = local_poster(library, series_folder)
    elif not query:
        raise ValueError('No programme name')
    name, year = title_query(query)
    token = json.dumps(['programmes-v2', str(library.root), relative, stamp, name, year,
                        hashlib.sha256(local).hexdigest()], ensure_ascii=False)
    cache = library.config_path.parent / 'metadata'
    cache.mkdir(exist_ok=True, mode=0o700)
    target = cache / (hashlib.sha256(token.encode()).hexdigest() + '.json')
    with _lock:
        if not refresh and target.exists():
            try:
                saved = json.loads(target.read_text())
                ttl = 30*86400 if saved.get('matchStatus') == 'matched' else 6*3600
                if saved.get('metadataVersion') == 2 and 0 <= time.time()-target.stat().st_mtime < ttl:
                    return saved
            except (OSError, AttributeError, ValueError):
                pass
    if not _lookup_slots.acquire(timeout=1):
        raise ValueError('Programme lookup busy')
    try:
        result, art = lookup_programme(query, local)
        if not art and relative:
            art = frame(library, relative)
            if art:
                result.update(artSource='本地视频画面', wide=True)
        result.update(posterBase64=base64.b64encode(art).decode('ascii'), updatedAt=int(time.time()*1000))
        if not result['lookupUnavailable']:
            from server import save_private
            with _lock:
                save_private(target, result)
                for old in sorted(cache.glob('*.json'), key=lambda p:p.stat().st_mtime)[:-256]:
                    old.unlink(missing_ok=True)
        return result
    finally:
        _lookup_slots.release()
