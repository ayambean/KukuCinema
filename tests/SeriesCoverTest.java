package cn.family.cinema;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static cn.family.cinema.StateTest.*;

/** Content-addressed file lifecycle and overlays. Actual Android image decoding is tested in FamilyWorkflowTest. */
public class SeriesCoverTest {
    static byte[] jpg(int seed){
        byte[] bytes=new byte[500];new Random(seed).nextBytes(bytes);
        bytes[0]=(byte)255;bytes[1]=(byte)216;bytes[2]=(byte)255;return bytes;
    }
    static JSONObject request(State state,String key,byte[] data)throws Exception{
        return new JSONObject().put("key",key).put("revision",state.catalogRevision())
            .put("action",data==null?"restore":"set").put("data",data==null?"":Base64.getEncoder().encodeToString(data));
    }
    static void apply(State s,JSONObject input)throws Exception{s.changePoster(input,SeriesCover.bytes(input));}
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("kuku-poster-").toFile();
        State initial=FamilyRestTest.fixture(dir);
        JSONObject original=initial.series().getJSONObject(0);
        String key=original.getString("key");
        File file=new File(dir,"posters/"+key+".img");Files.write(file.toPath(),jpg(1));
        String id=original.getJSONArray("episodes").getJSONObject(0).getString("id");
        initial.toggleSaved("favorites",id);
        String items=initial.rawItems().toString();
        JSONObject set=request(initial,key,jpg(2)).put("summary","节目介绍").put("caption","电视短名")
            .put("source","节目网站").put("url","https://www.cbeebies.com/shows/sample/");
        apply(initial,set);
        check(initial.seriesByKey(key).optBoolean("curated"),"installed");
        check(!original.has("curated"),"previous snapshot unchanged");
        check(Arrays.equals(jpg(1),Files.readAllBytes(file.toPath())),"original stays untouched");
        check(initial.enrichSeries(key,true).optString("artSource").equals("节目网站"),"refresh preserves cover");
        deny(()->apply(initial,set));
        deny(()->apply(initial,request(initial,"../xx",jpg(3))));
        deny(()->apply(initial,request(initial,key,jpg(3)).put("caption","a\nb")));
        deny(()->apply(initial,request(initial,key,new byte[16])));
        deny(()->apply(initial,request(initial,key,new byte[SeriesCover.MAX_BYTES+1])));
        for(String url:Arrays.asList("javascript:alert(1)","https://www.youtube.com@evil.test/","https://www.youtube.com.evil.test/","https://u@www.youtube.com/path","https://www.youtube.com:8443/"))
            deny(()->apply(initial,request(initial,key,jpg(4)).put("url",url).put("source","Invalid")));
        State s=open(dir);
        JSONObject group=s.seriesByKey(key);
        check("节目介绍".equals(group.optString("summary"))&&"电视短名".equals(group.optString("coverTitle")),"across restart");
        check(group.getString("title").equals(original.getString("title")),"actual title stays");
        check(s.shelf("favorites").getJSONObject(0).getString("coverTitle").equals("电视短名"),"shelf");
        File first=s.poster(key);
        check(Arrays.equals(Files.readAllBytes(first.toPath()),jpg(2)),"selected bytes");
        File block=new File(dir,"family.json.new");
        check(block.mkdir(),"block edit on test store");
        try{deny(()->apply(s,request(s,key,jpg(3))));}finally{check(block.delete(),"clear failure");}
        check(first.equals(s.poster(key))&&first.isFile()&&file.getParentFile().listFiles().length==2,"failed save stays reversible");
        apply(s,request(s,key,null));
        check(!first.exists()&&s.poster(key).equals(file),"restore original");
        check(s.seriesByKey(key).toString().equals(original.toString()),"restore original metadata");
        s.editSeries(new JSONObject().put("key",key).put("title","自己的标题").put("summary","自己的简介"));
        apply(s,request(s,key,jpg(2)).put("caption","换名").put("summary","简介"));
        check(!s.seriesByKey(key).has("coverTitle")&&s.seriesByKey(key).getString("summary").equals("自己的简介"),"manual fields win");
        apply(s,request(s,key,jpg(3)));
        check(!first.exists()&&s.poster(key).exists(),"replace removes obsolete custom only");
        File second=s.poster(key);
        apply(s,request(s,key,null));
        check(!second.exists()&&s.poster(key).equals(file)&&s.seriesByKey(key).optString("title").equals("自己的标题"),"manual retained");
        check(items.equals(s.rawItems().toString())&&id.equals(s.list("favorites").optString(0)),"episodes and favorites unchanged");
        deny(()->apply(s,request(s,key,null)));
        check(s.poster("../not-allowed")==null&&SeriesCover.file(dir,key,new JSONObject().put("digest","../test"))==null,"confined");
        System.out.println("Posters: original bytes, restart, custom text, failed save, invalid data, stale edits, manual priority, replacement and restoration passed");
    }
}
