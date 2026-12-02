import hashlib, json, os, sys, tempfile, unittest
from pathlib import Path
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'desktop'))
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'mac_library'))
from tv_profiles import profile,SYSTEMS,BRANDS,catalog
from windows_service import task_xml,validate_task,DESCRIPTION
from windows_install import install,verify
from media_fs import valid_windows_parts,file_object
import engine, windows_service

class CrossPlatformTest(unittest.TestCase):
 def test_brand_does_not_override_actual_system(self):
  for brand in BRANDS[:-1]:
   self.assertTrue(profile(brand,SYSTEMS[0])['supported'])
   for system in SYSTEMS[1:]:self.assertFalse(profile(brand,system)['supported'])
  self.assertFalse(profile('三星')['supported'])
  self.assertEqual(profile('创维')['brand'],'创维 / 酷开')
 def test_guidance_requires_system_confirmation_and_explains_both_pair_codes(self):
  data=catalog()
  for brand in data['brands']:
   self.assertFalse(profile(brand)['supported'])
   for system in SYSTEMS:
    guide=data['guides'][brand][system]
    self.assertEqual(len(guide['steps']),4)
    self.assertIn('两个配对码不同',guide['text'])
    self.assertIn('不需要开启 ADB',guide['text'])
    if system not in [SYSTEMS[0],SYSTEMS[1]]:self.assertIn('不能直接安装',guide['status'])
 def test_windows_reserved_devices_ads_and_ambiguous_paths(self):
  for name in ['CON.mp4','LPT1.mkv','NUL','COM¹.mp4','film.mp4:stream','film.mp4.','folder ','a?b.mp4']:
   with self.subTest(name=name),self.assertRaises(ValueError):valid_windows_parts([name])
  valid_windows_parts(['第一季','01 Hello world.mp4'])
 def test_scheduler_no_password_no_elevation_and_quoted_path(self):
  exe=Path('C:/Users/儿童 & 家长/Programs/KukuCinema/runtime/pythonw.exe')
  entry=Path('C:/Users/儿童 & 家长/Programs/KukuCinema/desktop/engine.py');sid='S-1-5-21-1234'
  xml=task_xml(exe,entry,sid)
  self.assertEqual(validate_task(xml,exe,entry,sid),xml)
  self.assertIn('InteractiveToken',xml);self.assertIn('LeastPrivilege',xml)
  self.assertNotIn('Password',xml);self.assertIn('&amp;',xml)
  for mutated in [xml.replace(DESCRIPTION,'different'),xml.replace('pythonw.exe','unrelated.exe'),xml.replace('S-1-5-21-1234','S-1-5-21-999')]:
   with self.assertRaises(ValueError):validate_task(mutated,exe,entry,sid)
 def test_windows_copy_install_integrity_idempotence_and_old_files(self):
  with tempfile.TemporaryDirectory() as directory:
   base=Path(directory);source=base/'source';source.mkdir();(source/'desktop').mkdir();(source/'desktop/a.py').write_bytes(b'approved')
   manifest={'files':{'desktop/a.py':hashlib.sha256(b'approved').hexdigest()},'version':'test'}
   (source/'PACKAGE.json').write_text(json.dumps(manifest))
   (source/'private-family.json').write_text('must never copy')
   dest=base/'Programs/影院';install(source,dest);self.assertFalse((dest/'private-family.json').exists())
   self.assertEqual(install(source,dest),dest)
   (source/'desktop/a.py').write_bytes(b'tampered')
   with self.assertRaises(ValueError):install(source,base/'different')
   self.assertEqual((dest/'desktop/a.py').read_bytes(),b'approved')
 def test_file_object_closes_fd_on_failure(self):
  with tempfile.TemporaryDirectory() as directory:
   p=Path(directory)/'video.mp4';p.write_bytes(b'abc');fd=os.open(p,os.O_RDONLY)
   with self.assertRaises(RuntimeError):
    with file_object(fd) as f:self.assertEqual(f.read(),b'abc');raise RuntimeError()
   with self.assertRaises(OSError):os.fstat(fd)

