package cn.family.cinema;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

public class GentleEpisodeTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static State open(File dir)throws Exception{Constructor<State> c=State.class.getDeclaredConstructor(Context.class);c.setAccessible(true);return c.newInstance(new Context(dir));}
    static void denied(State state,String id)throws Exception{boolean blocked=false;try{state.beginEpisode(id,30000);}catch(IllegalArgumentException e){blocked=true;}check(blocked,"new episode must be denied");}
    static JSONObject rules(int daily,int single){Calendar c=Calendar.getInstance();int now=c.get(Calendar.HOUR_OF_DAY)*60+c.get(Calendar.MINUTE),start=(now+1430)%1440,end=(now+60)%1440;return new JSONObject().put("daily",daily).put("single",single).put("rest",10).put("start",String.format("%02d:%02d",start/60,start%60)).put("end",String.format("%02d:%02d",end/60,end%60));}
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("cinema-gentle-").toFile();State state=open(dir);state.authenticate(new JSONObject().put("code",state.pairing()).put("password","test-only-password").put("privacyAccepted",true),true);state.rules(rules(1,1));
        state.add(new JSONObject().put("title","第一集").put("uri","https://example.com/1.mp4"));String id=state.snapshot().getJSONArray("items").getJSONObject(0).getString("id");
        // 20 seconds remain, but the chosen episode lasts 30 seconds.
        for(int i=0;i<4;i++)check(state.reserve(id,10000)==10000,"seed actual usage");
        JSONObject permit=state.beginEpisode(id,30000);String token=permit.getString("token");check(permit.getString("ending").equals("daily"),"warn once before long final episode");
        for(int i=0;i<3;i++){check(state.reserveEpisode(token,id,10000)==10000,"final episode allowed beyond daily boundary");check(state.mayContinueEpisode(token,id),"not interrupted at boundary");}
        check(state.snapshot().getLong("usedMs")==70000,"real overrun persisted without hiding it");
        check(state.endEpisode(token,true).equals("daily"),"daily rest after natural completion");denied(state,id);check(!state.mayContinueEpisode(token,id),"completed permit cannot be reused");
        state=open(dir);denied(state,id);check(!state.mayContinueEpisode(token,id),"restart cannot restore an old playback permit");
        // A parent can explicitly extend rules; manual pause/removal still override a finish permit.
        state.rules(rules(5,5));permit=state.beginEpisode(id,30000);token=permit.getString("token");check(permit.getString("ending").isEmpty(),"normal episode has no warning");
        state.lock(true);check(!state.mayContinueEpisode(token,id)&&state.reserveEpisode(token,id,1000)==0,"parent stop remains immediate");state.lock(false);state.remove(id);check(!state.mayContinueEpisode(token,id),"removed source remains immediate");state.endEpisode(token,false);
        state.add(new JSONObject().put("title","第二集").put("uri","https://example.com/2.mp4"));id=state.snapshot().getJSONArray("items").getJSONObject(0).getString("id");state.rules(rules(10,2));
        permit=state.beginEpisode(id,90000);token=permit.getString("token");check(permit.getString("ending").equals("session"),"single-session bound has distinct reason");
        // Seeking to the end still honors the spoken promise of this being the last episode.
        check(state.endEpisode(token,true).equals("session"),"completion consumes final-episode permission even after a seek");denied(state,id);check(state.snapshot().getLong("restRemainingSeconds")>0,"rest timer starts at completion");
        JSONObject disk=StateTest.read(dir);disk.getJSONObject("gentleRest").put("until",0);disk.put("lastPlay",System.currentTimeMillis()-601000);StateTest.write(dir,disk);state=open(dir);
        permit=state.beginEpisode(id,10000);token=permit.getString("token");check(permit.getString("ending").isEmpty(),"new session after rest");state.endEpisode(token,false);
        // Unknown-length sources retain a finite time limit; no unlimited live stream grant.
        state.rules(rules(10,1));permit=state.beginEpisode(id,0);token=permit.getString("token");for(int i=0;i<6;i++)check(state.reserveEpisode(token,id,10000)==10000,"unknown-duration budget");check(state.reserveEpisode(token,id,1000)==0,"unknown duration still bounded");state.endEpisode(token,false);
        // Shortening the allowed window during a finite episode does not cut the episode in half.
        state.rules(rules(10,10));permit=state.beginEpisode(id,10000);token=permit.getString("token");JSONObject changed=rules(10,10);Calendar c=Calendar.getInstance();int now=c.get(Calendar.HOUR_OF_DAY)*60+c.get(Calendar.MINUTE);changed.put("start",String.format("%02d:%02d",((now+10)%1440)/60,((now+10)%1440)%60)).put("end",String.format("%02d:%02d",((now+20)%1440)/60,((now+20)%1440)%60));state.rules(changed);check(state.mayContinueEpisode(token,id),"window expiry also waits for episode end");check(state.episodeEnding(token,9000).equals("window"),"window ending marked");check(state.endEpisode(token,true).equals("window"),"window rest after completion");denied(state,id);
        System.out.println("Gentle episode: warning decision, overrun accounting, complete-before-rest, seek/end promise, persistent rest, immediate parent stop/removal, unknown-duration bound and window expiry passed");
    }
}
