package cn.family.cinema;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class SeriesAndHistoryTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static JSONObject item(String id,String path)throws Exception{return new JSONObject().put("id",id).put("source","mac").put("macPath",path).put("uri","http://192.168.1.2/video").put("title",path.substring(path.lastIndexOf('/')+1).replace(".mp4",""));}
    public static void main(String[] args)throws Exception{
        JSONArray items=new JSONArray().put(item("10","Yakka.Dee.Season.1【20集全】/10.Go.mp4")).put(item("2","Yakka.Dee.Season.1【20集全】/02.Dog.mp4")).put(item("1","Yakka.Dee.Season.1【20集全】/01.Banana.mp4")).put(item("other","Didi's Day/1 Hello!.mp4"));
        JSONArray groups=SeriesCatalog.build(items,new JSONObject());check(groups.length()==2,"folder grouping");JSONObject group=groups.getJSONObject(0);check(group.getInt("count")==3,"only approved episodes counted");check(group.getJSONArray("episodes").getJSONObject(0).getString("id").equals("1"),"1 first");check(group.getJSONArray("episodes").getJSONObject(2).getString("id").equals("10"),"10 after 2");
        check(SeriesCatalog.episode("S02E07 - Story")==7,"S/E format");check(SeriesCatalog.episode("第12集 故事")==12,"Chinese episode format");check(SeriesCatalog.season("Yakka.Dee.Season.2/01 test")==2,"season inference");
        JSONObject meta=new JSONObject().put(group.getString("key"),new JSONObject().put("title","自定义动画名称").put("summary","自定义简介"));check(SeriesCatalog.build(items,meta).getJSONObject(0).getString("title").equals("自定义动画名称"),"manual metadata");
        JSONArray multi=new JSONArray().put(item("s2","Story/Season 2/01.mp4").put("durationMs",60000)).put(item("s1b","Story/Season 1/02.mp4")).put(item("s1a","Story/Season 1/01.mp4").put("durationMs",120000)).put(item("different","Another/Season 1/01.mp4"));
        JSONArray combined=SeriesCatalog.build(multi,new JSONObject());check(combined.length()==2,"season folders grouped but different shows separated");JSONObject show=combined.getJSONObject(0);check(show.getInt("seasonCount")==2,"two seasons counted");check(show.getInt("count")==3,"approved episodes only");check(show.getLong("durationMs")==180000,"known durations summed");check(show.getInt("unknownDurationCount")==1,"unknown duration preserved");check(show.getJSONArray("seasons").getJSONObject(0).getInt("number")==1,"seasons sorted");check(show.getJSONArray("episodes").getJSONObject(0).getString("id").equals("s1a"),"season then episode order");
        check(SeriesCatalog.key(item("a","Yakka.Dee.Season.1【20集全】/01.mp4")).equals(SeriesCatalog.key(item("b","Yakka.Dee.Season.2【10集全】/01.mp4"))),"sibling season folders combine");
        File dir=Files.createTempDirectory("cinema-history-").toFile();WatchLog log=new WatchLog(dir);JSONObject episode=items.getJSONObject(0);log.begin(episode,"Yakka Dee",0,100000);long first=log.report(0,Long.MAX_VALUE,0,20).getJSONObject("current").getLong("startedAt");
        check(log.currentPlayback().getString("status").equals("playing")&&!log.currentPlayback().has("events"),"compact playback summary");
        JSONObject detached=log.currentPlayback();detached.put("title","changed");check(!log.currentPlayback().getString("title").equals("changed"),"summary cannot mutate log");
        log.progress(1500,1500,100000);log.mark("pause",1500,"");log.progress(0,1500,100000);log.mark("resume",1500,"");log.mark("seek",30000,"00:01 → 00:30");log.progress(1000,31000,100000);log.finish("limit",31000);
        check(log.currentPlayback()==null,"ending clears current playback");
        JSONObject r=log.report(0,Long.MAX_VALUE,0,20).getJSONArray("records").getJSONObject(0);check(r.getLong("watchedMs")==2500,"paused gap and seek not counted");check(r.getLong("endedAt")>=first,"end timestamp recorded");check(r.getString("endReason").equals("limit"),"stop reason");check(r.getJSONArray("events").length()==5,"play pause resume seek end detail");check(log.report(0,first,0,10).getInt("total")==0,"date upper bound exclusive");
        log=new WatchLog(dir);check(log.report(0,Long.MAX_VALUE,0,20).getJSONArray("records").getJSONObject(0).getLong("watchedMs")==2500,"persistent history");
        log.begin(items.getJSONObject(1),"Yakka Dee",0,10000);log.progress(700,700,10000);log.mark("buffering",700,"");long last=log.report(0,Long.MAX_VALUE,0,20).getJSONObject("current").getLong("lastSeenAt");
        check(log.currentPlayback().getString("status").equals("buffering")&&log.currentPlayback().getInt("positionMs")==700,"current progress and buffering exposed");
        WatchLog recovered=new WatchLog(dir);check(recovered.currentPlayback()==null,"restart must not show stale active playback");JSONObject interrupted=recovered.report(0,Long.MAX_VALUE,0,20).getJSONArray("records").getJSONObject(0);check(interrupted.getBoolean("endEstimated"),"crash is estimated");check(interrupted.getLong("endedAt")==last,"crash ends at last checkpoint not restart time");check(interrupted.getString("endReason").equals("interrupted"),"interruption status");check(recovered.report(0,Long.MAX_VALUE,1,1).getJSONArray("records").length()==1,"pagination");
        recovered.begin(items.getJSONObject(2),"Yakka Dee",0,10000);for(int i=0;i<205;i++)recovered.mark("seek",i,"");recovered.finish("parent_stop",205);JSONObject capped=recovered.report(0,Long.MAX_VALUE,0,1).getJSONArray("records").getJSONObject(0);check(capped.getBoolean("eventsTruncated"),"event cap disclosed");check(capped.getJSONArray("events").length()==200,"event bound");check(capped.getString("endReason").equals("parent_stop"),"final reason retained even when events capped");
        System.out.println("Series/history: folder migration, approved-only episode order, metadata override, actual watch time, events, persistence, date filter, crash recovery and bounded storage passed");
    }
}
