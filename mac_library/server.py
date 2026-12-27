#!/usr/bin/env python3
"""Read-only, paired LAN media source. No arbitrary directory or file serving."""
from __future__ import annotations

import media_fs
import tempfile
import argparse
import hashlib
import hmac
import ipaddress
import json
import mimetypes
import os
from pathlib import Path, PurePosixPath
import re
import secrets
import socket
import stat
import subprocess
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import quote, unquote, urlsplit

VIDEO = {'.mp4', '.m4v', '.mkv', '.webm', '.avi', '.mov', '.ts'}
MAX_BODY = 65536


def local_peer(address):
    ip = ipaddress.ip_address(address)
    return ip.is_loopback or (isinstance(ip, ipaddress.IPv4Address) and any(ip in n for n in (
        ipaddress.ip_network('10.0.0.0/8'), ipaddress.ip_network('172.16.0.0/12'), ipaddress.ip_network('192.168.0.0/16'))))


def lan_address():
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        sock.connect(('192.0.2.1', 9))  # UDP connect only determines local interface.
        address = sock.getsockname()[0]
    if not ipaddress.ip_address(address).is_private:
        raise RuntimeError('No private LAN address available')
    return address


def parent_hostname():
    try:
        name = socket.gethostname().split('.')[0].lower() if os.name=='nt' else subprocess.check_output(['/usr/sbin/scutil', '--get', 'LocalHostName'],
            text=True, stderr=subprocess.DEVNULL, timeout=2).strip().lower()
        if re.fullmatch(r'[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?', name):
            return name + '.local'
    except (OSError, subprocess.SubprocessError):
        pass
    return ''


def save_private(path: Path, data: dict):
    path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    # A unique sibling temporary avoids symlink following and concurrent-writer collisions.
    fd, name = tempfile.mkstemp(prefix='.' + path.name + '-', dir=path.parent)
    temporary = Path(name)
    try:
        with os.fdopen(fd, 'w') as f:
            json.dump(data, f); f.flush(); os.fsync(f.fileno())
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)



