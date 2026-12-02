#!/usr/bin/env python3
"""Install/control the per-user Mac movie source. Never changes movie files."""
import argparse
import json
import os
from pathlib import Path
import plistlib
import shutil
import subprocess
import sys
import webbrowser
from urllib.request import build_opener, ProxyHandler
from server import Library, lan_address, parent_hostname

PROJECT = Path(__file__).resolve().parents[1]
LABEL = 'cn.family.cinema.library'
PLIST = Path.home() / 'Library/LaunchAgents' / (LABEL + '.plist')
CONFIG = PROJECT / '.keys/mac-library.json'
DEFAULT_ROOT = Path.home() / 'Documents/TV-movie'
DOMAIN = 'gui/' + str(os.getuid())


def configured_root():
    if CONFIG.exists():
        saved = json.loads(CONFIG.read_text()).get('movieRoot')
        if saved:
            return Path(saved)
    if PLIST.exists():
        argv = plistlib.loads(PLIST.read_bytes()).get('ProgramArguments', [])
        if '--root' in argv:
            return Path(argv[argv.index('--root') + 1])
    return DEFAULT_ROOT


def choose_root():
    result = subprocess.run(['osascript', '-e',
        'POSIX path of (choose folder with prompt "选择酷酷影院允许读取的电影文件夹（只读共享）")'],
        text=True, capture_output=True)
    if result.returncode:
        raise SystemExit('已取消选择，原片源保持不变。')
    return Path(result.stdout.strip())


def validate_root(root):
    resolved = root.expanduser().resolve(strict=True)
    if not resolved.is_dir():
        raise ValueError('请选择已存在的电影文件夹')
    if resolved in (Path('/'), Path.home(), Path.home()/'Documents', Path.home()/'Desktop', Path('/Users')):
        raise ValueError('请选择专用电影文件夹，不要共享整个用户目录、文稿或桌面')
    return resolved


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('action', choices=['install', 'configure', 'stop', 'start', 'status', 'pair-code', 'open-parent'])
    parser.add_argument('--root', type=Path, help='电影文件夹；支持外置硬盘和自定义位置')
    parser.add_argument('--choose-folder', action='store_true', help='用 Mac 文件夹选择窗口配置')
    args = parser.parse_args()
    root = choose_root() if args.choose_folder else args.root or configured_root()
    if args.action in ('install', 'configure', 'pair-code'):
        root = validate_root(root)
    if args.action == 'open-parent':
        try:
            with build_opener(ProxyHandler({})).open('http://127.0.0.1:8766/tv-location', timeout=3) as response:
                address = json.load(response)['address']
            print('已验证电视地址:', address)
            webbrowser.open(address)
        except (OSError, ValueError, KeyError):
            raise SystemExit('尚未发现电视。请让电视打开酷酷影院、连接同一局域网，等待约 30 秒后重试。')
    elif args.action in ('install', 'configure'):
        # Validate before stopping the old service. Persist only while it is stopped.
        PLIST.parent.mkdir(parents=True, exist_ok=True)
        (PROJECT/'build').mkdir(exist_ok=True)
        settings = {'Label': LABEL, 'ProgramArguments': [shutil.which('python3') or sys.executable,
                    str(PROJECT/'mac_library/server.py'), '--root', str(root), '--config', str(CONFIG)],
                    'WorkingDirectory': str(PROJECT), 'RunAtLoad': True, 'KeepAlive': True,
                    'ThrottleInterval': 15, 'ProcessType': 'Background', 'Umask': 0o077,
                    'StandardOutPath': str(PROJECT/'build/mac-library.log'),
                    'StandardErrorPath': str(PROJECT/'build/mac-library-error.log')}
        previous_plist = PLIST.read_bytes() if PLIST.exists() else None
        previous_config = CONFIG.read_bytes() if CONFIG.exists() else None
        if PLIST.exists():
            old=plistlib.loads(PLIST.read_bytes())
            if old.get('ProgramArguments', [None, None])[1] != str(PROJECT/'mac_library/server.py'):
                raise SystemExit('An unrelated service already uses this label; leaving it unchanged')
            subprocess.run(['launchctl', 'bootout', DOMAIN+'/'+LABEL], capture_output=True)
        try:
            Library(root, CONFIG)
            PLIST.write_bytes(plistlib.dumps(settings)); PLIST.chmod(0o600)
            subprocess.run(['launchctl', 'bootstrap', DOMAIN, str(PLIST)], check=True)
        except Exception:
            # Keep the last working share and video signatures if registration fails.
            if previous_config is not None:
                CONFIG.write_bytes(previous_config); CONFIG.chmod(0o600)
            if previous_plist is not None:
                PLIST.write_bytes(previous_plist); PLIST.chmod(0o600)
                subprocess.run(['launchctl', 'bootstrap', DOMAIN, str(PLIST)], capture_output=True)
            elif PLIST.exists():
                PLIST.unlink()
            raise
        print('酷酷影院片库已配置；登录 Mac 后自动运行。')
        print('电影文件夹:', root)
        print('电脑地址: http://' + lan_address() + ':8766')
    elif args.action == 'stop':
        subprocess.run(['launchctl','bootout',DOMAIN+'/'+LABEL], check=True)
        print('Library service stopped for this login session.')
    elif args.action == 'start':
        subprocess.run(['launchctl','bootstrap',DOMAIN,str(PLIST)], check=True)
    elif args.action == 'pair-code':
        # The service keeps credentials in memory; stop before changing the pairing code.
        status=subprocess.run(['launchctl','print',DOMAIN+'/'+LABEL],capture_output=True)
        running=status.returncode==0
        if running: subprocess.run(['launchctl','bootout',DOMAIN+'/'+LABEL],check=True)
        lib=Library(root,CONFIG);lib.new_pairing()
        if running: subprocess.run(['launchctl','bootstrap',DOMAIN,str(PLIST)],check=True)
        print('Pairing code (one use, 24 hours):',lib.config['pairCode'])
    elif args.action == 'status':
        result=subprocess.run(['launchctl','print',DOMAIN+'/'+LABEL],capture_output=True,text=True)
        print('Service registered:',result.returncode==0)
        for line in result.stdout.splitlines():
            if any(key in line for key in ['state =','pid =','last exit code =']):print(line.strip())
        print('Movie folder:',root)
        try:
            address = 'http://' + lan_address() + ':8766'
            print('Address:', address)
            # A registered process can still be bound to an obsolete DHCP address.
            with build_opener(ProxyHandler({})).open(address + '/health', timeout=3) as response:
                health = json.load(response)
            if health.get('ok') is not True or health.get('service') != 'family-library':
                raise ValueError('Unexpected service')
            print('LAN health: reachable')
            print('Automatic discovery:', 'ready' if health.get('discoveryReady') else 'unavailable')
            name = parent_hostname()
            if name:
                print('Stable parent entry: http://' + name + ':8766/tv')
                print('HTTPS setup: http://' + name + ':8766/setup')
                print('HTTPS parent entry (trust home CA first): https://' + name + ':9443/')
        except (OSError, ValueError) as error:
            print('LAN health: unavailable (' + type(error).__name__ + ')')
            print('请检查 Mac 网络与片库服务；运行中并不代表电视可以连接。')
        if CONFIG.exists():
            data=json.loads(CONFIG.read_text())
            print('Pairing:', 'available' if data.get('pairCode') else 'completed')


if __name__=='__main__': main()
