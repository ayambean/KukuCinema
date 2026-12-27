"""Optional, title-only children's programme lookups. No credentials, paths or viewing history."""
import html
from html.parser import HTMLParser
import json
import re
import struct
import subprocess
import threading
import time
import unicodedata
from urllib.parse import quote, unquote, urlencode, urlsplit
from urllib.request import Request, build_opener
from http.client import HTTPException
from metadata import NoRedirect, normalized

AGENT = 'KukuCinema/1.6.2 (+https://github.com/ayambean/KukuCinema)'
IMAGE_LIMIT = 384000
WIKI = {'zh.wikipedia.org', 'en.wikipedia.org'}
TV = 'api.tvmaze.com'
IMAGE = 'static.tvmaze.com'
# Identity hints, not a store of artwork. Only exact aliases identify a programme.
# The last column is a short, original family-friendly description, not a site quotation.
BBC='https://www.cbeebies.com/shows/'
SHOWS = (
    ('Bluey','布鲁伊|妙妙犬布麗|妙妙犬布丽|藍色小精靈布魯伊|布魯伊',2018,'https://www.bluey.tv/',
     '小狗布鲁伊和妹妹宾果总能把平常的一天变成新游戏。爸爸妈妈也会一起扮角色、想办法。'),
    ('Peppa Pig','小猪佩奇|小豬佩奇|粉红猪小妹|粉紅豬小妹|粉红猪一家亲|粉紅豬一家親',2004,'https://www.peppapig.com/en-us/',
     '佩奇和弟弟乔治最爱跳泥坑。和猪爸爸、猪妈妈一起，从上学、出游和玩耍中认识身边的世界。'),
    ('PAW Patrol','汪汪队立大功|汪汪隊立大功|汪汪队|狗狗巡逻队',2013,'https://www.pawpatrol.com/en-us',
     '莱德带着各有本领的狗狗在冒险湾执行救援任务。遇到难题，大家分工合作，一起想办法。'),
    ('Hey Duggee','嗨道奇|嗨！道奇|阿奇幼幼园|阿奇幼幼園',2014,BBC+'hey-duggee/',
     '道奇带松鼠小队参加各种活动。画画、做运动、照顾朋友，每学会一项新本领就能收获一枚徽章。'),
    ('Go Jetters','全球探险冲冲冲|冲天小队|地理小超人',2015,BBC+'go-jetters/',
     '跟着小队飞往世界各地，认识山川、城市和著名建筑，在冒险中解开地理难题。'),
    ('Sarah & Duck','Sarah and Duck|莎拉和乖乖鸭|莎拉与乖乖鸭|莎拉和小鸭子',2013,BBC+'sarah-and-duck/',
     '莎拉和她的鸭子朋友最爱仔细观察。一次散步、一场小雨，都可能带来一段奇妙的旅程。'),
    ('In the Night Garden','花园宝宝|花園寶寶|In the Night Garden…',2007,BBC+'in-the-night-garden/',
     '夜色降临，唔西迪西、依古比古和朋友们一起唱歌、玩耍，在温柔的花园故事里互道晚安。'),
    ('Charlie and Lola','Charlie & Lola|查理和劳拉|查理与萝拉',2005,BBC+'charlie-and-lola/',
     '小妹妹劳拉总有新主意。哥哥查理和她一起想象、尝试，解决成长中遇到的小麻烦。'),
    ('Dog Loves Books','爱书小狗|爱看书的狗狗',2020,BBC+'dog-loves-books/',
     '爱读书的小狗和朋友在书店里翻开一本本书，跟着书里的奇遇寻找问题的答案。'),
    ('JoJo & Gran Gran','JoJo and Gran Gran|乔乔和外婆',2020,BBC+'jojo-and-gran-gran/',
     '乔乔和外婆一起逛街、探索自然、拜访邻居，在日常生活里发现四季的变化。'),
    ('Yakka Dee!','Yakka Dee|丫丫英语',2017,BBC+'yakka-dee/',
     '迪迪和小朋友用声音、动作和想象力，一集练习一个日常英语单词。'),
    ('Numberblocks','数字积木|数字积木英语|數字積木',2017,'https://www.blocksuniverse.tv/numberblocks/home?c=1',
     '数字积木可以合起来、分开来，也能排成各种形状。跟着它们一起认识数字、大小和加减法。'),
    ('Alphablocks','字母积木|字母積木',2010,'https://www.blocksuniverse.tv/alphablocks/home',
     '字母小伙伴手拉手，拼出一个个会变成实物的单词。听一听每个字母的声音，试着自己拼读。'),
    ('Colourblocks','色彩积木|颜色积木|顏色積木|Colorblocks',2022,'https://www.blocksuniverse.tv/colourblocks/home',
     '颜色积木为周围的世界添上色彩。跟着它们观察不同的颜色，看看两种颜色相遇时会发生什么。'),
    ('Steve and Maggie','Steve & Maggie|Wow English|Wow English TV|史蒂夫和麦琪',0,'https://steveandmaggie.com/pages/about-us',
     '史蒂夫和喜鹊麦琪一起讲故事、做动作、提问题，邀请你开口练习日常英语。'),
    ('Shaun the Sheep','小羊肖恩|小羊肖恩动画|笑笑羊|小羊肖恩兒童版',2007,'https://www.shaunthesheep.com/the-series/',
     '肖恩带着羊群在农场里偷偷尝试新点子。牧羊犬比泽尔总得在农场主发现前，帮它们收拾闯下的小麻烦。'),
    ('The Fixies','螺丝钉|螺絲釘|螺丝钉小小英雄',2010,'https://animotion.media/thefixies',
     '小小的螺丝钉家族住在各种电器里。从闹钟到冰箱，跟着他们一起看懂日常物品是怎样工作的。'),
    ('Octonauts','The Octonauts|海底小纵队|海底小縱隊',2010,'https://www.octonauts.com/goodies.html',
     '巴克队长和队员们驾驶潜艇巡游海底，帮助遇到困难的动物，探索珊瑚礁和深海里的秘密。'),
    ('Masha and the Bear','玛莎和熊|玛莎与熊|玛莎和大熊|瑪莎與熊|Маша и медведь|Masha & the Bear',2009,'https://animaccord.com/',
     '好奇的玛莎常去森林里找熊朋友。大熊想安静地钓鱼、种菜，玛莎却总把小事变成热闹的冒险。'),
    ('SpongeBob SquarePants','海绵宝宝|海綿寶寶|海绵宝贝',1999,'https://www.nick.com/fan-hub/spongebob-squarepants',
     '住在海底菠萝屋里的海绵宝宝，和好朋友派大星一起在比奇堡探险，把每天的生活过得热热闹闹。'),
    ("Andy's Dino Island","安迪的恐龙岛|安迪的恐龍島|安迪恐龙岛|Andys Dino Island",2026,'https://iview.abc.net.au/show/andy-s-dino-island',
     '安迪和珍来到史前恐龙岛，寻找走失的小恐龙。他们一路追踪线索，近距离观察各种恐龙，发现岛上藏着的秘密。'),
)
# Other trusted bilingual titles still pass through normal year/type/ambiguity checks.
ALIASES = {
    '大红狗克里弗':'Clifford the Big Red Dog','亚瑟小子':'Arthur','动物兄弟':'Wild Kratts',
    '丹尼尔老虎的邻居们':"Daniel Tiger's Neighborhood",'小老虎丹尼尔':"Daniel Tiger's Neighborhood",
    '芝麻街':'Sesame Street','自然猫':'Nature Cat','超能小怪兽':'Super Monsters',
    '爱探险的朵拉':'Dora the Explorer',
    '米奇妙妙屋':'Mickey Mouse Clubhouse',
    '小马宝莉友谊就是魔法':'My Little Pony: Friendship Is Magic','瑞奇宝宝':'BabyRiki',
    '小企鹅波鲁鲁':'Pororo the Little Penguin',
    '托马斯和他的朋友们':'Thomas & Friends','超级飞侠':'Super Wings','睡衣小英雄':'PJ Masks',
    '我的小马驹友谊大魔法':'My Little Pony: Friendship Is Magic',
    '小公主苏菲亚':'Sofia the First','朵拉和朋友们':'Dora and Friends: Into the City!',
    '小猪威比':'Wibbly Pig','恐龙列车':'Dinosaur Train',
    '好奇的乔治':'Curious George','小熊维尼历险记':'The New Adventures of Winnie the Pooh',
    '小鼠波波':'Maisy','天线宝宝':'Teletubbies','小猪奥莉薇':'Olivia','超级宝贝JOJO':'Super JoJo',
}
_ART_HOSTS={'www.bluey.tv','www.peppapig.com','assets-us-01.kc-usercontent.com','www.pawpatrol.com',
            'images.ctfassets.net','www.cbeebies.com','www.blocksuniverse.tv','static.wixstatic.com',
            'steveandmaggie.com','cdn.shopify.com','cdn.prod.website-files.com','www.shaunthesheep.com','static.tildacdn.net',
            'www.octonauts.com','animaccord.com','assets.nick.com','cdn.iview.abc.net.au',IMAGE}
