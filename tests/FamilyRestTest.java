package cn.family.cinema;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class FamilyRestTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static State fixture(File dir)throws Exception{
        State s=StateTest.open(dir);
        s.authenticate(new JSONObject().put("password","test-only-password").put("code",s.pairing()).put("privacyAccepted",true),true);
        s.rules(GentleEpisodeTest.rules(40,20));
        s.add(new JSONObject().put("title","第一集").put("uri","https://example.test/1.mp4"));
        return s;
    }
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("cinema-family-rest-").toFile();
        State s=fixture(dir);
        check(s.snapshot().optBoolean("restScreen"),"fresh households get calm screen");
        String id=s.snapshot().getJSONArray("items").getJSONObject(0).getString("id");
        JSONObject permit=s.beginEpisode(id,60000);
        String req=s.statusSnapshot().getString("finishRequestId"),token=permit.getString("token");
        check(!req.equals(token)&&!req.isEmpty(),"distinct control identifier");
        StateTest.deny(()->s.requestFinish("stale",true));
        s.requestFinish(req,true);s.requestFinish(req,true);
        check(s.mustFinish(token)&&s.episodeEnding(token,51000).equals("parent"),"one-shot final episode");
        check(s.statusSnapshot().getBoolean("parentFinish"),"parent status");
        StateTest.deny(()->s.beginEpisode(id,30000));
        check(s.reserveEpisode(token,id,1000)==1000,"finish permission remains active");
        s.requestFinish(req,false);
        check(!s.mustFinish(token)&&s.episodeEnding(token,50000).isEmpty(),"withdraw before completion");
        check(s.endEpisode(token,true).isEmpty(),"no rest after withdrawal");
        permit=s.beginEpisode(id,60000);
        StateTest.deny(()->s.requestFinish(req,true));
        s.requestFinish(permit.getString("requestId"),true);
        check(s.endEpisode(permit.getString("token"),true).equals("session"),"one manual break only");
        JSONObject status=s.statusSnapshot();
        check(status.getLong("restRemainingSeconds")>590&&status.getString("restKind").equals("session")&&status.getLong("nextWatchAt")>System.currentTimeMillis(),"rest interval, label and deadline");
        check(status.getLong("usedMs")==1000,"no invented charge");
        GentleEpisodeTest.denied(StateTest.open(dir),id);
        s.rules(GentleEpisodeTest.rules(40,20));
        permit=s.beginEpisode(id,60000);s.requestFinish(permit.getString("requestId"),true);
        check(s.endEpisode(permit.getString("token"),false).equals("session"),"early departure cannot bypass finish");
        s.rules(GentleEpisodeTest.rules(40,20));
        permit=s.beginEpisode(id,0);String live=permit.getString("requestId");
        check(s.statusSnapshot().optString("finishRequestId").isEmpty(),"unknown duration disabled");
        StateTest.deny(()->s.requestFinish(live,true));s.endEpisode(permit.getString("token"),false);
        permit=s.beginEpisode(id,60000);s.requestFinish(permit.getString("requestId"),true);
        check(StateTest.open(dir).restKind().equals("session"),"interrupted permission becomes one break after restart");
        State recovered=StateTest.open(dir);recovered.rules(GentleEpisodeTest.rules(40,20));
        JSONObject settings=new JSONObject().put("restScreen",false);
        recovered.childSettings(settings);check(!StateTest.open(dir).preference("restScreen"),"existing preference");
        StateTest.deny(()->recovered.childSettings(settings.put("restScreen","yes")));
        JSONObject disk=StateTest.read(dir).put("day","2026-12-26").put("lastSeen",0).put("lastPlay",0)
            .put("usedMs",2400000).put("sessionMs",0).put("start","17:00").put("end","20:00");
        StateTest.write(dir,disk);
        long now=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse("2026-12-26 19:30:00").getTime();
        check(StateTest.open(dir).snapshotAt(now).getString("nextWatchLabel").equals("明天 17:00"),"next day with window");
        disk.put("start","20:00").put("end","03:00");StateTest.write(dir,disk);
        check(StateTest.open(dir).snapshotAt(now).getString("nextWatchLabel").equals("明天 00:00"),"overnight daily renewal");
        System.out.println("Parent finish: stale, duplicate, cancel, restart, departure, strict unknowns and next-window label passed");
    }
}
