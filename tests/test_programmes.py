"""Offline matching, consent and LAN contract tests. No household path or real network API."""
import base64
import hashlib
import http.client
import json
from pathlib import Path
import struct
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch
from urllib.parse import unquote

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'mac_library'))
import metadata
import programmes as p
from server import Library, MediaServer


def png(w=960,h=540):
    return b'\x89PNG\r\n\x1a\n'+b'\0'*8+struct.pack('>II',w,h)+b'synthetic header only'*2


def show(name='Example Friends',identifier=71,year=2018,kind='Animation'):
    return {'id':identifier,'name':name,'premiered':str(year)+'-02-02','type':kind,
            'url':'https://www.tvmaze.com/shows/'+str(identifier)+'/example','runtime':15,'genres':['Adventure']}


class ProgrammeTests(unittest.TestCase):
    def test_folder_labels(self):
        for raw,expected in [
            ('布鲁伊 第一季（2018）【中英双语】',('布鲁伊',2018)),
            ('Peppa.Pig.S01.1080p',('Peppa Pig',0)),('Bluey_S01_1080p',('Bluey',0)),
            ('BBC.Yakka.Dee.S01E04.WEB-DL',('Yakka Dee',0)),('萌鸡小队 第1-4季 全套（1080P）',('萌鸡小队',0)),
            ('Bluey (2018).S01.E12 - private episode notes',('Bluey',2018)),
            ('小猪佩奇（英文版）第一季 52集全 HD',('小猪佩奇',0))]:
            self.assertEqual(p.title_query(raw),expected)
        self.assertEqual(p.known('布鲁伊 Bluey')[0],'Bluey')
        self.assertEqual(p.known(p.title_query('01 - BBC-Numberblocks-数字积木')[0])[0],'Numberblocks')
        self.assertIsNone(p.known('Bluey Extended'))
        self.assertIsNone(p.known('Peppa Pig Movie'))

    def test_filtered_values_do_not_leave_computer(self):
        with patch.object(p,'fetch',side_effect=AssertionError('network must not run')):
            for value in ['','../Bluey','/Users/xx/file.mp4','https://example.com','X@host.cn','example.com',
                          '192.168.1.1','PXL_202602031210.mp4','phone','手机传片','私人收藏','家庭视频',
                          'Bluey (1976)','Bluey Minisodes','小猪佩奇 特别版','Bluey the Movie','Bluey 剧场版','a'*300]:
                info,image=p.lookup_programme(value)
                self.assertEqual((info['matchStatus'],image),('review',b''),value)

    def test_official_only_after_real_picture(self):
        expected=png()
        with patch.object(p,'official_art',return_value=expected), patch.object(p,'json_get',side_effect=AssertionError()):
            info,art=p.lookup_programme('布鲁伊 第一季')
            self.assertEqual(art,expected)
            self.assertEqual(info['artSource'],'节目官网横图')
            self.assertEqual(info['artUrl'],'https://www.bluey.tv/')
            self.assertIn('宾果',info['summary'])
        with patch.object(p,'official_art',return_value=b''),patch.object(p,'_search',return_value=[show('Bluey')]),patch.object(p,'tvmaze_art',return_value=(png(),True)):
            info,art=p.lookup_programme('Bluey')
            self.assertEqual(info['artSource'],'TVmaze 横图')
            self.assertIn('tvmaze.com',info['artUrl'])

    def test_published_page_discovery_not_arbitrary_urls(self):
        html=b'<meta property="og:image" content="https://www.bluey.tv/header.jpg"><meta property="og:image" content="https://invalid.test/icon.png">'
        self.assertEqual(p.candidate_images('https://www.bluey.tv/',html),['https://www.bluey.tv/header.jpg'])
        self.assertEqual(p.candidate_images('http://localhost/',html),[])
        self.assertEqual(p.candidate_images('https://www.cbeebies.com/shows/../../',html),[])
        for url in ['http://api.tvmaze.com','https://api.tvmaze.com.evil.invalid/','https://name@api.tvmaze.com/',
                    'https://api.tvmaze.com:8443/','https://127.0.0.1/','https://api.tvmaze.com\\@evil.invalid','file:///secret']:
            with self.assertRaises(ValueError):p.fetch(url,{p.TV},5)
        self.assertEqual(p.fit_image(b'<svg>'),b'')
        self.assertEqual(p.fit_image(png(5000,5000)),b'')
        self.assertEqual(p.fit_image(png(200,500)),b'')
        self.assertEqual(p.fit_image(png()),png())

    def test_provider_directory_exact_title(self):
        html=b'<a href="/parents/shows/forest" class="card card--center"><span class="card__title">Forest &amp; Friends</span></a>'
        self.assertEqual(p.directory_links(p.PBS,html),[('Forest & Friends',p.PBS+'/forest')])
        self.assertEqual(p.directory_links(p.PBS,html.replace(b'/parents/shows/forest',b'//evil.invalid/')),[])
        with patch.object(p,'_directory',return_value={'forestfriends':{p.PBS+'/forest'}}),patch.object(p,'fetch',side_effect=[
             b'<meta property="og:image" content="https://image.pbskids.org/pbs-kids-infra/global/mezzanines/forest.jpg?resize=600x">',png()]):
            self.assertEqual(p.directory_art('Unrelated'),(b'',''))
            self.assertEqual(p.directory_art('Forest & Friends'),(png(),p.PBS+'/forest'))

    def test_exact_type_and_year_no_guess(self):
        rows=[{'show':show()},{'show':show(identifier=72,year=2022)},{'show':show('Example Friends Reloaded',3)},
              {'show':show(identifier=80,kind='Scripted')},{'show':dict(show(identifier=85),genres=['Horror'])}]
        with patch.object(p,'json_get',return_value=rows),patch.object(p,'wiki_info',return_value={}),patch.object(p,'directory_art',return_value=(b'','')),patch.object(p,'tvmaze_art',return_value=(png(),True)) as image:
            r,art=p.lookup_programme('Example Friends')
            self.assertEqual(r.get('years'),['2018','2022'])
            self.assertEqual((r['matchStatus'],art),('review',b''));image.assert_not_called()
            r,art=p.lookup_programme('Example Friends (2022)')
            self.assertEqual(r['tvmazeId'],72);self.assertIn('基本资料',r['source']);self.assertIn('2022',r['summary'])
            self.assertEqual(p.lookup_programme('Unknown Friends')[0]['matchStatus'],'none')
            self.assertEqual(p.lookup_programme('Example Friends (2023)')[0]['matchStatus'],'none')
            self.assertEqual(image.call_count,1)

    def test_cross_language_accepts_animation_only(self):
        page={'title':'森林朋友','pageid':678,'extract':'《森林朋友》是一部儿童动画。故事讲述几位伙伴在森林中快乐探险的经历。',
              'langlinks':[{'lang':'en','title':'Forest Friends (TV series)'}]}
        english={'title':'Forest Friends (TV series)','langlinks':[{'lang':'zh','title':'森林朋友'}]}
        with patch.object(p,'_page',side_effect=[[english],[page]]):
            r=p.wiki_info('Forest Friends','Forest Friends',0)
            self.assertEqual(r['english'],'Forest Friends');self.assertIn('故事',r['summary'])
            self.assertEqual(r['sourceUrl'],'https://zh.wikipedia.org/?curid=678')
        with patch.object(p,'_page',return_value=[dict(page,extract='地名，属于某条河流的一个小镇。')]):
            self.assertEqual(p.wiki_info('森林朋友','',0),{})
        with patch.object(p,'_page',return_value=[dict(page,extract='这是一部动画电影，讲述了一个故事。')]):
            self.assertEqual(p.wiki_info('森林朋友','',0),{})

    def test_tvmaze_poster_fallback(self):
        q=show();q['image']={'medium':'https://static.tvmaze.com/example.jpg'}
        with patch.object(p,'json_get',side_effect=OSError()),patch.object(p,'fetch',return_value=png(180,260)):
            art,wide=p.tvmaze_art(q)
            self.assertFalse(wide);self.assertEqual(art,png(180,260))


class ServerTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.base=Path(self.tmp.name)
        self.root=self.base/'movies'
        self.folder=self.root/'Household-private'/'Bluey (2018)'
        video=self.folder/'Season 1'/'personal-notes.mp4'
        video.parent.mkdir(parents=True);video.write_bytes(b'not media')
        self.relative=video.relative_to(self.root).as_posix()
        self.lib=Library(self.root,self.base/'settings.json')

    def tearDown(self):
        self.tmp.cleanup()

    def test_local_first_including_parent_across_seasons(self):
        (self.folder/'poster.png').write_bytes(png())
        with patch.object(p,'fetch',side_effect=AssertionError('local and authored text available')):
            r=metadata.expanded(self.lib,self.relative)
            self.assertEqual(r['title'],'Bluey');self.assertEqual(r['artSource'],'同文件夹封面')
            self.assertTrue(r['wide']);self.assertTrue(r['summary'])
        # A changed local poster has a new cache key.
        (self.folder/'poster.png').write_bytes(png(500,700))
        self.assertFalse(metadata.expanded(self.lib,self.relative)['wide'])

    def test_no_paths_on_wire_and_distinct_cache(self):
        urls=[]
        def capture(url,hosts,maximum,**kwargs):
            urls.append(unquote(url))
            if url=='https://www.bluey.tv/':return b'<meta property="og:image" content="https://www.bluey.tv/test.jpg">'
            if url=='https://www.bluey.tv/test.jpg':return png()
            raise AssertionError(url)
        with patch.object(p,'fetch',side_effect=capture):
            r=metadata.expanded(self.lib,self.relative)
            self.assertEqual(r['metadataVersion'],2)
            self.assertEqual(base64.b64decode(r['posterBase64']),png())
            self.assertEqual(r,metadata.expanded(self.lib,self.relative))
            self.assertEqual(len(urls),2)
            self.assertFalse(any(x in str(urls) for x in ['Household','personal','token','Season','secret']))
        with patch.object(metadata,'frame',return_value=b''):
            self.assertFalse(metadata.enrich(self.lib,self.relative,online=False)['matched'])
        with self.assertRaises((ValueError,PermissionError,OSError)):metadata.expanded(self.lib,'../secret.mp4')

    def test_transient_failure_is_never_negative_cached(self):
        with patch.object(p,'fetch',side_effect=OSError()):
            bad=metadata.expanded(self.lib,query='Example Friends')
            self.assertTrue(bad['lookupUnavailable']);self.assertEqual(bad['matchStatus'],'temporary')
        with patch.object(p,'_search',return_value=[show()]) as hit,patch.object(p,'wiki_info',return_value={}),patch.object(p,'directory_art',return_value=(b'','')),patch.object(p,'tvmaze_art',return_value=(png(),True)):
            good=metadata.expanded(self.lib,query='Example Friends')
            self.assertTrue(good['matched']);hit.assert_called_once()
        self.assertEqual(metadata.expanded(self.lib,query='Example Friends'),good)

    def test_lan_requires_pairing_and_both_permissions(self):
        server=MediaServer(('127.0.0.1',0),self.lib)
        thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
        def send(online=True,expanded=True,authorization=True):
            conn=http.client.HTTPConnection(*server.server_address,timeout=4)
            headers={'Content-Type':'application/json'}
            if authorization:headers['Authorization']='Bearer '+self.lib.config['access']
            try:
                conn.request('POST','/v1/metadata',json.dumps(dict(query='Bluey',online=online,expanded=expanded)),headers)
                resp=conn.getresponse();return resp.status,json.loads(resp.read())
            finally:conn.close()
        try:
            with patch.object(p,'official_art',return_value=png()) as calls:
                self.assertEqual(send(authorization=False)[0],401)
                self.assertEqual(send(online=False)[0],400)
                self.assertEqual(send(expanded=False)[0],400)
                calls.assert_not_called()
                code,data=send()
                self.assertEqual(code,200);self.assertEqual(data['metadataVersion'],2);calls.assert_called_once()
        finally:server.shutdown();server.server_close();thread.join()


if __name__=='__main__':unittest.main()