_PAGES={s[3] for s in SHOWS}
_ALIAS={normalized(k):v for k,v in ALIASES.items()}
_SPECIAL=re.compile(r'(?i)(?<![a-z])(?:specials?|movie|minisodes?|shorts?|songs?)(?![a-z])|特别篇|特别版|电影|番外|儿歌|儿樂|外传|剧场版')
_ANIM=re.compile(r'动画|卡通|儿童剧|儿童电视|儿童节目|学龄前|木偶剧')
_IGNORED={'未分类视频','未分类','手机传片','本地视频','视频','动画','动画片','动漫','儿童动画','儿童动画片','中文','英文','英语','儿童','合集','电影','下载','照片','根目录','movies','kids','series','season','videos','video','cartoons','animation','download','downloads','dcim','camera','phone','tv','tvshows','media','usb','family','private','个人','家庭','私人','本地片库'}
_RATE_LOCK=threading.Lock()
_LAST={}
_BUDGET=threading.local()


def title_query(value):
    """Return a clean series label and optional first-release year, never a path or a URL."""
    if not isinstance(value,str) or len(value)>260:return '',0
    value=unicodedata.normalize('NFKC',value).strip()
    if re.search(r'[/\\@?#=%\x00-\x1f]|://|(?:^|\s)(?:www\.|file:)|\.(?:com|org|cn|net|io|xyz)(?:\s|$)|\d{7,}|(?:\d+\.){3}\d+',value,re.I):return '',0
    # Keep the series part of an episode filename, never query the trailing episode notes.
    value=re.split(r'(?i)(?<![a-z])s\d{1,3}[ ._-]*e\d{1,4}(?!\d)|第\s*[零〇一二三四五六七八九十百0-9]+\s*[集话]\s*[:： \-]',value)[0]
    years=re.findall(r'(?<!\d)((?:19|20)\d{2})(?!\d)',value)
    year=int(years[0]) if len(set(years))==1 else 0
    def bracket(m):
        text=m.group(1)
        return ' '+text+' ' if _SPECIAL.search(text) or re.fullmatch(r'(?:19|20)\d{2}',text) else ' '
    value=re.sub(r'[\[【(]([^\]】)]{0,100})[\]】)]',bracket,value)
    if year and normalized(value)!=str(year):value=value.replace(str(year),' ')
    value=re.sub(r'(?i)\.(?:mp4|mkv|avi|wmv|m4v|mov|webm|ts)$','',value)
    value=value.replace('_',' ')
    value=re.sub(r'(?i)^(?:\d{1,3}[ .、-]+)?(?:(?:BBC|CBeebies|Netflix|Disney|Nickelodeon)[ .-]+)?','',value)
    value=re.sub(r'(?i)\b(?:HD|UHD|HDR|HEVC|H[ .]?26[45]|AAC|FHD|Blu-ray|WEBRip)\b|第?\d{1,2}\s*[-至]\s*\d{1,2}\s*季|全套',' ',value)
    value=re.sub(r'(?i)(?:第[零〇一二三四五六七八九十百0-9 \-至到]+[季集话]|(?:\b|(?<=[\u3400-\u9fff_]))(?:season[ ._-]*\d{1,3}|s\d{1,3}(?:[ ._-]*e\d{1,4})?|ep?\d{1,4})(?!\w)|全?\s*\d{1,4}\s*集(?:全)?|[1-9]\d*\s*-\s*\d+\s*岁)',' ',value)
    value=re.sub(r'(?i)(?:幼儿英语启蒙|少儿英语启蒙|英语启蒙|英语学习|中文配音|英语原声|纯英文版|中英双语|中英字幕|双语字幕|中英双字|中英文版|英文版|中文版|国语版|英文原版|原声版|普通话版|全集|合集|高清版?|完整版|无字幕|带字幕|超清|蓝光|完结|(?:2160|1080|720|480)[pi]|[48]k|x26[45]|WEB[ ._-]?DL|BluRay)',' ',value)
    value=re.sub(r'[._]+',' ',value)
    value=' '.join(value.split()).strip(' -–—:：|、,，')
    token=normalized(value)
    if not 2<=len(token)<=80 or token.isdigit() or token in _IGNORED or len(value)>100:return '',0
    if re.match(r'(?i)^(?:img|vid|dsc|mvimg|mmexport|screenshot|pxl|wx|wechat|mov)[ _-]*\d+',value):return '',0
    if re.search(r'家庭录像|家庭视频|私人|生日纪念|个人收藏|相机胶卷|学校活动|全家福|身份证|电话号码|密码|住址|手机号|网盘|加微|资源群|下载地址|公众号|加群|二维码|手机录像',value):return '',0
    if re.search(r'(?i)\b(?:private|family videos?|home videos?|photos?|password|token|address|vacation|birthday party)\b',value):return '',0
    return value,year


