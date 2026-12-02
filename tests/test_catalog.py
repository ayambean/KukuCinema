import json
import sys
from pathlib import Path
import tempfile
import time
import unittest
from types import SimpleNamespace
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'mac_library'))
from catalog import Catalog, identity
from server import Library

class CatalogTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.base=Path(self.temp.name);self.root=self.base/'movies';self.root.mkdir()
        for path in ['Story/Season 1/02.mp4','Story/Season 1/01.mp4','Story/Season 2/01.mp4']:
            p=self.root/path;p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(b'fixture')
        (self.base/'outside.mp4').write_bytes(b'private');(self.root/'escape.mp4').symlink_to(self.base/'outside.mp4')
        (self.root/'.hidden.mp4').write_bytes(b'hidden');self.lib=Library(self.root,self.base/'config.json');self.catalog=Catalog(self.lib);self.catalog.executable='/test/ffprobe'
    def tearDown(self):self.temp.cleanup()
    def test_identity(self):
        self.assertEqual(identity('Story/Season 2/01.mp4'),('Story',2))
        self.assertEqual(identity('Story.S01/01.mp4'),('Story',1))
        self.assertEqual(identity('Story.Season.2【20集全】/01.mp4'),('Story',2))
        self.assertEqual(identity('动画/第 3 季/01.mp4'),('动画',3))
    def test_chinese_seasons_and_numbered_folders(self):
        self.assertEqual(identity('07. Yakka Dee 第七季（26集全）/E02.mp4'),('Yakka.Dee',7))
        self.assertEqual(identity('Yakka.Dee.Season.6【20集全】/01.mp4'),('Yakka.Dee',6))
        self.assertEqual(identity('动画/第十二季/01.mp4'),('动画',12))
        self.assertEqual(identity('片库甲/Story/Season 2/01.mp4'),('片库甲/Story',2))
        self.assertNotEqual(identity('片库甲/Story/Season 1/01.mp4')[0],identity('片库乙/Story/Season 2/01.mp4')[0])

    def test_real_duration_cache_invalidation_and_unknown(self):
        path='Story/Season 1/01.mp4'
        with patch('catalog.subprocess.run',return_value=SimpleNamespace(stdout=b'{"format":{"duration":"12.345"}}')) as run:
            self.assertEqual(self.catalog.duration(path),12345);self.assertEqual(self.catalog.duration(path),12345);self.assertEqual(run.call_count,1)
            (self.root/path).write_bytes(b'changed fixture');self.assertEqual(self.catalog.duration(path),12345);self.assertEqual(run.call_count,2)
            self.assertIn('-protocol_whitelist',run.call_args.args[0])
        with patch('catalog.subprocess.run',return_value=SimpleNamespace(stdout=b'{"format":{"duration":"NaN"}}',stderr=b'')):
            self.assertIsNone(self.catalog.duration('Story/Season 2/01.mp4'))
    def test_snapshot_and_scope(self):
        with patch.object(self.catalog,'duration',return_value=60000):
            self.catalog.snapshot()
            deadline=time.time()+3
            while self.catalog.running and time.time()<deadline:time.sleep(.01)
        data=self.catalog.snapshot();self.assertFalse(data['scanning']);self.assertEqual(len(data['entries']),3)
        self.assertEqual([e['path'] for e in data['entries']],['Story/Season 1/01.mp4','Story/Season 1/02.mp4','Story/Season 2/01.mp4'])
        self.assertTrue(all(e['groupPath']=='Story' for e in data['entries']));self.assertEqual(sum(e['durationMs'] for e in data['entries']),180000)
        self.assertEqual(self.catalog.cache_path.stat().st_mode&0o777,0o600)

    def test_directory_queue_and_visits_share_one_bound(self):
        calls=[]
        def listing(path):
            calls.append(path)
            return {'truncated':False,'entries':[{'directory':True,'path':(path+'/' if path else '')+str(i)} for i in range(100)]}
        with patch('catalog.MAX_DIRECTORIES',5),patch.object(self.lib,'listing',side_effect=listing):
            catalog=Catalog(self.lib);catalog.scan()
        self.assertLessEqual(len(calls),5)
        self.assertTrue(catalog.result['truncated'])

class LargeCatalogTest(unittest.TestCase):
    def test_ten_thousand_files_paged_and_available_before_probe(self):
        import threading
        with tempfile.TemporaryDirectory() as tmp:
            base=Path(tmp);root=base/'movies';root.mkdir()
            for i in range(10001):(root/('%05d.mp4'%i)).touch()
            lib=Library(root,base/'config.json');catalog=Catalog(lib)
            started=threading.Event();release=threading.Event()
            def slow(path):started.set();release.wait(10);return 60000
            with patch.object(catalog,'duration',side_effect=slow):
                catalog.snapshot();self.assertTrue(started.wait(10))
                first=catalog.snapshot(offset=0);self.assertFalse(first['scanning']);self.assertTrue(first['probing']);self.assertTrue(first['truncated']);self.assertEqual(first['total'],10000)
                found=[];offset=0
                while offset is not None:
                    page=catalog.snapshot(offset=offset);self.assertLessEqual(len(page['entries']),100);self.assertLess(len(json.dumps(page).encode()),1048576);found.extend(e['path'] for e in page['entries']);offset=page['nextOffset']
                self.assertEqual(len(set(found)),10000);self.assertIn('09999.mp4',found)
                folder=[];offset=0
                while offset is not None:
                    page=lib.listing('',offset);folder.extend(e['path'] for e in page['entries']);offset=page['nextOffset']
                self.assertEqual(len(set(folder)),10000)
                release.set()
                deadline=time.time()+10
                while catalog.running and time.time()<deadline:time.sleep(.01)
                self.assertFalse(catalog.running);self.assertEqual(catalog.snapshot(offset=9900)['entries'][-1]['durationMs'],60000)



if __name__=='__main__':unittest.main()
