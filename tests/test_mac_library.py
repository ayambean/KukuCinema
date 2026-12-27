import http.client
import importlib.util
import json
import os
import socket
import sys
import time
from pathlib import Path
import tempfile
import threading
import unittest
from unittest.mock import patch
from urllib.parse import quote

sys.path.insert(0, str(Path(__file__).resolve().parents[1]/'mac_library'))
spec=importlib.util.spec_from_file_location('family_server',Path(__file__).resolve().parents[1]/'mac_library/server.py')
server=importlib.util.module_from_spec(spec);spec.loader.exec_module(server)


class MacLibraryTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.base=Path(self.temp.name);self.root=self.base/'TV-movie';self.root.mkdir()
        (self.root/'小兔子').mkdir();(self.root/'小兔子'/'第 1 集.mp4').write_bytes(bytes(range(256))*4)
        (self.root/'第10集.mp4').write_bytes(b'10');(self.root/'第2集.mp4').write_bytes(b'2')
        (self.root/'notes.txt').write_text('private');(self.root/'.hidden.mp4').write_bytes(b'hidden')
        (self.base/'outside.mp4').write_bytes(b'private outside');(self.root/'escape.mp4').symlink_to(self.base/'outside.mp4')
        (self.root/'outside').symlink_to(self.base,target_is_directory=True)
        self.lib=server.Library(self.root,self.base/'keys/config.json');self.code=self.lib.config['pairCode']
        self.http=server.MediaServer(('127.0.0.1',0),self.lib);self.thread=threading.Thread(target=self.http.serve_forever,daemon=True);self.thread.start()
        self.token=self.lib.config['access']

    def tearDown(self):
        self.http.shutdown();self.http.server_close();self.thread.join();self.temp.cleanup()

    def request(self,path,body=None,headers=None,method=None):
        h=dict(headers or {})
        if body is not None:body=json.dumps(body).encode();h['Content-Type']='application/json'
        c=http.client.HTTPConnection('127.0.0.1',self.http.server_port,timeout=5)
        c.request(method or ('GET' if body is None else 'POST'),path,body,h)
        r=c.getresponse();data=r.read();status=r.status;response_headers=dict(r.getheaders());c.close()
        return status,response_headers,data

    def auth(self):return {'Authorization':'Bearer '+self.token}

    def test_chapters_obey_pairing_and_root(self):
        self.assertEqual(self.request('/v1/chapters',{'path':'第2集.mp4'})[0],401)
        self.assertEqual(self.request('/v1/chapters',{'path':'../outside.mp4'},self.auth())[0],400)
        self.assertEqual(self.request('/v1/thumbnail',{'path':'第2集.mp4','offsetMs':-1},self.auth())[0],400)

    def test_pairing_and_authentication(self):
        self.assertEqual(self.request('/v1/list',{})[0],401)
        status,_,body=self.request('/v1/pair',{'code':self.code});self.assertEqual(status,200)
        self.assertEqual(json.loads(body)['token'],self.token)
        self.assertEqual(self.request('/v1/pair',{'code':self.code})[0],403)
        persisted=server.Library(self.root,self.base/'keys/config.json');self.assertNotIn('pairCode',persisted.config)
        self.assertEqual(persisted.config['access'],self.token)
        self.assertEqual((self.base/'keys/config.json').stat().st_mode&0o777,0o600)

    def test_root_change_invalidates_old_video_urls_without_changing_pairing(self):
        old_signature = self.lib.signature('第2集.mp4')
        same = server.Library(self.root, self.base/'keys/config.json')
        self.assertEqual(old_signature, same.signature('第2集.mp4'))
        other = self.base/'different movies'; other.mkdir()
        (other/'第2集.mp4').write_bytes(b'not the approved movie')
        changed = server.Library(other, self.base/'keys/config.json')
        self.assertNotEqual(old_signature, changed.signature('第2集.mp4'))
        self.assertEqual(changed.config['access'], self.token)
        self.assertEqual(changed.listing('')['rootPath'], str(other.resolve()))
        self.assertEqual(self.request('/v1/list', {})[0], 401, 'root path is not public')

    def test_listing_natural_order_new_files_and_deletions(self):
        status,_,body=self.request('/v1/list',{},self.auth());self.assertEqual(status,200)
        names=[e['name'] for e in json.loads(body)['entries']]
        self.assertEqual(names,['小兔子','第2集.mp4','第10集.mp4'])
        (self.root/'新电影.mp4').write_bytes(b'new')
        self.assertIn('新电影.mp4',[x['name'] for x in self.lib.listing('')['entries']])
        (self.root/'新电影.mp4').unlink()
        self.assertNotIn('新电影.mp4',[x['name'] for x in self.lib.listing('')['entries']])

    def test_path_and_symlink_boundaries(self):
        for path in ['../outside.mp4','/etc/passwd','escape.mp4','outside/outside.mp4','.hidden.mp4','notes.txt','小兔子/../第2集.mp4']:
            with self.subTest(path=path):
                with self.assertRaises((OSError,ValueError)):self.lib.resolve([path])
        self.assertEqual(self.request('/v1/list',{'path':'..'},self.auth())[0],400)

    def test_media_ranges_head_and_signed_access(self):
        relative='小兔子/第 1 集.mp4'
        path=self.lib.resolve([relative])['items'][0]['streamPath'];payload=bytes(range(256))*4
        status,headers,body=self.request(path);self.assertEqual(status,200);self.assertEqual(body,payload)
        self.assertEqual(headers['Accept-Ranges'],'bytes')
        for byte_range,expected in [('bytes=10-19',payload[10:20]),('bytes=1000-',payload[1000:]),('bytes=-7',payload[-7:]),('bytes=1020-5000',payload[1020:])]:
            status,headers,body=self.request(path,headers={'Range':byte_range});self.assertEqual(status,206);self.assertEqual(body,expected)
        for value in ['bytes=1024-','bytes=20-10','bytes=-0','bytes=1-2,3-4','not-a-range']:
            self.assertEqual(self.request(path,headers={'Range':value})[0],416)
        status,headers,body=self.request(path,method='HEAD');self.assertEqual(status,200);self.assertEqual(len(body),0);self.assertEqual(headers['Content-Length'],'1024')
        self.assertEqual(self.request(path.replace('/stream/','/stream/bad'))[0],403)
        status,_,body=self.request(path,headers={'Range':'bytes=1-3','If-Range':'"old"'});self.assertEqual(status,200);self.assertEqual(body,payload)
        (self.root/relative).unlink();self.assertEqual(self.request(path)[0],404)

    def test_pair_rate_limit_and_request_origin(self):
        for _ in range(5):self.assertEqual(self.request('/v1/pair',{'code':'wrong'})[0],403)
        self.assertEqual(self.request('/v1/pair',{'code':self.code})[0],403)
        self.assertEqual(self.request('/health',headers={'Host':'attacker.example'})[0],403)
        self.assertEqual(self.request('/health',headers={'Origin':'http://attacker.example'})[0],403)

    def test_stable_parent_entry_is_only_a_redirect_not_an_api_alias(self):
        from types import SimpleNamespace
        self.http.parent_hostname = 'cinema-mac.local'
        headers = {'Host': 'cinema-mac.local:' + str(self.http.server_port)}
        self.assertEqual(self.request('/tv', headers=headers)[0], 503)
        self.http.discovery = SimpleNamespace(tv_location=lambda: 'http://192.168.50.60:8765/')
        status, response, _ = self.request('/tv', headers=headers)
        self.assertEqual(status, 302);self.assertEqual(response['Location'], 'http://192.168.50.60:8765/')
        self.assertEqual(response['Cache-Control'], 'no-store')
        self.assertEqual(self.request('/health', headers=headers)[0], 403)
        self.assertEqual(self.request('/v1/list', {}, dict(self.auth(), **headers))[0], 403)
        self.assertEqual(self.request('/tv', headers={'Host': 'attacker.local:' + str(self.http.server_port)})[0], 403)

    def test_duplicate_headers_and_non_lan_peers(self):
        self.assertFalse(server.local_peer('8.8.8.8'));self.assertFalse(server.local_peer('169.254.1.2'))
        c=http.client.HTTPConnection('127.0.0.1',self.http.server_port,timeout=2)
        c.putrequest('GET','/health');c.putheader('Host','attacker.example');c.endheaders()
        r=c.getresponse();self.assertEqual(r.status,403);r.read();c.close()

    def test_auto_listener_does_not_depend_on_startup_ip(self):
        with patch.object(server, 'lan_address', side_effect=OSError('Wi-Fi not ready')), \
                patch.object(server, 'Library'), patch('discovery.Discovery'), patch('secure_gateway.start_gateway',return_value=None), patch.object(server, 'MediaServer') as factory, \
                patch('sys.argv', ['server.py', '--root', str(self.root), '--config', str(self.base/'config')]):
            server.main()
        self.assertEqual(factory.call_args.args[0], ('0.0.0.0', 8766))
        factory.return_value.serve_forever.assert_called_once()

    def test_wildcard_listener_keeps_auth_and_host_checks(self):
        listener = server.MediaServer(('0.0.0.0', 0), self.lib)
        thread = threading.Thread(target=listener.serve_forever, daemon=True);thread.start()
        try:
            def request(path, headers=None):
                c = http.client.HTTPConnection('127.0.0.1', listener.server_port, timeout=3)
                c.request('POST' if path == '/v1/list' else 'GET', path,
                          '{}' if path == '/v1/list' else None, headers or {})
                r = c.getresponse();status = r.status;r.read();c.close();return status
            self.assertEqual(request('/health'), 200)
            self.assertEqual(request('/health', {'Host': 'attacker.example'}), 403)
            self.assertEqual(request('/v1/list', {'Content-Type': 'application/json'}), 401)
            self.assertEqual(request('/v1/list', dict(self.auth(), **{'Content-Type': 'application/json'})), 200)
        finally:
            listener.shutdown();listener.server_close();thread.join()

    def test_header_total_deadline(self):
        old=server.Handler.request_deadline_seconds;server.Handler.request_deadline_seconds=.1
        try:
            c=socket.create_connection(('127.0.0.1',self.http.server_port),timeout=2)
            c.sendall(b'GET /health HTTP/1.1\r\nHost: ')
            time.sleep(.18)
            # The server must finish the incomplete request instead of reserving a worker forever.
            data=c.recv(4096);self.assertIn(b'403',data);c.close()
        finally:server.Handler.request_deadline_seconds=old

    def test_file_swap_to_symlink_is_not_served(self):
        path=self.lib.resolve(['第2集.mp4'])['items'][0]['streamPath']
        (self.root/'第2集.mp4').unlink();(self.root/'第2集.mp4').symlink_to(self.base/'outside.mp4')
        self.assertEqual(self.request(path)[0],404)


if __name__=='__main__':unittest.main()
