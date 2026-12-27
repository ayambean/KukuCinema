"""Local HTTPS parent gateway and verified WebAuthn. Private keys never leave the Mac."""
from __future__ import annotations
import tempfile
import base64, datetime, hashlib, hmac, http.client, json, os, re, secrets, socket, ssl, sys, threading, time
from pathlib import Path
from urllib.parse import urlsplit
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'.runtime/python'))
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID, ExtendedKeyUsageOID
from webauthn import generate_registration_options, generate_authentication_options, verify_registration_response, verify_authentication_response
from webauthn.helpers import options_to_json
from webauthn.helpers.structs import AuthenticatorSelectionCriteria, UserVerificationRequirement, ResidentKeyRequirement, PublicKeyCredentialDescriptor
from webauthn.helpers.cose import COSEAlgorithmIdentifier
from discovery import private_ip
from server import save_private

PORT=9443

def enc(data):return base64.urlsafe_b64encode(data).decode().rstrip('=')
def dec(data):return base64.urlsafe_b64decode(data+'='*((-len(data))%4))
def write_private(path,data):
    fd,name=tempfile.mkstemp(prefix='.'+path.name+'-',dir=path.parent);tmp=Path(name)
    try:
        with os.fdopen(fd,'wb') as f:f.write(data);f.flush();os.fsync(f.fileno())
        tmp.replace(path)
    finally:tmp.unlink(missing_ok=True)

def certificates(directory,hostname):
    directory.mkdir(parents=True,exist_ok=True,mode=0o700);now=datetime.datetime.now(datetime.timezone.utc)
    ca_path=directory/'ca.pem';ca_key_path=directory/'ca-key.pem';cert_path=directory/'server.pem';key_path=directory/'server-key.pem'
    if ca_path.exists():
        ca=x509.load_pem_x509_certificate(ca_path.read_bytes());ca_key=serialization.load_pem_private_key(ca_key_path.read_bytes(),password=None)
        permitted=ca.extensions.get_extension_for_class(x509.NameConstraints).value.permitted_subtrees or []
        if hostname not in [n.value for n in permitted if isinstance(n,x509.DNSName)]:
            raise ValueError('电脑主机名已改变；请恢复原主机名，或备份并重新配置家庭证书和通行密钥')
    else:
        ca_key=ec.generate_private_key(ec.SECP256R1());name=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'Kuku Cinema Home CA '+secrets.token_hex(3))])
        ca=(x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(ca_key.public_key()).serial_number(x509.random_serial_number()).not_valid_before(now-datetime.timedelta(days=1)).not_valid_after(now+datetime.timedelta(days=3650)).add_extension(x509.SubjectKeyIdentifier.from_public_key(ca_key.public_key()),critical=False).add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(ca_key.public_key()),critical=False).add_extension(x509.BasicConstraints(ca=True,path_length=0),critical=True).add_extension(x509.KeyUsage(False,False,False,False,False,True,True,False,False),critical=True).add_extension(x509.NameConstraints(permitted_subtrees=[x509.DNSName(hostname)],excluded_subtrees=None),critical=True).sign(ca_key,hashes.SHA256()))
        write_private(ca_key_path,ca_key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()));write_private(ca_path,ca.public_bytes(serialization.Encoding.PEM))
    renew=True
    if cert_path.exists() and key_path.exists():
        old=x509.load_pem_x509_certificate(cert_path.read_bytes())
        renew=old.not_valid_after_utc<now+datetime.timedelta(days=30) or hostname not in old.extensions.get_extension_for_class(x509.SubjectAlternativeName).value.get_values_for_type(x509.DNSName)
    if renew:
        key=ec.generate_private_key(ec.SECP256R1());name=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,hostname)])
        cert=(x509.CertificateBuilder().subject_name(name).issuer_name(ca.subject).public_key(key.public_key()).serial_number(x509.random_serial_number()).not_valid_before(now-datetime.timedelta(hours=1)).not_valid_after(now+datetime.timedelta(days=365)).add_extension(x509.SubjectKeyIdentifier.from_public_key(key.public_key()),critical=False).add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(ca_key.public_key()),critical=False).add_extension(x509.BasicConstraints(ca=False,path_length=None),critical=True).add_extension(x509.SubjectAlternativeName([x509.DNSName(hostname)]),critical=False).add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]),critical=False).add_extension(x509.KeyUsage(True,False,False,False,False,False,False,False,False),critical=True).sign(ca_key,hashes.SHA256()))
        write_private(key_path,key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()));write_private(cert_path,cert.public_bytes(serialization.Encoding.PEM))
    write_private(directory/'cinema-home-ca.cer',ca.public_bytes(serialization.Encoding.DER))
    return ca.fingerprint(hashes.SHA256()).hex()