def known(title):
    key=normalized(title)
    for item in SHOWS:
        names=[item[0],*item[1].split('|')]
        keys={normalized(n) for n in names}
        if key in keys:return item
        # Bilingual folders may contain the same series title twice, in either order.
        if any(key==a+b for a in keys for b in keys if a!=b):return item
    return None


def safe_url(url,hosts):
    if not isinstance(url,str) or len(url)>2000 or re.search(r'[\s\\\x00-\x1f]',url):return False
    try:
        p=urlsplit(url)
        return p.scheme=='https' and p.hostname in hosts and p.netloc in (p.hostname,p.hostname+':443') and not p.fragment
    except (ValueError,TypeError):return False


def fetch(url,hosts,maximum,timeout=4):
    if not safe_url(url,hosts):raise ValueError('Unapproved programme source')
    host=urlsplit(url).hostname
    with _RATE_LOCK:
        pause=(.58 if host==TV else .35 if host in WIKI else .2)-(time.monotonic()-_LAST.get(host,0))
        if pause>0:time.sleep(pause)
        _LAST[host]=time.monotonic()
    time_left=getattr(_BUDGET,'end',float('inf'))-time.monotonic()
    if time_left<.5:raise TimeoutError('Programme lookup deadline')
    timeout=min(timeout,time_left)
    request=Request(url,headers={'User-Agent':AGENT,'Accept-Encoding':'identity'})
    with build_opener(NoRedirect).open(request,timeout=timeout) as response:
        if response.getcode()!=200:raise OSError('Programme lookup unavailable')
        payload=bytearray()
        while len(payload)<=maximum:
            if time.monotonic()>getattr(_BUDGET,'end',float('inf')):raise TimeoutError('Programme lookup deadline')
            block=response.read1(min(65536,maximum+1-len(payload)))
            if not block:break
            payload.extend(block)
    if len(payload)>maximum:raise ValueError('Programme response too large')
    return bytes(payload)