class Library:
    def __init__(self, root: Path, config: Path):
        self.root = root.resolve(strict=True)
        if not self.root.is_dir():
            raise ValueError('Movie folder is not a directory')
        self.config_path = config
        self.lock = threading.Lock()
        if config.exists():
            self.config = json.loads(config.read_text())
        else:
            self.config = {'secret': secrets.token_hex(32), 'access': secrets.token_hex(32)}
            self.new_pairing()
        # A different shared root must never silently substitute an approved video.
        previous_root = self.config.get('movieRoot')
        if previous_root is not None and previous_root != str(self.root):
            self.config['secret'] = secrets.token_hex(32)
        self.config['movieRoot'] = str(self.root)
        save_private(self.config_path, self.config)
        self.failures = 0
        self.retry_after = 0.0
        self.catalog_index = None
        self.listing_cache = {}

    def new_pairing(self):
        self.config['pairCode'] = ''.join(secrets.choice('0123456789') for _ in range(10))
        self.config['pairExpires'] = int(time.time()) + 86400
        save_private(self.config_path, self.config)

    def pair(self, code):
        with self.lock:
            if time.monotonic() < self.retry_after:
                raise PermissionError('尝试次数过多，请 5 分钟后重试')
            expected = self.config.get('pairCode', '')
            if not expected or time.time() > self.config.get('pairExpires', 0) or not hmac.compare_digest(str(code), expected):
                self.failures += 1
                if self.failures >= 5:
                    self.failures = 0
                    self.retry_after = time.monotonic() + 300
                raise PermissionError('Mac 配对码不正确、已使用或已过期')
            self.config.pop('pairCode', None)
            self.config.pop('pairExpires', None)
            save_private(self.config_path, self.config)
            self.failures = 0
            return {'token': self.config['access'], 'label': self.root.name, 'rootPath': str(self.root)}

    def authorized(self, value):
        return hmac.compare_digest(value or '', 'Bearer ' + self.config['access'])

    @staticmethod
    def parts(relative):
        if not isinstance(relative, str) or len(relative) > 4096 or '\x00' in relative or '\\' in relative or relative.startswith('/'):
            raise ValueError('无效的片库路径')
        parts = relative.split('/') if relative else []
        if any(p in ('', '.', '..') or p.startswith('.') for p in parts):
            raise ValueError('无效的片库路径')
        return parts

    def open_path(self, relative, directory=False, extensions=None):
        parts = self.parts(relative)
        if not parts and not directory:
            raise ValueError('请选择视频文件')
        if os.name=='nt':
            if not directory and Path(parts[-1]).suffix.lower() not in (VIDEO if extensions is None else extensions):
                raise ValueError('不是支持的视频文件')
            return media_fs.open_windows(self.root,parts,directory)
        fd = os.open(self.root, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW)
        try:
            for i, part in enumerate(parts):
                flags = os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK
                if i < len(parts)-1 or directory:
                    flags |= os.O_DIRECTORY
                child = os.open(part, flags, dir_fd=fd)
                media_fs.close(fd); fd = child
            info = os.fstat(fd)
            if directory and not stat.S_ISDIR(info.st_mode):
                raise ValueError('不是文件夹')
            if not directory and (not stat.S_ISREG(info.st_mode) or Path(parts[-1]).suffix.lower() not in (VIDEO if extensions is None else extensions)):
                raise ValueError('不是支持的视频文件')
            return fd
        except Exception:
            media_fs.close(fd)
            raise

    def listing(self, relative, offset=None):
        from catalog import page_entries
        if offset:
            with self.lock:cached=self.listing_cache.get(relative)
            if cached and time.monotonic()-cached[0]<60:
                full=cached[1];entries,next_offset=page_entries(full['entries'],offset)
                return {**full,'entries':entries,'nextOffset':next_offset}
        fd = self.open_path(relative, directory=True)
        try:
            entries = []
            with media_fs.scandir(fd) as scan:
                for entry in scan:
                    if entry.name.startswith('.') or entry.is_symlink() or (hasattr(entry,'is_junction') and entry.is_junction()):
                        continue
                    info = entry.stat(follow_symlinks=False)
                    directory = stat.S_ISDIR(info.st_mode)
                    if directory or (stat.S_ISREG(info.st_mode) and Path(entry.name).suffix.lower() in VIDEO):
                        entries.append({'name': entry.name, 'path': '/'.join(filter(None, [relative, entry.name])),
                                        'directory': directory, 'size': 0 if directory else info.st_size})
                        if len(entries)>10000:break
            def natural(e):
                return (not e['directory'], [(1, int(p)) if p.isdigit() else (0, p.casefold()) for p in re.split(r'(\d+)', e['name'])])
            entries.sort(key=natural)
            result={'label': self.root.name, 'rootPath': str(self.root), 'path': relative, 'parent': str(PurePosixPath(relative).parent) if '/' in relative else '',
                    'entries':entries[:10000], 'truncated':len(entries)>10000,'total':min(len(entries),10000),'nextOffset':None}
            if offset is not None:
                with self.lock:
                    if len(self.listing_cache)>=4:self.listing_cache.pop(next(iter(self.listing_cache)))
                    self.listing_cache[relative]=(time.monotonic(),result)
                page,next_offset=page_entries(result['entries'],offset)
                return {**result,'entries':page,'nextOffset':next_offset}
            return result
        finally:
            media_fs.close(fd)

    def catalog(self, refresh=False, offset=None):
        with self.lock:
            if self.catalog_index is None:
                from catalog import Catalog
                self.catalog_index = Catalog(self)
        return self.catalog_index.snapshot(refresh, offset)

    def signature(self, relative):
        return hmac.new(bytes.fromhex(self.config['secret']), relative.encode('utf-8'), hashlib.sha256).hexdigest()

    def resolve(self, paths, allow_missing=False):
        if not isinstance(paths, list) or not paths or len(paths) > 300:
            raise ValueError('每次选择 1–300 个视频')
        result = []
        for relative in dict.fromkeys(paths):
            try:
                fd = self.open_path(relative)
            except (OSError, ValueError):
                if allow_missing:
                    continue
                raise
            try:
                info = os.fstat(fd)
            finally:
                media_fs.close(fd)
            cached = self.catalog_index.cache.get(relative,{}) if self.catalog_index else {}
            duration = cached.get('durationMs') if cached.get('stamp') == [info.st_mtime_ns,info.st_size] else None
            result.append({'durationMs':duration,'size':info.st_size,'path': relative, 'title': PurePosixPath(relative).stem,
                           'streamPath': '/stream/' + self.signature(relative) + '/' + quote(relative, safe='/')})
        return {'items': result}