class Gateway:
    def __init__(self,library,discovery,hostname):
        self.library,self.discovery,self.hostname=library,discovery,hostname;self.origin=f'https://{hostname}:{PORT}';self.directory=library.config_path.parent/'https'
        self.fingerprint=certificates(self.directory,hostname);self.path=self.directory/'passkeys.json';self.lock=threading.RLock();self.pending={}
        self.data=json.loads(self.path.read_text()) if self.path.exists() else {'user':enc(secrets.token_bytes(32)),'credentials':[]}
        if self.data.get('rpId',hostname)!=hostname:raise ValueError('Mac hostname changed; passkeys require explicit migration')
        self.data['rpId']=hostname;self.save()
    def save(self):save_private(self.path,self.data)
    def tv(self,path,body=None,cookie='',method=None):
        location=self.discovery.tv_location()
        if not location:raise ValueError('尚未找到电视，请打开酷酷影院并等待自动连接')
        parsed=urlsplit(location)
        if not private_ip(parsed.hostname) or parsed.port!=8765:raise ValueError('电视地址未通过验证')
        # Match the TV's metadata read budget, including its optional local still extraction.
        timeout=52 if path in ('/api/metadata/preview','/api/series/enrich') else 12
        c=http.client.HTTPConnection(parsed.hostname,8765,timeout=timeout)
        headers={'Host':parsed.netloc}
        if cookie:headers['Cookie']=cookie
        if body is not None:headers['Content-Type']='application/json';body=json.dumps(body,ensure_ascii=False).encode()
        try:
            c.request(method or ('POST' if body is not None else 'GET'),path,body,headers);r=c.getresponse();payload=r.read(32*1024*1024+1)
            if len(payload)>32*1024*1024:raise ValueError('电视响应过大')
            return r.status,dict(r.getheaders()),payload
        finally:c.close()
    def tv_json(self,path,body,cookie=''):
        status,headers,payload=self.tv(path,body,cookie);data=json.loads(payload)
        if status!=200:raise ValueError(data.get('error','电视验证失败'))
        return data,headers
    def parent(self,cookie):self.tv_json('/api/state',{'statusOnly':True},cookie)
    def issue(self,kind,cookie):
        now=time.monotonic();self.pending={k:v for k,v in self.pending.items() if now-v['at']<180}
        if len(self.pending)>=64:raise ValueError('请求较多，请稍后重试')
        request=secrets.token_urlsafe(24);challenge=secrets.token_bytes(32)
        self.pending[request]={'kind':kind,'at':now,'challenge':challenge,'session':hashlib.sha256(cookie.encode()).hexdigest()};return request,challenge
    def consume(self,body,kind,cookie):
        pending=self.pending.pop(body.get('request',''),None)
        if not pending or pending['kind']!=kind or time.monotonic()-pending['at']>=180:raise ValueError('验证已过期，请重新开始')
        if kind=='register' and pending['session']!=hashlib.sha256(cookie.encode()).hexdigest():raise ValueError('请在原登录页面重新添加')
        return pending['challenge']
    def ceremony(self,path,body,cookie):
        with self.lock:
            credentials=self.data['credentials']
            if path in ('/passkeys/register/options','/passkeys/register/finish','/passkeys/list','/passkeys/remove'):self.parent(cookie)
            if path=='/passkeys/list':return {'credentials':[{'id':c['id'],'label':c['label']} for c in credentials]},{}
            if path=='/passkeys/register/options':
                if len(credentials)>=16:raise ValueError('最多 16 个通行密钥，请先移除旧设备')
                request,challenge=self.issue('register',cookie)
                opts=generate_registration_options(rp_id=self.hostname,rp_name='酷酷影院',user_name='家长',user_display_name='酷酷影院家长',user_id=dec(self.data['user']),challenge=challenge,authenticator_selection=AuthenticatorSelectionCriteria(resident_key=ResidentKeyRequirement.PREFERRED,user_verification=UserVerificationRequirement.REQUIRED),supported_pub_key_algs=[COSEAlgorithmIdentifier.ECDSA_SHA_256],exclude_credentials=[PublicKeyCredentialDescriptor(id=dec(c['id'])) for c in credentials])
                return {'request':request,'publicKey':json.loads(options_to_json(opts))},{}
            if path=='/passkeys/register/finish':
                challenge=self.consume(body,'register',cookie);v=verify_registration_response(credential=body['credential'],expected_challenge=challenge,expected_rp_id=self.hostname,expected_origin=self.origin,require_user_verification=True,supported_pub_key_algs=[COSEAlgorithmIdentifier.ECDSA_SHA_256])
                identity=enc(v.credential_id)
                if any(c['id']==identity for c in credentials):raise ValueError('此通行密钥已添加')
                label=str(body.get('label','我的 iPhone'))[:60];grant,_=self.tv_json('/api/passkey/grant',{'label':label},cookie)
                credentials.append({'id':identity,'key':enc(v.credential_public_key),'count':v.sign_count,'label':label,'grant':grant})
                try:self.save()
                except Exception:
                    credentials.pop();self.tv_json('/api/passkey/revoke',{'id':grant['id']},cookie);raise
                return {'ok':True},{}
            if path=='/passkeys/login/options':
                if not credentials:raise ValueError('请先用密码登录，并在影院设置中添加通行密钥')
                request,challenge=self.issue('login',cookie);opts=generate_authentication_options(rp_id=self.hostname,challenge=challenge,allow_credentials=[PublicKeyCredentialDescriptor(id=dec(c['id'])) for c in credentials],user_verification=UserVerificationRequirement.REQUIRED)
                return {'request':request,'publicKey':json.loads(options_to_json(opts))},{}
            if path=='/passkeys/login/finish':
                challenge=self.consume(body,'login',cookie);credential=body['credential'];stored=next((c for c in credentials if c['id']==credential.get('id')),None)
                if not stored:raise ValueError('通行密钥不存在或已移除')
                v=verify_authentication_response(credential=credential,expected_challenge=challenge,expected_rp_id=self.hostname,expected_origin=self.origin,credential_public_key=dec(stored['key']),credential_current_sign_count=stored['count'],require_user_verification=True)
                stored['count']=v.new_sign_count;self.save();grant=stored['grant'];challenge_body,_=self.tv_json('/api/passkey/challenge',{'id':grant['id']});nonce=challenge_body['challenge']
                proof=hmac.new(grant['secret'].encode(),('cinema-parent-v1|'+grant['id']+'|'+nonce).encode(),hashlib.sha256).hexdigest()
                result,headers=self.tv_json('/api/passkey/login',{'id':grant['id'],'challenge':nonce,'proof':proof});return result,headers
            if path=='/passkeys/remove':
                stored=next((c for c in credentials if c['id']==body.get('id')),None)
                if stored:self.tv_json('/api/passkey/revoke',{'id':stored['grant']['id']},cookie);credentials.remove(stored);self.save()
                return {'ok':True},{}
            raise ValueError('未找到此功能')

