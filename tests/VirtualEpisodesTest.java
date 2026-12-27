package cn.family.cinema;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public class VirtualEpisodesTest {
    static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
    static JSONArray cuts(int...starts)throws Exception{
        JSONArray list=new JSONArray();
        for(int n:starts)list.put(new JSONObject().put("title","故事 "+n).put("startMs",n));
        return list;
    }
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("cinema-parts-").toFile();
        State initial=FamilyRestTest.fixture(dir);
        String id=initial.snapshot().getJSONArray("items").getJSONObject(0).getString("id");
        initial.watch.begin(initial.item(id),"故事",0,120000);initial.watch.finish("back",68000);
        initial.childSettings(new JSONObject().put("fixedNumbers",true));
        initial.add(new JSONObject().put("title","第二部").put("uri","https://example.test/2.mp4"));
        String key=initial.series().getJSONObject(0).getString("key");
        String secondKey=initial.series().getJSONObject(1).getString("key");
        check(initial.series().getJSONObject(1).getInt("storyNumber")==2,"stable second number");
        JSONObject edit=new JSONObject().put("key",key).put("title","合集").put("storyNumber",2);
        StateTest.deny(()->initial.editSeries(edit));initial.editSeries(edit.put("storyNumber",89));
        check(StoryNumbers.index(initial.series(),89,true)==0,"custom series number");
        JSONObject info=initial.partInfo(id);
        JSONObject body=new JSONObject().put("id",id).put("durationMs",info.getLong("durationMs")).put("layoutId","");
        for(JSONArray invalid:new JSONArray[]{cuts(0),cuts(0,55000,54000),cuts(0,0),cuts(1200,2400),cuts(0,121000),cuts(0,119500)}){
            StateTest.deny(()->initial.changeParts(body.put("cuts",invalid)));
            check(initial.item(id)!=null&&initial.series().length()==2,"invalid cuts never change original");
        }
        body.put("cuts",cuts(0,40000,80000));
        JSONObject permit=initial.beginEpisode(id,120000);StateTest.deny(()->initial.changeParts(body));
        initial.endEpisode(permit.getString("token"),false);
        check(initial.changeParts(body).getInt("count")==3,"split into three");
        StateTest.deny(()->initial.changeParts(body));
        State s=StateTest.open(dir);
        check(s.item(id)==null&&s.seriesByKey(key).getInt("storyNumber")==89,"original hidden, stable key");
        JSONArray parts=s.seriesByKey(key).getJSONArray("episodes");
        check(parts.length()==3&&s.seriesByKey(key).getLong("durationMs")==120000,"three non-overlapping projected parts");
        String first=parts.getJSONObject(0).getString("id"),mid=parts.getJSONObject(1).getString("id"),last=parts.getJSONObject(2).getString("id");
        check(s.playbackPoint(mid).optLong("positionMs")==28000,"source progress mapped into part");
        check(s.nextItem(first).equals(mid)&&s.nextItem(mid).equals(last)&&s.nextItem(last).isEmpty(),"chapter play order");
        JSONObject e=s.item(mid);
        check(VirtualEpisodes.length(e,120000)==40000&&VirtualEpisodes.length(e,115000)==0,"segment length, replaced source rejected");
        check(VirtualEpisodes.relative(e,68000,120000)==28000&&VirtualEpisodes.absolute(e,28000,120000)==68000,"relative seeks");
        check(VirtualEpisodes.absolute(e,-7,120000)==40000&&VirtualEpisodes.absolute(e,90000,120000)==80000,"seek clamp");
        check(!s.mayPreview(mid),"no misleading full-file preview");
        s.watch.begin(e,"合集",28000,40000);s.watch.finish("back",29999);
        JSONObject modify=s.partInfo(mid).put("id",mid).put("cuts",cuts(0,40000,80000,100000));
        s.changeParts(modify);
        check(s.playbackPoint(mid).getInt("positionMs")==29999,"unchanged range progress preserved");
        StateTest.deny(()->s.changeParts(modify));
        s.changeParts(s.partInfo(mid).put("id",mid).put("restore",true));
        check(s.item(id)!=null&&s.item(mid)==null&&s.seriesByKey(key).getInt("count")==1,"restore without duplicate");
        check(s.playbackPoint(id).getLong("positionMs")==69999,"restored original checkpoint");
        // A restored whole must never revive the pre-split checkpoint.
        s.watch.begin(s.item(id),"合集",0,120000);s.watch.finish("back",40000);
        s.changeParts(s.partInfo(id).put("id",id).put("cuts",cuts(0,40000,80000)));
        JSONArray splitAgain=s.seriesByKey(key).getJSONArray("episodes");
        String a=splitAgain.getJSONObject(0).getString("id"),b=splitAgain.getJSONObject(1).getString("id");
        check(s.watch.point(id)==null&&s.watch.point(b).getInt("positionMs")==0,"exact boundary opens next part");
        s.watch.begin(s.item(b),"合集",0,40000);s.watch.finish("back",16000);
        s.watch.begin(s.item(a),"合集",0,40000);s.watch.finish("completed",40000);
        s.changeParts(s.partInfo(b).put("id",b).put("restore",true));
        check(s.watch.point(id).getLong("positionMs")==56000&&!s.watch.point(id).getBoolean("completed"),"newest unfinished survives completed sibling");
        s.watch.begin(s.item(id),"合集",0,120000);s.watch.finish("completed",120000);
        int logs=s.watch.report(0,Long.MAX_VALUE,0,100).getInt("total");
        s.changeParts(s.partInfo(id).put("id",id).put("cuts",cuts(0,40000,80000)));
        JSONArray allDone=s.seriesByKey(key).getJSONArray("episodes");
        for(int i=0;i<allDone.length();i++)check(s.watch.point(allDone.getJSONObject(i).getString("id")).getBoolean("completed"),"entire film done");
        String done=allDone.getJSONObject(1).getString("id");
        s.changeParts(s.partInfo(done).put("id",done).put("restore",true));
        check(StateTest.open(dir).watch.point(id).getBoolean("completed"),"completed individual parts produce a completed film");
        check(s.watch.report(0,Long.MAX_VALUE,0,100).getInt("total")==logs,"no artificial playback logs");
        s.remove(id);check(s.seriesByKey(secondKey).getInt("storyNumber")==2,"removal keeps remaining series number");
        s.add(new JSONObject().put("title","其他").put("uri","https://example.test/3.mp4"));
        check(s.series().getJSONObject(1).getInt("storyNumber")==3,"new allocation");
        if(args.length>0){
            JSONArray ch=ChapterReader.read(new File(args[0]));
            check(ch.length()==3&&ch.getJSONObject(1).getInt("startMs")==3000&&ch.getJSONObject(1).getString("title").equals("小雨"),"actual MP4 embedded chapters");
        }
        System.out.println("Virtual episodes and numbers: validation, active/stale edits, stable order, range seek, resume migration, restoration and parser passed");
    }
}
