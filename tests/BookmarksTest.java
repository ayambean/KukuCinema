package cn.family.cinema;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class BookmarksTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static void fullLibrary()throws Exception{
        File dir=Files.createTempDirectory("cinema-full-progress-").toFile();
        List<JSONObject> all=new ArrayList<>();JSONArray items=new JSONArray();
        long now=System.currentTimeMillis();
        for(int i=1;i<=10000;i++){
            String id="full-"+i;
            items.put(new JSONObject().put("id",id).put("title",i+" 森林故事").put("uri","/test/series/"+i+".mp4"));
            all.add(new JSONObject().put("itemId",id).put("lastSeenAt",now-11000+i)
                .put("durationMs",30000).put("positionMs",i).put("endReason",i>1?"completed":"back"));
        }
        StateTest.write(dir,new JSONObject().put("items",items).put("catalogVersion",5));
        new PlaybackBookmarks(dir,new JSONArray()).replaceRanges(Collections.emptySet(),all);
        State s=StateTest.open(dir);
        s.childSettings(new JSONObject().put("fixedNumbers",true));
        JSONObject series=s.series().getJSONObject(0);
        check(series.getInt("count")==10000,"one large season");
        check(StoryNumbers.index(series.getJSONArray("episodes"),10000,true)==9999,"the last fixed number resolves");
        check(s.homePlayback().getJSONObject(0).getString("itemId").equals("full-1"),"home finds the only unfinished item after 9999 completions");
        check(s.playbackPoint("full-10000").getBoolean("completed"),"last item completion");
        check(s.watch.report(0,Long.MAX_VALUE,0,1).getInt("total")==0,"no audit trail required for checkpoints");
        s.watch.clear("progress");s=StateTest.open(dir);
        check(s.homePlayback().length()==0&&s.watch.point("full-10000")==null,"all shards cleared on reopen");
        System.out.println("Progress: 10000 stored points, fixed-number lookup, first unfinished behind 9999 completed, clean restart passed");
    }
    public static void main(String[] args)throws Exception{
        fullLibrary();
        File dir=Files.createTempDirectory("cinema-progress-").toFile();
        JSONArray approved=new JSONArray(),records=new JSONArray();
        long time=System.currentTimeMillis()-600000;
        for(int i=1;i<=1000;i++){
            String id="item"+i;
            approved.put(new JSONObject().put("id",id).put("title","Ep "+i).put("uri","https://example.test/"+i+".mp4"));
            long t=time+i*100;
            records.put(new JSONObject().put("id","record"+i).put("itemId",id).put("startedAt",t).put("endedAt",t+20).put("lastSeenAt",t+20)
                .put("positionMs",12000).put("durationMs",80000).put("watchedMs",12000).put("endReason",i==2?"completed":"back"));
        }
        Files.writeString(new File(dir,"watch-history.json").toPath(),records.toString());
        StateTest.write(dir,new JSONObject().put("items",approved).put("catalogVersion",5));
        State s=StateTest.open(dir);
        check(s.playbackHistory().length()==1000&&s.playbackPoint("item1").getLong("positionMs")==12000,"all retained records migrated beyond 300");
        check(s.playbackPoint("item2").getBoolean("completed"),"completion migrated");
        s.watch.begin(s.item("item999"),"Test",0,80000);s.watch.progress(40000,40000,80000);s.watch.finish("back",40000);
        s=StateTest.open(dir);check(s.playbackPoint("item1")!=null,"eviction of log entry does not remove checkpoint");
        s.watch.clear("history");s=StateTest.open(dir);
        check(s.watch.report(0,Long.MAX_VALUE,0,1).getInt("total")==0&&s.playbackPoint("item999").getInt("positionMs")==40000,"clear log only");
        s.watch.begin(s.item("item1"),"Test",0,80000);s.watch.finish("completed",80000);
        JSONArray hero=s.homePlayback();
        check(hero.length()==1&&hero.getJSONObject(0).getString("itemId").equals("item999"),"one newest incomplete point on home");
        hero.getJSONObject(0).put("positionMs",1);
        check(s.watch.point("item999").getInt("positionMs")==40000,"UI cannot mutate a checkpoint");
        s.watch.clear("progress");check(s.watch.clearRevision()>0&&s.homePlayback().length()==0,"TV refresh on clear");s=StateTest.open(dir);
        check(s.watch.report(0,Long.MAX_VALUE,0,1).getInt("total")==1&&s.playbackHistory().length()==0,"cleared progress stays cleared after restart");
        s.watch.begin(s.item("item1"),"Test",0,80000);s.watch.finish("back",9000);
        s.watch.begin(s.item("item1"),"Test",9000,80000);
        s.remove("item1");s.watch.finish("removed",12000);s=StateTest.open(dir);
        check(s.watch.point("item1")==null&&s.playbackPoint("item1")==null&&s.homePlayback().length()==0,"active playback removal does not revive progress");
        System.out.println("Progress: 1000 old checkpoints, 301st, eviction, completion, restart and independent deletion passed");
    }
}
