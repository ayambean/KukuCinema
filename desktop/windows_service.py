"""Windows per-user Task Scheduler deployment; no administrator service or password."""
import json, os, re, socket, subprocess, sys, time
from pathlib import Path
import xml.etree.ElementTree as ET
from urllib.request import build_opener, ProxyHandler

NS='http://schemas.microsoft.com/windows/2004/02/mit/task'
DESCRIPTION='Kuku Cinema per-user library v1'

def run(args,check=True):
    p=subprocess.run(list(map(str,args)),capture_output=True,timeout=20,creationflags=0x08000000)
    if check and p.returncode:raise ValueError('Windows 操作未完成，请检查任务计划程序权限和日志')
    return p

def sid():
    p=run(['powershell.exe','-NoProfile','-NonInteractive','-Command','[System.Security.Principal.WindowsIdentity]::GetCurrent().User.Value'])
    value=p.stdout.decode('ascii').strip()
    if not re.fullmatch(r'S-1-5-[0-9-]+',value):raise ValueError('无法确认当前 Windows 用户')
    return value

def layout():
    base=Path(__file__).resolve().parents[1]
    expected=Path(os.environ['LOCALAPPDATA'])/'Programs/KukuCinema'
    if base.resolve()!=expected.resolve():raise ValueError('请先运行安装.cmd，将部署助手安装到当前用户目录')
    exe=base/'runtime/pythonw.exe';entry=base/'desktop/engine.py'
    if not exe.is_file():raise ValueError('Windows 运行时不完整，请重新解压安装包')
    return base,exe,entry

def task_xml(exe,entry,user_sid):
    ET.register_namespace('',NS)
    def sub(parent,tag,text=None,**attrs):
        x=ET.SubElement(parent,'{'+NS+'}'+tag,attrs);x.text=text;return x
    root=ET.Element('{'+NS+'}Task',{'version':'1.2'})
    info=sub(root,'RegistrationInfo');sub(info,'Description',DESCRIPTION)
    triggers=sub(root,'Triggers');trigger=sub(triggers,'LogonTrigger');sub(trigger,'Enabled','true');sub(trigger,'UserId',user_sid)
    principals=sub(root,'Principals');principal=sub(principals,'Principal',id='Author')
    sub(principal,'UserId',user_sid);sub(principal,'LogonType','InteractiveToken');sub(principal,'RunLevel','LeastPrivilege')
    settings=sub(root,'Settings')
    for k,v in [('MultipleInstancesPolicy','IgnoreNew'),('DisallowStartIfOnBatteries','false'),('StopIfGoingOnBatteries','false'),
                ('StartWhenAvailable','true'),('RunOnlyIfNetworkAvailable','false'),('ExecutionTimeLimit','PT0S')]:sub(settings,k,v)
    restart=sub(settings,'RestartOnFailure');sub(restart,'Interval','PT1M');sub(restart,'Count','3')
    actions=sub(root,'Actions',Context='Author');action=sub(actions,'Exec')
    sub(action,'Command',str(exe));sub(action,'Arguments',subprocess.list2cmdline(['-u',str(entry),'serve']))
    sub(action,'WorkingDirectory',str(Path(entry).parent))
    return ET.tostring(root,encoding='unicode')

def validate_task(xml,exe,entry,user_sid):
    if isinstance(xml,bytes):
        xml=xml.decode('utf-16') if xml.startswith((b'\xff\xfe',b'\xfe\xff')) else xml.decode('oem')
    root=ET.fromstring(xml);n={'t':NS}
    get=lambda path:root.findtext(path,namespaces=n)
    if (get('t:RegistrationInfo/t:Description')!=DESCRIPTION or
        get('t:Principals/t:Principal/t:UserId')!=user_sid or
        get('t:Actions/t:Exec/t:Command')!=str(exe) or
        get('t:Actions/t:Exec/t:Arguments')!=subprocess.list2cmdline(['-u',str(entry),'serve'])):
        raise ValueError('同名计划任务不属于本安装器，已停止操作')
    return xml