def json_get(url):
    return json.loads(fetch(url,WIKI|{TV},2000000))


def _page(language,titles):
    other='zh' if language=='en' else 'en'
    params={'action':'query','format':'json','formatversion':2,'redirects':1,'lllang':other,
            'prop':'langlinks|pageprops','ppprop':'disambiguation','titles':'|'.join(titles)}
    if language=='zh':
        params.update(prop='extracts|langlinks|pageprops',exintro=1,explaintext=1,exchars=660,exlimit=len(titles),converttitles=1,variant='zh-cn')
    result=json_get('https://'+language+'.wikipedia.org/w/api.php?'+urlencode(params,quote_via=quote))
    if not isinstance(result,dict) or 'error' in result:raise ValueError('Wikipedia not available')
    return [p for p in result.get('query',{}).get('pages',[]) if p.get('pageid',0)>0 and 'disambiguation' not in p.get('pageprops',{})]


def _english(title):
    return normalized(re.sub(r'(?i)\s*\((?:(?:19|20)\d{2} )?(?:(?:american|british|animated|australian|children.s) )*(?:tv series|tv show|cartoon|series)\)$','',title))


def _link(page,lang):
    return next((p.get('title','') for p in page.get('langlinks',[]) if p.get('lang')==lang),'')


def _introduction(raw):
    # Keep the topic and plot, omit long credit rolls and transliterations.
    text=html.unescape(re.sub(r'[\r\n\t ]+',' ',raw))
    text=re.sub(r'（[^）]{1,135}）|\([^)]{1,135}\)|\[\d+\]','',text)
    sentences=[s.strip() for s in re.split(r'(?<=[。！？])',text) if 12<=len(s.strip())<=132]
    story=[s for s in sentences if re.search(r'讲述|描写|故事|主人公|围绕|主角|描述|日常|生活|冒险',s)
           and not re.search(r'艺术家|制作人|配音演员|担任|总导演|执导|收视率|奖项|于\d{4}年加入',s)]
    texts=story[:2] or sentences[:1]
    combined=''.join(texts)
    return combined if len(combined)<=200 else texts[0]


def wiki_info(title,english,year):
    """Cross-link the language editions, then require an animation / children's programme topic."""
    if english:
        links=_page('en',[english,english+' (TV series)',english+' (animated TV series)']+
                    ([english+' ('+str(year)+' TV series)'] if year else []))
        translated={_link(p,'zh') for p in links if _english(p.get('title',''))==normalized(english)}-{''}
        if len(translated)!=1:return {}
        titles=list(translated)
    else:
        titles=[title,title+' (动画)',title+' (动画片)',title+' (动画剧集)']
    found=[]
    for p in _page('zh',titles):
        name=p.get('title','');actual=_link(p,'en')
        extract=p.get('extract') or ''
        if not _ANIM.search(extract[:180]) or re.search(r'消歧义|可以指|可能指|漫画作品|电子游戏|动画电影|动画长片',extract[:76]):continue
        if english and _english(actual)!=normalized(english):continue
        if year and re.search(r'(?:19|20)\d{2}年',extract[:150]) and str(year)+'年' not in extract[:210]:continue
        summary=_introduction(extract)
        if not summary or not re.search(r'[\u3400-\u9fff]',summary):continue
        found.append({'english':re.sub(r'\s*\([^)]*\)$','',actual),'summary':summary,
                      'source':'中文维基百科 · CC BY-SA','sourceUrl':'https://zh.wikipedia.org/?curid='+str(int(p['pageid']))})
    return found[0] if len(found)==1 else {}


class SocialImage(HTMLParser):
    def __init__(self):
        super().__init__();self.pictures=[]

    def handle_starttag(self,tag,attrs):
        a=dict(attrs)
        if tag=='meta' and (a.get('property') or a.get('name')) in ('og:image','twitter:image','og:image:secure_url'):
            if a.get('content'):self.pictures.append(a['content'])