class WindowsTransactionTest(unittest.TestCase):
 def setUp(self):
  from unittest.mock import MagicMock
  self.tmp=tempfile.TemporaryDirectory();self.base=Path(self.tmp.name);self.root=self.base/'movies';self.root.mkdir()
  self.data=self.base/'data';self.data.mkdir();self.config=self.data/'mac-library.json';self.settings=self.data/'deployment.json'
  self.task=MagicMock();self.task.existing.return_value=None;self.task.user='S-1-5-21-123';self.task.exe=self.base/'pythonw.exe';self.task.entry=self.base/'engine.py'
  self.patches=[patch.object(engine,'DATA',self.data),patch.object(engine,'CONFIG',self.config),patch.object(engine,'SETTINGS',self.settings),
   patch.object(engine,'ports_available'),patch.object(windows_service,'Task',return_value=self.task),patch.object(windows_service,'protect_data'),
   patch.object(windows_service.time,'sleep'),patch.object(windows_service,'status',return_value={'running':True})]
  for p in self.patches:p.start()
 def tearDown(self):
  for p in reversed(self.patches):p.stop()
  self.tmp.cleanup()
 def configure(self,tv='192.168.1.10'):
  return windows_service.configure(self.root,tv,'auto','TCL','',SYSTEMS[0])
 def test_task_start_failure_restores_old_credentials_and_config(self):
  with patch.object(engine,'health',return_value=True):self.configure()
  before=[p.read_bytes() for p in [self.config,self.settings]]
  self.task.existing.return_value='old-task-xml';self.task.register.reset_mock()
  with patch.object(engine,'health',side_effect=[True]+[False]*30):
   with self.assertRaises(ValueError):self.configure('192.168.1.99')
  self.assertEqual([p.read_bytes() for p in [self.config,self.settings]],before)
  self.task.register.assert_called_with('old-task-xml');self.task.delete.assert_called_once()
 def test_fresh_failure_leaves_no_credentials_or_task(self):
  with patch.object(engine,'health',return_value=False):
   with self.assertRaises(ValueError):self.configure()
  self.assertFalse(self.config.exists());self.assertFalse(self.settings.exists());self.task.delete.assert_called_once()
 def test_foreign_task_is_never_stopped(self):
  self.task.existing.side_effect=ValueError('foreign task')
  with self.assertRaises(ValueError):self.configure()
  self.task.stop.assert_not_called();self.assertFalse(self.config.exists())

@unittest.skipUnless(os.name=='nt','requires native Windows handles')
class WindowsNativeTest(unittest.TestCase):
 def test_native_handles_listing_stream_and_rename_guard(self):
  from server import Library
  import media_fs
  with tempfile.TemporaryDirectory() as directory:
   base=Path(directory);root=base/'动画';root.mkdir();season=root/'第一季';season.mkdir();video=season/'第1集.mp4';video.write_bytes(b'0123456789')
   lib=Library(root,base/'private/library.json')
   self.assertEqual(lib.listing('')['entries'][0]['name'],'第一季')
   fd=lib.open_path('第一季/第1集.mp4')
   try:
    self.assertEqual(os.read(fd,3),b'012')
    with self.assertRaises(OSError):season.rename(root/'moved')
    self.assertTrue(media_fs.media_input(fd)[0].endswith('第1集.mp4'))
   finally:media_fs.close(fd)
   season.rename(root/'moved')
   for name in ['moved/第1集.mp4:secret','CON.mp4','../secret.mp4']:
    with self.assertRaises(ValueError):lib.open_path(name)
 def test_native_junction_outside_root_rejected(self):
  from server import Library
  import subprocess
  with tempfile.TemporaryDirectory() as directory:
   base=Path(directory);root=base/'movies';root.mkdir();outside=base/'outside';outside.mkdir();(outside/'secret.mp4').write_bytes(b'secret')
   junction=root/'escape'
   subprocess.run(['cmd.exe','/d','/c','mklink','/J',str(junction),str(outside)],check=True,capture_output=True)
   try:
    lib=Library(root,base/'private/library.json')
    self.assertEqual(lib.listing('')['entries'],[])
    with self.assertRaises(ValueError):lib.open_path('escape/secret.mp4')
   finally:junction.rmdir()

if __name__=='__main__':unittest.main()