class SecureServer(ThreadingHTTPServer):
    daemon_threads=True;allow_reuse_address=True
    def __init__(self,gateway,address=('0.0.0.0',PORT)):
        self.gateway=gateway;self.slots=threading.BoundedSemaphore(12);self.tls=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);self.tls.minimum_version=ssl.TLSVersion.TLSv1_2
        self.tls.load_cert_chain(str(gateway.directory/'server.pem'),str(gateway.directory/'server-key.pem'));super().__init__(address,SecureHandler)
    def get_request(self):
        sock,address=super().get_request();sock.settimeout(3)
        return sock,address  # TLS handshake runs inside a bounded worker, never blocks accept().
    def process_request(self,request,client_address):
        if not self.slots.acquire(False):self.shutdown_request(request);return
        try:super().process_request(request,client_address)
        except Exception:self.slots.release();raise
    def process_request_thread(self,request,client_address):
        try:
            if not (private_ip(client_address[0]) or client_address[0]=='127.0.0.1'):
                request.close();return
            with self.tls.wrap_socket(request,server_side=True) as secure:
                super().process_request_thread(secure,client_address)
        except (OSError,ssl.SSLError):request.close()
        finally:self.slots.release()

class SecureHandler(BaseHTTPRequestHandler):
    protocol_version='HTTP/1.1'
    def log_message(self,*_):pass
    def setup(self):super().setup();self.connection.settimeout(15)
    def handle_one_request(self):
        def expire():
            try:self.connection.shutdown(socket.SHUT_RD)
            except OSError:pass
        self.deadline=threading.Timer(10,expire);self.deadline.daemon=True;self.deadline.start()
        try:super().handle_one_request()
        finally:self.deadline.cancel()
    def reply(self,status,data,headers=None,content_type='application/json; charset=utf-8'):
        if isinstance(data,dict):data=json.dumps(data,ensure_ascii=False).encode()
        self.send_response(status);self.send_header('Content-Type',content_type);self.send_header('Content-Length',str(len(data)));self.send_header('Cache-Control','no-store');self.send_header('X-Content-Type-Options','nosniff');self.send_header('Referrer-Policy','same-origin');self.send_header('X-Frame-Options','DENY');self.send_header('Connection','close')
        for k,v in (headers or {}).items():
            if k.lower()=='set-cookie':self.send_header(k,v+'; Secure' if 'secure' not in v.lower() else v)
            elif k.lower()=='content-security-policy':self.send_header(k,v)
        self.end_headers();self.wfile.write(data);self.close_connection=True
    def valid(self):
        g=self.server.gateway
        if not (private_ip(self.client_address[0]) or self.client_address[0]=='127.0.0.1'):return False
        if self.headers.get('Host','').lower()!=g.hostname+':'+str(PORT):return False
        if any(len(self.headers.get_all(k,[]))>1 for k in ['Host','Origin','Content-Length','Content-Type','Cookie','Transfer-Encoding']):return False
        if self.command=='POST' and self.headers.get('Origin')!=g.origin:return False
        return not self.headers.get('Transfer-Encoding')
    def dispatch(self,body=None):
        if not self.valid():self.reply(403,{'error':'请使用本家庭 HTTPS 入口'});return
        g=self.server.gateway;path=urlsplit(self.path).path;cookie=self.headers.get('Cookie','');cookie='; '.join(p.strip() for p in cookie.split(';') if re.fullmatch(r'family=[a-f0-9]{48}',p.strip()))
        if self.command=='GET' and path=='/passkeys/status':self.reply(200,{'available':True,'registered':bool(g.data['credentials']),'origin':g.origin});return
        if self.command=='POST' and path.startswith('/passkeys/'):
            result,headers=g.ceremony(path,body,cookie);self.reply(200,result,headers);return
        allowed_get=path in ['/','/privacy','/app-icon.png','/apple-touch-icon.png','/api/public'] or bool(re.fullmatch(r'/api/poster/[a-f0-9]{24}',path))
        # Internal grant exchange is never exposed by the browser proxy.
        allowed_post=path.startswith('/api/') and not path.startswith('/api/passkey/')
        if (self.command=='GET' and not allowed_get) or (self.command=='POST' and not allowed_post):self.reply(404,{'error':'未找到'});return
        status,headers,payload=g.tv(self.path,body,cookie,self.command);self.reply(status,payload,headers,headers.get('Content-Type','application/json'))
    def do_GET(self):
        self.deadline.cancel()
        try:self.dispatch()
        except Exception:self.reply(503,{'error':'电视暂不可达，请保持酷酷影院打开，等待自动连接后刷新'})
    def do_POST(self):
        try:
            if not self.valid():self.reply(403,{'error':'请求来源不允许'});return
            length=int(self.headers.get('Content-Length','0'))
            if not 2<=length<=65536 or self.headers.get_content_type()!='application/json':raise ValueError('需要有效的 JSON 请求')
            payload=self.rfile.read(length);self.deadline.cancel()
            if len(payload)!=length:raise ValueError('请求不完整')
            body=json.loads(payload)
            if not isinstance(body,dict):raise ValueError('请求格式错误')
            self.dispatch(body)
        except (ValueError,KeyError,TypeError) as e:self.reply(400,{'error':str(e)[:160]})
        except Exception:self.reply(400,{'error':'通行密钥验证未完成或电视暂不可达，请重试；也可使用密码登录'})

def start_gateway(library,discovery,hostname):
    if not hostname:return None
    gateway=Gateway(library,discovery,hostname);server=SecureServer(gateway);threading.Thread(target=server.serve_forever,daemon=True,name='cinema-https').start();return server