def _image_format(data):
    if data[:8]==b'\x89PNG\r\n\x1a\n' and len(data)>32:
        w,h=struct.unpack('>II',data[16:24])
        return 'png',w,h
    if data[4:12]==b'ftypavif':
        pos=data.find(b'ispe',12,8192)
        if pos>=0 and pos+16<=len(data):
            w,h=struct.unpack('>II',data[pos+8:pos+16])
            return 'avif',w,h
    if data[:4]==b'RIFF' and data[8:12]==b'WEBP' and len(data)>32:
        if data[12:16]==b'VP8X':
            return 'webp',1+int.from_bytes(data[24:27],'little'),1+int.from_bytes(data[27:30],'little')
        if data[12:16]==b'VP8 ' and data[23:26]==b'\x9d\x01\x2a':
            w,h=struct.unpack('<HH',data[26:30]);return 'webp',w&0x3fff,h&0x3fff
        if data[12:16]==b'VP8L' and data[20]==47:
            wh=int.from_bytes(data[21:25],'little');return 'webp',1+(wh&0x3fff),1+((wh>>14)&0x3fff)
    if data.startswith(b'\xff\xd8\xff') and data.rstrip().endswith(b'\xff\xd9'):
        i=2
        while i+10<len(data) and data[i]==255:
            if data[i+1]==255:i+=1;continue
            if data[i+1] in (192,193,194):
                h,w=struct.unpack('>HH',data[i+5:i+9]);return 'mjpeg',w,h
            length=int.from_bytes(data[i+2:i+4],'big')
            if length<2:break
            i+=2+length
    return '',0,0


def fit_image(data,landscape=True,align_right=False):
    codec,w,h=_image_format(data)
    if not codec or min(w,h)<90 or max(w,h)>6000 or w*h>16000000:return b''
    crop=align_right and 2.24<w/h<2.65
    if landscape and (w<460 or not (1.32<=w/h<=2.24 or crop)):return b''
    if not crop and codec in ('png','mjpeg') and len(data)<=IMAGE_LIMIT and w*h<4200000 and max(w,h)<=4096:return data
    from media_tools import ffmpeg_path
    exe=ffmpeg_path()
    if not exe:return b''
    try:
        # Decode a single raster only. Do not let the input select a demuxer or access files.
        decoder=['-f','mov','-max_pixels','16000000'] if codec=='avif' else ['-f','image2pipe','-c:v',codec,'-max_pixels','16000000']
        filters=('crop=trunc(ih*8/9)*2:ih:iw-ow:0,' if crop else '')+'scale=min(1280\\,iw):-2'
        out=subprocess.run([exe,'-nostdin','-hide_banner','-loglevel','error','-threads','1','-protocol_whitelist','pipe,cache' if codec=='avif' else 'pipe',
                            *decoder,'-i','cache:pipe:0' if codec=='avif' else 'pipe:0','-frames:v','1','-an','-vf',filters,
                            '-q:v','4','-f','image2pipe','-vcodec','mjpeg','pipe:1'],input=data,stdout=subprocess.PIPE,
                           stderr=subprocess.DEVNULL,timeout=5,check=True).stdout
        fmt,width,height=_image_format(out)
        if fmt=='mjpeg' and width<=1280 and 0<len(out)<=IMAGE_LIMIT:return out
    except (OSError,subprocess.SubprocessError):pass
    return b''


