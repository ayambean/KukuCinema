package cn.family.cinema;

import org.json.*;
import java.io.*;
import java.nio.file.*;

public class ResumePlaybackTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static JSONObject episode(String id)throws Exception{return new JSONObject().put("id",id).put("title","第1集 故事");}
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("cinema-resume-").toFile();WatchLog log=new WatchLog(dir);
        JSONObject a=episode("a"),b=episode("b");JSONArray approved=new JSONArray().put(a).put(b);
        log.begin(a,"故事",0,120000);log.progress(15000,45000,120000);log.finish("back",45000);
        log=new WatchLog(dir);JSONObject point=log.recent(approved,10).getJSONObject(0);
        check(point.getLong("positionMs")==45000,"checkpoint survives restart");
        check(WatchLog.resumePosition(point,120000)==45000,"resume uses the actual saved position");
        check(WatchLog.resumePosition(point,30000)==0,"shortened media restarts rather than seeks out of range");
        check(WatchLog.resumePosition(point,0)==0,"unknown media is not blindly seeked");
        log.begin(a,"故事",0,0);log.finish("error",0);
        check(log.recent(approved,10).getJSONObject(0).getLong("positionMs")==45000,"failed open does not destroy checkpoint");
        log.begin(b,"另一部",0,60000);log.progress(2000,2000,60000);log.mark("pause",2000,"");
        log=new WatchLog(dir);JSONArray recent=log.recent(approved,10);
        check(recent.length()==2&&recent.getJSONObject(0).getString("itemId").equals("b"),"crash checkpoint recovered in recent order");
        check(recent.getJSONObject(0).getLong("positionMs")==2000,"crash uses last saved pause position");
        log.begin(a,"故事",45000,120000);log.progress(1000,46000,120000);log.finish("back",46000);
        recent=log.recent(approved,10);check(recent.length()==2&&recent.getJSONObject(0).getLong("positionMs")==46000,"latest session replaces older position, no duplicates");
        log.begin(a,"故事",46000,120000);log.finish("completed_limit",120000);
        point=log.recent(approved,10).getJSONObject(0);check(point.getBoolean("completed")&&WatchLog.resumePosition(point,120000)==0,"finished final episode is watched, not resumable");
        log.begin(a,"故事",0,120000);log.progress(3000,3000,120000);log.finish("back",3000);
        check(log.recent(approved,10).getJSONObject(0).getLong("positionMs")==3000,"explicit replay replaces completion with new progress");
        check(log.recent(new JSONArray().put(b),10).length()==1,"removed content excluded from history");
        check(log.recent(approved,1).length()==1,"recent list limit");
        // New sessions log only actual newly watched time, never credit the resumed offset.
        check(log.report(0,Long.MAX_VALUE,0,1).getJSONArray("records").getJSONObject(0).getLong("watchedMs")==3000,"progress is not watched-time credit");
        log.beginPreview(a,"故事",60000,120000);log.progress(2000,62000,120000);log.finish("preview",62000);
        check(log.recent(approved,10).getJSONObject(0).getLong("positionMs")==3000,"preview never overwrites resume position");
        check(log.report(0,Long.MAX_VALUE,0,1).getJSONArray("records").getJSONObject(0).getBoolean("preview"),"preview explicitly recorded");
        File stateDir=Files.createTempDirectory("cinema-resume-quota-").toFile();State state=GentleEpisodeTest.open(stateDir);
        state.authenticate(new JSONObject().put("code",state.pairing()).put("password","test-resume-password").put("privacyAccepted",true),true);
        state.rules(GentleEpisodeTest.rules(1,1));state.add(new JSONObject().put("title","第1集").put("uri","https://example.com/1.mp4"));
        String id=state.snapshot().getJSONArray("items").getJSONObject(0).getString("id");
        state.reserve(id,10000);state.reserve(id,10000);state.reserve(id,10000); // 30 seconds left.
        JSONObject permit=state.beginEpisodeFromPosition(id,120000,100000);
        check(permit.getString("ending").isEmpty(),"20 second remainder fits 30 second budget even if full episode does not");
        state.endEpisode(permit.getString("token"),false);
        permit=state.beginEpisodeFromPosition(id,120000,80000);check(permit.getString("ending").equals("daily"),"40 second remainder warns when budget is 30 seconds");
        state.endEpisode(permit.getString("token"),false);
        state.watch.begin(state.item(id),"故事",100000,120000);state.watch.progress(1000,101000,120000);state.watch.finish("back",101000);
        check(state.playbackPoint(id).getLong("positionMs")==101000,"state exposes saved position for approved episode");
        state.lock(true);boolean blocked=false;try{state.beginEpisodeFromPosition(id,120000,101000);}catch(IllegalArgumentException e){blocked=true;}
        check(blocked,"resume cannot bypass parent pause");state.lock(false);state.remove(id);
        check(state.playbackPoint(id)==null&&state.playbackHistory().length()==0,"removed episode not exposed by state");
        blocked=false;try{state.beginEpisodeFromPosition(id,120000,101000);}catch(IllegalArgumentException e){blocked=true;}check(blocked,"stale resume selection cannot bypass removal");
        System.out.println("Resume: persistence, interruption, failure preservation, replay, completion, approved-only history, watched-time accounting and remaining-length quota passed");
    }
}
