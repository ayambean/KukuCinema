from unittest.mock import patch
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'mac_library'))
from media_tools import chapter_marks, ffmpeg_path, ffprobe_path, thumbnail, _metadata_chapters
from server import Library

def fixture(folder):
    metadata=folder/'marks.txt'
    metadata.write_text(';FFMETADATA1\n'+''.join(
        f'[CHAPTER]\nTIMEBASE=1/1000\nSTART={i*3000}\nEND={3000+i*3000}\ntitle={title}\n'
        for i,title in enumerate(['清晨','小雨','天空'])),encoding='utf-8')
    movie=folder/'chapters.mp4'
    subprocess.run([ffmpeg_path(),'-v','error','-f','lavfi','-i','testsrc2=size=640x360:rate=24:duration=9',
        '-i',str(metadata),'-map','0:v','-map_chapters','1','-an','-c:v','mpeg4','-b:v','1600k','-g','30','-y',str(movie)],check=True)
    return movie

class Chapters(unittest.TestCase):
    def test_ffmetadata_units(self):
        raw=b'[CHAPTER]\nTIMEBASE=1/90000\nSTART=315000\ntitle=alpha\\=beta\n'
        self.assertEqual(_metadata_chapters(raw),[{'start_time':3.5,'tags':{'title':'alpha=beta'}}])
        with self.assertRaises(ValueError):_metadata_chapters(b'[CHAPTER]\nTIMEBASE=3/0\nSTART=1\n')
        with self.assertRaises(ValueError):_metadata_chapters(b'[CHAPTER]\nSTART=12\n'*201)

    @unittest.skipUnless(ffmpeg_path(),'requires ffmpeg')
    @patch('media_tools.ffprobe_path',return_value=None)
    def test_ffmpeg_without_ffprobe(self,probe):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)/'movies';root.mkdir();movie=fixture(root)
            lib=Library(root,Path(d)/'config.json')
            self.assertEqual(chapter_marks(lib,movie.name)['cuts'],
                             [{'title':t,'startMs':i*3000} for i,t in enumerate(['清晨','小雨','天空'])])


    @unittest.skipUnless(ffmpeg_path() and ffprobe_path(),'requires ffmpeg and ffprobe')
    def test_read_only_scope_and_preview(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)/'movies';root.mkdir();movie=fixture(root);old=movie.read_bytes()
            lib=Library(root,Path(d)/'config.json')
            chapters=chapter_marks(lib,movie.name)['cuts']
            self.assertEqual(chapters,[{'title':t,'startMs':i*3000} for i,t in enumerate(['清晨','小雨','天空'])])
            self.assertNotEqual(thumbnail(lib,movie.name,1500),thumbnail(lib,movie.name,4500))
            self.assertEqual(movie.read_bytes(),old)
            with self.assertRaises(Exception):chapter_marks(lib,'../out.mp4')
            with self.assertRaises(ValueError):thumbnail(lib,movie.name,-2)

if __name__=='__main__':unittest.main()