def candidate_images(page,raw):
    """Only follow image URLs found on the approved programme's own page."""
    if page not in _PAGES and not re.fullmatch(re.escape(BBC)+r'[a-z0-9-]+/',page):return []
    text=raw.decode('utf-8','replace')
    meta=SocialImage();meta.feed(text)
    text=unquote(html.unescape(text).replace('\\/','/'))
    photos=re.findall(r"""https://[a-zA-Z0-9.:-]+/[^"'<>\s\\?]{1,400}?\.(?:webp|jpg|jpeg|png|avif)""",text,re.I)
    first=[]
    if page.startswith('https://iview.abc.net.au/'):
        return list(dict.fromkeys(s for s in meta.pictures if re.fullmatch(
            r'https://cdn\.iview\.abc\.net\.au/thumbs/(?:1200|1920|3600)/zw/ZW5058A_[a-zA-Z0-9_]+\.jpg',s)))
    if page.startswith('https://www.shaunthesheep.com/'):
        return ['https://www.shaunthesheep.com'+s for s in meta.pictures if s.startswith('/media/')][:1]
    if page.startswith('https://animotion.media/'):
        return [s for s in meta.pictures if s.startswith('https://static.tildacdn.net/tild')][:1]
    if page.startswith('https://www.octonauts.com/'):
        return ['https://www.octonauts.com/'+s for s in ['im/wall/octo_jellyfish_1920.jpg','im/wall/octo_pearl_1920.jpg'] if 'href="'+s+'"' in text]
    if page=='https://animaccord.com/':
        # The site also advertises spin-offs and toys. Use only the main series' still, never its video.
        if re.search(r'href="our-series/masha-and-the-bear--season-1.html"[^>]+title="Masha and the Bear"[^<]{0,12}</a>\s*<video [^>]*poster="static/series/thumbs/general.webp"',text):
            return ['https://animaccord.com/static/series/thumbs/general.webp']
        return []
    if page.startswith('https://www.nick.com/'):
        # The network's generic social image is its channel logo. Pin the verified series banner
        # while it is present on the show page, never switch to an unrelated rotating promotion.
        banner='https://assets.nick.com/uri/mgid:arc:imageassetref:ws.kids.com:5c406ead-ea3b-49c4-8681-3e18d5b784e9'
        return [banner+'?quality=0.85&format=jpg&crop=true&width=1280'] if banner in text else []
    if page.startswith(BBC):
        first=[f for f in photos if re.search(r'(?i)(?:poster|featured|image).*-1024x57[56]\.',f)][:1]
        if 'yakka-dee' in page:first=[f for f in photos if f.endswith('/Yakka.jpeg')]+first
        first+=[f for f in photos if 'featured' in f.lower() and not re.search(r'-\d+x\d+',f)][:1]
    elif 'peppapig.com' in page:
        first=[s+'?w=1200' for s in photos if 'PeppaPigBSAGeorge' in s and 'desktop' in s.lower()][:1]
    elif 'pawpatrol.com' in page:
        first=[s+'?w=1200&q=85&fm=jpg' for s in meta.pictures if s.endswith('.jpg')][:1]
    elif 'steveandmaggie.com' in page:
        first=[s for s in photos if 'steve-banner' in s.lower()][:1]
    elif 'blocksuniverse' in page:
        mark={'numberblocks':'NUM_LEVELS_HEADER2','alphablocks':'Alphablocks_BAND','colourblocks':'Characters-min'}[page.split('/')[3]]
        first=[s for s in photos if mark in s and '-p-' not in s][:1]
    # The shared social thumbnail of Blocks Universe is the same on all three show pages.
    pics=first if 'blocksuniverse' in page or 'pawpatrol' in page else first+meta.pictures
    def trusted(s):
        if not safe_url(s,_ART_HOSTS-{IMAGE}):return False
        host=urlsplit(s).hostname
        if host=='cdn.prod.website-files.com' and '/5ebbbacd07f0f10257ac30d9/' not in s:return False
        if host=='images.ctfassets.net' and not s.startswith('https://images.ctfassets.net/47xts72n4555/'):return False
        if host=='assets-us-01.kc-usercontent.com' and '/500e0a65-283d-00ef-33b2-7f1f20488fe2/' not in s:return False
        return not re.search('logo|favicon|sprite|\\.svg',s,re.I)
    return list(dict.fromkeys(url for url in pics if trusted(url)))[:3]


def official_art(entry):
    page=entry[3]
    if page not in _PAGES:return b''
    data=fetch(page,{urlsplit(page).hostname},3000000)
    for link in candidate_images(page,data):
        try:
            picture=fit_image(fetch(link,_ART_HOSTS-{IMAGE},5000000),align_right='PeppaPigBSAGeorge' in link)
            if picture:return picture
        except (OSError,ValueError):pass
    return b''


def tvmaze_art(show):
    failed=False
    try:
        data=json_get('https://api.tvmaze.com/shows/'+str(int(show['id']))+'/images')
    except (OSError,ValueError,KeyError,TypeError):
        data=[];failed=True
    banners=[im for im in data if im.get('type')=='background']
    banners.sort(key=lambda item:not item.get('main'))
    for im in banners[:2]:
        sizes=im.get('resolutions') or {}
        url=(sizes.get('original') or {}).get('url','')
        if safe_url(url,{IMAGE}):
            try:
                image=fit_image(fetch(url,{IMAGE},5000000))
                if image:return image,True
            except (ValueError,OSError):failed=True
    poster=(show.get('image') or {}).get('medium','')
    if safe_url(poster,{IMAGE}):
        return fit_image(fetch(poster,{IMAGE},IMAGE_LIMIT),False),False
    if failed:raise OSError('Artwork unavailable')
    return b'',False


_ERRORS = (OSError, HTTPException, ValueError, KeyError, TypeError, AttributeError, OverflowError)
_GENRES = {'Adventure':'冒险', 'Animals':'动物', 'Music':'音乐', 'Comedy':'喜剧', 'Fantasy':'奇幻',
           'Science-Fiction':'科幻', 'Sports':'运动', 'History':'历史', 'Science':'科学',
           'Educational':'启蒙', 'Mystery':'解谜', 'Family':'家庭', 'Nature':'自然'}


def _key(name):
    return normalized(re.sub(r'(?i)^the\s+', '', name))


