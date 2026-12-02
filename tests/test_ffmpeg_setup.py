import os,subprocess,sys,tempfile,unittest
from pathlib import Path
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'desktop'))
import ffmpeg_setup as f
class FFmpegSetupTest(unittest.TestCase):
 def test_selected_wrong_file_never_silently_falls_back(self):
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/'wrong';p.write_text('test')
   with patch.object(f,'probe',side_effect=ValueError('wrong')),self.assertRaises(ValueError):f.detect(str(p))
 def test_explicit_missing_path_rejected(self):
  with self.assertRaises(ValueError):f.detect('/missing-kuku-ffmpeg')
 def test_detection_continues_after_broken_candidate(self):
  with patch.object(f,'candidates',return_value=iter([Path('/broken'),Path('/good')])),patch.object(f,'probe',side_effect=[OSError('wrong architecture'),'ffmpeg version test']):
   result=f.detect();self.assertEqual(result['ffmpegPath'],'/good');self.assertIn('保存并启动',result['message'])
 def test_missing_program_is_guided_without_changing_config(self):
  with patch.object(f,'candidates',return_value=iter([])):
   result=f.detect();self.assertEqual(result['ffmpegPath'],'');self.assertIn('下载与安装说明',result['message'])
 def test_probe_uses_argument_array_and_rejects_non_ffmpeg(self):
  with patch.object(f.subprocess,'run',return_value=subprocess.CompletedProcess([],0,b'other program')) as run:
   with self.assertRaises(ValueError):f.probe(Path('/a path/ffmpeg'))
   self.assertEqual(run.call_args.args[0],['/a path/ffmpeg','-version']);self.assertEqual(run.call_args.kwargs['timeout'],8)

 @unittest.skipIf(os.name=='nt','symlink creation requires Windows privileges')
 def test_stable_install_link_survives_versioned_binary_path(self):
  with tempfile.TemporaryDirectory() as d:
   base=Path(d);actual=base/'versioned-ffmpeg';actual.write_text('test');link=base/'ffmpeg';link.symlink_to(actual)
   with patch.object(f,'probe',return_value='ffmpeg version test'):
    self.assertEqual(f.detect(str(link))['ffmpegPath'],str(link))