def byte_range(value, size):
    if not value:
        return 0, size - 1, False
    match = re.fullmatch(r'bytes=(\d*)-(\d*)', value)
    if not match or size == 0 or not any(match.groups()):
        raise ValueError('Invalid byte range')
    first, last = match.groups()
    if not first:
        count = int(last)
        if count <= 0:
            raise ValueError('Invalid suffix range')
        return max(0, size-count), size-1, True
    start = int(first); end = min(int(last), size-1) if last else size-1
    if start >= size or end < start:
        raise ValueError('Unsatisfiable byte range')
    return start, end, True


class MediaServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True
    def __init__(self, address, library):
        self.library = library
        self.slots = threading.BoundedSemaphore(12)
        super().__init__(address, Handler)

    def process_request(self, request, client_address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except Exception:
            self.slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self.slots.release()


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    server_version = 'FamilyLibrary/0.5'
    request_deadline_seconds = 10

    def setup(self):
        super().setup()
        self.connection.settimeout(15)

    def _expire_read(self):
        try:self.connection.shutdown(socket.SHUT_RD)
        except OSError:pass

    def handle_one_request(self):
        self._read_deadline = threading.Timer(self.request_deadline_seconds,self._expire_read)
        self._read_deadline.daemon=True;self._read_deadline.start()
        try:super().handle_one_request()
        finally:self._read_deadline.cancel()

    def log_message(self, *_):
        pass  # No paths, access tokens, or pairing codes in request logs.

    def reply(self, status, data):
        body = json.dumps(data, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Connection', 'close')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.end_headers()
        self.close_connection = True
        if self.command != 'HEAD':
            self.wfile.write(body)

    def valid_request(self):
        expected = f'{self.connection.getsockname()[0]}:{self.server.server_port}'
        # Bonjour name is only an entry to the parent login, never an API alias.
        name = getattr(self.server, 'parent_hostname', '')
        parent_entry = (bool(name) and self.command in ('GET', 'HEAD') and self.path in ('/tv','/setup','/cinema-home-ca.cer')
                        and self.headers.get('Host', '').lower() == f'{name}:{self.server.server_port}')
        if (not local_peer(self.client_address[0]) or not local_peer(self.connection.getsockname()[0])
                or (self.headers.get('Host') != expected and not parent_entry) or self.headers.get('Origin')
                or any(len(self.headers.get_all(k, [])) > 1 for k in ('Host', 'Origin', 'Content-Length', 'Content-Type', 'Authorization', 'Transfer-Encoding'))):
            self.reply(403, {'error': '不允许该请求来源'})
            return False
        return True

    def do_POST(self):
        if not self.valid_request():
            return
        try:
            if self.headers.get('Transfer-Encoding') or self.headers.get_content_type() != 'application/json':
                raise ValueError('需要 JSON 请求')
            size = int(self.headers.get('Content-Length', '0'))
            if not 2 <= size <= MAX_BODY:
                raise ValueError('请求太大或为空')
            payload=self.rfile.read(size)
            self._read_deadline.cancel()
            body = json.loads(payload)
            if not isinstance(body, dict):
                raise ValueError('需要 JSON 对象')
            lib = self.server.library
            if self.path == '/v1/pair':
                self.reply(200, lib.pair(body.get('code', '')))
                return
            if not lib.authorized(self.headers.get('Authorization')):
                self.reply(401, {'error': 'Mac 片库未授权，请重新连接'})
                return
            if self.path == '/v1/list':
                self.reply(200, lib.listing(body.get('path', ''), max(0,min(10000,int(body.get('offset',0))))))
            elif self.path == '/v1/catalog':
                self.reply(200, lib.catalog(bool(body.get('refresh')), max(0,min(10000,int(body.get('offset',0))))))
            elif self.path == '/v1/resolve':
                self.reply(200, lib.resolve(body.get('paths'), allow_missing=body.get('allowMissing') is True))
            elif self.path == '/v1/chapters':
                from media_tools import chapter_marks
                self.reply(200,chapter_marks(lib,body.get('path','')))
            elif self.path == '/v1/thumbnail':
                from media_tools import thumbnail
                import base64
                self.reply(200, {'image': base64.b64encode(thumbnail(lib,body.get('path',''),body.get('offsetMs'))).decode()})
            elif self.path == '/v1/preview':
                from media_tools import preview_clip
                import base64
                self.reply(200, {'clip': base64.b64encode(preview_clip(lib, body.get('path',''))).decode()})
            elif self.path == '/v1/metadata':
                from metadata import enrich, expanded
                if body.get('expanded') is True and body.get('online') is True:
                    result = expanded(lib, body.get('path',''), body.get('query',''), body.get('refresh') is True)
                else:
                    result = enrich(lib, body.get('path',''), bool(body.get('refresh')), online=body.get('online') is True)
                self.reply(200, result)
            else:
                self.reply(404, {'error': '未找到'})
        except PermissionError:
            self.reply(403, {'error': '配对失败、访问受限或配对码已使用'})
        except (ValueError, TypeError, KeyError, OSError):
            self.reply(400, {'error': '目录或文件不可用，请检查文件及 Mac 读取权限'})

    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        if not self.valid_request():
            return
        self._read_deadline.cancel()
        if self.path == '/health':
            discovery = getattr(self.server, 'discovery', None)
            self.reply(200, {'ok': True, 'service': 'family-library', 'version': '0.6.0', 'programmeMetadata': 2,
                            'discoveryReady': bool(discovery and discovery.socket)})
            return
        if self.path in ('/setup','/cinema-home-ca.cer'):
            secure = getattr(self.server, 'secure_gateway', None)
            if secure is None:
                self.reply(503, {'error':'HTTPS 服务尚未就绪，请检查 Mac 片库服务'});return
            gateway = secure.gateway
            if self.path == '/cinema-home-ca.cer':
                content = (gateway.directory/'cinema-home-ca.cer').read_bytes()
                self.send_response(200);self.send_header('Content-Type','application/x-x509-ca-cert');self.send_header('Content-Disposition','attachment; filename="kuku-cinema-home-ca.cer"')
            else:
                content = setup_page(gateway).encode('utf-8')
                self.send_response(200);self.send_header('Content-Type','text/html; charset=utf-8')
            self.send_header('Content-Length',str(len(content)));self.send_header('Cache-Control','no-store');self.send_header('X-Content-Type-Options','nosniff');self.send_header('Connection','close');self.end_headers();self.wfile.write(content);self.close_connection=True;return
        if self.path in ('/tv', '/tv-location'):
            discovery = getattr(self.server, 'discovery', None)
            location = discovery.tv_location() if discovery else None
            if location is None:
                self.reply(503, {'error': '尚未发现已配对的电视，请打开酷酷影院并保持同一局域网，稍后重试'})
            elif self.path == '/tv-location':
                self.reply(200, {'address': location})
            else:
                self.send_response(302);self.send_header('Location', location)
                self.send_header('Cache-Control', 'no-store');self.send_header('Content-Length', '0')
                self.send_header('Connection', 'close');self.end_headers();self.close_connection = True
            return
        path = urlsplit(self.path).path
        if not path.startswith('/stream/'):
            self.reply(404, {'error': '未找到'})
            return
        try:
            signature, relative = path[len('/stream/'):].split('/', 1)
            relative = unquote(relative, errors='strict')
            lib = self.server.library
            if not hmac.compare_digest(signature, lib.signature(relative)):
                self.reply(403, {'error': '视频地址未授权'})
                return
            fd = lib.open_path(relative)
        except (ValueError, OSError):
            self.reply(404, {'error': '视频已移动、删除或无法读取'})
            return
        with media_fs.file_object(fd) as media:
            info = os.fstat(media.fileno())
            size = info.st_size
            etag = f'"{size:x}-{info.st_mtime_ns:x}"'
            requested = self.headers.get('Range') if self.command == 'GET' else None
            if self.headers.get('If-Range', etag) != etag:
                requested = None
            try:
                start, end, partial = byte_range(requested, size)
            except ValueError:
                self.send_response(416)
                self.send_header('Content-Range', f'bytes */{size}')
                self.send_header('Content-Length', '0')
                self.end_headers()
                return
            self.send_response(206 if partial else 200)
            self.send_header('Content-Type', mimetypes.guess_type(relative)[0] or 'application/octet-stream')
            self.send_header('Content-Length', str(max(0, end-start+1)))
            self.send_header('Accept-Ranges', 'bytes')
            self.send_header('ETag', etag)
            self.send_header('Cache-Control', 'private, no-store')
            self.send_header('X-Content-Type-Options', 'nosniff')
            if partial:
                self.send_header('Content-Range', f'bytes {start}-{end}/{size}')
            self.end_headers()
            if self.command == 'HEAD':
                return
            media.seek(start); remaining = end-start+1
            try:
                while remaining > 0:
                    chunk = media.read(min(262144, remaining))
                    if not chunk:
                        self.close_connection = True
                        break
                    self.wfile.write(chunk); remaining -= len(chunk)
            except (BrokenPipeError, ConnectionResetError, TimeoutError):
                self.close_connection = True


def setup_page(gateway):
    import html
    origin=html.escape(gateway.origin);fingerprint=html.escape(gateway.fingerprint)
    return f'''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>酷酷影院 · Face ID 首次配置</title><style>body{{font:17px/1.7 system-ui;background:#eef3e8;color:#23453d;margin:0;padding:24px}}main{{max-width:720px;margin:auto;background:white;padding:24px;border-radius:24px}}a{{display:block;color:#176c59;margin:14px 0}}code{{overflow-wrap:anywhere;font-size:13px}}h1{{font-size:26px}}</style><main><h1>Face ID · 首次配置</h1><p>这是本家庭电脑 提供的 HTTPS 入口。通行密钥由 iPhone 验证，影院不会读取或保存你的脸部数据。</p><ol><li>在同一 Wi-Fi 的 iPhone Safari 打开本页面，下载家庭证书。</li><li>打开 iPhone「设置 → 通用 → VPN 与设备管理」，安装刚下载的酷酷影院家庭证书。名称以 Kuku Cinema Home CA 开头。</li><li>再到「设置 → 通用 → 关于本机 → 证书信任设置」，开启这张家庭证书的完全信任。这一步需要你亲自确认。</li><li>打开下面的 HTTPS 家长入口，先输入原家长密码。进入「影院设置 → Face ID / 通行密钥」添加本机，按 iPhone 提示完成验证。</li><li>以后收藏 HTTPS 地址，点击「Face ID / 通行密钥登录」。如果系统使用设备密码作为验证方式，也遵从 iPhone 的提示。</li></ol><a href="/cinema-home-ca.cer">① 下载本家庭证书</a><a href="{origin}/">② 打开 HTTPS 家长入口</a><p>SHA-256 指纹（可与安装说明核对）：<br><code>{fingerprint}</code></p><p>手机到电脑 使用 HTTPS；电脑到电视仍在家庭局域网通过 HTTP 通信。电脑需要保持开机。仅信任这张自己家庭的证书，私钥留在电脑 的受限目录，不要外传。不要在出现证书错误时跳过警告；确认已完成信任并且 电脑主机名未改变。</p><p>撤销：在影院设置删除通行密钥；不用此入口时，也可在 iPhone 删除本家庭证书。原密码入口保留。</p></main></html>'''


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--root', type=Path, required=True)
    parser.add_argument('--config', type=Path, required=True)
    parser.add_argument('--host', default='auto')
    parser.add_argument('--port', type=int, default=8766)
    args = parser.parse_args()
    lib = Library(args.root, args.config)
    # Keep listening through DHCP changes and startup before Wi-Fi connects.
    # Request validation still restricts both socket endpoints to local addresses.
    host = '0.0.0.0' if args.host == 'auto' else args.host
    server = MediaServer((host, args.port), lib)
    server.parent_hostname = parent_hostname()
    from discovery import Discovery
    discovery = Discovery(lib.config['access'], args.port)
    server.discovery = discovery
    announcer = None
    if os.name=='nt':
        from windows_mdns import Announcer
        announcer=Announcer(server.parent_hostname,args.port);announcer.start()
    discovery.start()
    secure = None
    try:
        from secure_gateway import start_gateway
        secure = start_gateway(lib, discovery, server.parent_hostname)
    except Exception as e:
        print('HTTPS parent service unavailable: ' + type(e).__name__, flush=True)
    server.secure_gateway = secure
    print(f'Mac library ready on {host}:{args.port}', flush=True)
    try:
        server.serve_forever()
    finally:
        discovery.close();server.server_close()
        if announcer is not None:announcer.close()
        if secure is not None:secure.shutdown();secure.server_close()


if __name__ == '__main__':
    main()