PBS = 'https://www.pbs.org/parents/shows'
_DIRECTORY_CACHE = {}
_DIRECTORY_LOCK = threading.Lock()


def directory_links(page, data):
    """Only keep exact programme entries inside the two broadcasters' show directories."""
    document = data.decode('utf-8','replace')
    if page == BBC:
        match = re.search(r'class="fe-shows-grid" data-props="([^"]+)"',document)
        if not match:return []
        entries = json.loads(html.unescape(match[1])).get('fe_posts',[])
        return [(html.unescape(e['name']),e['link']) for e in entries
                if re.fullmatch(re.escape(BBC)+r'[a-z0-9-]+/',e['link'])]
    if page == PBS:
        cards = re.findall(r'<a href="(/parents/shows/[a-z0-9-]+)" class="card [^"]*"[^>]*>.{0,640}?<span class="card__title">([^<]{1,100})',document,re.S)
        return [(html.unescape(name),'https://www.pbs.org'+url) for url,name in cards]
    return []


def _directory(page):
    now = time.monotonic()
    with _DIRECTORY_LOCK:
        stored = _DIRECTORY_CACHE.get(page)
        if stored and stored[0] > now:
            return stored[1]
    index = {}
    try:
        data = fetch(page,{urlsplit(page).hostname},2000000,timeout=2.8)
        for title, link in directory_links(page,data)[:500]:
            index.setdefault(_key(title),set()).add(link)
    except _ERRORS:
        pass
    with _DIRECTORY_LOCK:
        _DIRECTORY_CACHE[page] = (now+(86400 if index else 600),index)
    return index


def directory_art(english):
    """A broadcaster's current directory can add programmes without an app release."""
    for source in (PBS,BBC):
        if getattr(_BUDGET,'end',float('inf'))-time.monotonic() < 7:
            break
        links = _directory(source).get(_key(english),set())
        if len(links)!=1:
            continue
        page = next(iter(links))
        try:
            data = fetch(page,{urlsplit(page).hostname},3000000)
            if source==PBS:
                meta = SocialImage()
                meta.feed(data.decode('utf-8','replace'))
                for image in meta.pictures:
                    if not re.fullmatch(r'https://image\.pbskids\.org/pbs-kids-infra/global/mezzanines/[A-Za-z0-9_./%-]+\.(?:jpg|png)(?:\?resize=\d+x)?',image):
                        continue
                    art=fit_image(fetch(image.split('?')[0]+'?resize=1200x',{'image.pbskids.org'},4500000))
                    if art:return art,page
            elif source==BBC:
                for image in candidate_images(page,data):
                    if not safe_url(image,{'www.cbeebies.com'}):continue
                    art=fit_image(fetch(image,{'www.cbeebies.com'},4500000))
                    if art:return art,page
        except _ERRORS:
            continue
    return b'',''


def _search(name, year, verified=False):
    """No fuzzy matches. In particular, remakes need an explicit premiere year."""
    rows = json_get('https://api.tvmaze.com/search/shows?q=' + quote(name, safe=''))
    if not isinstance(rows, list):
        raise ValueError('Malformed catalogue')
    matches = {}
    for row in rows:
        show = row['show']
        if _key(show.get('name', '')) != _key(name):
            continue
        genres = set(show.get('genres') or [])
        if not (verified or show.get('type') == 'Animation' or 'Children' in genres):
            continue
        if genres.intersection({'Adult', 'Horror', 'Erotica'}):
            continue
        if year and (show.get('premiered') or '')[:4] != str(year):
            continue
        if int(show['id']) > 0:
            matches[int(show['id'])] = show
    return list(matches.values())


def _url(show):
    url = show.get('url') or ''
    if safe_url(url, {'www.tvmaze.com'}) and urlsplit(url).path.startswith('/shows/'+str(int(show['id']))+'/'):
        return url
    return 'https://www.tvmaze.com/shows/' + str(int(show['id']))


# Original synopses keyed by a verified TVmaze identity. A remake cannot inherit the other version's copy.
_SYNOPSIS = {
    6457: '小霸王龙巴迪和翼龙一家坐上恐龙列车，穿越不同年代，认识各种恐龙的习性和生活环境。',
    691: '小老虎丹尼尔和爸爸妈妈、邻居们一起学习交朋友。第一次上学、排队等待、感到生气时，他会想出怎样的办法？',
    7583: '小土豚亚瑟每天都和妹妹、同学们碰到新问题。在学校和家里，他们慢慢学会倾听、分享和道歉。',
    9188: '克拉特兄弟穿上动物能力服，跟着野生动物到世界各地，看看它们怎样觅食、躲藏和保护自己。',
    17447: '好奇的小猴子乔治和戴黄帽子的朋友一起生活。它爱动手试一试，在一次次小意外中找到问题的答案。',
    69641: '小鼠波波和朋友们一起画画、做饭、坐车出游。用简洁的画面和动作，陪小朋友认识每天都会遇见的事。',
    7246: '丁丁、迪西、拉拉和小波住在绿油油的山坡上。他们一起玩耍、跳舞，还会从肚子上的小屏幕看到孩子们的生活。',
    64289: '丁丁、迪西、拉拉和小波在天线宝宝乐园相聚，和小伙伴们唱歌、跳舞，在游戏中认识新事物。',
}


