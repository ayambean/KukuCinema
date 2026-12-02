#!/usr/bin/env python3
"""Per-user deployment helper. No shell interpolation and no bundled household state."""
import argparse, ipaddress, json, os, plistlib, shutil, socket, subprocess, sys, time
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'mac_library'))
from server import Library, save_private, lan_address, parent_hostname, MediaServer
from urllib.request import build_opener, ProxyHandler

from tv_profiles import BRANDS, SYSTEMS, profile
WINDOWS=os.name=='nt'
LABEL='cn.kuku.cinema.share.library'
DATA=(Path(os.environ.get('LOCALAPPDATA',str(Path.home()/'AppData/Local')))/'KukuCinema') if WINDOWS else Path.home()/'Library/Application Support/KukuCinema'
CONFIG=DATA/'mac-library.json'
SETTINGS=DATA/'deployment.json'
PLIST=Path.home()/'Library/LaunchAgents'/f'{LABEL}.plist'
DOMAIN='' if WINDOWS else f'gui/{os.getuid()}'

def validate_root(value):
    root=value.expanduser().resolve(strict=True)
    if not root.is_dir():raise ValueError('请选择已存在的电影文件夹')
    if root==Path(root.anchor) or root in [Path('/Users'),Path.home(),Path.home()/'Documents',Path.home()/'Desktop']:
        raise ValueError('请选择专用电影文件夹，不要共享整个用户目录、文稿或桌面')
    if WINDOWS and str(root).startswith('\\\\'):raise ValueError('请选本机磁盘文件夹，暂不支持 UNC 网络共享')
    return root

def ipv4(value,optional=False):
    value=value.strip()
    if optional and not value:return ''
    ip=ipaddress.IPv4Address(value)
    if not any(ip in ipaddress.ip_network(n) for n in ['10.0.0.0/8','172.16.0.0/12','192.168.0.0/16']):
        raise ValueError('请输入家庭局域网 IPv4 地址，例如 192.168.1.20')
    return str(ip)

def local_ip(value):
    value=ipv4(value)
    with socket.socket() as s:
        try:s.bind((value,0))
        except OSError:raise ValueError('这个电脑 IP 未分配给当前电脑，请使用自动检测或检查网络设置')
    return value

def read_settings():
    return json.loads(SETTINGS.read_text()) if SETTINGS.exists() else {}

def command(*args,check=True):
    return subprocess.run(list(args),capture_output=True,text=True,check=check,timeout=15)

def own_plist():
    if not PLIST.exists():return False
    data=plistlib.loads(PLIST.read_bytes());argv=data.get('ProgramArguments',[])
    # Never unload an unrelated service, even if a file uses our label.
    if data.get('Label')!=LABEL or len(argv)<2 or argv[1]!='serve' or Path(argv[0]).name!='kuku-service':
        raise ValueError('服务标识已被其他程序使用，已停止操作')
    return True

def current_executable():
    if not getattr(sys,'frozen',False):raise ValueError('请从打包后的酷酷影院部署助手运行安装向导')
    return str(Path(sys.executable).resolve())

def ports_available():
    for port in [8766,9443]:
        with socket.socket() as s:
            try:s.bind(('0.0.0.0',port))
            except OSError:raise ValueError(f'端口 {port} 已被占用；请先停止原片库服务。本向导不会替换其他服务。')
    with socket.socket(socket.AF_INET,socket.SOCK_DGRAM) as s:
        try:s.bind(('0.0.0.0',8767))
        except OSError:raise ValueError('自动发现端口 8767 已被占用，请先停止原片库服务')

def health():
    with build_opener(ProxyHandler({})).open('http://127.0.0.1:8766/health',timeout=2) as r:
        result=json.load(r)
    return result.get('service')=='family-library' and result.get('ok') is True

