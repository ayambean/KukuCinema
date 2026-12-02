import json, os, plistlib, subprocess, sys, tempfile, unittest
from pathlib import Path
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'desktop'))
import engine
from server import save_private

class DeploymentTest(unittest.TestCase):
 def setUp(self):
  self.tmp=tempfile.TemporaryDirectory();self.base=Path(self.tmp.name);self.root=self.base/'动画 片';self.root.mkdir()
  self.data=self.base/'data';self.config=self.data/'mac-library.json';self.settings=self.data/'deployment.json';self.plist=self.base/'agents/service.plist'
  self.patches=[patch.object(engine,'DATA',self.data),patch.object(engine,'CONFIG',self.config),patch.object(engine,'SETTINGS',self.settings),patch.object(engine,'PLIST',self.plist),patch.object(engine,'current_executable',return_value='/Applications/酷酷影院.app/Contents/Resources/engine/kuku-service'),patch.object(engine,'lan_address',return_value='192.168.1.5'),patch.object(engine,'parent_hostname',return_value='test-mac.local')]
  for p in self.patches:p.start()
 def tearDown(self):
  for p in reversed(self.patches):p.stop()
  self.tmp.cleanup()
 def test_ipv4_rejects_public_loopback_commands_and_urls(self):
  self.assertEqual(engine.ipv4('192.168.1.20'),'192.168.1.20')
  for bad in ['127.0.0.1','8.8.8.8','0.0.0.0','::1','http://192.168.1.20','192.168.1.1; touch /tmp/x','localhost']:
   with self.assertRaises(ValueError):engine.ipv4(bad)
 def test_fresh_configuration_and_repeat_keep_pairing_identity(self):
  with patch.object(engine,'ports_available'),patch.object(engine,'health',return_value=True),patch.object(engine,'command',return_value=subprocess.CompletedProcess([],0)):
   first=engine.configure(str(self.root),'192.168.1.20','auto','TCL',system=engine.SYSTEMS[0])
   self.assertTrue(first['running']);self.assertEqual(len(first['pairCode']),10)
   token=json.loads(self.config.read_text())['access']
   engine.configure(str(self.root),'192.168.1.21','auto','索尼',system=engine.SYSTEMS[0])
   self.assertEqual(json.loads(self.config.read_text())['access'],token)
   self.assertEqual(json.loads(self.settings.read_text())['tv'],'192.168.1.21')
   self.assertEqual(self.data.stat().st_mode&0o777,0o700)
   self.assertEqual(self.config.stat().st_mode&0o777,0o600)
   self.assertEqual(plistlib.loads(self.plist.read_bytes())['ProgramArguments'][1],'serve')
 def test_port_conflict_does_not_stop_unrelated_service_or_write_data(self):
  with patch.object(engine,'ports_available',side_effect=ValueError('busy')),patch.object(engine,'command') as command:
   with self.assertRaises(ValueError):engine.configure(str(self.root),'','auto','TCL',system=engine.SYSTEMS[0])
   command.assert_not_called();self.assertFalse(self.config.exists());self.assertFalse(self.plist.exists())
 def test_failed_launch_restores_configuration(self):
  with patch.object(engine,'ports_available'),patch.object(engine,'health',return_value=True),patch.object(engine,'command',return_value=subprocess.CompletedProcess([],0)):
   engine.configure(str(self.root),'192.168.1.20','auto','TCL',system=engine.SYSTEMS[0])
  before=[p.read_bytes() for p in [self.config,self.settings,self.plist]]
  def command(*args,**kwargs):
   if 'bootstrap' in args and kwargs.get('check',True):raise subprocess.CalledProcessError(1,args)
   return subprocess.CompletedProcess(args,0)
  with patch.object(engine,'ports_available'),patch.object(engine,'command',side_effect=command):
   with self.assertRaises(subprocess.CalledProcessError):engine.configure(str(self.root),'192.168.1.99','auto','索尼',system=engine.SYSTEMS[0])
  self.assertEqual([p.read_bytes() for p in [self.config,self.settings,self.plist]],before)
 def test_rejects_non_android_brand_and_wrong_computer_ip(self):
  with self.assertRaises(ValueError):engine.configure(str(self.root),'','auto',engine.BRANDS[-1])
  with patch.object(engine.socket.socket,'bind',side_effect=OSError()):
   with self.assertRaises(ValueError):engine.local_ip('192.168.1.250')
 def test_uninstall_preserves_movie_and_private_data(self):
  with patch.object(engine,'ports_available'),patch.object(engine,'health',return_value=True),patch.object(engine,'command',return_value=subprocess.CompletedProcess([],0)):
   engine.configure(str(self.root),'','auto','TCL',system=engine.SYSTEMS[0]);movie=self.root/'sample.mp4';movie.write_bytes(b'movie')
   engine.lifecycle('uninstall')
  self.assertFalse(self.plist.exists());self.assertTrue(self.config.exists());self.assertEqual(movie.read_bytes(),b'movie')
 def test_atomic_private_write_does_not_follow_old_temp_symlink(self):
  self.data.mkdir();victim=self.base/'untouched';victim.write_text('keep')
  self.config.with_suffix('.new').symlink_to(victim)
  save_private(self.config,{'test':1})
  self.assertEqual(victim.read_text(),'keep');self.assertEqual(self.config.stat().st_mode&0o777,0o600)