def _facts(show):
    """A short factual card is explicitly labelled as such, never passed off as plot copy."""
    year = (show.get('premiered') or '')[:4]
    tags = [_GENRES[g] for g in show.get('genres') or [] if g in _GENRES][:2]
    medium = '动画' if show.get('type') == 'Animation' else '儿童节目'
    age = '于' + year + ' 年首播' if re.fullmatch(r'(?:19|20)\d\d', year) else ''
    length = show.get('averageRuntime') or show.get('runtime')
    runtime = '每集约 ' + str(length) + ' 分钟' if isinstance(length, int) and 1 <= length <= 150 else ''
    subject = '这部' + '、'.join(tags) + medium
    if not runtime and not age:return ''
    return subject + ('，' if not age else '') + '，'.join(filter(None, [age, runtime])) + '。'


def _local(result, local):
    if local:
        _, w, h = _image_format(local)
        result.update(artSource='同文件夹封面', wide=h > 0 and 1.32 <= w / h <= 2.24)


def lookup_programme(value, local=b''):
    """Return public display metadata and an optional bounded raster, never HTML or raw API data."""
    title, year = title_query(value)
    result = dict(metadataVersion=2, title=title, summary='', source='', sourceUrl='', artSource='',
                  artUrl='', wide=False, matched=False, matchStatus='review', lookupUnavailable=False)
    _local(result, local)
    if not title or _SPECIAL.search(title):
        return result, local
    entry = known(title)
    if entry and year and entry[2] and year != entry[2]:
        return result, local
    _BUDGET.end = time.monotonic() + 21
    try:
        return _lookup(result, entry, title, year, local)
    finally:
        del _BUDGET.end


def _lookup(result, entry, title, year, local):
    info, art, show, unavailable = {}, local, None, False
    chinese = bool(re.search(r'[\u3400-\u9fff]', title))
    english = _ALIAS.get(normalized(title), '' if chinese else title)
    if entry:
        english, aliases, first, page, intro = entry
        result.update(title=next((v for v in aliases.split('|') if re.search(r'[\u3400-\u9fff]',v)),title) if chinese else english, summary=intro,
                      source='节目介绍 · 中文整理', sourceUrl=page, matched=True)
        if not art:
            try:
                art = official_art(entry)
                if art:
                    result.update(artSource='节目官网横图', artUrl=page, wide=True)
            except _ERRORS:
                unavailable = True
        year = year or first
    elif chinese:
        try:
            info = wiki_info(title, '', year)
            english = english or info.get('english', '')
            if english and info.get('english') and _key(info['english']) != _key(english):
                info = {}
        except _ERRORS:
            unavailable = True

    if english and (not entry or not art):
        try:
            rows = _search(english, year, bool(entry))
            if len(rows) > 1 and not entry:
                result['years'] = sorted({(s.get('premiered') or '')[:4] for s in rows
                                          if re.match(r'^(?:19|20)\d\d-', s.get('premiered') or '')})
                return result, local
            if len(rows) == 1:
                show = rows[0]
        except _ERRORS:
            unavailable = True
    if not entry and not info and english:
        try:
            info = wiki_info(title, english, year)
        except _ERRORS:
            unavailable = True
    if info:
        result.update({k:info[k] for k in ('summary', 'source', 'sourceUrl')})
        result['matched'] = True
    if not art and not entry and english and (show or (info and not year)):
        art,page = directory_art(english)
        if art:
            result.update(artSource='节目官网横图',artUrl=page,wide=True)
    if show:
        result.update(tvmazeId=int(show['id']), matched=True)
        if not chinese and not entry:
            result['title'] = show['name'][:100]
        if int(show['id']) in _SYNOPSIS and not entry:
            result.update(summary=_SYNOPSIS[int(show['id'])],source='节目介绍 · 中文整理',sourceUrl=result['artUrl'] or _url(show))
        if not result['summary']:
            facts = _facts(show)
            if len(facts) > 10:
                result.update(summary=facts, source='TVmaze · 基本资料 · CC BY-SA', sourceUrl=_url(show))
        if not art:
            try:
                art, wide = tvmaze_art(show)
                if art:
                    result.update(artSource='TVmaze 横图' if wide else 'TVmaze 海报', artUrl=_url(show), wide=wide)
            except _ERRORS:
                unavailable = True
    full = bool(result['summary'] and art)
    result['lookupUnavailable'] = unavailable and (not full or (entry is not None and not local and result['artSource'] != '节目官网横图'))
    result['matchStatus'] = ('matched' if full else 'partial' if result['matched'] else
                             'temporary' if unavailable else 'none')
    return result, art
