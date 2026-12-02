import sys,json,tempfile,unittest,hashlib,struct,hmac,ssl,socket,threading
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'mac_library'))
from secure_gateway import Gateway,SecureServer,enc,dec
import cbor2
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives import hashes
from types import SimpleNamespace

class GatewayTest(unittest.TestCase):
 def setUp(self):
  self.tmp=tempfile.TemporaryDirectory();self.base=Path(self.tmp.name);self.hostname='test-cinema.local'
  self.g=Gateway(SimpleNamespace(config_path=self.base/'library.json'),SimpleNamespace(tv_location=lambda:'http://192.168.50.31:8765/'),self.hostname)
  self.cookie='family='+'a'*48;self.revoked=[];self.logins=0
  self.g.tv_json=self.tv
  self.key=ec.generate_private_key(ec.SECP256R1());self.cid=b'test-credential-123';self.challenge='f'*48
 def tearDown(self):self.tmp.cleanup()
 def tv(self,path,body,cookie=''):
  if path in ('/api/state','/api/passkey/grant','/api/passkey/revoke') and cookie!=self.cookie:raise ValueError('not signed in')
  if path=='/api/passkey/grant':return {'id':'b'*48,'secret':'c'*48},{}
  if path=='/api/passkey/revoke':self.revoked.append(body['id'])
  if path=='/api/passkey/challenge':return {'challenge':self.challenge},{}
  if path=='/api/passkey/login':
   expected=hmac.new(('c'*48).encode(),('cinema-parent-v1|'+'b'*48+'|'+self.challenge).encode(),hashlib.sha256).hexdigest()
   self.assertEqual(body['proof'],expected);self.logins+=1
   return {'ok':True},{'Set-Cookie':'family='+'d'*48+'; HttpOnly; SameSite=Strict; Path=/'}
  return {},{}
 def registration(self,options,uv=True,origin=None):
  client=json.dumps({'type':'webauthn.create','challenge':options['publicKey']['challenge'],'origin':origin or self.g.origin}).encode()
  numbers=self.key.public_key().public_numbers();cose={1:2,3:-7,-1:1,-2:numbers.x.to_bytes(32,'big'),-3:numbers.y.to_bytes(32,'big')}
  auth=hashlib.sha256(self.hostname.encode()).digest()+bytes([0x45 if uv else 0x41])+struct.pack('>I',0)+b'\0'*16+struct.pack('>H',len(self.cid))+self.cid+cbor2.dumps(cose)
  return {'id':enc(self.cid),'rawId':enc(self.cid),'type':'public-key','response':{'clientDataJSON':enc(client),'attestationObject':enc(cbor2.dumps({'fmt':'none','attStmt':{},'authData':auth}))}}
 def register(self):
  options,_=self.g.ceremony('/passkeys/register/options',{},self.cookie)
  self.g.ceremony('/passkeys/register/finish',{'request':options['request'],'credential':self.registration(options)},self.cookie)
 def assertion(self,options,uv=True,origin=None,count=1):
  client=json.dumps({'type':'webauthn.get','challenge':options['publicKey']['challenge'],'origin':origin or self.g.origin}).encode();auth=hashlib.sha256(self.hostname.encode()).digest()+bytes([5 if uv else 1])+struct.pack('>I',count)
  sig=self.key.sign(auth+hashlib.sha256(client).digest(),ec.ECDSA(hashes.SHA256()))
  return {'id':enc(self.cid),'rawId':enc(self.cid),'type':'public-key','response':{'clientDataJSON':enc(client),'authenticatorData':enc(auth),'signature':enc(sig)}}
 def test_enrollment_requires_parent_session_and_binds_it(self):
  with self.assertRaises(Exception):self.g.ceremony('/passkeys/register/options',{},'')
  options,_=self.g.ceremony('/passkeys/register/options',{},self.cookie)
  with self.assertRaises(Exception):self.g.ceremony('/passkeys/register/finish',{'request':options['request'],'credential':self.registration(options)},'')
  self.assertEqual(self.g.data['credentials'],[])
 def test_verified_login_and_replay_rejection(self):
  self.register();options,_=self.g.ceremony('/passkeys/login/options',{},'')
  body={'request':options['request'],'credential':self.assertion(options)}
  result,headers=self.g.ceremony('/passkeys/login/finish',body,'');self.assertTrue(result['ok']);self.assertIn('Set-Cookie',headers);self.assertEqual(self.logins,1)
  with self.assertRaises(Exception):self.g.ceremony('/passkeys/login/finish',body,'')
  self.assertEqual(self.logins,1)
 def test_wrong_origin_no_user_verification_and_tamper_rejected(self):
  self.register()
  for changes in [{'origin':'https://evil.example'},{'uv':False}]:
   options,_=self.g.ceremony('/passkeys/login/options',{},'')
   with self.assertRaises(Exception):self.g.ceremony('/passkeys/login/finish',{'request':options['request'],'credential':self.assertion(options,**changes)},'')
  self.assertEqual(self.logins,0)
 def test_revocation_and_private_persistence(self):
  self.register();self.assertEqual(self.g.path.stat().st_mode&0o777,0o600)
  view,_=self.g.ceremony('/passkeys/list',{},self.cookie);self.assertNotIn('grant',str(view));self.assertNotIn('secret',str(view))
  self.g.ceremony('/passkeys/remove',{'id':enc(self.cid)},self.cookie);self.assertEqual(self.revoked,['b'*48]);self.assertFalse(self.g.data['credentials'])
 def test_tls_certificate_and_host_boundary(self):
  server=SecureServer(self.g,('127.0.0.1',0));thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
  try:
   ctx=ssl.create_default_context(cafile=str(self.g.directory/'ca.pem'))
   def request(host,path='/passkeys/status',body=None,cookie=''):
    with socket.create_connection(server.server_address,timeout=3) as raw:
     with ctx.wrap_socket(raw,server_hostname=self.hostname) as conn:
      payload=json.dumps(body).encode() if body is not None else b''
      headers=('POST' if body is not None else 'GET')+' '+path+' HTTP/1.1\r\nHost: '+host+'\r\nConnection: close\r\n'
      if body is not None:headers+='Origin: '+self.g.origin+'\r\nContent-Type: application/json\r\nContent-Length: '+str(len(payload))+'\r\n'
      if cookie:headers+='Cookie: '+cookie+'\r\n'
      conn.sendall(headers.encode()+b'\r\n'+payload);result=b''
      while True:
       piece=conn.recv(4096)
       if not piece:break
       result+=piece
      return result
   self.assertIn(b'200 OK',request(self.hostname+':9443'));self.assertIn(b'403',request('evil.local:9443'))
   self.assertIn(b'400',request(self.hostname+':9443','/passkeys/register/options',{}))
   self.assertIn(b'200 OK',request(self.hostname+':9443','/passkeys/register/options',{},self.cookie))
  finally:server.shutdown();server.server_close();thread.join()

 def test_idle_tls_client_does_not_block_other_handshakes(self):
  import time
  server=SecureServer(self.g,('127.0.0.1',0));thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
  idle=socket.create_connection(server.server_address,timeout=3)
  try:
   time.sleep(.1);start=time.monotonic();ctx=ssl.create_default_context(cafile=str(self.g.directory/'ca.pem'))
   with socket.create_connection(server.server_address,timeout=2) as raw:
    with ctx.wrap_socket(raw,server_hostname=self.hostname) as conn:
     conn.sendall(('GET /passkeys/status HTTP/1.1\r\nHost: '+self.hostname+':9443\r\nConnection: close\r\n\r\n').encode())
     data=conn.recv(4096);self.assertIn(b'200 OK',data)
   self.assertLess(time.monotonic()-start,2)
  finally:idle.close();server.shutdown();server.server_close();thread.join()

 def test_hostname_change_preserves_existing_certificate(self):
  from secure_gateway import certificates
  before=(self.g.directory/'server.pem').read_bytes()
  with self.assertRaises(ValueError):certificates(self.g.directory,'renamed-computer.local')
  self.assertEqual((self.g.directory/'server.pem').read_bytes(),before)
