import importlib.util
import sys
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'mac_library'))
import metadata
from server import Library


class MetadataTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.base=Path(self.temp.name);self.root=self.base/'movies';self.root.mkdir()
        self.folder='Yakka.Dee.Season.1【20集全】';(self.root/self.folder).mkdir();self.relative=self.folder+'/01.Banana.mp4';(self.root/self.relative).write_bytes(b'fixture')
        self.lib=Library(self.root,self.base/'config.json')
    def tearDown(self):self.temp.cleanup()
    def test_clean_names_and_exact_match(self):
        self.assertEqual(metadata.clean_title(self.folder),'Yakka Dee')
        self.assertEqual(metadata.clean_title("Didi's Day 幼儿英语启蒙（0-3岁）31集"),"Didi's Day")
        show={'name':'Yakka Dee!','id':33137,'summary':'<p>Example summary</p>','url':'https://www.tvmaze.com/shows/33137/yakka-dee','image':{'medium':'https://static.tvmaze.com/test.jpg'}}
        with patch.object(metadata,'request_json',return_value=[{'show':show}]),patch.object(metadata,'remote_image',return_value=b'\xff\xd8poster'),patch.object(metadata,'frame') as frame:
            result=metadata.enrich(self.lib,self.relative,online=True)
        self.assertTrue(result['matched']);self.assertEqual(result['title'],'Yakka Dee!');self.assertEqual(result['summary'],'Example summary');frame.assert_not_called()
        with patch.object(metadata,'request_json',side_effect=AssertionError('should be cached')):self.assertEqual(metadata.enrich(self.lib,self.relative,online=True),result)
    def test_unrelated_fuzzy_result_not_applied(self):
        with patch.object(metadata,'request_json',return_value=[{'show':{'name':'Unrelated Show','id':5}}]),patch.object(metadata,'frame',return_value=b'\xff\xd8frame'):
            result=metadata.enrich(self.lib,self.relative,online=True)
        self.assertFalse(result['matched']);self.assertEqual(result['artSource'],'本地视频画面');self.assertEqual(result['title'],'Yakka Dee')
    def test_offline_works_with_local_poster(self):
        (self.root/self.folder/'poster.jpg').write_bytes(b'\xff\xd8local')
        with patch.object(metadata,'request_json',side_effect=OSError('offline')),patch.object(metadata,'frame') as frame:
            result=metadata.enrich(self.lib,self.relative,online=True)
        self.assertEqual(result['artSource'],'同文件夹封面');self.assertTrue(result['lookupUnavailable']);frame.assert_not_called()
    def test_default_is_local_and_cannot_reuse_online_cache(self):
        with patch.object(metadata,'request_json',side_effect=AssertionError('must not send title')),patch.object(metadata,'frame',return_value=b''):
            result=metadata.enrich(self.lib,self.relative)
        self.assertFalse(result['matched']);self.assertEqual(result['source'],'文件夹与文件名')
    def test_redirect_and_host_restrictions(self):
        for url in ['http://api.tvmaze.com/test','https://api.tvmaze.com.evil.test/test','https://user@api.tvmaze.com/test','https://api.tvmaze.com:8443/test']:
            with self.assertRaises(ValueError):metadata.remote_open(url,'api.tvmaze.com')
        with self.assertRaises(ValueError):metadata.NoRedirect().redirect_request(None,None,302,'',{},'http://127.0.0.1/')
    def test_external_poster_symlink_not_read(self):
        (self.base/'outside.jpg').write_bytes(b'\xff\xd8private');(self.root/self.folder/'poster.jpg').symlink_to(self.base/'outside.jpg')
        self.assertEqual(metadata.local_poster(self.lib,self.folder),b'')
        self.assertEqual(metadata.remote_image('http://127.0.0.1/private'),b'')


    def test_metadata_cache_is_bounded(self):
        cache=self.lib.config_path.parent/'metadata';cache.mkdir()
        import os
        for i in range(270):
            f=cache/(str(i)+'.json');f.write_text('{}');os.utime(f,(1,1))
        with patch.object(metadata,'frame',return_value=b''):
            metadata.enrich(self.lib,self.relative)
        self.assertEqual(len(list(cache.glob('*.json'))),256)


if __name__=='__main__':unittest.main()