def configure(root,tv,computer,brand,ffmpeg='',system=''):
    root=validate_root(Path(root));tv=ipv4(tv,True)
    computer=computer.strip() or 'auto'
    if computer!='auto':computer=local_ip(computer)
    selected=profile(brand,system)
    if not selected['supported']:raise ValueError(selected['message'])
    brand=selected['brand'];system=selected['system']
    if ffmpeg:
        p=Path(ffmpeg).expanduser()
        if not p.is_absolute():raise ValueError('请选择 FFmpeg 程序的完整路径')
        if not p.is_file() or not os.access(p,os.X_OK):raise ValueError('请选择可执行的 FFmpeg 程序')
        ffmpeg=str(p)
    if WINDOWS:
        from windows_service import configure as win_configure
        return win_configure(root,tv,computer,brand,ffmpeg,system)
    exe=current_executable()
    if '/Volumes/' in exe or '/AppTranslocation/' in exe:raise ValueError('请先将部署助手拖入“应用程序”，再打开并配置')
    existed=own_plist();previous_plist=PLIST.read_bytes() if existed else None
    previous={p:p.read_bytes() if p.exists() else None for p in [CONFIG,SETTINGS]}
    was_running=existed and command('launchctl','print',DOMAIN+'/'+LABEL,check=False).returncode==0
    if was_running:command('launchctl','bootout',DOMAIN+'/'+LABEL)
    registered=False
    try:
        ports_available()
        DATA.mkdir(parents=True,exist_ok=True,mode=0o700);DATA.chmod(0o700)
        if previous[CONFIG] is not None:
            backup=DATA/'backups';backup.mkdir(exist_ok=True,mode=0o700)
            name=backup/(time.strftime('%Y%m%d-%H%M%S')+'-'+str(time.time_ns())+'.json')
            save_private(name,{'config':json.loads(previous[CONFIG]),'settings':json.loads(previous[SETTINGS]) if previous[SETTINGS] else {}})
        lib=Library(root,CONFIG)
        # Existing paired households retain credentials; a new code is only made on explicit action.
        save_private(SETTINGS,{'tv':tv,'computer':computer,'brand':brand,'system':system,'root':str(root),'ffmpeg':ffmpeg,'autoStart':True,'format':1})
        PLIST.parent.mkdir(parents=True,exist_ok=True)
        plist={'Label':LABEL,'ProgramArguments':[exe,'serve'],'RunAtLoad':True,'KeepAlive':True,'ThrottleInterval':15,'ProcessType':'Background','Umask':0o077,
               'StandardOutPath':str(DATA/'service.log'),'StandardErrorPath':str(DATA/'service-error.log')}
        PLIST.write_bytes(plistlib.dumps(plist));PLIST.chmod(0o600)
        command('launchctl','bootstrap',DOMAIN,str(PLIST));registered=True
        for _ in range(15):
            try:
                if health():return status(include_pair=True)
            except (OSError,ValueError):pass
            time.sleep(.4)
        raise ValueError('服务未能启动，已恢复之前配置。请检查文件夹权限和日志。')
    except Exception:
        if registered:command('launchctl','bootout',DOMAIN+'/'+LABEL,check=False)
        for p,content in previous.items():
            if content is None:p.unlink(missing_ok=True)
            else:p.write_bytes(content);p.chmod(0o600)
        if previous_plist is None:PLIST.unlink(missing_ok=True)
        else:PLIST.write_bytes(previous_plist);PLIST.chmod(0o600)
        if was_running:command('launchctl','bootstrap',DOMAIN,str(PLIST),check=False)
        raise

def status(include_pair=False):
    if WINDOWS:
        from windows_service import status as win_status
        return win_status(include_pair)
    settings=read_settings();result={'configured':bool(settings),'settings':settings,'dataFolder':str(DATA),'running':False,'address':'','tvAddress':'','httpsSetup':''}
    try:result['running']=own_plist() and command('launchctl','print',DOMAIN+'/'+LABEL,check=False).returncode==0 and health()
    except (OSError,ValueError):pass
    address=settings.get('computer','auto')
    try:address=local_ip(address) if address!='auto' else lan_address()
    except (OSError,ValueError,RuntimeError):
        try:address=lan_address()
        except (OSError,RuntimeError):address=''
    if address:result['address']=f'http://{address}:8766'
    if result['running']:
        try:
            with build_opener(ProxyHandler({})).open('http://127.0.0.1:8766/tv-location',timeout=2) as r:result['tvAddress']=json.load(r)['address']
        except (OSError,ValueError,KeyError):pass
    if not result['tvAddress'] and settings.get('tv'):result['tvAddress']='http://'+ipv4(settings['tv'])+':8765/'
    name=parent_hostname()
    if name:result['httpsSetup']=f'http://{name}:8766/setup'
    if include_pair and CONFIG.exists():
        config=json.loads(CONFIG.read_text())
        if config.get('pairExpires',0)>time.time():result['pairCode']=config.get('pairCode','')
    return result

def serve():
    if WINDOWS:
        DATA.mkdir(parents=True,exist_ok=True)
        for name in ['service.log','service-error.log']:
            path=DATA/name
            if path.exists() and path.stat().st_size>2*1024*1024:path.write_text('')
        sys.stdout=open(DATA/'service.log','a',encoding='utf-8',buffering=1)
        sys.stderr=open(DATA/'service-error.log','a',encoding='utf-8',buffering=1)
    # Minimal log rotation on service start, no media paths / tokens in HTTP logs.
    for path in [DATA/'service.log',DATA/'service-error.log']:
        if path.exists() and path.stat().st_size>2*1024*1024:path.write_text('')
    settings=read_settings();root=validate_root(Path(settings['root']))
    if settings.get('ffmpeg'):os.environ['KUKU_FFMPEG']=settings['ffmpeg']
    sys.argv=[sys.argv[0],'--root',str(root),'--config',str(CONFIG)]
    from server import main
    main()

