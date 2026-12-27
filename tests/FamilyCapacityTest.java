package cn.family.cinema;

import java.io.File;
import java.util.*;
import java.nio.file.Files;
import org.json.*;
import static cn.family.cinema.StateTest.*;

/** Run explicitly with -Xmx128m as well as in the default host suite. */
public class FamilyCapacityTest {
    static File seed()throws Exception{
        File dir=Files.createTempDirectory("kuku-capacity").toFile();
        FamilyRestTest.fixture(dir);JSONObject data=read(dir);JSONArray entries=new JSONArray();
        List<JSONObject> markers=new ArrayList<>();
        long now=System.currentTimeMillis();
        for(int i=0;i<10000;i++){
            String id="part-"+i;
            String path="show/season"+(1+i/100)+"/E"+i+".mp4";
            entries.put(new JSONObject().put("id",id).put("title","第"+(i%100+1)+"集 山谷里的故事")
                .put("source","mac").put("macPath",path).put("durationMs",600000).put("fileSize",80000000)
                .put("uri","http://192.168.50.20:8766/stream/fixture/"+path).put("streamPath","/stream/fixture/"+path));
            markers.add(new JSONObject().put("itemId",id).put("durationMs",600000).put("positionMs",i<3?300000:600000)
                .put("endReason",i<3?"back":"completed").put("lastSeenAt",now-10000+i));
        }
        data.put("items",entries).put("fixedNumbers",true).put("macLibrary",new JSONObject().put("address","http://192.168.50.20:8766"));
        write(dir,data);new PlaybackBookmarks(dir,new JSONArray()).replaceRanges(Collections.emptySet(),markers);return dir;
    }
    static byte[] produce(File dir,String phrase)throws Exception{
        State state=open(dir);state.macOnline=true;
        long start=System.nanoTime();check(state.shelf("picks").length()==3,"3 unfinished choices");
        long cold=System.nanoTime()-start;
        start=System.nanoTime();
        check(state.shelf("picks").length()==3,"same choices");
        long warm=System.nanoTime()-start;
        byte[] backup=state.exportFamily(phrase);
        System.out.println("Capacity 10000 · first shelf "+cold/1000000+" ms · cached shelf "+warm/1000000+" ms · encrypted archive "+backup.length+" bytes");
        return backup;
    }
    public static void main(String[] args)throws Exception{
        File dir=seed();String phrase="capacity-fixture-160";
        byte[] bytes=produce(dir,phrase);
        State state=open(dir);
        FamilyArchive.Plan plan=FamilyArchive.unpack(bytes,phrase,dir);
        check(plan.points.size()==10000&&plan.items.length()==10000,"preview all");
        state.restoreFamily(plan,state.revision,state.watch.clearRevision());
        check(state.watch.point("part-9999").getBoolean("completed")&&state.watch.point("part-2").getInt("positionMs")==300000,"last and first points");
        check(state.rawItems().length()==10000&&state.rawItems().getJSONObject(9999).getInt("storyNumber")>0,"catalog atomic");
        System.out.println("Capacity 10000 · encrypted import, fixed numbers, checkpoint integrity and final ID passed");
    }
}
