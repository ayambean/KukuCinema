import sys,tempfile,unittest,subprocess,os
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'mac_library'))
from server import Library
from media_tools import ffmpeg_path,duration_fd,thumbnail
class MediaToolsTest(unittest.TestCase):
 def test_native_midpoint_thumbnail_cache_and_scope(self):
  with tempfile.TemporaryDirectory() as t:
   base=Path(t);root=base/'movies';root.mkdir();video=root/'sample.mp4'
   subprocess.run([ffmpeg_path(),'-hide_banner','-loglevel','error','-f','lavfi','-i','testsrc2=size=640x360:rate=10:duration=2','-c:v','mpeg4',str(video)],check=True)
   lib=Library(root,base/'library.json');fd=lib.open_path('sample.mp4')
   try:self.assertEqual(duration_fd(fd),2000)
   finally:os.close(fd)
   with ThreadPoolExecutor(2) as pool:results=list(pool.map(lambda _:thumbnail(lib,'sample.mp4'),range(2)))
   self.assertEqual(results[0],results[1]);self.assertTrue(results[0].startswith(b'\xff\xd8'));self.assertLess(len(results[0]),128000);self.assertEqual(thumbnail(lib,'sample.mp4'),results[0]);self.assertEqual(len(list((base/'thumbnail-cache').glob('*.jpg'))),1)
   with self.assertRaises(Exception):thumbnail(lib,'../secret.mp4')
 def test_preview_is_small_silent_local_clip_and_cache_invalidates(self):
  from media_tools import preview_clip
  import time
  with tempfile.TemporaryDirectory() as t:
   base=Path(t);root=base/'movies';root.mkdir();video=root/'sample.mp4'
   subprocess.run([ffmpeg_path(),'-hide_banner','-loglevel','error','-f','lavfi','-i','testsrc2=size=640x360:rate=24:duration=12','-f','lavfi','-i','sine=frequency=440:duration=12','-c:v','mpeg4','-c:a','aac',str(video)],check=True)
   lib=Library(root,base/'library.json');data=preview_clip(lib,'sample.mp4');self.assertLess(len(data),700001);self.assertEqual(data[4:8],b'ftyp')
   self.assertEqual(data,preview_clip(lib,'sample.mp4'));clip=next((base/'preview-cache').glob('*.mp4'));fd=os.open(clip,os.O_RDONLY)
   try:self.assertLessEqual(duration_fd(fd),8050);self.assertGreater(duration_fd(fd),7800)
   finally:os.close(fd)
   info=subprocess.run([ffmpeg_path(),'-hide_banner','-i',str(clip)],stderr=subprocess.PIPE,stdout=subprocess.DEVNULL).stderr.decode()
   self.assertIn('480x270',info);self.assertIn('h264',info);self.assertNotIn('Audio:',info)
   st=video.stat();os.utime(video,ns=(st.st_atime_ns,st.st_mtime_ns+1000000000));preview_clip(lib,'sample.mp4');self.assertEqual(len(list((base/'preview-cache').glob('*.mp4'))),2)
   with self.assertRaises(Exception):preview_clip(lib,'../secret.mp4')
   self.assertFalse(list((base/'preview-cache').glob('*.tmp')))