def lifecycle(action):
    if WINDOWS:
        from windows_service import lifecycle as win_lifecycle
        return win_lifecycle(action)
    if not own_plist():raise ValueError('请先完成安装配置')
    if action in ['stop','uninstall']:
        command('launchctl','bootout',DOMAIN+'/'+LABEL,check=False)
        if action=='uninstall':PLIST.unlink()
    elif action=='start':
        if command('launchctl','print',DOMAIN+'/'+LABEL,check=False).returncode:
            command('launchctl','bootstrap',DOMAIN,str(PLIST))
        command('launchctl','kickstart',DOMAIN+'/'+LABEL)
    elif action=='pair-code':
        active=command('launchctl','print',DOMAIN+'/'+LABEL,check=False).returncode==0
        if active:command('launchctl','bootout',DOMAIN+'/'+LABEL)
        try:Library(validate_root(Path(read_settings()['root'])),CONFIG).new_pairing()
        finally:
            if active:command('launchctl','bootstrap',DOMAIN,str(PLIST))
    return status(include_pair=True)

def self_test():
    import tempfile, threading, http.client, ssl
    from types import SimpleNamespace
    from secure_gateway import Gateway, SecureServer
    with tempfile.TemporaryDirectory(prefix='kuku-self-test-') as directory:
        base=Path(directory);movies=base/'movies';movies.mkdir();(movies/'sample.mp4').write_bytes(b'local-test-only')
        lib=Library(movies,base/'private/library.json');server=MediaServer(('127.0.0.1',0),lib)
        thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
        def request(path,body=None,token=''):
            c=http.client.HTTPConnection('127.0.0.1',server.server_port,timeout=3)
            headers={}
            if body is not None:headers['Content-Type']='application/json'
            if token:headers['Authorization']='Bearer '+token
            try:
                c.request('POST' if body is not None else 'GET',path,json.dumps(body) if body is not None else None,headers)
                r=c.getresponse();return r.status,r.read()
            finally:c.close()
        try:
            assert request('/health')[0]==200
            code,payload=request('/v1/pair',{'code':lib.config['pairCode']});assert code==200;token=json.loads(payload)['token']
            assert request('/v1/list',{'path':''},token)[0]==200
            assert request('/v1/list',{'path':'../'},token)[0]==400
            assert request('/v1/list',{'path':''})[0]==401
            code,payload=request('/v1/resolve',{'paths':['sample.mp4']},token);assert code==200
            assert request(json.loads(payload)['items'][0]['streamPath'])[1]==b'local-test-only'
            gateway=Gateway(lib,SimpleNamespace(tv_location=lambda:None),'kuku-test.local')
            secure=SecureServer(gateway,('127.0.0.1',0));tls_thread=threading.Thread(target=secure.serve_forever,daemon=True);tls_thread.start()
            try:
                context=ssl.create_default_context(cafile=str(gateway.directory/'ca.pem'))
                with socket.create_connection(secure.server_address,timeout=3) as sock:
                    with context.wrap_socket(sock,server_hostname='kuku-test.local') as conn:
                        conn.sendall(b'GET /passkeys/status HTTP/1.1\r\nHost: kuku-test.local:9443\r\nConnection: close\r\n\r\n')
                        assert b'200 OK' in conn.recv(4096)
            finally:secure.shutdown();secure.server_close();tls_thread.join()
        finally:server.shutdown();server.server_close();thread.join()
    return {'message':'组件检查通过：HTTP、配对、权限、路径隔离、视频传输和 HTTPS。测试未修改家庭配置。'}

def main():
    if getattr(sys,'frozen',False) or WINDOWS:
        import certifi
        os.environ.setdefault('SSL_CERT_FILE',certifi.where())
    p=argparse.ArgumentParser();p.add_argument('action',choices=['configure','status','serve','start','stop','uninstall','pair-code','check-tv','self-test','profiles','detect-ffmpeg'])
    for name in ['root','tv','computer','brand','ffmpeg','system']:p.add_argument('--'+name,default='')
    a=p.parse_args()
    try:
        if a.action=='serve':serve();return
        if a.action=='profiles':result={'brands':BRANDS[:-1],'systems':SYSTEMS,'profile':profile(a.brand,a.system) if a.brand else {}}
        elif a.action=='detect-ffmpeg':
            from ffmpeg_setup import detect
            result=detect(a.ffmpeg,read_settings().get('ffmpeg',''))
        elif a.action=='self-test':result=self_test()
        elif a.action=='configure':result=configure(a.root,a.tv,a.computer,a.brand,a.ffmpeg,a.system)
        elif a.action=='status':result=status(include_pair=True)
        elif a.action=='check-tv':
            address='http://'+ipv4(a.tv)+':8765/'
            with build_opener(ProxyHandler({})).open(address+'api/public',timeout=3) as r:data=json.load(r)
            if not isinstance(data.get('configured'),bool):raise ValueError('这个地址没有运行酷酷影院')
            result={'ok':True,'message':'电视影院可连接','address':address}
        else:result=lifecycle(a.action)
        print(json.dumps({'ok':True,**result},ensure_ascii=False))
    except Exception as e:
        print(json.dumps({'ok':False,'error':str(e)},ensure_ascii=False));sys.exit(1)
if __name__=='__main__':
    if sys.stdout is not None:sys.stdout.reconfigure(encoding='utf-8')
    main()