class Task:
    def __init__(self):
        self.base,self.exe,self.entry=layout();self.user=sid();self.name='KukuCinemaLibrary-'+self.user
    def existing(self):
        p=run(['schtasks.exe','/Query','/TN',self.name,'/XML'],check=False)
        return validate_task(p.stdout,self.exe,self.entry,self.user) if p.returncode==0 else None
    def stop(self):run(['schtasks.exe','/End','/TN',self.name],check=False)
    def delete(self):run(['schtasks.exe','/Delete','/TN',self.name,'/F'])
    def start(self):run(['schtasks.exe','/Run','/TN',self.name])
    def register(self,xml):
        import tempfile
        from engine import DATA
        fd,name=tempfile.mkstemp(suffix='.xml',dir=DATA)
        try:
            with os.fdopen(fd,'w',encoding='utf-16') as f:f.write(xml)
            run(['schtasks.exe','/Create','/TN',self.name,'/XML',name,'/F'])
        finally:Path(name).unlink(missing_ok=True)

def protect_data(directory,user):
    directory.mkdir(parents=True,exist_ok=True)
    run(['icacls.exe',str(directory),'/inheritance:r','/grant:r',f'*{user}:(OI)(CI)F','*S-1-5-18:(OI)(CI)F'])

def configure(root,tv,computer,brand,ffmpeg,system):
    import engine as e
    task=Task();previous_task=task.existing()
    previous={p:p.read_bytes() if p.exists() else None for p in [e.CONFIG,e.SETTINGS]}
    active=False
    if previous_task:
        try:active=e.health()
        except (OSError,ValueError):pass
        task.stop()
        for _ in range(20):
            try:e.ports_available();break
            except ValueError:time.sleep(.2)
    registered=False
    try:
        e.ports_available();protect_data(e.DATA,task.user)
        if previous[e.CONFIG]:
            backup=e.DATA/'backups';backup.mkdir(exist_ok=True)
            e.save_private(backup/(str(time.time_ns())+'.json'),{'config':json.loads(previous[e.CONFIG]),'settings':json.loads(previous[e.SETTINGS] or b'{}')})
        e.Library(root,e.CONFIG)
        e.save_private(e.SETTINGS,{'root':str(root),'tv':tv,'computer':computer,'brand':brand,'system':system,'ffmpeg':ffmpeg,'autoStart':True,'format':1})
        task.register(task_xml(task.exe,task.entry,task.user));registered=True;task.start()
        for _ in range(30):
            try:
                if e.health():return status(True)
            except (OSError,ValueError):pass
            time.sleep(.4)
        raise ValueError('服务未启动，配置已回退；请打开数据目录检查服务日志')
    except Exception:
        if registered:task.stop();task.delete()
        for p,content in previous.items():
            if content is None:p.unlink(missing_ok=True)
            else:p.write_bytes(content)
        if previous_task:
            task.register(previous_task)
            if active:task.start()
        raise

def status(include_pair=False):
    import engine as e
    settings=e.read_settings();result={'configured':bool(settings),'settings':settings,'dataFolder':str(e.DATA),'running':False,'address':'','tvAddress':'','httpsSetup':''}
    try:result['running']=Task().existing() is not None and e.health()
    except (OSError,ValueError):pass
    try:
        configured=settings.get('computer','auto')
        address=e.local_ip(configured) if configured!='auto' else e.lan_address()
    except (OSError,ValueError,RuntimeError):
        try:address=e.lan_address()
        except (OSError,RuntimeError):address=''
    if address:result['address']=f'http://{address}:8766'
    if result['running']:
        try:
            with build_opener(ProxyHandler({})).open('http://127.0.0.1:8766/tv-location',timeout=2) as r:result['tvAddress']=json.load(r)['address']
        except (OSError,ValueError,KeyError):pass
    if not result['tvAddress'] and settings.get('tv'):result['tvAddress']='http://'+e.ipv4(settings['tv'])+':8765/'
    name=e.parent_hostname()
    if name:result['httpsSetup']=f'http://{name}:8766/setup'
    if include_pair and e.CONFIG.exists():
        config=json.loads(e.CONFIG.read_text())
        if config.get('pairExpires',0)>time.time():result['pairCode']=config.get('pairCode','')
    return result

def lifecycle(action):
    import engine as e
    task=Task()
    if task.existing() is None:raise ValueError('请先保存并启动片库')
    if action=='start':task.start()
    elif action in ['stop','uninstall']:
        task.stop()
        if action=='uninstall':task.delete()
    elif action=='pair-code':
        active=False
        try:active=e.health()
        except (OSError,ValueError):pass
        task.stop();time.sleep(.5)
        try:e.Library(e.validate_root(Path(e.read_settings()['root'])),e.CONFIG).new_pairing()
        finally:
            if active:task.start()
    return status(True)
